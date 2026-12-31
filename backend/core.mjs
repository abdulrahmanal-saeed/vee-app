// All amounts are integer micro-USD. No model, endpoint or prices come from the phone.
export const catalog = {
  easy: {key:'OPENCODE_API_KEY', account:'zen', model:'deepseek-v4.1-flash', input:0.30, output:1.20,
    url:'https://opencode.ai/inference/openai/v1/chat/completions'},
  normal: {key:'OPENAI_API_KEY', account:'openai', model:'gpt-4.1-mini', input:0.40, output:1.60,
    url:'https://api.openai.com/v1/chat/completions'},
  hard: {key:'ANTHROPIC_API_KEY', account:'claude', model:'claude-sonnet-4-6', input:3, output:15,
    url:'https://api.anthropic.com/v1/messages'}
}
const system='أنتِ Vee مساعدة بيبو. ردي بالمصري بشكل طبيعي ومختصر في ٣ جمل، أو بنفس لغة المستخدم. لا تدّعي تنفيذ إجراءات. لا تطلبي كلمات مرور أو مفاتيح.'
const bytes=s=>new TextEncoder().encode(s).length
const maxTokens=512
export function plan(body,env){
  if(!body || typeof body.text!=='string' || !body.text.trim() || bytes(body.text)>8000 ||
    !/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/.test(body.id) ||
    !Object.hasOwn(catalog,body.tier) || body.consent!==true || typeof body.audio!=='boolean') return null
  const spec=catalog[body.tier]
  if(!env[spec.key] || (body.audio && !env.OPENAI_API_KEY))return null
  const reserve=Math.ceil((bytes(system)+bytes(body.text)+512)*spec.input+maxTokens*spec.output)
  return {spec,reserve,speech:body.audio?600*15:0}
}
export function fits(total,accounts,job,cap){
  const {spec,reserve,speech}=job
  if(!Number.isInteger(cap)||cap<=0||cap>25||total+reserve+speech>cap*1e6)return false
  return ['zen','openai','claude'].every(a=>(accounts[a]||0)+(a===spec.account?reserve:0)+(a==='openai'?speech:0)<=1e7)
}
async function post(fetcher,url,headers,body){
  const r=await fetcher(url,{method:'POST',redirect:'manual',signal:AbortSignal.timeout(16000),
    headers:{'Content-Type':'application/json',...headers},body:JSON.stringify(body)})
  if(!r.ok)throw Error('provider')
  return r
}
export async function complete(job,body,env,fetcher=fetch){
  const {spec}=job
  const claude=spec.account==='claude'
  const key=env[spec.key]
  const messages=[{role:'user',content:body.text}]
  const headers=claude?{'x-api-key':key,'anthropic-version':'2023-06-01'}:{Authorization:'Bearer '+key}
  const data={model:spec.model,messages,max_tokens:maxTokens}
  if(claude)data.system=system
  else messages.unshift({role:'system',content:system})
  if(spec.account==='openai')data.store=false
  const r=await (await post(fetcher,spec.url,headers,data)).json()
  const text=claude?r.content?.find(x=>x.type==='text')?.text:r.choices?.[0]?.message?.content
  if(typeof text!=='string'||!text.trim())throw Error('empty')
  const input=claude?r.usage?.input_tokens:r.usage?.prompt_tokens
  const output=claude?r.usage?.output_tokens:r.usage?.completion_tokens
  const cost=[input,output].every(x=>Number.isSafeInteger(x)&&x>0)?
    Math.ceil(input*spec.input+output*spec.output):job.reserve
  let audio=null,speech=0
  if(job.speech && text.length<=600 && cost<=job.reserve){
    speech=15*text.length
    try{
      const response=await post(fetcher,'https://api.openai.com/v1/audio/speech',
        {Authorization:'Bearer '+env.OPENAI_API_KEY},{model:'tts-1',voice:'nova',input:text,response_format:'mp3'})
      const buffer=new Uint8Array(await response.arrayBuffer())
      if(buffer.length && buffer.length<=1500000){
        let s=''
        for(let i=0;i<buffer.length;i+=8192)s+=String.fromCharCode(...buffer.subarray(i,i+8192))
        audio=btoa(s)
      }
    }catch{ /* Ambiguous billing. Keep speech charge, return text. */ }
  }
  return {text,audio,cost,speech}
}

