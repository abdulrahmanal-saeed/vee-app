import {registerHooks} from 'node:module'
import {DatabaseSync} from 'node:sqlite'
import test from 'node:test'
import assert from 'node:assert/strict'
import {PLAN_SCHEMA, sanitizeApps, sanitizePlanContext, validatePlan} from './plan.mjs'
import {plan, complete} from './core.mjs'

registerHooks({resolve(specifier,context,next){
  if(specifier!=='cloudflare:workers')return next(specifier,context)
  return {url:'data:text/javascript,export class DurableObject { constructor(ctx,env){this.ctx=ctx;this.env=env} }',shortCircuit:true}
}})

const {Ledger, default: worker} = await import('./worker.mjs')

function makeLedger(){
  const db=new DatabaseSync(':memory:')
  const sql={exec(q,...args){
    const result=db.prepare(q).all(...args)
    result.toArray=()=>result
    return result
  }}
  return new Ledger({storage:{sql,transactionSync(fn){
    db.exec('BEGIN')
    try{const r=fn();db.exec('COMMIT');return r}catch(e){db.exec('ROLLBACK');throw e}
  }}},{MONTH_USD:'20'})
}

const sampleApps=[
  {label:'WhatsApp',pkg:'com.whatsapp',aliases:['واتس','الواتس']},
  {label:'Netflix',pkg:'com.netflix.mediaclient',aliases:['نتفلكس']},
  {label:'Bitwarden Vault',pkg:'com.x8bit.bitwarden',aliases:['باسورداتي']},
  {label:'Bad App',pkg:'com.example.securefolder',aliases:['خزنة']},
]

test('sanitizeApps drops protected packages and invalid entries',()=>{
  const out=sanitizeApps(sampleApps)
  assert.equal(out.length,2)
  assert.deepEqual(out.map(a=>a.pkg),['com.whatsapp','com.netflix.mediaclient'])
  assert.deepEqual(out[0].aliases,['واتس','الواتس'])
})

test('sanitizePlanContext rejects phone numbers, emails, secrets, and BiDi chars',()=>{
  for(const text of [
    'ابعت رسالة ل 01012345678',
    'call +971585829128',
    'email user@example.org',
    'رمز التحقق 123456',
    'sk-1234567890abcdef',
    'افتح\u202Eواتساب',
    '',
  ]){
    assert.equal(sanitizePlanContext({text,apps:sampleApps}),null,text)
  }
  const ok=sanitizePlanContext({text:'افتح الواتساب وبعدين شغل نتفلكس',unlocked:true,apps:sampleApps})
  assert.equal(ok.unlocked,true)
  assert.equal(ok.apps.length,2)
  assert.ok(sanitizePlanContext({text:'اعمل موعد 2026-01-01 وبعدين افتح واتساب',unlocked:true,apps:sampleApps}))
})

test('validatePlan accepts valid multi-step plan and enforces SENSITIVE risk',()=>{
  const raw=JSON.stringify({
    schema:PLAN_SCHEMA,
    intent:'open whatsapp draft and open netflix',
    reply:'تمام هفتح واتساب وأجهز مسودة وبعدين نتفلكس',
    steps:[
      {id:'s1',op:'DRAFT_MESSAGE',app:'com.whatsapp',label:'WhatsApp',target:'أحمد',value:'هتأخر',risk:'SAFE'},
      {id:'s2',op:'OPEN_APP',app:'com.netflix.mediaclient',label:'Netflix',target:'',value:'',risk:'SAFE'},
    ]
  })
  const res=validatePlan(raw,sanitizeApps(sampleApps))
  assert.equal(res.ok,true)
  assert.equal(res.plan.risk,'SENSITIVE')
  assert.equal(res.plan.needsLocalContact,true)
  assert.equal(res.plan.steps[0].risk,'SENSITIVE')
  assert.equal(res.plan.steps[1].risk,'SAFE')
})

