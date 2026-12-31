import {DurableObject} from 'cloudflare:workers'
import {
  PLAN_SCHEMA,
  ALLOWED_OPS,
  validatePlan,
  isBlockedPackage,
  hasSensitiveData,
  hasBlockedContent,
} from './plan.mjs'
import {plan as buildJob, complete} from './core.mjs'

export const DEFAULT_MAX_TURNS = 6
export const MIN_MAX_TURNS = 1
export const MAX_MAX_TURNS = 20
export const DEFAULT_TTL_MS = 48 * 60 * 60 * 1000
export const MIN_TTL_MS = 60 * 60 * 1000
export const MAX_TTL_MS = 72 * 60 * 60 * 1000
export const DUPLICATE_WINDOW_MS = 15 * 1000

const ROOM_ID_RX = /^[a-zA-Z0-9_-]{1,64}$/
const PARTICIPANT_ID_RX = /^[a-zA-Z0-9_-]{1,48}$/
const ACTION_ID_RX = /^[a-zA-Z0-9_-]{1,64}$/
const BIDI_RX = /[\u202A-\u202E\u2066-\u2069\u200E\u200F\u061C]/g
const PHONE_SCRUB_RX = /(?:^|[^\p{Nd}])(?!\d{4}-\d{2}-\d{2}(?:[^\p{Nd}]|$))(?:\+?\p{Nd}[\p{Nd}\s\-()]{6,16}\p{Nd}|01[0125]\p{Nd}{8})(?=$|[^\p{Nd}])/gu
const EMAIL_SCRUB_RX = /[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}/gi
const HARD_SECRET_RX = /(?:sk-[a-z0-9_-]{8}|api[_ -]?key|password|passcode|passphrase|verification(?:\s+code)?|token|\bcvv\b|\bcvc\b|\botp\b|كلمة (?:المرور|السر)|كلمه (?:المرور|السر)|رمز (?:الدخول|الربط|المرور|التحقق)|باسورد|سرّي|رقم البطاقة|كود التحقق|(?:\p{Nd}[- ]?){12}|[0-9a-f]{4}(?:-[0-9a-f]{4}){5})/iu
const FORBIDDEN_COORD_KEYS = new Set([
  'x', 'y', 'cx', 'cy', 'coord', 'coords', 'coordinates', 'bounds',
  'left', 'top', 'right', 'bottom', 'width', 'height', 'point', 'offset',
])

const json = (value, status = 200) =>
  Response.json(value, {status, headers: {'Cache-Control': 'no-store'}})
const err = (status, error, extra = {}) => json({error, ...extra}, status)

const enc = new TextEncoder()

export async function sha256Hex(value) {
  const digest = await crypto.subtle.digest('SHA-256', enc.encode(String(value)))
  return Array.from(new Uint8Array(digest), b => b.toString(16).padStart(2, '0')).join('')
}

export function constantTimeEqual(a, b) {
  if (typeof a !== 'string' || typeof b !== 'string') return false
  const ba = enc.encode(a)
  const bb = enc.encode(b)
  if (ba.length !== bb.length) return false
  if (typeof crypto.subtle.timingSafeEqual === 'function') {
    return crypto.subtle.timingSafeEqual(ba, bb)
  }
  let diff = 0
  for (let i = 0; i < ba.length; i++) diff |= ba[i] ^ bb[i]
  return diff === 0
}

function mintToken() {
  const bytes = new Uint8Array(32)
  crypto.getRandomValues(bytes)
  let str = ''
  for (const b of bytes) str += String.fromCharCode(b)
  return btoa(str).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/g, '')
}

function randomId(prefix) {
  const bytes = new Uint8Array(8)
  crypto.getRandomValues(bytes)
  return `${prefix}_${Array.from(bytes, b => b.toString(16).padStart(2, '0')).join('')}`
}

