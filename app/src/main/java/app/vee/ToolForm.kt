package app.vee

import android.app.Activity
import android.content.*
import android.media.MediaPlayer
import android.os.*
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONObject

object ExtraRequests {
    val labels=mapOf(
        "send_to_sms_message" to "رسالة نصية",
        "wifi_connect" to "اتصلي بشبكة واي فاي","wifi_forget" to "انسي شبكة واي فاي",
        "bluetooth_nearby_devices" to "دوري على أجهزة بلوتوث","bluetooth_pair_device" to "اقتران بلوتوث",
        "mail_account_save" to "احفظي حساب البريد","mail_list" to "قائمة البريد",
        "mail_read" to "اقري البريد","mail_delete" to "احذفي رسالة البريد",
        "travel_plan_list" to "خطط السفر","travel_plan_create" to "اعملي خطة سفر",
        "travel_plan_update" to "عدلي خطة السفر","voice_memo_read" to "شغلي مذكرة صوتية",
        "voice_memo_update" to "عدلي مذكرة صوتية"
    ) + MoreTools.labels
    fun match(text:String):String?{
        if(text.trim() in labels)return text.trim()
        if(Spoken.normalized(text)==Spoken.normalized("قائمة المهارات"))return "list_skills"
        val n=Spoken.normalized(Spoken.commandText(text))
        return labels.entries.singleOrNull { n==Spoken.normalized(it.value) || n==it.key }?.key
    }
    fun trips(raw:String,name:String,body:String,create:Boolean):String {
        val data=JSONObject(raw)
        require(name.isNotBlank() && name.length<=60 && body.isNotBlank() && body.length<=3000)
        require(data.has(name)!=create)
        return data.put(name,body).toString()
    }
}

