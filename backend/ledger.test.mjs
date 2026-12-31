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
