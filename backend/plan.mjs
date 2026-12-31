export const PLAN_SCHEMA = 'vee.plan/v1'
export const MAX_PLAN_STEPS = 6
export const MAX_PLAN_APPS = 60

export const ALLOWED_OPS = new Set([
  'OPEN_APP',
  'DEEP_LINK',
  'SEARCH_IN_APP',
  'PLAY_MEDIA',
  'DRAFT_MESSAGE',
  'DRAFT_EMAIL',
  'DIAL_CONTACT',
  'CREATE_ALARM',
  'CREATE_NOTE',
  'CREATE_EVENT',
  'OPEN_MAP',
  'OPEN_RIDE',
  'ASK_USER',
])

const OP_RISK = {
  OPEN_APP: 'SAFE',
  DEEP_LINK: 'SAFE',
  SEARCH_IN_APP: 'SAFE',
  PLAY_MEDIA: 'SAFE',
  CREATE_NOTE: 'SAFE',
  OPEN_MAP: 'SAFE',
  ASK_USER: 'SAFE',
  DRAFT_MESSAGE: 'SENSITIVE',
  DRAFT_EMAIL: 'SENSITIVE',
  DIAL_CONTACT: 'SENSITIVE',
  CREATE_ALARM: 'SENSITIVE',
  CREATE_EVENT: 'SENSITIVE',
  OPEN_RIDE: 'SENSITIVE',
}

const CONTACT_OPS = new Set(['DRAFT_MESSAGE', 'DRAFT_EMAIL', 'DIAL_CONTACT'])
const ALLOWED_LINK_RX = /^(?:https?:\/\/|geo:|market:\/\/|whatsapp:\/\/|netflix:\/\/|spotify:\/\/|youtube:\/\/)/i
const PACKAGE_RX = /^[a-zA-Z0-9._-]{3,120}$/
const STEP_ID_RX = /^[a-zA-Z0-9_-]{1,16}$/
const PROTECTED_PACKAGE_RX = /vault|securefolder|password|authenticator|bitwarden|keepass|lastpass|dashlane/i
const BIDI_RX = /[\u202A-\u202E\u2066-\u2069]/
const SECRET_RX = /(?:sk-[a-z0-9_-]{8}|api[_ -]?key|password|passcode|token|كلمة (?:المرور|السر)|باسورد|رمز (?:الدخول|الربط|التحقق)|\botp\b|(?:\p{Nd}[- ]?){12}|[0-9a-f]{4}(?:-[0-9a-f]{4}){5}|[a-z0-9_-]{24,})/iu
const PHONE_RX = /(?:^|[^\p{Nd}])(?!\d{4}-\d{2}-\d{2}(?:[^\p{Nd}]|$))(?:\+?\p{Nd}[\p{Nd}\s\-()]{6,16}\p{Nd}|01[0125]\p{Nd}{8})(?=$|[^\p{Nd}])/u
const EMAIL_RX = /[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}/i
const bytes = s => new TextEncoder().encode(s).length

export const PLAN_SYSTEM = [
  'You are Vee, a local Android action planner for Egyptian Arabic, Arabizi, and mixed Arabic-English commands.',
  'Return ONLY a single JSON object matching schema "vee.plan/v1" with NO markdown or extra text.',
  'Required shape:',
  '{"schema":"vee.plan/v1","intent":"short summary","needsLocalContact":false,"reply":"short Egyptian Arabic line","steps":[{"id":"s1","op":"OPEN_APP","app":"package.name","label":"App","target":"","value":"","risk":"SAFE"}]}',
  'Allowed ops: OPEN_APP, DEEP_LINK, SEARCH_IN_APP, PLAY_MEDIA, DRAFT_MESSAGE, DRAFT_EMAIL, DIAL_CONTACT, CREATE_ALARM, CREATE_NOTE, CREATE_EVENT, OPEN_MAP, OPEN_RIDE, ASK_USER.',
  'Rules: max 6 steps; use only package names present in the provided apps list (or empty string if unknown); NEVER include phone numbers, emails, secrets, or protected vault/password apps; contact lookup happens locally on the phone so put only the contact alias/name in "target" and set needsLocalContact=true for DRAFT_MESSAGE/DRAFT_EMAIL/DIAL_CONTACT; DRAFT_MESSAGE/DRAFT_EMAIL/DIAL_CONTACT/CREATE_ALARM/CREATE_EVENT/OPEN_RIDE are always risk "SENSITIVE".',
  'For DEEP_LINK only use https://, http://, geo:, market://, whatsapp://, netflix://, spotify://, or youtube://.',
].join('\n')

function isPlainObject(v) {
  return !!v && typeof v === 'object' && !Array.isArray(v)
}

function cleanText(value, maxLen) {
  if (value === undefined || value === null) return ''
  if (typeof value !== 'string') return null
  const trimmed = value.trim()
  if (trimmed.length > maxLen || BIDI_RX.test(trimmed)) return null
  return trimmed
}

export function isProtectedPackage(pkg) {
  return typeof pkg === 'string' && PROTECTED_PACKAGE_RX.test(pkg)
}