function clampTtl(raw) {
  if (raw === undefined || raw === null) return DEFAULT_TTL_MS
  if (!Number.isInteger(raw)) return null
  return Math.min(MAX_TTL_MS, Math.max(MIN_TTL_MS, raw))
}

function validateMaxTurns(raw) {
  if (raw === undefined || raw === null) return DEFAULT_MAX_TURNS
  if (!Number.isInteger(raw) || raw < MIN_MAX_TURNS || raw > MAX_MAX_TURNS) return null
  return raw
}

export function sanitizeBridgeText(raw, maxLen = 2000) {
  if (typeof raw !== 'string') return {ok: false, reason: 'invalid_text'}
  // Remove BiDi control characters first
  let cleaned = raw.replace(BIDI_RX, '').trim()
  if (!cleaned) return {ok: false, reason: 'empty_text'}
  if (cleaned.length > maxLen) return {ok: false, reason: 'text_too_long'}
  // Hard-reject credentials, secrets, OTPs, CVVs, card numbers, and blocked commands
  if (HARD_SECRET_RX.test(cleaned) || hasBlockedContent(cleaned)) {
    return {ok: false, reason: 'sensitive_content'}
  }
  // Scrub emails and phone numbers before storage
  let redacted = false
  if (EMAIL_SCRUB_RX.test(cleaned)) {
    cleaned = cleaned.replace(EMAIL_SCRUB_RX, '[redacted-email]')
    redacted = true
  }
  EMAIL_SCRUB_RX.lastIndex = 0
  if (PHONE_SCRUB_RX.test(cleaned)) {
    cleaned = cleaned.replace(PHONE_SCRUB_RX, m => {
      const lead = /^\D/.test(m) ? m[0] : ''
      return `${lead}[redacted-phone]`
    })
    redacted = true
  }
  PHONE_SCRUB_RX.lastIndex = 0
  // Final safety check against remaining raw sensitive tokens
  cleaned = cleaned.trim()
  if (!cleaned) return {ok: false, reason: 'empty_text'}
  return {ok: true, text: cleaned, redacted}
}

function hasForbiddenCoordKey(obj) {
  if (!obj || typeof obj !== 'object') return false
  if (Array.isArray(obj)) return obj.some(hasForbiddenCoordKey)
  for (const [k, v] of Object.entries(obj)) {
    if (FORBIDDEN_COORD_KEYS.has(k.toLowerCase())) return true
    if (v && typeof v === 'object' && hasForbiddenCoordKey(v)) return true
  }
  return false
}

export function validateBridgeAction(rawStep, allowedApps = []) {
  if (!rawStep || typeof rawStep !== 'object' || Array.isArray(rawStep)) {
    return {ok: false, reason: 'invalid_action'}
  }
  if (hasForbiddenCoordKey(rawStep)) {
    return {ok: false, reason: 'coordinates_forbidden'}
  }
  if (typeof rawStep.op !== 'string' || !ALLOWED_OPS.has(rawStep.op)) {
    return {ok: false, reason: 'disallowed_op'}
  }
  if (rawStep.app_hint && isBlockedPackage(rawStep.app_hint)) {
    return {ok: false, reason: 'blocked_package'}
  }
  const envelope = {
    version: PLAN_SCHEMA,
    plan_id: 'bridge_step',
    summary_ar: 'خطوة مقترحة عبر الكوبري',
    risk: rawStep.risk === 'BLOCKED' ? 'BLOCKED' : (rawStep.risk === 'SENSITIVE' ? 'SENSITIVE' : 'SAFE'),
    requires_unlock: rawStep.risk === 'SENSITIVE',
    steps: [{
      id: typeof rawStep.id === 'string' && rawStep.id.trim() ? rawStep.id.trim() : 's1',
      op: rawStep.op,
      app_hint: typeof rawStep.app_hint === 'string' ? rawStep.app_hint : '',
      risk: rawStep.risk || 'SAFE',
      depends_on: [],
      params: rawStep.params ?? {},
      expect: rawStep.expect ?? {type: 'none'},
      on_fail: rawStep.on_fail ?? 'pause_ask',
      timeout_ms: Number.isInteger(rawStep.timeout_ms) ? rawStep.timeout_ms : 10000,
    }],
  }
  const res = validatePlan(JSON.stringify(envelope), allowedApps)
  if (!res.ok) return res
  return {ok: true, step: res.plan.steps[0]}
}