fun Context.extraTool(id:String):Reply {
    if(this is ToolProbe)return capture(id,id,null)
    if(!ToolCatalog.available(this,id) || !TaskClock.unlocked(this))return Reply("الأداة مقفولة",Mood.Confused)
    val screen=when{
        id in MoreTools.guides->GuideActivity::class.java
        id.startsWith("scheduled_task_")->SkillActivity::class.java
        else->ToolForm::class.java
    }
    startActivity(Intent(this,screen).putExtra("id",id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    return Reply("راجع التفاصيل",Mood.Wink)
}

class ToolForm:ComponentActivity(){
    private var active by mutableStateOf(false)
    private var status by mutableStateOf("")
    private var password by mutableStateOf("")
    private var devices by mutableStateOf(emptyList<Pair<String,String>>())
    private var recorder:android.media.MediaRecorder?=null
    private var recording by mutableStateOf(false)
    private val pendingFile by lazy { java.io.File(filesDir,"memo-"+java.util.UUID.randomUUID()+".tmp") }
    private val memoFile get()=java.io.File(filesDir,"voice-memo.m4a")
    private fun stopRecording(save:Boolean) {
        val r=recorder ?: return
        recorder=null
        recording=false
        val success=runCatching { r.stop() }.isSuccess
        r.release()
        if(save && success && valid() && pendingFile.renameTo(memoFile)){
            val old=prefs.getString("voiceMemoUri",null)
            prefs.edit().remove("voiceMemoUri").apply()
            if(old!=null)runCatching { contentResolver.releasePersistableUriPermission(android.net.Uri.parse(old),Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            status="حفظت المذكرة على الجهاز"
        }else{
            pendingFile.delete()
            status="المذكرة ما اتحفظتش"
        }
    }
    @Suppress("DEPRECATION")
    private fun startRecording(){
        check(valid() && allowedSource(Source.MIC) && recorder==null)
        val r=if(Build.VERSION.SDK_INT>=31)android.media.MediaRecorder(this) else android.media.MediaRecorder()
        recorder=r
        try{
            r.setAudioSource(android.media.MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC)
            r.setOutputFile(pendingFile.path)
            r.setMaxDuration(120000)
            r.setOnInfoListener { current,what,_ ->
                if(current===recorder && what==android.media.MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED)
                    stopRecording(true)
            }
            r.prepare()
            r.start()
            recording=true
            status="التسجيل شغال • دقيقتين بالكتير"
        }catch(e:Exception){stopRecording(false);throw e}
    }
    private var player:MediaPlayer?=null
    private var job:Job?=null
    private var used=false
    private lateinit var id:String
    @Volatile private var epoch=0
    private fun valid()=active && !isFinishing && TaskClock.unlocked(this) && ToolCatalog.available(this,id) &&
        !PlanRunner.isActive() && Handoff.current==null
    private fun recordSuccess(){
        if(id !in MemoryBook.learnableTools || !valid() || Domain.AUTO in SkillClock.off(this))return
        runCatching{changeBook{it.verifiedTool(id,currentStyle().name,java.time.LocalDate.now().toEpochDay())}}
    }
    private val radio by lazy { RadioRequest(this,::valid){status=it} }
    private val audio=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null && TaskClock.unlocked(this) && ToolCatalog.available(this,id)){
            runCatching {
                require(contentResolver.getType(uri)?.startsWith("audio/")==true)
                contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val old=prefs.getString("voiceMemoUri",null)
                prefs.edit().putString("voiceMemoUri",uri.toString()).apply()
                if(old!=null && old!=uri.toString())runCatching {
                    contentResolver.releasePersistableUriPermission(android.net.Uri.parse(old),Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                status="حفظت اختيار المذكرة على الجهاز"
            }.onFailure { status="تعذّر حفظ اختيار الملف" }
        }
    }
    override fun onResume(){super.onResume();active=TaskClock.unlocked(this)}
    override fun onPause(){
        if(::id.isInitialized && id in ReviewedWrite.ids){active=false;epoch++}
        if(recording)stopRecording(false)
        super.onPause()
    }
    override fun onStop(){
        active=false
        stopRecording(false)
        epoch++
        password=""
        status=""
        devices=emptyList()
        job?.cancel()
        radio.close()
        player?.release()
        player=null
        ToolGate.end(this)
        super.onStop()
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        id=intent.getStringExtra("id").orEmpty()
        if(id !in ExtraRequests.labels || !TaskClock.unlocked(this)){finish();return}
        setContent { VeeTheme { if(active)Form() } }
    }
    @Composable private fun Form(){
        val scope=rememberCoroutineScope()
        val vc=LocalVeeColors.current
        var a by remember { mutableStateOf("") }
        var b by remember { mutableStateOf("") }
        var msg by remember { mutableStateOf("") }
        var confirm by remember { mutableStateOf("") }
        var deadline by remember { mutableLongStateOf(0L) }
        var running by remember { mutableStateOf(false) }
        var selected by remember { mutableStateOf("") }
        val mail=id.startsWith("mail_")
        if(mail)LaunchedEffect(Unit){ a=prefs.getString("imapHost","").orEmpty(); b=prefs.getString("imapUser","").orEmpty() }
        @Composable fun field(label:String,value:String,secret:Boolean=false,change:(String)->Unit){
            OutlinedTextField(value,{confirm="";change(it.take(3000))},label={Text(label)},
                visualTransformation=if(secret)PasswordVisualTransformation() else VisualTransformation.None,
                enabled=!running,singleLine=secret,modifier=Modifier.fillMaxWidth())
        }
        Column(Modifier.fillMaxSize().background(vc.backgroundBrush).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)){
            val tool=requireNotNull(ToolCatalog.byId(id))
            Text(tr(tool.nameAr,tool.nameEn),color=vc.text,style=MaterialTheme.typography.headlineSmall)
            when {
                mail -> {
                    Text("خادم IMAP موثوق على المنفذ 993 • الاتصال مشفّر. الحفظ للعنوان والحساب بس. استخدم كلمة مرور تطبيق عند الحاجة.",color=vc.muted)
                    field("IMAP host",a){a=it}
                    field("Email",b){b=it}
                    if(id!="mail_account_save")field("كلمة مرور التطبيق",password,true){password=it}
                    if(id=="mail_read" || id=="mail_delete")field("رقم الصندوق والرسالة من القائمة • UIDVALIDITY/UID",msg){msg=it}
                }
                id=="send_to_sms_message" -> {
                    field("رقم المستلم",a){a=it}
                    field("النص بالحرف",b){b=it}
                    Text("هتراجع المسودة وتكمّل الإرسال بنفسك في الرسائل",color=vc.muted)
                }
                id=="wifi_connect" -> {
                    Text("اتصال محلي مؤقت داخل Vee. لشبكة مفتوحة سيب كلمة السر فاضية.",color=vc.muted)
                    field("SSID",a){a=it}
                    field("WPA2",password,true){password=it}
                }
                id=="wifi_forget" -> Text("اختار الشبكة واضغط نسيان بنفسك في الإعدادات.",color=vc.text)
                id.startsWith("bluetooth") -> {
                    Text("فعّل إذن البحث والاتصال. كمل تأكيد الاقتران في أندرويد.",color=vc.muted)
                    devices.forEach { (mac,name)->
                        if(id=="bluetooth_pair_device")TextButton(onClick={selected=mac;confirm=""}){Text(if(selected==mac)"✓ "+name else name)}
                        else Text(name,color=vc.text)
                    }
                }
                id.startsWith("travel") && id!="travel_plan_list" -> {
                    field("اسم الرحلة",a){a=it}
                    if(id!="travel_plan_read" && id!="travel_plan_exists")
                        field(if(id=="travel_plan_append_days")"أيام جديدة" else "تفاصيل الخطة الجديدة",b){b=it}
                }
                id in MoreTools.labels -> {
                    if(id==ContactInsert.ID)Text(ContactInsert.warning,color=vc.muted)
                    MoreTools.fields[id]?.let{field(it,a){a=it}}
                    if(id.startsWith("shortcut_save_")){
                        field(if(id.endsWith("prompt"))"طلب تخطيط" else "معرّف أداة لها نموذج",b){b=it}
                        Text("اختصارات داخل Vee • اختار اسم جديد",color=vc.muted)
                        val keys=JSONObject(prefs.getString(id,"{}")!!)
                        for(key in keys.keys())TextButton(onClick={
                            if(valid())runCatching {
                                val value=JSONObject(prefs.getString(id,"{}")!!).getString(key)
                                if(id.endsWith("prompt"))assistantReview("خططي "+value) else extraTool(value)
                            }.onFailure{status="الاختصار غير متاح"}
                        }){Text("مراجعة • "+key)}
                    }
                }
                id=="voice_memo_update" -> Text("اختار تسجيل صوتي موجود. الاختيار الجديد هيحل محل رابط المذكرة السابقة من غير مسح الملف.",color=vc.text)
            }
            if(id=="voice_memo_update"){
                Text("الحفظ بيستبدل مذكرتك الحالية. الخروج قبل الحفظ يلغي التسجيل.",color=vc.muted)
                Button(onClick={
                    runCatching { if(recording)stopRecording(true) else startRecording() }
                        .onFailure { status="راجع إذن الميكروفون واستخدامه من تطبيق تاني" }
                }){Text(if(recording)"إيقاف وحفظ" else "سجّل مذكرة جديدة")}
                if(recording)TextButton(onClick={stopRecording(false)}){Text("إلغاء التسجيل")}
            }
            Button(enabled=!running && !used && !recording,onClick={
                if(used || !valid()){status="راجع تفعيل الأداة والقفل";return@Button}
                if(id in ReviewedWrite.ids){
                    if(!ReviewedWrite.valid(id,a.trim())){
                        status=MoreTools.fields[id].orEmpty()
                        return@Button
                    }
                    if(confirm!=a+"!"+epoch || SystemClock.elapsedRealtime()>=deadline){
                        deadline=SystemClock.elapsedRealtime()+30000
                        confirm=a+"!"+epoch
                        status=(if(id==ContactInsert.ID)ContactInsert.warning+" • " else "تقويم محلي فقط • ")+ToolCatalog.byId(id)?.nameAr+" • "+a+" • اضغط تاني للتأكيد"
                        return@Button
                    }
                }
                if(id=="mail_delete" && (confirm!=msg+"!" || SystemClock.elapsedRealtime()>=deadline)){
                    deadline=SystemClock.elapsedRealtime()+30000
                    confirm=msg+"!"
                    status="هعلّم الرسالة $msg للحذف على خادم $a لحساب $b. راجع الرقم قبل التأكيد."
                    return@Button
                }
                confirm=""
                status=""
                val generation=epoch
                runCatching {
                    when(id){
                        in MoreTools.labels -> {
                            if(id in MoreTools.background){
                                running=true
                                scope.launch {
                                    val input=a.trim()
                                    val extra=b.trim()
                                    if(id in ReviewedWrite.ids)used=true
                                    val result=withContext(Dispatchers.IO){runCatching{
                                        if(id in ReviewedWrite.ids)ReviewedWrite.execute(this@ToolForm,id,input){generation==epoch && valid()}
                                        else MoreTools.run(this@ToolForm,id,input,extra)
                                    }}
                                    if(valid() && generation==epoch){
                                        status=result.getOrElse{if(id in ReviewedWrite.ids)"اتعذّر تأكيد النتيجة. راجع البيانات قبل طلب جديد." else "راجع الصلاحيات والمدخلات"}
                                        if(result.isSuccess)recordSuccess()
                                    }
                                    running=false
                                }
                            }else {
                                status=MoreTools.run(this@ToolForm,id,a.trim(),b.trim())
                                if(id in setOf("travel_plan_read","travel_plan_exists","travel_plan_append_days","system_settings_set_user_rotation","sysinfo_thread","shortcut_save_agent_prompt","shortcut_save_direct_tool"))recordSuccess()
                            }
                        }
                        "send_to_sms_message" -> {
                            require(a.matches(Regex("""[+]?[0-9]{7,15}""")) && b.isNotBlank())
                            startActivity(Intent(Intent.ACTION_SENDTO,android.net.Uri.fromParts("smsto",a,null)).putExtra("sms_body",b))
                            finish()
                        }
                        "wifi_connect" -> {radio.wifi(a,password);password=""}
                        "wifi_forget" -> startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                        "bluetooth_nearby_devices","bluetooth_pair_device" -> {
                            check(allowedSource(Source.SCAN) && allowedSource(Source.CONNECT))
                            if(selected.isNotEmpty()){
                                check(ToolCatalog.available(this@ToolForm,"bluetooth_pair_device"))
                                radio.pair(selected)
                            }else{
                                check(ToolCatalog.available(this@ToolForm,"bluetooth_nearby_devices"))
                                devices=emptyList()
                                radio.discover { devices=it }
                            }
                        }
                        "mail_account_save" -> {
                            require(MailBox.valid(a,b))
                            prefs.edit().putString("imapHost",a).putString("imapUser",b).apply()
                            status="حفظت اسم الحساب والخادم محليًا. الاتصال لسه ما اتجرّبش."
                        }
                        "mail_list","mail_read","mail_delete" -> {
                            val key=if(id=="mail_list")null else msg.trim().split("/").map { it.toLong() }.also { require(it.size==2) }
                            val secret=password
                            password=""
                            if(id=="mail_delete")used=true
                            running=true
                            job=scope.launch {
                                try{
                                    val result=MailBox.inbox(a,b,secret,key?.last(),key?.first(),id=="mail_delete"){generation==epoch && valid()}
                                    if(valid() && generation==epoch){status=result;if(id!="mail_delete")recordSuccess()}
                                }catch(e:CancellationException){throw e}
                                catch(_:Exception){status="تعذّر تأكيد النتيجة. راجع الحساب ورقم الرسالة قبل أي محاولة تانية."}
                                finally {running=false}
                            }
                        }
                        "travel_plan_list","travel_plan_create","travel_plan_update" -> {
                            val raw=prefs.getString("travelPlans","{}")!!
                            if(id=="travel_plan_list"){
                                val data=JSONObject(raw)
                                status=data.keys().asSequence().joinToString("\n"){it+" • "+data.getString(it)}.ifBlank{"مفيش خطط سفر"}
                            }else {
                                val updated=ExtraRequests.trips(raw,a.trim(),b,id=="travel_plan_create")
                                prefs.edit().putString("travelPlans",updated).apply()
                                status="حفظت الخطة"
                            }
                            recordSuccess()
                        }
                        "voice_memo_update" -> audio.launch(arrayOf("audio/*"))
                        "voice_memo_read" -> {
                            player?.release()
                            val uri=prefs.getString("voiceMemoUri",null)?.let { android.net.Uri.parse(it) }
                            player=MediaPlayer().also { p->
                                if(uri!=null)p.setDataSource(this@ToolForm,uri) else p.setDataSource(memoFile.path)
                                p.setOnPreparedListener { if(valid() && epoch==generation)it.start() }
                                p.setOnErrorListener { _,_,_ -> status="تعذّر تشغيل التسجيل";true }
                                p.prepareAsync()
                            }
                        }
                    }
                }.onFailure {status="راجع المدخلات والصلاحيات وتوافق الجهاز. مقدرتش أؤكد التنفيذ"}
            }){Text(when{
                confirm.isNotBlank() && id in ReviewedWrite.ids -> "تأكيد "+tool.nameAr
                confirm.isNotBlank() -> "تأكيد التعليم للحذف"
                selected.isNotBlank() -> "ابدأ الاقتران"
                id.startsWith("bluetooth") -> "بحث عن أجهزة"
                id=="wifi_forget" -> "فتح إعدادات الشبكة"
                id=="voice_memo_update" -> "اختيار تسجيل موجود"
                else -> "تنفيذ مرة واحدة"
            })}
            TextButton(onClick={finish()}){Text("إغلاق")}
            Text(status,color=vc.text)
        }
    }
}