export function hasSensitiveData(text) {
  return typeof text === 'string' && (SECRET_RX.test(text) || BIDI_RX.test(text) || PHONE_RX.test(text) || EMAIL_RX.test(text))
}

export function sanitizeApps(rawApps) {
  if (!Array.isArray(rawApps)) return []
  const seen = new Set()
  const out = []
  for (const item of rawApps) {
    if (out.length >= MAX_PLAN_APPS) break
    if (!isPlainObject(item)) continue
    const pkg = typeof item.pkg === 'string' ? item.pkg.trim() : ''
    if (!PACKAGE_RX.test(pkg) || isProtectedPackage(pkg) || seen.has(pkg)) continue
    const label = cleanText(item.label, 64)
    if (!label || hasSensitiveData(label)) continue
    const aliases = []
    if (Array.isArray(item.aliases)) {
      for (const a of item.aliases) {
        if (aliases.length >= 5) break
        const clean = cleanText(a, 40)
        if (clean && !hasSensitiveData(clean) && !aliases.includes(clean)) aliases.push(clean)
      }
    }
    seen.add(pkg)
    out.push(aliases.length ? { label, pkg, aliases } : { label, pkg })
  }
  return out
}

export function sanitizePlanContext(body) {
  if (!isPlainObject(body)) return null
  if (typeof body.text !== 'string' || !body.text.trim() || bytes(body.text) > 4000) return null
  if (hasSensitiveData(body.text)) return null
  return {
    text: body.text.trim(),
    unlocked: body.unlocked === true,
    apps: sanitizeApps(body.apps),
  }
}

export function buildPlanUserPrompt(context) {
  return JSON.stringify({
    command: context.text,
    unlocked: context.unlocked,
    apps: context.apps,
  })
}

function stripJsonFence(raw) {
  const s = raw.trim()
  const fenced = s.match(/^```(?:json)?\s*([\s\S]*?)\s*```$/i)
  return fenced ? fenced[1].trim() : s
}

export function validatePlan(rawText, allowedApps = []) {
  if (typeof rawText !== 'string' || !rawText.trim() || bytes(rawText) > 16000) {
    return { ok: false, reason: 'invalid_plan' }
  }
  let obj
  try {
    obj = JSON.parse(stripJsonFence(rawText))
  } catch {
    return { ok: false, reason: 'malformed_json' }
  }
  if (!isPlainObject(obj) || obj.schema !== PLAN_SCHEMA) {
    return { ok: false, reason: 'invalid_schema' }
  }
  if (!Array.isArray(obj.steps) || obj.steps.length < 1 || obj.steps.length > MAX_PLAN_STEPS) {
    return { ok: false, reason: 'invalid_steps' }
  }
  const intent = cleanText(obj.intent, 120)
  const reply = cleanText(obj.reply, 240)
  if (intent === null || reply === null || hasSensitiveData(intent) || hasSensitiveData(reply)) {
    return { ok: false, reason: 'unsafe_text' }
  }

  const allowedPkgs = new Set(allowedApps.map(a => a.pkg))
  const steps = []
  let needsLocalContact = obj.needsLocalContact === true
  let planRisk = 'SAFE'

  for (let i = 0; i < obj.steps.length; i++) {
    const s = obj.steps[i]
    if (!isPlainObject(s)) return { ok: false, reason: 'invalid_step' }
    if (typeof s.op !== 'string' || !ALLOWED_OPS.has(s.op)) {
      return { ok: false, reason: 'disallowed_op' }
    }
    const id = typeof s.id === 'string' && STEP_ID_RX.test(s.id.trim()) ? s.id.trim() : `s${i + 1}`
    const app = cleanText(s.app, 120)
    const label = cleanText(s.label, 64)
    const target = cleanText(s.target, 200)
    const value = cleanText(s.value, 400)
    if (app === null || label === null || target === null || value === null) {
      return { ok: false, reason: 'invalid_field' }
    }
    if (s.risk === 'BLOCKED') return { ok: false, reason: 'blocked_step' }
    if (app) {
      if (!PACKAGE_RX.test(app) || isProtectedPackage(app)) {
        return { ok: false, reason: 'protected_package' }
      }
      if (allowedPkgs.size > 0 && !allowedPkgs.has(app)) {
        return { ok: false, reason: 'unknown_package' }
      }
    }
    if (hasSensitiveData(label) || hasSensitiveData(target) || hasSensitiveData(value)) {
      return { ok: false, reason: 'sensitive_field' }
    }
    if (s.op === 'DEEP_LINK' && (!value || !ALLOWED_LINK_RX.test(value))) {
      return { ok: false, reason: 'invalid_deep_link' }
    }
    const minRisk = OP_RISK[s.op]
    const risk = minRisk === 'SENSITIVE' || s.risk === 'SENSITIVE' ? 'SENSITIVE' : 'SAFE'
    if (risk === 'SENSITIVE') planRisk = 'SENSITIVE'
    if (CONTACT_OPS.has(s.op)) needsLocalContact = true
    steps.push({ id, op: s.op, app, label, target, value, risk })
  }

  return {
    ok: true,
    plan: {
      schema: PLAN_SCHEMA,
      intent,
      risk: planRisk,
      needsLocalContact,
      reply,
      steps,
    },
  }
}