export class Bridge extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env)
    this.sql = ctx.storage.sql
    this.sql.exec(`
      CREATE TABLE IF NOT EXISTS rooms (
        id TEXT PRIMARY KEY,
        title TEXT NOT NULL,
        created_at INTEGER NOT NULL,
        max_turns INTEGER NOT NULL,
        turn_count INTEGER NOT NULL DEFAULT 0,
        ttl_ms INTEGER NOT NULL,
        expires_at INTEGER NOT NULL,
        status TEXT NOT NULL DEFAULT 'open'
      )
    `)
    this.sql.exec(`
      CREATE TABLE IF NOT EXISTS participants (
        room_id TEXT NOT NULL,
        id TEXT NOT NULL,
        role TEXT NOT NULL CHECK(role IN ('phone','external')),
        token_hash TEXT NOT NULL,
        label TEXT NOT NULL DEFAULT '',
        created_at INTEGER NOT NULL,
        PRIMARY KEY (room_id, id)
      )
    `)
    this.sql.exec(`
      CREATE TABLE IF NOT EXISTS messages (
        seq INTEGER PRIMARY KEY AUTOINCREMENT,
        room_id TEXT NOT NULL,
        sender TEXT NOT NULL,
        text TEXT NOT NULL,
        reply_to INTEGER,
        created_at INTEGER NOT NULL,
        expires_at INTEGER NOT NULL
      )
    `)
    this.sql.exec(`
      CREATE TABLE IF NOT EXISTS actions (
        id TEXT PRIMARY KEY,
        room_id TEXT NOT NULL,
        proposed_by TEXT NOT NULL,
        step_json TEXT NOT NULL,
        status TEXT NOT NULL CHECK(status IN ('pending','approved','executed','rejected')),
        created_at INTEGER NOT NULL,
        expires_at INTEGER NOT NULL
      )
    `)
    this.sql.exec('CREATE INDEX IF NOT EXISTS idx_messages_room_seq ON messages(room_id, seq)')
    this.sql.exec('CREATE INDEX IF NOT EXISTS idx_actions_room_status ON actions(room_id, status)')
  }

  now() {
    return typeof this.env.__NOW__ === 'function' ? this.env.__NOW__() : Date.now()
  }

  pruneExpired(now = this.now()) {
    this.ctx.storage.transactionSync(() => {
      this.sql.exec('DELETE FROM messages WHERE expires_at <= ?', now)
      this.sql.exec('DELETE FROM actions WHERE expires_at <= ?', now)
      const expiredRooms = this.sql.exec('SELECT id FROM rooms WHERE expires_at <= ?', now).toArray()
      for (const r of expiredRooms) {
        this.sql.exec('DELETE FROM participants WHERE room_id = ?', r.id)
        this.sql.exec('DELETE FROM messages WHERE room_id = ?', r.id)
        this.sql.exec('DELETE FROM actions WHERE room_id = ?', r.id)
        this.sql.exec('DELETE FROM rooms WHERE id = ?', r.id)
      }
    })
  }

  async authenticate(token, roomId = null) {
    if (!token || typeof token !== 'string') return null
    const admin = this.env.DEVICE_TOKEN
    if (admin && admin.length >= 24 && constantTimeEqual(token, admin)) {
      return {role: 'admin', id: 'admin', roomId: null}
    }
    if (!roomId) return null
    const givenHash = await sha256Hex(token)
    const rows = this.sql.exec(
      'SELECT room_id, id, role, token_hash, label FROM participants WHERE room_id = ?',
      roomId
    ).toArray()
    for (const row of rows) {
      if (constantTimeEqual(givenHash, row.token_hash)) {
        return {role: row.role, id: row.id, roomId: row.room_id, label: row.label}
      }
    }
    return null
  }

  getRoom(roomId) {
    return this.sql.exec('SELECT * FROM rooms WHERE id = ?', roomId).toArray()[0] || null
  }

  async handle({method, path, query = {}, token = '', body = null}) {
    const now = this.now()
    this.pruneExpired(now)

    // Admin-only collection routes
    if (path === '/bridge/rooms') {
      const auth = await this.authenticate(token, null)
      if (!auth) return err(401, 'auth')
      if (auth.role !== 'admin') return err(403, 'forbidden')
      if (method === 'GET') {
        const rooms = this.sql.exec('SELECT * FROM rooms ORDER BY created_at DESC').toArray()
        return json({rooms})
      }
      if (method === 'POST') return this.createRoom(body, now)
      return err(404, 'route')
    }

    // Room-scoped routes: /bridge/rooms/:id/...
    const parts = path.split('/').filter(Boolean)
    if (parts[0] !== 'bridge' || parts[1] !== 'rooms' || !parts[2]) {
      return err(404, 'route')
    }
    const roomId = parts[2]
    if (!ROOM_ID_RX.test(roomId)) return err(400, 'invalid_room_id')

    const auth = await this.authenticate(token, roomId)
    if (!auth) return err(401, 'auth')
    if (auth.role !== 'admin' && auth.roomId !== roomId) return err(403, 'forbidden')

    const room = this.getRoom(roomId)
    if (!room) return err(404, 'room_not_found')

    const sub = parts[3] || ''
    const subId = parts[4] || ''
    const subAction = parts[5] || ''

    // GET /bridge/rooms/:id
    if (!sub && method === 'GET') {
      const participants = this.sql.exec(
        'SELECT id, role, label, created_at FROM participants WHERE room_id = ? ORDER BY created_at ASC',
        roomId
      ).toArray()
      const messageCount = this.sql.exec('SELECT count(*) AS n FROM messages WHERE room_id = ?', roomId).toArray()[0].n
      const pendingActions = this.sql.exec(
        "SELECT count(*) AS n FROM actions WHERE room_id = ? AND status = 'pending'",
        roomId
      ).toArray()[0].n
      return json({room, participants, message_count: messageCount, pending_actions: pendingActions})
    }

    // POST /bridge/rooms/:id/close (admin only)
    if (sub === 'close' && !subId && method === 'POST') {
      if (auth.role !== 'admin') return err(403, 'forbidden')
      this.sql.exec("UPDATE rooms SET status = 'closed' WHERE id = ?", roomId)
      return json({room: this.getRoom(roomId)})
    }

    // POST /bridge/rooms/:id/tokens (admin only)
    if (sub === 'tokens' && !subId && method === 'POST') {
      if (auth.role !== 'admin') return err(403, 'forbidden')
      return this.mintParticipantToken(room, body, now)
    }

    // DELETE /bridge/rooms/:id/tokens/:participantId (admin only)
    if (sub === 'tokens' && subId && !subAction && method === 'DELETE') {
      if (auth.role !== 'admin') return err(403, 'forbidden')
      if (!PARTICIPANT_ID_RX.test(subId)) return err(400, 'invalid_participant_id')
      this.sql.exec('DELETE FROM participants WHERE room_id = ? AND id = ?', roomId, subId)
      return json({revoked: subId})
    }

    // Messages: GET / POST /bridge/rooms/:id/messages
    if (sub === 'messages' && !subId) {
      if (method === 'GET') return this.listMessages(roomId, query)
      if (method === 'POST') return this.postMessage(room, auth, body, now)
      return err(404, 'route')
    }

    // Actions: GET / POST /bridge/rooms/:id/actions
    if (sub === 'actions' && !subId) {
      if (method === 'GET') return this.listActions(roomId)
      if (method === 'POST') return this.proposeAction(room, auth, body, now)
      return err(404, 'route')
    }

    // Action transitions: POST /bridge/rooms/:id/actions/:actionId/(approve|claim|ack|reject)
    if (sub === 'actions' && subId && subAction && method === 'POST') {
      if (!ACTION_ID_RX.test(subId)) return err(400, 'invalid_action_id')
      return this.transitionAction(room, auth, subId, subAction)
    }

    // Optional turn-relay hook: POST /bridge/rooms/:id/orchestrate (admin only)
    if (sub === 'orchestrate' && !subId && method === 'POST') {
      if (auth.role !== 'admin') return err(403, 'forbidden')
      return this.orchestrateTurn(room, body, now)
    }

    return err(404, 'route')
  }

  createRoom(body, now) {
    if (!body || typeof body !== 'object') return err(400, 'input')
    const rawTitle = typeof body.title === 'string' ? body.title : ''
    const titleCheck = sanitizeBridgeText(rawTitle, 120)
    if (!titleCheck.ok || hasSensitiveData(rawTitle)) return err(422, titleCheck.reason || 'unsafe_title')
    const maxTurns = validateMaxTurns(body.max_turns)
    if (maxTurns === null) return err(422, 'invalid_max_turns')
    const ttlMs = clampTtl(body.ttl_ms)
    if (ttlMs === null) return err(422, 'invalid_ttl_ms')
    const id = typeof body.id === 'string' && ROOM_ID_RX.test(body.id.trim())
      ? body.id.trim()
      : randomId('room')
    if (this.getRoom(id)) return err(409, 'room_exists')
    const expiresAt = now + ttlMs
    this.sql.exec(
      'INSERT INTO rooms(id, title, created_at, max_turns, turn_count, ttl_ms, expires_at, status) VALUES(?,?,?,?,0,?,?,?)',
      id, titleCheck.text, now, maxTurns, ttlMs, expiresAt, 'open'
    )
    return json({room: this.getRoom(id)}, 201)
  }

  async mintParticipantToken(room, body, now) {
    if (room.status !== 'open') return err(409, 'room_closed')
    if (!body || typeof body !== 'object') return err(400, 'input')
    const role = body.role
    if (role !== 'phone' && role !== 'external') return err(422, 'invalid_role')
    const id = typeof body.id === 'string' && PARTICIPANT_ID_RX.test(body.id.trim())
      ? body.id.trim()
      : randomId(role)
    const rawLabel = typeof body.label === 'string' ? body.label : role
    const labelCheck = sanitizeBridgeText(rawLabel, 64)
    if (!labelCheck.ok) return err(422, labelCheck.reason)
    const token = mintToken()
    const tokenHash = await sha256Hex(token)
    this.sql.exec(
      'INSERT OR REPLACE INTO participants(room_id, id, role, token_hash, label, created_at) VALUES(?,?,?,?,?,?)',
      room.id, id, role, tokenHash, labelCheck.text, now
    )
    return json({
      participant: {room_id: room.id, id, role, label: labelCheck.text, created_at: now},
      token,
    }, 201)
  }

  listMessages(roomId, query) {
    const afterRaw = query.after !== undefined ? Number(query.after) : 0
    const after = Number.isInteger(afterRaw) && afterRaw >= 0 ? afterRaw : 0
    const limitRaw = query.limit !== undefined ? Number(query.limit) : 50
    const limit = Number.isInteger(limitRaw) ? Math.min(100, Math.max(1, limitRaw)) : 50
    const messages = this.sql.exec(
      'SELECT seq, room_id, sender, text, reply_to, created_at, expires_at FROM messages WHERE room_id = ? AND seq > ? ORDER BY seq ASC LIMIT ?',
      roomId, after, limit
    ).toArray()
    const nextAfter = messages.length ? messages[messages.length - 1].seq : after
    return json({messages, next_after: nextAfter})
  }

  postMessage(room, auth, body, now) {
    if (room.status !== 'open') return err(409, 'room_closed')
    if (!body || typeof body !== 'object') return err(400, 'input')
    if (room.turn_count >= room.max_turns) return err(429, 'max_turns_reached')

    const clean = sanitizeBridgeText(body.text, 2000)
    if (!clean.ok) return err(422, clean.reason)

    let replyTo = null
    if (body.reply_to !== undefined && body.reply_to !== null) {
      if (!Number.isInteger(body.reply_to) || body.reply_to < 1) return err(422, 'invalid_reply_to')
      const parent = this.sql.exec(
        'SELECT seq, sender FROM messages WHERE room_id = ? AND seq = ?',
        room.id, body.reply_to
      ).toArray()[0]
      if (!parent) return err(422, 'invalid_reply_to')
      if (parent.sender === auth.id) return err(422, 'self_reply_forbidden')
      replyTo = parent.seq
    }

    // Duplicate spam guard
    const last = this.sql.exec(
      'SELECT text, created_at FROM messages WHERE room_id = ? AND sender = ? ORDER BY seq DESC LIMIT 1',
      room.id, auth.id
    ).toArray()[0]
    if (last && last.text === clean.text && now - last.created_at < DUPLICATE_WINDOW_MS) {
      return err(429, 'duplicate_spam')
    }

    const expiresAt = Math.min(room.expires_at, now + room.ttl_ms)
    let message
    this.ctx.storage.transactionSync(() => {
      this.sql.exec(
        'INSERT INTO messages(room_id, sender, text, reply_to, created_at, expires_at) VALUES(?,?,?,?,?,?)',
        room.id, auth.id, clean.text, replyTo, now, expiresAt
      )
      this.sql.exec('UPDATE rooms SET turn_count = turn_count + 1 WHERE id = ?', room.id)
      message = this.sql.exec(
        'SELECT seq, room_id, sender, text, reply_to, created_at, expires_at FROM messages WHERE room_id = ? ORDER BY seq DESC LIMIT 1',
        room.id
      ).toArray()[0]
    })
    return json({message, redacted: clean.redacted, turn_count: room.turn_count + 1, max_turns: room.max_turns}, 201)
  }

  listActions(roomId) {
    const rows = this.sql.exec(
      'SELECT id, room_id, proposed_by, step_json, status, created_at, expires_at FROM actions WHERE room_id = ? ORDER BY created_at ASC',
      roomId
    ).toArray()
    return json({
      actions: rows.map(r => ({...r, step: JSON.parse(r.step_json)})),
    })
  }

  proposeAction(room, auth, body, now) {
    if (room.status !== 'open') return err(409, 'room_closed')
    if (!body || typeof body !== 'object') return err(400, 'input')
    const rawStep = body.step || body.action
    const allowedApps = Array.isArray(body.allowed_apps) ? body.allowed_apps : []
    const check = validateBridgeAction(rawStep, allowedApps)
    if (!check.ok) return err(422, check.reason)

    const id = randomId('act')
    const stepJson = JSON.stringify(check.step)
    const expiresAt = Math.min(room.expires_at, now + room.ttl_ms)
    this.sql.exec(
      "INSERT INTO actions(id, room_id, proposed_by, step_json, status, created_at, expires_at) VALUES(?,?,?,?,'pending',?,?)",
      id, room.id, auth.id, stepJson, now, expiresAt
    )
    return json({
      action: {id, room_id: room.id, proposed_by: auth.id, step: check.step, status: 'pending', created_at: now, expires_at: expiresAt},
    }, 201)
  }

  transitionAction(room, auth, actionId, verb) {
    // External participants can NEVER approve, claim, execute, or reject actions
    if (auth.role === 'external') return err(403, 'forbidden')
    if (!['approve', 'claim', 'ack', 'reject'].includes(verb)) return err(404, 'route')
    if (room.status !== 'open') return err(409, 'room_closed')

    const row = this.sql.exec(
      'SELECT * FROM actions WHERE id = ? AND room_id = ?',
      actionId, room.id
    ).toArray()[0]
    if (!row) return err(404, 'action_not_found')

    let nextStatus = null
    if (verb === 'approve' || verb === 'claim') {
      if (row.status !== 'pending') return err(409, 'invalid_transition')
      nextStatus = 'approved'
    } else if (verb === 'ack') {
      if (row.status !== 'approved') return err(409, 'invalid_transition')
      nextStatus = 'executed'
    } else if (verb === 'reject') {
      if (row.status !== 'pending' && row.status !== 'approved') return err(409, 'invalid_transition')
      nextStatus = 'rejected'
    }

    this.sql.exec('UPDATE actions SET status = ? WHERE id = ? AND room_id = ?', nextStatus, actionId, room.id)
    const updated = this.sql.exec('SELECT * FROM actions WHERE id = ? AND room_id = ?', actionId, room.id).toArray()[0]
    return json({action: {...updated, step: JSON.parse(updated.step_json)}})
  }

  async orchestrateTurn(room, body, now) {
    if (room.status !== 'open') return err(409, 'room_closed')
    if (room.turn_count >= room.max_turns) return err(429, 'max_turns_reached')
    if (!this.env.LEDGER) return err(503, 'ledger_unconfigured')
    if (!body || typeof body !== 'object') return err(400, 'input')

    const reqId = typeof body.id === 'string' && body.id.trim() ? body.id.trim() : crypto.randomUUID()
    const tier = typeof body.tier === 'string' ? body.tier : 'normal'
    const recent = this.sql.exec(
      'SELECT sender, text FROM messages WHERE room_id = ? ORDER BY seq DESC LIMIT 6',
      room.id
    ).toArray().reverse()
    const contextText = recent.map(m => `${m.sender}: ${m.text}`).join('\n').slice(0, 3000) || 'ابدأ النقاش بإيجاز'
    const reqBody = {
      id: reqId,
      consent: true,
      tier,
      fast: body.fast === true,
      audio: false,
      text: contextText,
    }
    const job = buildJob(reqBody, this.env)
    if (!job) return err(400, 'config')

    const ledger = this.env.LEDGER.getByName('personal')
    const reserved = await ledger.reserve(reqId, tier, job.reserve, job.speech, job.chars)
    if (reserved === 'silent') job.speech = 0
    else if (reserved === 'local') job.chars = 0
    else if (reserved !== 'ok') return err(409, reserved)

    try {
      const {text, cost, speech, chars} = await complete(job, reqBody, this.env)
      await ledger.settle(reqId, cost, speech, chars)
      const clean = sanitizeBridgeText(text, 2000)
      if (!clean.ok) return err(422, clean.reason)
      const expiresAt = Math.min(room.expires_at, now + room.ttl_ms)
      let message
      this.ctx.storage.transactionSync(() => {
        this.sql.exec(
          'INSERT INTO messages(room_id, sender, text, reply_to, created_at, expires_at) VALUES(?,?,?,?,?,?)',
          room.id, 'vee-relay', clean.text, null, now, expiresAt
        )
        this.sql.exec('UPDATE rooms SET turn_count = turn_count + 1 WHERE id = ?', room.id)
        message = this.sql.exec(
          'SELECT seq, room_id, sender, text, reply_to, created_at, expires_at FROM messages WHERE room_id = ? ORDER BY seq DESC LIMIT 1',
          room.id
        ).toArray()[0]
      })
      return json({message, model: job.spec.model, turn_count: room.turn_count + 1, max_turns: room.max_turns})
    } catch {
      await ledger.abort(reqId)
      return err(502, 'provider')
    }
  }
}
