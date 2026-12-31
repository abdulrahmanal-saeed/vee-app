import {registerHooks} from 'node:module'
import {DatabaseSync} from 'node:sqlite'
import test from 'node:test'
import assert from 'node:assert/strict'

registerHooks({
  resolve(specifier, context, next) {
    if (specifier !== 'cloudflare:workers') return next(specifier, context)
    return {
      url: 'data:text/javascript,export class DurableObject { constructor(ctx,env){this.ctx=ctx;this.env=env} }',
      shortCircuit: true,
    }
  },
})

const {Bridge, Ledger, default: worker} = await import('./worker.mjs')

function makeSqlStorage() {
  const db = new DatabaseSync(':memory:')
  const sql = {
    exec(q, ...args) {
      const result = db.prepare(q).all(...args)
      result.toArray = () => result
      return result
    },
  }
  return {
    sql,
    transactionSync(fn) {
      db.exec('BEGIN')
      try {
        const r = fn()
        db.exec('COMMIT')
        return r
      } catch (e) {
        db.exec('ROLLBACK')
        throw e
      }
    },
  }
}

function makeEnv(overrides = {}) {
  let clock = Date.parse('2027-01-01T00:00:00Z')
  const deviceToken = 'dev_' + 'a'.repeat(32)
  const ledger = new Ledger({storage: makeSqlStorage()}, {MONTH_USD: '20'})
  const bridgeEnv = {
    DEVICE_TOKEN: deviceToken,
    MONTH_USD: '20',
    OPENAI_API_KEY: 'test_key',
    LEDGER: {getByName: () => ledger},
    __NOW__: () => clock,
    ...overrides,
  }
  const bridge = new Bridge({storage: makeSqlStorage()}, bridgeEnv)
  const env = {
    ...bridgeEnv,
    BRIDGE: {getByName: () => bridge},
  }
  return {
    env,
    bridge,
    ledger,
    deviceToken,
    advance(ms) { clock += ms },
    async call(method, path, token, body) {
      const headers = {}
      if (token) headers.Authorization = `Bearer ${token}`
      if (body !== undefined) headers['Content-Type'] = 'application/json'
      const req = new Request(`https://example.org${path}`, {
        method,
        headers,
        body: body !== undefined ? JSON.stringify(body) : undefined,
      })
      const res = await worker.fetch(req, env)
      const data = await res.json()
      return {status: res.status, data}
    },
  }
}

test('room creation requires DEVICE_TOKEN and fails closed on missing auth', async () => {
  const h = makeEnv()
  const unauth = await h.call('POST', '/bridge/rooms', '', {title: 'اختبار'})
  assert.equal(unauth.status, 401)

  const wrong = await h.call('POST', '/bridge/rooms', 'wrong_token_value', {title: 'اختبار'})
  assert.equal(wrong.status, 401)

  const ok = await h.call('POST', '/bridge/rooms', h.deviceToken, {title: 'نقاش مشروع', max_turns: 4})
  assert.equal(ok.status, 201)
  assert.equal(ok.data.room.status, 'open')
  assert.equal(ok.data.room.max_turns, 4)
  assert.equal(ok.data.room.turn_count, 0)
})

