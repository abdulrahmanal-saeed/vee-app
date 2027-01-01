import {DurableObject} from 'cloudflare:workers'
import {plan,fits,complete,catalog,publicSpeech} from './core.mjs'
import {sanitizeCommandId} from './plan.mjs'
import {Bridge} from './bridge.mjs'
export {Bridge}
const reply=(value,status=200)=>Response.json(value,{status,headers:{'Cache-Control':'no-store'}})
const fail=(status,error)=>reply({error},status)
export default {
  async fetch(request,env){
    const url=new URL(request.url)
    const path=url.pathname
    if(path==='/health' && request.method==='GET')return reply({service:'vee',version:2})
    if(!env.DEVICE_TOKEN || env.DEVICE_TOKEN.length<24)return fail(503,'unpaired')
    const given=request.headers.get('Authorization')||''
    if(path.startsWith('/bridge/')){
      if(!env.BRIDGE)return fail(503,'bridge_unconfigured')
      if(+request.headers.get('Content-Length')>55000)return fail(413,'size')
      const token=given.startsWith('Bearer ')?given.slice(7).trim():''
      if(!token)return fail(401,'auth')
      let body=null
      if(request.method==='POST' || request.method==='PUT' || request.method==='PATCH'){
        try{
          const reader=request.body?.getReader()
          if(reader){
            const buffer=new Uint8Array(55000)
            let offset=0
            for(;;){
              const {done,value}=await reader.read()
              if(done)break
              if(offset+value.length>buffer.length){reader.cancel();return fail(413,'size')}
              buffer.set(value,offset)
              offset+=value.length
            }
            const raw=new TextDecoder().decode(buffer.subarray(0,offset)).trim()
            body=raw?JSON.parse(raw):{}
          }else body={}
        }catch{return fail(400,'input')}
      }
      const query=Object.fromEntries(url.searchParams.entries())
      return env.BRIDGE.getByName('personal').handle({method:request.method,path,query,token,body})
    }
    const enc=new TextEncoder()
    const expected=enc.encode('Bearer '+env.DEVICE_TOKEN), data=enc.encode(given)
    if(data.length!==expected.length || !crypto.subtle.timingSafeEqual(data,expected))return fail(401,'auth')
    if(request.method!=='POST'|| !['/intent','/speech','/ask','/plan','/plan-step','/usage'].includes(path))return fail(404,'route')
    if(+request.headers.get('Content-Length')>55000)return fail(413,'size')
    const ledger=env.LEDGER.getByName('personal')
    if(path==='/usage')return reply(await ledger.summary())
    let body
    try{
      const reader=request.body.getReader()
      const buffer=new Uint8Array(55000)
      let offset=0
      for(;;){
        const {done,value}=await reader.read()
        if(done)break
        if(offset+value.length>buffer.length){reader.cancel();return fail(413,'size')}
        buffer.set(value,offset)
        offset+=value.length
      }
      body=JSON.parse(new TextDecoder().decode(buffer.subarray(0,offset)))
    }catch{return fail(400,'input')}
    if(path==='/speech')return publicSpeech(body,env,ledger)
    const reqBody=path==='/intent'?{...body,mode:'intent'}:path==='/plan'?{...body,mode:'plan',audio:false}:
      (path==='/plan-step'?{...body,mode:'plan_step',audio:false}:body)
    const job=plan(reqBody,env)
    if(!job)return fail(400,'config')
    let command=null
    if(path==='/plan' || path==='/plan-step'){
      const commandId=sanitizeCommandId(body)
      if(!commandId)return fail(400,'config')
      command={id:commandId,kind:path==='/plan'?'plan':'plan_step'}
    }
    const result=await ledger.reserve(body.id,body.tier,job.reserve,job.speech,job.chars,command)
    if(result==='silent')job.speech=0
    else if(result==='local')job.chars=0
    else if(result==='command_budget_exceeded' || result==='plan_step_budget_exceeded')return fail(429,result)
    else if(result!=='ok')return fail(409,result)
    try{
      const {text,audio,cost,speech,chars,stream,planResult,stepActionResult}=await complete(job,reqBody,env)
      await ledger.settle(body.id,cost,speech,chars)
      if(path==='/intent')return reply({intent:text})
      if(path==='/plan'){
        if(!planResult?.ok)return fail(422,planResult?.reason||'invalid_plan')
        return reply({plan:planResult.plan,command_id:command.id,model:job.spec.model})
      }
      if(path==='/plan-step'){
        if(!stepActionResult?.ok)return fail(422,stepActionResult?.reason||'invalid_step_action')
        return reply({action:stepActionResult.action,model:job.spec.model})
      }
      if(stream){
        // Prefix PCM with one UTF-8 JSON line. The phone can speak before the final byte.
        const reader=stream.getReader()
        const output=new ReadableStream({
          start(c){c.enqueue(new TextEncoder().encode(JSON.stringify({text,model:job.spec.model})+'\n'))},
          async pull(c){
            const frame=await reader.read()
            if(frame.done)c.close()
            else c.enqueue(frame.value)
          },
          cancel(reason){return reader.cancel(reason)}
        })
        return new Response(output,{headers:{'Content-Type':'application/x-vee-pcm','Cache-Control':'no-store'}})
      }
      return reply({text,audio,model:job.spec.model})
    }catch{
      await ledger.abort(body.id)
      return fail(502,'provider')
    }
  }
}
export class Ledger extends DurableObject{
  constructor(ctx,env){
    super(ctx,env)
    this.sql=ctx.storage.sql
    this.sql.exec('CREATE TABLE IF NOT EXISTS speech_chars(id TEXT PRIMARY KEY,month TEXT,chars INTEGER)')
    this.sql.exec('CREATE TABLE IF NOT EXISTS requests(id TEXT PRIMARY KEY,month TEXT,account TEXT,cost INTEGER,speech INTEGER,done INTEGER DEFAULT 0)')
    this.sql.exec('CREATE TABLE IF NOT EXISTS command_budget(command_id TEXT NOT NULL,kind TEXT NOT NULL,request_id TEXT NOT NULL,PRIMARY KEY(command_id,kind,request_id))')
  }
  summary(){
    const month=new Date().toISOString().slice(0,7)
    const accounts={zen:0,openai:0,claude:0}
    let total=0,voice=0
    for(const row of this.sql.exec('SELECT account,month,sum(cost) AS c,sum(speech) AS s FROM requests GROUP BY month,account')){
      accounts[row.account]+=row.c
      accounts.openai+=row.s
      if(row.month===month){total+=row.c+row.s;voice+=row.s}
    }
    const chars=this.sql.exec('SELECT coalesce(sum(chars),0) AS n FROM speech_chars WHERE month=?',month).toArray()[0].n
    return {month,total,voice,accounts,chars,eleven:!!(this.env.ELEVENLABS_API_KEY && this.env.ELEVENLABS_VOICE_ID),cap:Number(this.env.MONTH_USD),ready:Object.keys(catalog).filter(t=>!!this.env[catalog[t].key])}
  }
  reserve(id,tier,reserve,speech,requested=0,command=null){
    return this.ctx.storage.transactionSync(()=>{
      if(this.sql.exec('SELECT id FROM requests WHERE id=?',id).toArray().length)return 'duplicate'
      if(command && command.id && (command.kind==='plan' || command.kind==='plan_step')){
        const used=this.sql.exec('SELECT count(*) AS n FROM command_budget WHERE command_id=? AND kind=?',command.id,command.kind).toArray()[0].n
        const maxAllowed=command.kind==='plan'?1:2
        if(used>=maxAllowed)return command.kind==='plan'?'command_budget_exceeded':'plan_step_budget_exceeded'
      }
      const {month,total,accounts,cap,chars}=this.summary()
      const spec=catalog[tier]
      const silent=!fits(total,accounts,{spec,reserve,speech},cap)
      if(silent){
        if(!speech || !fits(total,accounts,{spec,reserve,speech:0},cap))return 'limit'
        speech=0
      }
      this.sql.exec('INSERT INTO requests(id,month,account,cost,speech) VALUES(?,?,?,?,?)',id,month,spec.account,reserve,speech)
      if(command && command.id && (command.kind==='plan' || command.kind==='plan_step')){
        this.sql.exec('INSERT INTO command_budget(command_id,kind,request_id) VALUES(?,?,?)',command.id,command.kind,id)
      }
      if(requested){
        if(chars+requested>24000)return 'local'
        this.sql.exec('INSERT INTO speech_chars(id,month,chars) VALUES(?,?,?)',id,month,requested)
      }
      return silent?'silent':'ok'
    })
  }
  settle(id,cost,speech,chars=0){
    if(this.sql.exec('SELECT done FROM requests WHERE id=?',id).toArray()[0]?.done!==0)return
    this.sql.exec('UPDATE speech_chars SET chars=min(chars,?) WHERE id=?',chars,id)
    this.sql.exec('UPDATE requests SET cost=?,speech=?,done=1 WHERE id=? AND done=0',cost,speech,id)
  }
  abort(id){
    return this.ctx.storage.transactionSync(()=>{
      if(this.sql.exec('SELECT done FROM requests WHERE id=?',id).toArray()[0]?.done!==0)return
      this.sql.exec('DELETE FROM speech_chars WHERE id=?',id)
      this.sql.exec('DELETE FROM command_budget WHERE request_id=?',id)
      this.sql.exec('UPDATE requests SET cost=0,speech=0,done=1 WHERE id=? AND done=0',id)
    })
  }
}