test('validatePlan rejects malformed JSON, blocked/unknown/protected packages, bad ops, and bad links',()=>{
  const apps=sanitizeApps(sampleApps)
  assert.equal(validatePlan('not json',apps).ok,false)
  assert.equal(validatePlan(JSON.stringify({schema:'other',steps:[]}),apps).ok,false)
  assert.equal(validatePlan(JSON.stringify({schema:PLAN_SCHEMA,steps:[{op:'DELETE_ALL'}]}),apps).ok,false)
  assert.equal(validatePlan(JSON.stringify({schema:PLAN_SCHEMA,steps:[{op:'OPEN_APP',app:'com.x8bit.bitwarden'}]}),apps).ok,false)
  assert.equal(validatePlan(JSON.stringify({schema:PLAN_SCHEMA,steps:[{op:'OPEN_APP',app:'com.unknown.app'}]}),apps).ok,false)
  assert.equal(validatePlan(JSON.stringify({schema:PLAN_SCHEMA,steps:[{op:'DEEP_LINK',value:'javascript:alert(1)'}]}),apps).ok,false)
  assert.equal(validatePlan(JSON.stringify({schema:PLAN_SCHEMA,steps:[{op:'DRAFT_MESSAGE',target:'01012345678',value:'hi'}]}),apps).ok,false)
  assert.equal(validatePlan(JSON.stringify({schema:PLAN_SCHEMA,steps:[{op:'OPEN_APP',app:'com.whatsapp',risk:'BLOCKED'}]}),apps).ok,false)
  const tooMany=Array.from({length:7},(_,i)=>({id:'s'+i,op:'OPEN_APP',app:'com.whatsapp'}))
  assert.equal(validatePlan(JSON.stringify({schema:PLAN_SCHEMA,steps:tooMany}),apps).ok,false)
})

test('core complete in mode:plan requests json_object and validates response',async()=>{
  const env={OPENAI_API_KEY:'oa',ANTHROPIC_API_KEY:'an',OPENCODE_API_KEY:'oc'}
  const body={id:crypto.randomUUID(),consent:true,tier:'normal',mode:'plan',text:'efta7 wats w ba3dein netflix',unlocked:true,apps:sampleApps}
  const job=plan(body,env)
  assert.ok(job)
  assert.equal(job.mode,'plan')
  assert.equal(job.speech,0)
  let captured=null
  const validJson=JSON.stringify({
    schema:PLAN_SCHEMA,
    intent:'open whatsapp then netflix',
    steps:[
      {id:'s1',op:'OPEN_APP',app:'com.whatsapp',label:'WhatsApp'},
      {id:'s2',op:'OPEN_APP',app:'com.netflix.mediaclient',label:'Netflix'},
    ]
  })
  const out=await complete(job,body,env,async(_url,init)=>{
    captured=JSON.parse(init.body)
    return Response.json({choices:[{message:{content:validJson}}],usage:{prompt_tokens:20,completion_tokens:30}})
  })
  assert.deepEqual(captured.response_format,{type:'json_object'})
  assert.equal(out.planResult.ok,true)
  assert.equal(out.planResult.plan.steps.length,2)
  assert.ok(!captured.messages[1].content.includes('com.x8bit.bitwarden'))
})

test('POST /plan requires auth, returns validated plan, and settles cost',async t=>{
  const ledger=makeLedger()
  const token=crypto.randomUUID()
  const env={LEDGER:{getByName:()=>ledger},DEVICE_TOKEN:token,OPENAI_API_KEY:'oa',MONTH_USD:'20'}
  const {timingSafeEqual}=await import('node:crypto')
  crypto.subtle.timingSafeEqual=timingSafeEqual; t.after(()=>{delete crypto.subtle.timingSafeEqual})

  const unauth=await worker.fetch(new Request('https://example.org/plan',{method:'POST',body:'{}'}),env)
  assert.equal(unauth.status,401)

  const saved=globalThis.fetch
  globalThis.fetch=async()=>Response.json({
    choices:[{message:{content:JSON.stringify({
      schema:PLAN_SCHEMA,
      intent:'search netflix',
      steps:[{id:'s1',op:'SEARCH_IN_APP',app:'com.netflix.mediaclient',target:'inception'}]
    })}}],
    usage:{prompt_tokens:100,completion_tokens:50}
  })
  try{
    const id=crypto.randomUUID()
    const req=new Request('https://example.org/plan',{
      method:'POST',
      headers:{Authorization:'Bearer '+token},
      body:JSON.stringify({id,consent:true,tier:'normal',text:'افتح نتفلكس ودور على inception',unlocked:true,apps:sampleApps})
    })
    const res=await worker.fetch(req,env)
    assert.equal(res.status,200)
    const data=await res.json()
    assert.equal(data.plan.schema,PLAN_SCHEMA)
    assert.equal(data.plan.steps[0].app,'com.netflix.mediaclient')
    assert.ok(ledger.summary().total>0)
  }finally{globalThis.fetch=saved}
})