test('scoped participant tokens store SHA-256 hash only and enforce phone vs external RBAC', async () => {
  const h = makeEnv()
  const r1 = (await h.call('POST', '/bridge/rooms', h.deviceToken, {id: 'room1', title: 'غرفة 1'})).data.room
  await h.call('POST', '/bridge/rooms', h.deviceToken, {id: 'room2', title: 'غرفة 2'})

  const phoneMint = await h.call('POST', `/bridge/rooms/${r1.id}/tokens`, h.deviceToken, {id: 'phone1', role: 'phone', label: 'Vee Phone'})
  const extMint = await h.call('POST', `/bridge/rooms/${r1.id}/tokens`, h.deviceToken, {id: 'ext1', role: 'external', label: 'External Assistant'})
  assert.equal(phoneMint.status, 201)
  assert.equal(extMint.status, 201)

  // Verify plaintext tokens are NEVER stored in SQLite
  const rows = h.bridge.sql.exec('SELECT token_hash FROM participants').toArray()
  for (const row of rows) {
    assert.notEqual(row.token_hash, phoneMint.data.token)
    assert.notEqual(row.token_hash, extMint.data.token)
    assert.match(row.token_hash, /^[0-9a-f]{64}$/)
  }

  // External cannot mint tokens, close room, orchestrate, or access another room
  assert.equal((await h.call('POST', `/bridge/rooms/${r1.id}/tokens`, extMint.data.token, {role: 'external'})).status, 403)
  assert.equal((await h.call('POST', `/bridge/rooms/${r1.id}/close`, extMint.data.token)).status, 403)
  assert.equal((await h.call('POST', `/bridge/rooms/${r1.id}/orchestrate`, extMint.data.token, {})).status, 403)
  assert.equal((await h.call('GET', '/bridge/rooms/room2/messages', extMint.data.token)).status, 401)
  assert.equal((await h.call('GET', '/bridge/rooms', extMint.data.token)).status, 401)

  // External CAN propose allowlisted action, CANNOT approve/claim/ack/reject it
  const prop = await h.call('POST', `/bridge/rooms/${r1.id}/actions`, extMint.data.token, {
    step: {op: 'app_open', app_hint: 'com.netflix.mediaclient', risk: 'SAFE', params: {}, expect: {type: 'none'}, on_fail: 'pause_ask', timeout_ms: 8000},
  })
  assert.equal(prop.status, 201)
  assert.equal(prop.data.action.status, 'pending')

  const actId = prop.data.action.id
  assert.equal((await h.call('POST', `/bridge/rooms/${r1.id}/actions/${actId}/approve`, extMint.data.token)).status, 403)
  assert.equal((await h.call('POST', `/bridge/rooms/${r1.id}/actions/${actId}/claim`, extMint.data.token)).status, 403)
  assert.equal((await h.call('POST', `/bridge/rooms/${r1.id}/actions/${actId}/ack`, extMint.data.token)).status, 403)
  assert.equal((await h.call('POST', `/bridge/rooms/${r1.id}/actions/${actId}/reject`, extMint.data.token)).status, 403)

  // Phone CAN claim (pending -> approved) and ack (approved -> executed)
  const claimed = await h.call('POST', `/bridge/rooms/${r1.id}/actions/${actId}/claim`, phoneMint.data.token)
  assert.equal(claimed.status, 200)
  assert.equal(claimed.data.action.status, 'approved')
  const acked = await h.call('POST', `/bridge/rooms/${r1.id}/actions/${actId}/ack`, phoneMint.data.token)
  assert.equal(acked.status, 200)
  assert.equal(acked.data.action.status, 'executed')

  // Revoking participant token blocks access immediately
  assert.equal((await h.call('DELETE', `/bridge/rooms/${r1.id}/tokens/ext1`, h.deviceToken)).status, 200)
  assert.equal((await h.call('GET', `/bridge/rooms/${r1.id}/messages`, extMint.data.token)).status, 401)
})

