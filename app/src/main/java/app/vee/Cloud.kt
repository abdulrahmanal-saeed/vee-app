package app.vee

import android.app.KeyguardManager
import android.content.Context
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.net.URL
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

data class CloudReply(val text:String,val audio:ByteArray?=null,val generated:Boolean=false,val pcm:java.io.InputStream?=null){
    fun discard(){pcm?.let{Thread{runCatching{it.close()}}.start()};audio?.fill(0)}
}
data class StructuredPlanReply(val plan:StructuredPlan?=null,val message:String="",val commandId:String="")
data class StepActionReply(val action:StepAction?=null,val message:String="")
object Cloud {
    private val host=BuildConfig.VEE_WORKER_URL.trimEnd('/')
    private const val alias="vee.device.v1"
    private fun key():SecretKey {
        val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        return store.getKey(alias,null) as? SecretKey ?: KeyGenerator.getInstance("AES","AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes("GCM").setEncryptionPaddings("NoPadding").setKeySize(256).build())
        }.generateKey()
    }
    fun save(context:Context,code:String){
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key())
        val data=cipher.iv+cipher.doFinal(code.toByteArray())
        context.prefs.edit().putString("paired",Base64.encodeToString(data,Base64.NO_WRAP)).apply()
    }
    private fun token(context:Context):String{
        val data=Base64.decode(context.prefs.getString("paired",""),Base64.NO_WRAP)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,data,0,12))
        return String(cipher.doFinal(data,12,data.size-12))
    }
    fun enabled(c:Context)=c.prefs.contains("paired") && c.prefs.getBoolean("cloud",false) &&
        !c.getSystemService(KeyguardManager::class.java).isDeviceLocked
    fun propose(c:Context,text:String):CloudPlan? {
        if(!enabled(c))return null
        return CloudPlan.create(text,c.prefs.getBoolean("voice",true) && c.currentStyle()!=Style.FOCUS &&
            c.prefs.getBoolean("aiVoice",true),SystemClock.elapsedRealtime())?.let{
            val quick=it.tier!=Tier.HARD && c.prefs.getBoolean("fastChat",true) && it.ordinary()
            it.copy(tier=if(quick)Tier.NORMAL else it.tier,fast=quick,eleven=it.audio && c.prefs.getBoolean("eleven",true))
        }
    }
    fun direct(c:Context,p:CloudPlan)=enabled(c) && c.prefs.getBoolean("directChat",true) && p.ordinary()
    private fun header(input:java.io.InputStream):JSONObject{
        val line=java.io.ByteArrayOutputStream()
        while(line.size()<64000){
            val b=input.read()
            require(b>=0)
            if(b==10)return JSONObject(line.toString("UTF-8"))
            line.write(b)
        }
        error("invalid header")
    }
    private fun send(route:String,code:String,body:JSONObject,onStream:((java.io.InputStream)->Unit)?=null):JSONObject {
        val connection=URL(host+route).openConnection() as HttpsURLConnection
        var streaming=false
        try{
            connection.instanceFollowRedirects=false
            connection.useCaches=false
            connection.connectTimeout=if(route=="/intent")1050 else 6500
            connection.readTimeout=if(route=="/intent")1700 else 36000
            connection.requestMethod="POST"
            connection.doOutput=true
            connection.setRequestProperty("Content-Type","application/json")
            connection.setRequestProperty("Authorization","Bearer "+code)
            val bytes=body.toString().toByteArray()
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use {it.write(bytes)}
            if(connection.responseCode!=200)return JSONObject().put("failure",connection.responseCode)
            if(onStream!=null && connection.contentType?.startsWith("application/x-vee-pcm")==true){
                val input=connection.inputStream.buffered()
                val meta=header(input)
                require(meta.getString("text").isNotBlank())
                onStream(object:java.io.FilterInputStream(input){
                    override fun close(){try{super.close()}finally{connection.disconnect()}}
                })
                streaming=true
                return meta
            }
            return JSONObject(connection.inputStream.bufferedReader().use {it.readText()})
        }finally{if(!streaming)connection.disconnect()}
    }
    fun canClassify(c:Context)=enabled(c) && c.prefs.getBoolean("intentAI",true)
    fun classify(c:Context,phrase:String):String? {
        if(!canClassify(c) || IntentKnowledge.publicKey(phrase)!=phrase)return null
        val body=JSONObject().put("id",UUID.randomUUID().toString()).put("tier","normal")
            .put("consent",true).put("audio",false).put("text",phrase)
        return send("/intent",token(c),body).optString("intent").takeIf { it.isNotBlank() }
    }

    fun publicVoice(c:Context):Boolean = enabled(c) && c.prefs.getBoolean("aiVoice",true) &&
        c.prefs.getBoolean("eleven",true) && c.prefs.getBoolean("publicSpeech",true) &&
        c.prefs.getBoolean("voice",true) && c.currentStyle()!=Style.FOCUS &&
        !c.getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked

    fun publicClip(c:Context,phrase:String):CloudReply? {
        if(!publicVoice(c))return null
        var stream:java.io.InputStream?=null
        return try {
            val meta=send("/speech",token(c),JSONObject().put("id",java.util.UUID.randomUUID().toString())
                .put("consent",true).put("phrase",phrase)){stream=it}
            if(meta.optString("provider")!="elevenlabs" || meta.optString("phrase")!=phrase) return null
            val bytes=stream?.use { input ->
                val out=java.io.ByteArrayOutputStream()
                val chunk=ByteArray(8192)
                while(true){
                    val n=input.read(chunk)
                    if(n<0)break
                    require(out.size()+n<=512000)
                    out.write(chunk,0,n)
                }
                out.toByteArray()
            } ?: return null
            if(bytes.size<1600 || bytes.size%2!=0)return null
            CloudReply(meta.getString("text"),generated=true,pcm=bytes.inputStream())
        }catch(_:Exception){null}finally{runCatching { stream?.close() }}
    }

    fun usage(c:Context,code:String?=null):String{
        val r=send("/usage",code ?: token(c),JSONObject())
        require(r.getJSONArray("ready").length()==3)
        val accounts=r.getJSONObject("accounts")
        fun usd(value:Long)=String.format(java.util.Locale.US,"%.4f",value/1e6)
        return "تقدير الشهر "+usd(r.getLong("total"))+" من "+r.getInt("cap")+" دولار، منهم للصوت "+usd(r.getLong("voice"))+
            "\nمن بداية الربط • OpenAI "+usd(accounts.getLong("openai"))+" • Claude "+usd(accounts.getLong("claude"))+" • OpenCode "+usd(accounts.getLong("zen"))+
            "\nElevenLabs • "+if(r.optBoolean("eleven"))r.optInt("chars").toString()+" / 24000 حرف في Vee" else "مش مربوط"
    }
    fun ask(c:Context,p:CloudPlan):CloudReply=try {
        val code=token(c)
        if(!enabled(c)||SystemClock.elapsedRealtime()>=p.until)CloudReply("اتلغى الطلب قبل الإرسال")
        else {
            var stream:java.io.InputStream?=null
            val r=send("/ask",code,JSONObject().put("id",UUID.randomUUID().toString()).put("consent",true)
                .put("tier",p.tier.name.lowercase()).put("text",p.text).put("audio",p.audio).put("fast",p.fast).put("voice",if(p.eleven)"eleven" else "nova")){stream=it}
            when(r.optInt("failure")){
                0 -> CloudReply(r.getString("text"),if(r.isNull("audio"))null else Base64.decode(r.getString("audio"),Base64.DEFAULT),true,stream)
                409 -> CloudReply("الميزانية مش كفاية أو الطلب اتنفذ قبل كده")
                401,503 -> CloudReply("راجع رمز الربط في إعدادات الذكاء")
                else -> CloudReply("الخدمة ما ردّتش. مفيش إعادة إرسال تلقائية")
            }
        }
    } catch(_:Exception){CloudReply("تعذر الاتصال. راجع الشبكة والربط")}
    fun requestPlan(c:Context,text:String,unlocked:Boolean,approved:List<AppHint>):StructuredPlanReply=try {
        if(!enabled(c) || !unlocked)StructuredPlanReply(message="افتح القفل وفعّل الذكاء السحابي الأول")
        else {
            val book=c.book()
            val current=PlanSchema.sanitizeApps(c.directory(),book).map { it.copy(aliases=emptyList()) }
            val ctx=PlanSchema.buildContext(text,emptyList(),book,unlocked)
                ?.takeIf { approved.isNotEmpty() && approved.all { it in current } }
                ?.copy(apps=approved)
            if(ctx==null)StructuredPlanReply(message="الأمر فيه بيانات حساسة ومينفعش يطلع برا الجهاز")
            else {
                val base=CloudPlan.create(text,false,SystemClock.elapsedRealtime())
                if(base==null)StructuredPlanReply(message="الأمر فيه بيانات حساسة ومينفعش يطلع برا الجهاز")
                else {
                    // Match the provider disclosed in AssistantReview.
                    val quick=false
                    val tier=Tier.NORMAL
                    val reqId=UUID.randomUUID().toString()
                    val r=send("/plan",token(c),PlanSchema.toJson(ctx,reqId,tier,quick,reqId))
                    when(r.optInt("failure")){
                        0 -> {
                            val planObj=r.optJSONObject("plan")
                            val allowed=ctx.apps.map{it.pkg}.toSet()
                            when(val checked=planObj?.let{PlanSchema.parse(it.toString(),allowed,book.excluded)}){
                                is PlanValidation.Valid -> StructuredPlanReply(checked.plan,checked.plan.summaryAr,r.optString("command_id",reqId))
                                else -> StructuredPlanReply(message="الخطة الراجعة مش مطابقة للشروط الأمنية")
                            }
                        }
                        429 -> StructuredPlanReply(message="وصلت للحد الأقصى للخطة لهذا الأمر")
                        409 -> StructuredPlanReply(message="الميزانية مش كفاية أو الطلب اتنفذ قبل كده")
                        401,503 -> StructuredPlanReply(message="راجع رمز الربط في إعدادات الذكاء")
                        else -> StructuredPlanReply(message="تعذر تجهيز خطة الآن. مفيش إعادة إرسال تلقائية")
                    }
                }
            }
        }
    } catch(_:Exception){StructuredPlanReply(message="تعذر الاتصال. راجع الشبكة والربط")}
    fun requestPlanStep(c:Context,step:PlanStep,goal:String,snapshot:UiSnapshot,unlocked:Boolean,commandId:String=""):StepActionReply=try {
        if(!enabled(c) || !unlocked)StepActionReply(message="افتح القفل وفعّل الذكاء السحابي الأول")
        else {
            val book=c.book()
            val ctx=PlanSchema.buildStepContext(step,goal,snapshot,book.excluded)
            if(ctx==null)StepActionReply(message="لقطة الشاشة أو التطبيق محظور ومينفعش يطلع برا الجهاز")
            else {
                val quick=c.prefs.getBoolean("fastChat",true)
                val tier=Tier.NORMAL
                val reqId=UUID.randomUUID().toString()
                val r=send("/plan-step",token(c),PlanSchema.stepToJson(ctx,reqId,tier,quick,commandId.ifBlank{reqId}))
                when(r.optInt("failure")){
                    0 -> {
                        val actionObj=r.optJSONObject("action")
                        when(val checked=actionObj?.let{PlanSchema.parseStepAction(it.toString(),ctx.snapshot)}){
                            is StepActionValidation.Valid -> StepActionReply(checked.action,checked.action.reasonAr)
                            else -> StepActionReply(message="خطوة الاسترجاع الراجعة مش مطابقة للشروط الأمنية")
                        }
                    }
                    429 -> StepActionReply(message="وصلت للحد الأقصى لاسترجاع الخطوات لهذا الأمر")
                    409 -> StepActionReply(message="الميزانية مش كفاية أو الطلب اتنفذ قبل كده")
                    401,503 -> StepActionReply(message="راجع رمز الربط في إعدادات الذكاء")
                    else -> StepActionReply(message="تعذر استرجاع الخطوة الآن. مفيش إعادة إرسال تلقائية")
                }
            }
        }
    } catch(_:Exception){StepActionReply(message="تعذر الاتصال. راجع الشبكة والربط")}
}