test('POST /plan and /ask call ledger.abort() on 502 provider failure so budget is released',async t=>{
  const ledger=makeLedger()
  const token=crypto.randomUUID()
  const env={LEDGER:{getByName:()=>ledger},DEVICE_TOKEN:token,OPENAI_API_KEY:'oa',
    ELEVENLABS_API_KEY:'el',ELEVENLABS_VOICE_ID:'test_voice_123',MONTH_USD:'20'}
  const {timingSafeEqual}=await import('node:crypto')
  crypto.subtle.timingSafeEqual=timingSafeEqual; t.after(()=>{delete crypto.subtle.timingSafeEqual})

  const saved=globalThis.fetch
  globalThis.fetch=async()=>new Response('boom',{status:500})
  try{
    const planId=crypto.randomUUID()
    const r1=await worker.fetch(new Request('https://example.org/plan',{
      method:'POST',
      headers:{Authorization:'Bearer '+token},
      body:JSON.stringify({id:planId,consent:true,tier:'normal',text:'افتح واتساب وبعدين نتفلكس',unlocked:true,apps:sampleApps})
    }),env)
    assert.equal(r1.status,502)
    assert.equal(ledger.summary().total,0)
    assert.equal(ledger.reserve(planId,'normal',10,0),'duplicate')

    const askId=crypto.randomUUID()
    const r2=await worker.fetch(new Request('https://example.org/ask',{
      method:'POST',
      headers:{Authorization:'Bearer '+token},
      body:JSON.stringify({id:askId,consent:true,tier:'normal',audio:true,voice:'eleven',text:'أهلا'})
    }),env)
    assert.equal(r2.status,502)
    assert.equal(ledger.summary().total,0)
    assert.equal(ledger.summary().chars,0)
    assert.equal(ledger.reserve(askId,'normal',10,0),'duplicate')
  }finally{globalThis.fetch=saved}
})

test('POST /plan settles token cost and returns 422 on invalid model JSON',async t=>{
  const ledger=makeLedger()
  const token=crypto.randomUUID()
  const env={LEDGER:{getByName:()=>ledger},DEVICE_TOKEN:token,OPENAI_API_KEY:'oa',MONTH_USD:'20'}
  const {timingSafeEqual}=await import('node:crypto')
  crypto.subtle.timingSafeEqual=timingSafeEqual; t.after(()=>{delete crypto.subtle.timingSafeEqual})

  const saved=globalThis.fetch
  globalThis.fetch=async()=>Response.json({
    choices:[{message:{content:'not valid json at all'}}],
    usage:{prompt_tokens:100,completion_tokens:20}
  })
  try{
    const req=new Request('https://example.org/plan',{
      method:'POST',
      headers:{Authorization:'Bearer '+token},
      body:JSON.stringify({id:crypto.randomUUID(),consent:true,tier:'normal',text:'efta7 netflix w ba3dein play',unlocked:true,apps:sampleApps})
    })
    const res=await worker.fetch(req,env)
    assert.equal(res.status,422)
    const body=await res.json()
    assert.equal(body.error,'malformed_json')
    assert.ok(ledger.summary().total>0)
  }finally{globalThis.fetch=saved}
})