test('action validation rejects blocked ops, banking packages, secrets, and coordinates', async () => {
  const h = makeEnv()
  const room = (await h.call('POST', '/bridge/rooms', h.deviceToken, {title: 'اختبار أمان'})).data.room
  const ext = (await h.call('POST', `/bridge/rooms/${room.id}/tokens`, h.deviceToken, {role: 'external'})).data.token

  // Disallowed op
  assert.equal((await h.call('POST', `/bridge/rooms/${room.id}/actions`, ext, {
    step: {op: 'shell_exec', params: {cmd: 'ls'}},
  })).status, 422)

  // Blocked banking package
  assert.equal((await h.call('POST', `/bridge/rooms/${room.id}/actions`, ext, {
    step: {op: 'app_open', app_hint: 'com.egyptianbanks.instapay', risk: 'SAFE'},
  })).status, 422)

  // Forbidden password param
  assert.equal((await h.call('POST', `/bridge/rooms/${room.id}/actions`, ext, {
    step: {op: 'ui_type_text', app_hint: 'com.netflix.mediaclient', risk: 'SENSITIVE', params: {password: '123456'}},
  })).status, 422)

  // Forbidden coordinates
  assert.equal((await h.call('POST', `/bridge/rooms/${room.id}/actions`, ext, {
    step: {op: 'ui_tap_nav', app_hint: 'com.netflix.mediaclient', risk: 'SAFE', params: {x: 100, y: 200}},
  })).status, 422)

  // Valid SENSITIVE op accepted as pending
  const ok = await h.call('POST', `/bridge/rooms/${room.id}/actions`, ext, {
    step: {op: 'chat_prepare', app_hint: 'com.whatsapp', risk: 'SENSITIVE', params: {contact_alias: 'أحمد', message: 'أنا وصلت'}},
  })
  assert.equal(ok.status, 201)
  assert.equal(ok.data.action.status, 'pending')
  assert.equal(ok.data.action.step.risk, 'SENSITIVE')
})

test('privacy scrubbing strips phones, emails, BiDi and rejects secrets before storing messages', async () => {
  const h = makeEnv()
  const room = (await h.call('POST', '/bridge/rooms', h.deviceToken, {title: 'خصوصية'})).data.room
  const phone = (await h.call('POST', `/bridge/rooms/${room.id}/tokens`, h.deviceToken, {role: 'phone'})).data.token

  // Secret / OTP / API key rejected with 422
  assert.equal((await h.call('POST', `/bridge/rooms/${room.id}/messages`, phone, {text: 'OTP code 123456'})).status, 422)
  assert.equal((await h.call('POST', `/bridge/rooms/${room.id}/messages`, phone, {text: 'sk-1234567890abcdef'})).status, 422)
  assert.equal((await h.call('POST', `/bridge/rooms/${room.id}/messages`, phone, {text: 'my password is hello'})).status, 422)

  // Phone, email, and BiDi are scrubbed cleanly before storage
  const res = await h.call('POST', `/bridge/rooms/${room.id}/messages`, phone, {
    text: 'كلمني على 01012345678 أو test@example.com \u202Eتمام',
  })
  assert.equal(res.status, 201)
  assert.equal(res.data.redacted, true)
  const stored = res.data.message.text
  assert.ok(!stored.includes('01012345678'))
  assert.ok(!stored.includes('test@example.com'))
  assert.ok(!stored.includes('\u202E'))
  assert.ok(stored.includes('[redacted-phone]'))
  assert.ok(stored.includes('[redacted-email]'))
})

test('loop prevention enforces max_turns, blocks self-replies and spam, and paginates strictly by seq', async () => {
  const h = makeEnv()
  const room = (await h.call('POST', '/bridge/rooms', h.deviceToken, {title: 'حدود', max_turns: 3})).data.room
  const phone = (await h.call('POST', `/bridge/rooms/${room.id}/tokens`, h.deviceToken, {id: 'p1', role: 'phone'})).data.token
  const ext = (await h.call('POST', `/bridge/rooms/${room.id}/tokens`, h.deviceToken, {id: 'e1', role: 'external'})).data.token

  const m1 = await h.call('POST', `/bridge/rooms/${room.id}/messages`, phone, {text: 'أول رسالة'})
  assert.equal(m1.status, 201)
  const seq1 = m1.data.message.seq

  // Duplicate spam from same sender within window rejected (429)
  const spam = await h.call('POST', `/bridge/rooms/${room.id}/messages`, phone, {text: 'أول رسالة'})
  assert.equal(spam.status, 429)

  // Self-reply rejected (422)
  const selfReply = await h.call('POST', `/bridge/rooms/${room.id}/messages`, phone, {text: 'برد على نفسي', reply_to: seq1})
  assert.equal(selfReply.status, 422)

  // Cross-participant reply succeeds
  const m2 = await h.call('POST', `/bridge/rooms/${room.id}/messages`, ext, {text: 'تاني رسالة', reply_to: seq1})
  assert.equal(m2.status, 201)
  assert.equal(m2.data.message.reply_to, seq1)

  const m3 = await h.call('POST', `/bridge/rooms/${room.id}/messages`, phone, {text: 'تالت رسالة'})
  assert.equal(m3.status, 201)

  // Exceeding max_turns returns 429
  const over = await h.call('POST', `/bridge/rooms/${room.id}/messages`, ext, {text: 'رابع رسالة'})
  assert.equal(over.status, 429)

  // Cursor pagination strictly ordered
  const page1 = await h.call('GET', `/bridge/rooms/${room.id}/messages?after=0&limit=2`, phone)
  assert.equal(page1.data.messages.length, 2)
  assert.ok(page1.data.messages[0].seq < page1.data.messages[1].seq)
  const page2 = await h.call('GET', `/bridge/rooms/${room.id}/messages?after=${page1.data.next_after}&limit=2`, phone)
  assert.equal(page2.data.messages.length, 1)
  assert.equal(page2.data.messages[0].text, 'تالت رسالة')
})

