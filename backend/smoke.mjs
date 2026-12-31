import {unstable_dev} from 'wrangler'
import assert from 'node:assert/strict'
const secret=crypto.randomUUID()
const mf=await unstable_dev('worker.mjs',{local:true,ip:'127.0.0.1',vars:{DEVICE_TOKEN:secret,MONTH_USD:'20'},experimental:{disableExperimentalWarning:true}})
try {
 const url='http://localhost/usage'
 const request={method:'POST',headers:{'Content-Type':'application/json'},body:'{}'}
 assert.equal((await mf.fetch(url,request)).status,401)
 request.headers.Authorization='Bearer '+secret
 const res=await mf.fetch(url,request)
 assert.equal(res.status,200)
 const summary=await res.json()
 assert.equal(summary.cap,20)
 assert.equal(summary.total,0)
 assert.deepEqual(summary.ready,[])
 assert.equal((await mf.fetch('http://localhost/ask',request)).status,400)
 console.log('Worker auth, configuration guard and SQLite usage passed')
} finally {await mf.stop()}


