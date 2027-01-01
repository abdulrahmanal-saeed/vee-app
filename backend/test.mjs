import test from 'node:test'
import assert from 'node:assert/strict'
import {plan,complete,fits,catalog} from './core.mjs'
const env={OPENAI_API_KEY:'aa',ANTHROPIC_API_KEY:'bb',OPENCODE_API_KEY:'cc'}
const body={tier:'easy',text:'أهلاً',audio:true,id:crypto.randomUUID(),consent:true}
test('reject invalid and unauthorized',()=>{
 for(const patch of [{tier:'constructor'},{text:'x'.repeat(8001)},{consent:false},{audio:1},{id:''}]){
   assert.equal(plan({...body,...patch},env),null)
 }
 assert.equal(plan(body,{}),null)
})
test('monthly and prepaid limits include speech',()=>{
 const job=plan(body,env)
 assert.ok(fits(0,{},job,20))
 assert.ok(!fits(19999999,{},job,20))
 assert.ok(!fits(0,{openai:9999999},job,20))
 assert.ok(!fits(0,{zen:9999999},job,20))
 assert.ok(!fits(0,{},job,26))
 const normal=plan({...body,tier:'normal'},env)
 assert.ok(!fits(0,{openai:10000000-normal.speech},normal,20))
})
for(const tier of Object.keys(catalog))test('adapter '+tier,async()=>{
 const data={...body,tier}
 const job=plan(data,env)
 const requests=[]
 const out=await complete(job,data,env,async(url,init)=>{
   requests.push(url)
   const payload=JSON.parse(init.body)
   if(requests.length===2){
     assert.equal(payload.input,'hi')
     assert.equal(init.headers.Authorization,'Bearer aa')
     return new Response('mp3')
   }
   assert.equal(url,catalog[tier].url)
   assert.equal(payload.messages.at(-1).content,body.text)
   if(tier==='hard')return Response.json({content:[{type:'text',text:'hi'}],usage:{input_tokens:10,output_tokens:5}})
   return Response.json({choices:[{message:{content:'hi'}}],usage:{prompt_tokens:10,completion_tokens:5}})
 })
 assert.equal(out.speech,30)
 assert.equal(out.audio,btoa('mp3'))
 assert.equal(requests.length,2)
 assert.ok(out.cost<job.reserve)
})
test('no audio when disabled',async()=>{
 const data={...body,audio:false}
 let count=0
 const result=await complete(plan(data,env),data,env,async()=>{count++;return Response.json({choices:[{message:{content:'ok'}}]})})
 assert.equal(count,1)
 assert.equal(result.speech,0)
})
test('manual redirect mode works on Workers and refuses to forward credentials',async()=>{
 const job=plan(body,env)
 let count=0
 await assert.rejects(complete(job,body,env,async(url,init)=>{
   count++
   assert.equal(init.redirect,'manual')
   return new Response(null,{status:307,headers:{Location:'https://example.org'}})
 }),/provider/)
 assert.equal(count,1)
})

test('fast speech streams only the reply to ElevenLabs',async()=>{
 const cfg={...env,ELEVENLABS_API_KEY:'eleven',ELEVENLABS_VOICE_ID:'sample_voice'}
 const request={...body,tier:'normal',voice:'eleven',fast:true}
 const job=plan(request,cfg)
 const calls=[]
 const result=await complete(job,request,cfg,async(url,init)=>{
   calls.push([url,init.headers,JSON.parse(init.body)])
   if(calls.length===1)return Response.json({choices:[{message:{content:'hello'}}]})
   return new Response('sound')
 })
 assert.equal(calls[0][2].model,'gpt-5.4-mini')
 assert.equal(calls[0][2].reasoning_effort,'none')
 assert.equal(calls[1][2].text,'hello')
 assert.equal(calls[1][1]['xi-api-key'],'eleven')
 assert.equal(calls[1][1].Authorization,undefined)
 assert.equal(result.chars,5)
 assert.equal(result.speech,0)
 assert.equal(await new Response(result.stream).text(),'sound')
 assert.equal(plan(request,env).speech,0)
 assert.equal(plan(request,env).chars,0)
})
test('eleven failure leaves text, no second provider',async()=>{
 const cfg={...env,ELEVENLABS_API_KEY:'example',ELEVENLABS_VOICE_ID:'example_voice'}
 const request={...body,voice:'eleven'}
 let calls=0
 const reply=await complete(plan(request,cfg),request,cfg,async()=>++calls===1?Response.json({choices:[{message:{content:'ok'}}]}):new Response(null,{status:403}))
 assert.equal(calls,2)
 assert.equal(reply.text,'ok')
 assert.equal(reply.stream,null)
 assert.equal(reply.audio,null)
})

test('intent classification reserves a bounded text-only request and rejects invented actions',async()=>{
 const req={id:crypto.randomUUID(),tier:'normal',consent:true,mode:'intent',audio:false,text:'عايز اخد سيلفي'}
 const cfg={OPENAI_API_KEY:'sample'}
 const job=plan(req,cfg)
 assert.ok(job.reserve>0)
 assert.equal(job.chars,0)
 assert.equal(plan({...req,apps:['x']},cfg),null)
 assert.equal(plan({...req,text:'call 01234'},cfg),null)
 for(const answer of ['camera','send','here is some information','https://example.org']){
   const result=await complete(job,req,cfg,async(url,init)=>{
     const data=JSON.parse(init.body)
     assert.equal(data.store,false)
     assert.equal(data.messages[1].content,req.text)
     assert.equal(data.max_tokens,8)
     return Response.json({choices:[{message:{content:answer}}]})
   })
   assert.equal(result.text,answer==='camera'?'camera':'unknown')
 }
})