test('TTL expiry cleanup removes expired rooms, messages, and actions automatically', async () => {
  const h = makeEnv()
  const ttl = 60 * 60 * 1000 // 1h minimum
  const room = (await h.call('POST', '/bridge/rooms', h.deviceToken, {title: 'غرفة مؤقتة', ttl_ms: ttl})).data.room
  const phone = (await h.call('POST', `/bridge/rooms/${room.id}/tokens`, h.deviceToken, {role: 'phone'})).data.token
  await h.call('POST', `/bridge/rooms/${room.id}/messages`, phone, {text: 'رسالة قبل الانتهاء'})

  // Advance clock past TTL
  h.advance(ttl + 1000)

  const check = await h.call('GET', `/bridge/rooms/${room.id}`, h.deviceToken)
  assert.equal(check.status, 404)
  assert.equal(h.bridge.sql.exec('SELECT count(*) AS n FROM rooms').toArray()[0].n, 0)
  assert.equal(h.bridge.sql.exec('SELECT count(*) AS n FROM messages').toArray()[0].n, 0)
  assert.equal(h.bridge.sql.exec('SELECT count(*) AS n FROM participants').toArray()[0].n, 0)
})

test('orchestrate checks Ledger budget and calls ledger.abort() on 502 provider failure', async () => {
  const h = makeEnv()
  const room = (await h.call('POST', '/bridge/rooms', h.deviceToken, {title: 'تنسيق'})).data.room
  const phone = (await h.call('POST', `/bridge/rooms/${room.id}/tokens`, h.deviceToken, {role: 'phone'})).data.token
  await h.call('POST', `/bridge/rooms/${room.id}/messages`, phone, {text: 'ملخص سريع'})

  const savedFetch = globalThis.fetch
  globalThis.fetch = async () => new Response('boom', {status: 500})
  try {
    const res = await h.call('POST', `/bridge/rooms/${room.id}/orchestrate`, h.deviceToken, {id: crypto.randomUUID(), tier: 'normal'})
    assert.equal(res.status, 502)
    // Budget must be released back to 0 after abort()
    assert.equal(h.ledger.summary().total, 0)
  } finally {
    globalThis.fetch = savedFetch
  }

  // Successful orchestrate settles cost and posts reply message
  globalThis.fetch = async () => Response.json({choices: [{message: {content: 'تمام فهمت المطلوب'}}]})
  try {
    const ok = await h.call('POST', `/bridge/rooms/${room.id}/orchestrate`, h.deviceToken, {id: crypto.randomUUID(), tier: 'normal'})
    assert.equal(ok.status, 200)
    assert.equal(ok.data.message.sender, 'vee-relay')
    assert.equal(ok.data.message.text, 'تمام فهمت المطلوب')
    assert.ok(h.ledger.summary().total > 0)
  } finally {
    globalThis.fetch = savedFetch
  }
})
