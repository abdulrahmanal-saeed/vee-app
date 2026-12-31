import {registerHooks} from 'node:module'
import {DatabaseSync} from 'node:sqlite'
import test from 'node:test'
import assert from 'node:assert/strict'
registerHooks({resolve(specifier,context,next){
  if(specifier!=='cloudflare:workers')return next(specifier,context)
  return {url:'data:text/javascript,export class DurableObject { constructor(ctx,env){this.ctx=ctx;this.env=env} }',shortCircuit:true}
}})
const {Ledger,default:worker}=await import('./worker.mjs')
function make(){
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
test('concurrent reservations and duplicate IDs',async()=>{
  const l=make()
  assert.equal(l.reserve('first','hard',9999999,0),'ok')
  assert.equal(l.reserve('second','easy',9999999,0),'ok')
  const result=await Promise.all(['a','b'].map(async id=>l.reserve(id,'normal',2,0)))
  assert.deepEqual(result,['ok','limit'])
  assert.equal(l.reserve('a','normal',1,0),'duplicate')
  assert.equal(l.summary().total,20000000)
  l.settle('a',1,0)
  l.settle('a',0,0)
  assert.equal(l.summary().total,19999999)
})
test('monthly reset retains prepaid guard and speech charges',()=>{
  const l=make()
  l.reserve('previous','normal',9999000,1000)
  l.sql.exec("UPDATE requests SET month='2020-01'")
  assert.equal(l.summary().total,0)
  assert.equal(l.reserve('next','easy',1,1),'silent')
  assert.equal(l.summary().voice,0)
  assert.equal(l.reserve('silent','easy',1,0),'ok')
})
test('unconfigured deployment fails closed',async()=>{
  const request=new Request('https://example.org/ask',{method:'POST'})
  assert.equal((await worker.fetch(request,{})).status,503)
})

test('character budget is separate and falls back to local speech',()=>{
 const l=make()
 for(let i=0;i<40;i++)assert.equal(l.reserve('req'+i,'normal',500,0,600),'ok')
 assert.equal(l.reserve('over','normal',500,0,600),'local')
 assert.equal(l.summary().chars,24000)
 l.settle('req0',10,0,20)
 l.settle('req0',1,0,0)
 assert.equal(l.summary().chars,23420)
 assert.equal(l.summary().voice,0)
})

test('authorized voice request carries a UTF8 header and untouched PCM',async t=>{
 const ledger=make()
 const token=crypto.randomUUID()
 const env={LEDGER:{getByName:()=>ledger},DEVICE_TOKEN:token,OPENAI_API_KEY:'model',
   ELEVENLABS_API_KEY:'speech',ELEVENLABS_VOICE_ID:'test_voice_123'}
 const raw=new Uint8Array([0,10,255,23,0,25])
 const text='أهلا يا بيبو'
 const saved=globalThis.fetch
 const {timingSafeEqual}=await import('node:crypto')
 crypto.subtle.timingSafeEqual=timingSafeEqual; t.after(()=>{delete crypto.subtle.timingSafeEqual})
 let calls=0
 globalThis.fetch=async()=>++calls===1?Response.json({choices:[{message:{content:text}}]}):new Response(raw)
 try{
   const req=new Request('https://example.org/ask',{method:'POST',headers:{Authorization:'Bearer '+token},
     body:JSON.stringify({id:crypto.randomUUID(),consent:true,tier:'normal',audio:true,voice:'eleven',fast:true,text:'hi'})})
   const r=await worker.fetch(req,env)
   assert.equal(r.status,200)
   assert.equal(r.headers.get('content-type'),'application/x-vee-pcm')
   const b=new Uint8Array(await r.arrayBuffer())
   const end=b.indexOf(10)
   assert.equal(JSON.parse(new TextDecoder().decode(b.slice(0,end))).text,text)
   assert.deepEqual(b.slice(end+1),raw)
   assert.equal(ledger.summary().chars,text.length)
 }finally{globalThis.fetch=saved}
})

test('per-command budget enforces max 1 plan and 2 plan_step calls per command_id',()=>{
  const l=make()
  assert.equal(l.reserve('p1','normal',100,0,0,{id:'cmd_1',kind:'plan'}),'ok')
  assert.equal(l.reserve('p2','normal',100,0,0,{id:'cmd_1',kind:'plan'}),'command_budget_exceeded')

  assert.equal(l.reserve('s1','normal',100,0,0,{id:'cmd_1',kind:'plan_step'}),'ok')
  assert.equal(l.reserve('s2','normal',100,0,0,{id:'cmd_1',kind:'plan_step'}),'ok')
  assert.equal(l.reserve('s3','normal',100,0,0,{id:'cmd_1',kind:'plan_step'}),'plan_step_budget_exceeded')

  // Independent command_id has its own isolated budget
  assert.equal(l.reserve('p3','normal',100,0,0,{id:'cmd_2',kind:'plan'}),'ok')
  assert.equal(l.reserve('s4','normal',100,0,0,{id:'cmd_2',kind:'plan_step'}),'ok')

  // Legacy /ask reservations without command metadata are unaffected
  assert.equal(l.reserve('ask1','normal',100,0,0,null),'ok')
})

test('abort restores command_budget slot while keeping request idempotent',()=>{
  const l=make()
  assert.equal(l.reserve('p_fail','normal',500,0,0,{id:'cmd_retry',kind:'plan'}),'ok')
  l.abort('p_fail')
  assert.equal(l.reserve('p_fail','normal',500,0,0,{id:'cmd_retry',kind:'plan'}),'duplicate')
  assert.equal(l.reserve('p_retry','normal',500,0,0,{id:'cmd_retry',kind:'plan'}),'ok')
  assert.equal(l.reserve('p_third','normal',500,0,0,{id:'cmd_retry',kind:'plan'}),'command_budget_exceeded')

  assert.equal(l.reserve('st1','normal',100,0,0,{id:'cmd_retry',kind:'plan_step'}),'ok')
  assert.equal(l.reserve('st2_fail','normal',100,0,0,{id:'cmd_retry',kind:'plan_step'}),'ok')
  l.abort('st2_fail')
  assert.equal(l.reserve('st2_retry','normal',100,0,0,{id:'cmd_retry',kind:'plan_step'}),'ok')
  assert.equal(l.reserve('st3','normal',100,0,0,{id:'cmd_retry',kind:'plan_step'}),'plan_step_budget_exceeded')
})

test('public voice only uses fixed phrases, selected voice and monthly character ledger',async()=>{
 const {publicSpeech}=await import('./core.mjs')
 const ledger=make(), env={ELEVENLABS_API_KEY:'sample',ELEVENLABS_VOICE_ID:'test_voice_123'}
 const b={id:crypto.randomUUID(),consent:true,phrase:'hello'}
 let calls=0
 const synth=async(url,init)=>{
   calls++
   assert.ok(url.includes('/test_voice_123/stream?output_format=pcm_16000'))
   assert.equal(JSON.parse(init.body).model_id,'eleven_flash_v2_5')
   return new Response(new Uint8Array([0,1]),{headers:{'content-type':'audio/pcm'}})
 }
 for(const invalid of [{...b,text:'secret'},{...b,consent:false},{...b,phrase:'unknown'}])
   assert.equal((await publicSpeech(invalid,env,ledger,synth)).status,400)
 const reply=await publicSpeech(b,env,ledger,synth)
 assert.equal(reply.status,200)
 const meta=JSON.parse((await reply.text()).split('\n')[0])
 assert.equal(meta.provider,'elevenlabs')
 assert.equal(ledger.summary().chars,meta.text.length)
 assert.equal((await publicSpeech(b,env,ledger,synth)).status,429)
 ledger.reserve('cap','normal',0,0,24000-meta.text.length)
 assert.equal((await publicSpeech({...b,id:crypto.randomUUID()},env,ledger,synth)).status,429)
 assert.equal(calls,1)
})
