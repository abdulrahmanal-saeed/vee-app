import {DurableObject} from 'cloudflare:workers'
import {plan,fits,complete,catalog} from './core.mjs'
const reply=(value,status=200)=>Response.json(value,{status,headers:{'Cache-Control':'no-store'}})
const fail=(status,error)=>reply({error},status)
export default {
  async fetch(request,env){
    const path=new URL(request.url).pathname
    if(path==='/health' && request.method==='GET')return reply({service:'vee',version:1})
    if(!env.DEVICE_TOKEN || env.DEVICE_TOKEN.length<24)return fail(503,'unpaired')
    const given=request.headers.get('Authorization')||''
    const enc=new TextEncoder()
    const expected=enc.encode('Bearer '+env.DEVICE_TOKEN), data=enc.encode(given)
    if(data.length!==expected.length || !crypto.subtle.timingSafeEqual(data,expected))return fail(401,'auth')
    if(request.method!=='POST'|| !['/ask','/usage'].includes(path))return fail(404,'route')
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
    const job=plan(body,env)
    if(!job)return fail(400,'config')
    const result=await ledger.reserve(body.id,body.tier,job.reserve,job.speech)
    if(result==='silent')job.speech=0
    else if(result!=='ok')return fail(409,result)
    try{
      const {text,audio,cost,speech}=await complete(job,body,env)
      await ledger.settle(body.id,cost,speech)
      return reply({text,audio,model:job.spec.model})
    }catch{return fail(502,'provider')}
  }
}
export class Ledger extends DurableObject{
  constructor(ctx,env){
    super(ctx,env)
    this.sql=ctx.storage.sql
    this.sql.exec('CREATE TABLE IF NOT EXISTS requests(id TEXT PRIMARY KEY,month TEXT,account TEXT,cost INTEGER,speech INTEGER,done INTEGER DEFAULT 0)')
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
    return {month,total,voice,accounts,cap:Number(this.env.MONTH_USD),ready:Object.keys(catalog).filter(t=>!!this.env[catalog[t].key])}
  }
  reserve(id,tier,reserve,speech){
    return this.ctx.storage.transactionSync(()=>{
      if(this.sql.exec('SELECT id FROM requests WHERE id=?',id).toArray().length)return 'duplicate'
      const {month,total,accounts,cap}=this.summary()
      const spec=catalog[tier]
      const silent=!fits(total,accounts,{spec,reserve,speech},cap)
      if(silent){
        if(!speech || !fits(total,accounts,{spec,reserve,speech:0},cap))return 'limit'
        speech=0
      }
      this.sql.exec('INSERT INTO requests(id,month,account,cost,speech) VALUES(?,?,?,?,?)',id,month,spec.account,reserve,speech)
      return silent?'silent':'ok'
    })
  }
  settle(id,cost,speech){
    this.sql.exec('UPDATE requests SET cost=?,speech=?,done=1 WHERE id=? AND done=0',cost,speech,id)
  }
}

