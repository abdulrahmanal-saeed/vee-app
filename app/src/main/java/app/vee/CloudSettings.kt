package app.vee

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable fun CloudSettings(){
    val c=LocalContext.current
    val prefs=c.prefs
    val scope=rememberCoroutineScope()
    var paired by remember { mutableStateOf(prefs.contains("paired")) }
    var active by remember { mutableStateOf(prefs.getBoolean("cloud",false)) }
    var speech by remember { mutableStateOf(prefs.getBoolean("aiVoice",true)) }
    var code by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    @Composable fun setting(key:String,label:String,initial:Boolean=true){
        var value by remember(key){mutableStateOf(prefs.getBoolean(key,initial))}
        Row(verticalAlignment=Alignment.CenterVertically){
            Text(label,Modifier.weight(1f))
            Switch(value,{value=it;prefs.edit().putBoolean(key,it).apply()})
        }
    }
    val contacts=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()){
        status=if(it)"البحث بالأسماء متاح" else "استخدم رقم دولي بدل الاسم"
    }
    Text("سرعة الاستجابة",style=MaterialTheme.typography.titleLarge)
    setting("quickDecode","تسريع التعرّف على الأوامر القصيرة")
    Text("لو الدقة قلت اقفل التسريع. عند تفعيل الإرسال المباشر بنستخدم الدقة الكاملة. القياس تقريبي لآخر طلب صوتي فقط وبيتمسح مع إغلاق العملية.")
    if(WakeService.timing.isNotBlank())Text(WakeService.timing)
    Text("واتساب بالصوت",style=MaterialTheme.typography.titleLarge)
    Text("قول افتحي واتساب، وبعدها ابعتي لأحمد بالنص أنا وصلت. لازم الاسم والرسالة يطابقوا المحادثة. الإرسال ممكن يحصل من غير مراجعة حتى لو الميكروفون فهمك غلط.")
    TextButton(onClick={contacts.launch(android.Manifest.permission.READ_CONTACTS)}){Text("إذن البحث بالأسماء")}
    setting("directSend","إرسال إملائي المباشر بعد التحقق",false)
    Text("خدمة Vee • WhatsApp بتفحص عنوان المحادثة وخانة الكتابة والزر في واتساب العادي وبيزنس أثناء طلب الإرسال فقط. لو التحقق فشل بتسيب المسودة.")
    setting("jitPlanConfirm","تأكيد قبل كل خطوة حسّاسة (وضع JIT)",false)
    Text("الافتراضي: مراجعة مجمّعة واحدة للخطوات الحسّاسة قبل البدء. عند تفعيل JIT بيتنفّذ الآمن تلقائيًا وتقف الخطة قبل كل خطوة حسّاسة.")
    TextButton(onClick={c.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))}){Text("فتح إمكانية الوصول لتفعيل Vee • WhatsApp")}
    HorizontalDivider()
    Text("ربط Vee الخاص",style=MaterialTheme.typography.titleLarge)
    Text("السقف ١٩ دولار شهريًا للمزوّدين التلاتة. لكل مزوّد ١٠ دولارات من بداية الربط. اشتراك ElevenLabs منفصل وحد Vee له ٢٤ ألف حرف شهريًا.")
    if(!paired){
        Text("الربط بيفعّل الرد السحابي المباشر للأسئلة العادية. أدخل رمز الربط من الكمبيوتر. مفاتيح المزوّدين تفضل على الخادم.")
        OutlinedTextField(code,{code=it.take(32)},label={Text("رمز الربط")},singleLine=true,
            visualTransformation=PasswordVisualTransformation(),enabled=!busy)
    }
    val token=code.replace("-","").trim().lowercase()
    Button(enabled=!busy && (paired || token.matches(Regex("[a-f0-9]{24}"))),onClick={
        busy=true
        scope.launch {
            try{
                status=withContext(Dispatchers.IO){Cloud.usage(c,if(paired)null else token)}
                if(!paired){Cloud.save(c,token);paired=true;code="";active=true;prefs.edit().putBoolean("cloud",true).apply()}
            }catch(_:Exception){status="راجع الرمز واتصال الإنترنت وإعداد المفاتيح"}
            finally{busy=false}
        }
    }){Text(if(busy)"جاري التحقق…" else if(paired)"تحديث الاستهلاك" else "تحقق واربط من غير استهلاك")}
    if(status.isNotEmpty())Text(status)
    if(paired){
        Row(verticalAlignment=Alignment.CenterVertically){
            Text("تفعيل الذكاء السحابي",Modifier.weight(1f))
            Switch(active,{active=it;prefs.edit().putBoolean("cloud",it).apply()})
        }
        if(active){
            setting("directChat","رد مباشر على الأسئلة العادية والموبايل مفتوح")
            setting("fastChat","محادثة سريعة • GPT-5.4 mini")
            Text("السؤال العادي بيتبعت كنص عبر Cloudflare لمزوّد الذكاء. الطلبات المعقدة لـClaude. بإيقاف المحادثة السريعة بنستخدم OpenCode أو GPT-4.1 mini حسب السؤال. فلترة الخصوصية تقريبية، ما تمليش أسرار.")
            Row(verticalAlignment=Alignment.CenterVertically){
                Text("صوت مولّد بالذكاء الاصطناعي",Modifier.weight(1f))
                Switch(speech,{speech=it;prefs.edit().putBoolean("aiVoice",it).apply()})
            }
            if(speech){
                val demo=remember{Voice(c)}
                DisposableEffect(demo){demo.start();onDispose{demo.close()}}
                TextButton(enabled=!busy && !demo.speaking,onClick={
                    val plan=Cloud.propose(c,"قولي جملة ترحيب قصيرة بالمصري")?:return@TextButton
                    if(!plan.audio){status="فعّل نطق الردود واخرج من وضع التركيز";return@TextButton}
                    busy=true
                    status="بجهّز العينة…"
                    scope.launch{
                        val start=android.os.SystemClock.elapsedRealtime()
                        try{
                            val reply=withContext(Dispatchers.IO){Cloud.ask(c,plan)}
                            val ms=android.os.SystemClock.elapsedRealtime()-start
                            if(!Main.foreground || !Cloud.enabled(c)){reply.discard();return@launch}
                            status=when{
                                reply.pcm!=null->"ElevenLabs • بداية استجابة الصوت بعد $ms ملّي ثانية"
                                reply.audio!=null->"Nova • وصل الصوت بعد $ms ملّي ثانية"
                                !reply.generated->reply.text
                                else->"الرد وصل من غير صوت سحابي. راجع رصيد الصوت والمفتاح."
                            }
                            if(reply.generated)demo.play(reply)
                        }finally{busy=false}
                    }
                }){Text("جرّب تحية قصيرة • تستهلك رصيد من الذكاء والصوت")}
                setting("eleven","صوتي على ElevenLabs • Flash")
                Text("هنبعت الرد بس لـElevenLabs، أو لـOpenAI Nova لو قفلت الاختيار. صوت الجهاز احتياطي.")
            }
        }
        TextButton(enabled=!busy,onClick={
            active=false;paired=false;status=""
            prefs.edit().remove("paired").putBoolean("cloud",false).apply()
        }){Text("فصل الموبايل")}
    }
    HorizontalDivider()
}
