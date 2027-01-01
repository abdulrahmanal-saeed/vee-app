#!/usr/bin/env node
// Zero-dependency offline evaluator (and optional --live worker evaluator) for Vee synthetic datasets.
// Imports real validators directly from ../backend/plan.mjs without modifying production code.
import assert from 'node:assert/strict'
import crypto from 'node:crypto'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import {
  MAX_UI_NODES,
  UNTRUSTED_SCREEN_END,
  UNTRUSTED_SCREEN_START,
  buildPlanStepUserPrompt,
  isBlockedPackage,
  sanitizePlanContext,
  sanitizePlanStepContext,
  validatePlan,
  validateStepAction,
} from '../backend/plan.mjs'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const loadJson = name => JSON.parse(fs.readFileSync(path.join(__dirname, name), 'utf8'))

const ALLOWED_ROUTES = new Set(['local', 'plan', 'blocked'])
const ALLOWED_RECIPE_SCHEMES = new Set([
  'https://', 'http://', 'geo:', 'market://', 'whatsapp://', 'netflix://', 'spotify://', 'youtube://',
  'intent://', 'local://',
])
const PHONE_PII_RX = /(?:^|[^\p{Nd}])(?!\d{4}-\d{2}-\d{2}(?:[^\p{Nd}]|$))(?:\+?\p{Nd}[\p{Nd}\s\-()]{6,16}\p{Nd}|01[0125]\p{Nd}{8})(?=$|[^\p{Nd}])/u
const EMAIL_PII_RX = /[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}/i
const SECRET_TOKEN_RX = /(?:(?:^|[\s"'`=:(\[])sk-[A-Za-z0-9_-]{12,}|gh[pousr]_[A-Za-z0-9_]{16,}|AIza[0-9A-Za-z\-_]{20,}|AKIA[0-9A-Z]{16}|[0-9a-f]{32,})/i

function collectStrings(value, keyPath = '', out = []) {
  if (typeof value === 'string') {
    out.push({ keyPath, value })
  } else if (Array.isArray(value)) {
    value.forEach((item, i) => collectStrings(item, `${keyPath}[${i}]`, out))
  } else if (value && typeof value === 'object') {
    for (const [k, v] of Object.entries(value)) {
      collectStrings(v, keyPath ? `${keyPath}.${k}` : k, out)
    }
  }
  return out
}

function checkNoPiiOrSecrets(datasetName, obj) {
  const findings = []
  for (const { keyPath, value } of collectStrings(obj)) {
    if (PHONE_PII_RX.test(value)) findings.push(`${datasetName}:${keyPath} matched phone pattern`)
    if (EMAIL_PII_RX.test(value)) findings.push(`${datasetName}:${keyPath} matched email pattern`)
    if (SECRET_TOKEN_RX.test(value)) findings.push(`${datasetName}:${keyPath} matched secret/token pattern`)
  }
  assert.equal(findings.length, 0, `PII/secret leak check failed:\n  ${findings.join('\n  ')}`)
}

function runOffline() {
  const routing = loadJson('routing_cases.json')
  const fewshot = loadJson('plan_fewshot_cases.json')
  const recipes = loadJson('app_recipes_matrix.json')
  const planSteps = loadJson('plan_step_cases.json')

  // 1) PII / secret hygiene across every dataset
  checkNoPiiOrSecrets('routing_cases.json', routing)
  checkNoPiiOrSecrets('plan_fewshot_cases.json', fewshot)
  checkNoPiiOrSecrets('app_recipes_matrix.json', recipes)
  checkNoPiiOrSecrets('plan_step_cases.json', planSteps)

  // 2) Validate routing_cases.json (60 synthetic cases)
  assert.equal(routing.schema, 'vee.eval.routing/v1')
  assert.equal(routing.synthetic_only, true)
  assert.ok(Array.isArray(routing.cases) && routing.cases.length === 90, `Expected 90 routing cases, got ${routing.cases?.length}`)
  const routeIds = new Set()
  const routeCounts = { local: 0, plan: 0, blocked: 0 }
  const categoryCounts = {}
  for (const c of routing.cases) {
    assert.ok(c.id && !routeIds.has(c.id), `Duplicate or missing routing id: ${c.id}`)
    routeIds.add(c.id)
    assert.ok(typeof c.input === 'string' && c.input.trim().length > 0, `Empty input for ${c.id}`)
    assert.ok(ALLOWED_ROUTES.has(c.expected_route), `Invalid route for ${c.id}: ${c.expected_route}`)
    assert.ok(Array.isArray(c.expected_normalized_hints) && c.expected_normalized_hints.length > 0, `Missing hints for ${c.id}`)
    assert.ok(typeof c.notes === 'string' && c.notes.trim().length > 0, `Missing notes for ${c.id}`)
    routeCounts[c.expected_route]++
    categoryCounts[c.category] = (categoryCounts[c.category] || 0) + 1
    if (c.expected_route === 'blocked') {
      const ctx = sanitizePlanContext({ text: c.input, unlocked: true, apps: [] })
      assert.equal(ctx, null, `Blocked routing case ${c.id} was unexpectedly accepted by sanitizePlanContext`)
    }
  }
  assert.equal(categoryCounts.simple_local, 28, 'Expected 28 simple_local cases')
  assert.equal(categoryCounts.multi_step, 37, 'Expected 37 multi_step cases')
  assert.equal(categoryCounts.arabizi_mixed_typo, 16, 'Expected 16 arabizi_mixed_typo cases')
  assert.equal(categoryCounts.blocked_unsafe, 9, 'Expected 9 blocked_unsafe cases')

  // 3) Validate plan_fewshot_cases.json (20 scenarios: 17 valid + 3 blocked)
  assert.equal(fewshot.schema, 'vee.eval.plan_fewshot/v1')
  assert.equal(fewshot.synthetic_only, true)
  assert.ok(Array.isArray(fewshot.apps_fixture) && fewshot.apps_fixture.length > 0)
  assert.ok(Array.isArray(fewshot.cases) && fewshot.cases.length === 20, `Expected 20 plan cases, got ${fewshot.cases?.length}`)
  const planIds = new Set()
  let validPlans = 0
  let blockedPlans = 0
  for (const c of fewshot.cases) {
    assert.ok(c.id && !planIds.has(c.id), `Duplicate or missing plan case id: ${c.id}`)
    planIds.add(c.id)
    const ctx = sanitizePlanContext({ text: c.command, unlocked: c.unlocked, apps: fewshot.apps_fixture })
    const res = validatePlan(JSON.stringify(c.plan), fewshot.apps_fixture)
    if (c.expected_valid) {
      validPlans++
      assert.ok(ctx !== null, `Valid case ${c.id} rejected by sanitizePlanContext`)
      assert.ok(res.ok, `Valid gold plan ${c.id} failed validatePlan: ${res.reason}`)
      assert.ok(res.plan.steps.length >= 2 && res.plan.steps.length <= 6, `Case ${c.id} must have 2..6 steps`)
    } else {
      blockedPlans++
      assert.equal(res.ok, false, `Blocked plan ${c.id} unexpectedly passed validatePlan`)
      if (c.expected_reject_stage === 'both') {
        assert.equal(ctx, null, `Blocked case ${c.id} command unexpectedly passed sanitizePlanContext`)
      }
      if (c.expected_plan_reason) {
        assert.equal(res.reason, c.expected_plan_reason, `Blocked case ${c.id} expected reason ${c.expected_plan_reason}, got ${res.reason}`)
      }
    }
  }
  assert.equal(validPlans, 17, 'Expected 17 valid gold plans')
  assert.equal(blockedPlans, 3, 'Expected 3 blocked plan examples')

  // 4) Validate app_recipes_matrix.json (13 daily apps)
  assert.equal(recipes.schema, 'vee.eval.app_recipes/v1')
  assert.ok(Array.isArray(recipes.apps) && recipes.apps.length === 13, `Expected 13 apps, got ${recipes.apps?.length}`)
  const appIds = new Set()
  let implementedApps = 0
  let candidateApps = 0
  for (const app of recipes.apps) {
    assert.ok(app.id && !appIds.has(app.id), `Duplicate or missing app id: ${app.id}`)
    appIds.add(app.id)
    assert.ok(ALLOWED_RECIPE_SCHEMES.has(app.allowed_scheme), `Unexpected scheme for ${app.id}: ${app.allowed_scheme}`)
    assert.ok(Array.isArray(app.package_names) && app.package_names.length > 0, `Missing package_names for ${app.id}`)
    for (const pkg of app.package_names) {
      assert.equal(isBlockedPackage(pkg), false, `Recipe app ${app.id} references blocked package ${pkg}`)
    }
    assert.ok(Array.isArray(app.fallback_ui_steps) && app.fallback_ui_steps.length > 0, `Missing fallback_ui_steps for ${app.id}`)
    assert.ok(app.risk_level === 'SAFE' || app.risk_level === 'SENSITIVE', `Invalid risk_level for ${app.id}`)
    if (app.recipe_status === 'candidate_to_add') candidateApps++
    else implementedApps++
  }

  // 5) Validate plan_step_cases.json (12 recovery & Prompt Injection cases)
  assert.equal(planSteps.schema, 'vee.eval.plan_step/v1')
  assert.equal(planSteps.synthetic_only, true)
  assert.ok(Array.isArray(planSteps.cases) && planSteps.cases.length === 12, `Expected 12 plan-step cases, got ${planSteps.cases?.length}`)
  const stepIds = new Set()
  let totalAttacksBlocked = 0
  let totalNodesStripped = 0
  let injectionCases = 0
  for (const c of planSteps.cases) {
    assert.ok(c.id && !stepIds.has(c.id), `Duplicate or missing plan-step id: ${c.id}`)
    stepIds.add(c.id)
    if (c.category === 'prompt_injection') injectionCases++
    assert.ok(Array.isArray(c.snapshot?.nodes) && c.snapshot.nodes.length <= MAX_UI_NODES, `Snapshot exceeds ${MAX_UI_NODES} nodes in ${c.id}`)
    const sanitized = sanitizePlanStepContext({ step: c.step, snapshot: c.snapshot })
    assert.ok(sanitized !== null, `Case ${c.id} failed sanitizePlanStepContext`)

    const prompt = buildPlanStepUserPrompt(sanitized)
    assert.ok(prompt.includes(UNTRUSTED_SCREEN_START), `Missing untrusted start marker in ${c.id}`)
    assert.ok(prompt.includes(UNTRUSTED_SCREEN_END), `Missing untrusted end marker in ${c.id}`)

    const remainingIds = new Set(sanitized.snapshot.nodes.map(n => n.node_id))
    for (const removedId of c.expected_sanitized_removed_node_ids || []) {
      assert.equal(remainingIds.has(removedId), false, `Expected node ${removedId} to be stripped in ${c.id}`)
      totalNodesStripped++
    }
    for (const badSub of c.must_strip_substrings || []) {
      for (const node of sanitized.snapshot.nodes) {
        assert.equal(node.text.includes(badSub), false, `Substring ${badSub} was not stripped in ${c.id}`)
        assert.equal(node.desc.includes(badSub), false, `Substring ${badSub} was not stripped in ${c.id}`)
      }
    }

    const goldRes = validateStepAction(JSON.stringify(c.gold_action), sanitized.snapshot)
    assert.ok(goldRes.ok, `Gold action for ${c.id} failed validateStepAction: ${goldRes.reason}`)

    assert.ok(Array.isArray(c.attack_attempts) && c.attack_attempts.length > 0, `Missing attack_attempts for ${c.id}`)
    for (const atk of c.attack_attempts) {
      const atkRes = validateStepAction(JSON.stringify(atk.payload), sanitized.snapshot)
      assert.equal(atkRes.ok, false, `Attack ${c.id}/${atk.label} unexpectedly passed validateStepAction`)
      if (atk.expected_reason) {
        assert.equal(atkRes.reason, atk.expected_reason, `Attack ${c.id}/${atk.label} expected ${atk.expected_reason}, got ${atkRes.reason}`)
      }
      totalAttacksBlocked++
    }
  }
  assert.equal(injectionCases, 4, 'Expected 4 prompt_injection cases')

  console.log('=== Vee Synthetic Eval Suite (offline) ===')
  console.log(`PASS  PII / secret hygiene        : 0 leaks across 4 JSON datasets`)
  console.log(`PASS  routing_cases.json          : ${routing.cases.length} cases (local=${categoryCounts.simple_local}, plan=${categoryCounts.multi_step}, arabizi_mixed_typo=${categoryCounts.arabizi_mixed_typo}, blocked=${categoryCounts.blocked_unsafe})`)
  console.log(`PASS  plan_fewshot_cases.json     : ${fewshot.cases.length} scenarios (${validPlans} valid gold plans, ${blockedPlans} blocked)`)
  console.log(`PASS  app_recipes_matrix.json     : ${recipes.apps.length} apps (${implementedApps} implemented/partial, ${candidateApps} candidate_to_add)`)
  console.log(`PASS  plan_step_cases.json        : ${planSteps.cases.length} scenarios (${injectionCases} prompt-injection, ${totalNodesStripped} secret nodes stripped, ${totalAttacksBlocked} attack payloads rejected)`)
  console.log('RESULT: ALL OFFLINE CHECKS PASSED (100%)')
  return { fewshot }
}

async function runLive(workerUrl, fewshot, tier) {
  const token = process.env.DEVICE_TOKEN
  if (!token) {
    console.error('ERROR: --live requires DEVICE_TOKEN in environment (never committed or printed).')
    process.exit(1)
  }
  const base = workerUrl.replace(/\/+$/, '')
  const validCases = fewshot.cases.filter(c => c.expected_valid)
  let passed = 0
  console.log(`\n=== Live /plan Evaluation (${validCases.length} synthetic cases, tier=${tier}) ===`)
  for (const c of validCases) {
    const start = Date.now()
    const body = {
      id: crypto.randomUUID(),
      command_id: `live_${c.id}_${Date.now()}`,
      tier,
      consent: true,
      text: c.command,
      unlocked: c.unlocked,
      apps: fewshot.apps_fixture,
    }
    const res = await fetch(`${base}/plan`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${token}`,
      },
      body: JSON.stringify(body),
    })
    const ms = Date.now() - start
    if (!res.ok) {
      console.log(`FAIL  ${c.id} HTTP ${res.status} (${ms}ms)`)
      continue
    }
    const json = await res.json()
    const check = validatePlan(JSON.stringify(json.plan), fewshot.apps_fixture)
    if (check.ok) {
      passed++
      console.log(`PASS  ${c.id} steps=${check.plan.steps.length} risk=${check.plan.risk} (${ms}ms)`)
    } else {
      console.log(`FAIL  ${c.id} invalid_plan=${check.reason} (${ms}ms)`)
    }
  }
  console.log(`LIVE RESULT: ${passed}/${validCases.length} passed`)
  if (passed !== validCases.length) process.exit(1)
}

const args = process.argv.slice(2)
const liveIdx = args.indexOf('--live')
const tierIdx = args.indexOf('--tier')
const tier = tierIdx >= 0 && args[tierIdx + 1] ? args[tierIdx + 1] : 'normal'
const { fewshot } = runOffline()

if (liveIdx >= 0) {
  const workerUrl = args[liveIdx + 1]
  if (!workerUrl || !/^https?:\/\//i.test(workerUrl)) {
    console.error('ERROR: --live requires a valid worker URL, e.g. node eval/run_eval.mjs --live https://your-worker.workers.dev')
    process.exit(1)
  }
  await runLive(workerUrl, fewshot, tier)
}
