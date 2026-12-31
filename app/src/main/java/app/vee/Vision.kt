package app.vee

import android.app.KeyguardManager
import android.content.*
import android.graphics.Bitmap
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.*
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import kotlinx.coroutines.*

class Vision:ComponentActivity(){
    private var live by mutableStateOf(false)
    private var owner=0L
    private var draft by mutableStateOf("")
    private var photo by mutableStateOf<Bitmap?>(null)
    private var uri by mutableStateOf<Uri?>(null)
    private var status by mutableStateOf("")
    private var response by mutableStateOf("")
    private var generation by mutableIntStateOf(0)
    private var busy by mutableStateOf(false)
    private var review by mutableStateOf<CloudPlan?>(null)
    private var count by mutableIntStateOf(1)
    private var page by mutableIntStateOf(1)
    private var export:String?=null
    private fun unlocked()= !getSystemService(KeyguardManager::class.java).isDeviceLocked
    private fun reset(){
        generation++;photo=null;uri=null;draft="";response="";status="";review=null;busy=false
        page=1;count=1;export=null
        if(owner!=0L && owner==SingleFrame.token){
            SingleFrame.clear()
            stopService(Intent(this,ScreenGrab::class.java))
        }
        owner=0
    }
    override fun onResume(){super.onResume();live=true}
    override fun onPause(){live=false;super.onPause()}
    override fun onStop(){
        if(!unlocked())reset()
        super.onStop()
    }
    private val screenOff=object:BroadcastReceiver(){
        override fun onReceive(context:Context?,intent:Intent?){
            if(intent?.action==Intent.ACTION_SCREEN_OFF)reset()
        }
    }
    override fun onDestroy(){unregisterReceiver(screenOff);reset();super.onDestroy()}
    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        registerReceiver(screenOff,IntentFilter(Intent.ACTION_SCREEN_OFF))
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if(intent.action==Intent.ACTION_SEND && unlocked()){
            runCatching{
                if(intent.type=="text/plain")draft=intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty().take(VisionText.LIMIT)
                else if(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION!=0)
                    uri=intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.takeIf{it.scheme=="content"}
            }
            status="محتوى مشترك • راجعه قبل أي استخدام"
        }
        setIntent(Intent())
        setContent{
            MaterialTheme(colorScheme=lightColorScheme(primary=Color(0xff59458b),surface=Color.White)){
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl){Panel()}
            }
        }
    }
    private fun handoff(spec:ActionSpec){
        if(!live || !unlocked())return
        Handoff.begin(this,spec)
        startActivity(Intent(this,Main::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
    @OptIn(ExperimentalLayoutApi::class)
    @Composable private fun Panel(){
        val c=this
        val scope=rememberCoroutineScope()
        val scroll=rememberScrollState()
        val active=SingleFrame.active
        val captured=SingleFrame.image
        LaunchedEffect(captured,active,live){
            if(!live)return@LaunchedEffect
            if(!unlocked()){reset();return@LaunchedEffect}
            if(owner!=0L && owner!=SingleFrame.token){
                owner=0
                status="انتهت مهلة اللقطة"
            }
            if(owner!=0L && owner==SingleFrame.token && !active){
                val expired=SystemClock.elapsedRealtime()>=SingleFrame.until
                photo=if(expired)null else captured
                status=if(expired)"انتهت مهلة اللقطة" else SingleFrame.status
                SingleFrame.clear()
                owner=0
            }
        }
        fun load(source:Uri,number:Int){
            generation++
            val id=generation
            busy=true;photo=null;draft="";response="";status="بجهّز المعاينة…"
            scope.launch {
                val result=withContext(Dispatchers.IO){runCatching{VisionOcr.load(c,source,number)}}
                if(generation!=id)return@launch
                busy=false
                if(!unlocked()){reset();return@launch}
                val image=result.getOrNull()
                if(image==null){status="الملف محمي أو مش قابل للقراءة";return@launch}
                photo=image.first;count=image.second;page=number
                status="اتأكد إن الصورة واضحة، وبعدها اضغط استخراج النص"
            }
        }
        val pick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){chosen->
            if(chosen!=null){reset();uri=chosen;load(chosen,1)}
        }
        val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")){dest->
            val csv=export
            export=null
            if(dest!=null && csv!=null && unlocked()){
                status=runCatching{
                    requireNotNull(contentResolver.openOutputStream(dest,"wt")).bufferedWriter().use{it.write("\uFEFF"+csv)}
                    "حفظت الجدول"
                }.getOrDefault("تعذّر حفظ الملف")
            }
        }
        val capture=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){res->
            val grant=res.data
            if(res.resultCode!=RESULT_OK || grant==null || !unlocked()){status="اتلغى التصريح. مفيش التقاط";return@rememberLauncherForActivityResult}
            reset()
            SingleFrame.clear()
            owner=SingleFrame.token
            SingleFrame.active=true
            try{
                startForegroundService(Intent(c,ScreenGrab::class.java).putExtra("token",owner).putExtra("grant",grant))
                moveTaskToBack(true)
            }catch(_:Exception){reset();status="تعذّر تشغيل خدمة اللقطة"}
        }
        val req=review
        if(req!=null){
            LaunchedEffect(req){delay((req.until-SystemClock.elapsedRealtime()).coerceAtLeast(0));if(review===req){review=null;status="انتهت المهلة"}}
            AlertDialog(onDismissRequest={review=null},title={Text("موافقة لمرة واحدة")},
                properties=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn),
                text={Column(Modifier.verticalScroll(rememberScrollState())){
                    Text("النص فقط عبر Cloudflare إلى "+req.destination)
                    Text(req.text)
                }},dismissButton={TextButton(onClick={review=null;status="اتلغى الطلب"}){Text("رفض")}},
                confirmButton={TextButton(onClick={
                    if(!live || review!==req || !unlocked())return@TextButton
                    review=null
                    val id=++generation
                    busy=true;status="مستنية الرد…"
                    scope.launch{
                        val result=withContext(Dispatchers.IO){Cloud.ask(c,req)}
                        if(id!=generation)return@launch
                        busy=false
                        if(!live || !Cloud.enabled(c)){reset();return@launch}
                        response=if(result.generated)result.text else ""
                        status=if(result.generated)"رد للمراجعة فقط" else result.text
                    }
                }){Text("إرسال النص")}})
        }
        val findings=remember(draft){VisionText.find(draft)}
        Column(Modifier.fillMaxSize().background(Color(0xfff6f3ff)).safeDrawingPadding().imePadding().verticalScroll(scroll).padding(18.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Text("فهم المحتوى",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                TextButton(onClick={reset()}){Text("مسح")}
                TextButton(onClick={finish()}){Text("رجوع")}
            }
            Text("اختار صورة أو PDF، أو شارك نص من تطبيق تاني. القراءة محلية ومفيش تنفيذ تلقائي.")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                Button(enabled=!busy && !active,onClick={pick.launch(arrayOf("image/*","application/pdf"))}){Text("صورة أو PDF")}
                OutlinedButton(enabled=!busy && !active,onClick={
                    capture.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
                }){Text("لقطة واحدة")}
                OutlinedButton(enabled=!busy && !active,onClick={
                    reset()
                    photo=VisionOcr.sample()
                    status="دي صورة تجريبية. جرّب استخراج النص وراجع الموعد."
                }){Text("صورة تجريبية")}
            }
            Text("اختار تطبيق من نافذة أندرويد لو متاح. لو شاركت الشاشة كلها، افتح المحتوى قبل بدء الالتقاط بعد ثانيتين ونص. ارجع لـ Vee خلال دقيقة. الشاشات المحمية ممكن تظهر فاضية.")
            if(active)TextButton(onClick={reset()}){Text("إلغاء الالتقاط")}
            if(status.isNotEmpty())Text(status,color=MaterialTheme.colorScheme.primary)
            val source=uri
            if(source!=null && !busy && photo==null)Button(onClick={load(source,1)}){Text("معاينة الملف المشترك")}
            val image=photo
            if(image!=null){
                Image(image.asImageBitmap(),"معاينة المصدر",Modifier.fillMaxWidth().heightIn(max=280.dp))
                if(count>1 && source!=null)Row(verticalAlignment=Alignment.CenterVertically){
                    TextButton(enabled=!busy&&page>1,onClick={load(source,page-1)}){Text("السابق")}
                    Text("$page / $count")
                    TextButton(enabled=!busy&&page<count,onClick={load(source,page+1)}){Text("التالي")}
                }
                Button(enabled=!busy,onClick={
                    val id=++generation
                    busy=true;status="بقرأ عربي وإنجليزي…";response=""
                    scope.launch{
                        val result=withContext(Dispatchers.Default){runCatching{VisionOcr.scan(c,image)}}
                        if(id!=generation)return@launch
                        busy=false
                        if(!unlocked()){reset();return@launch}
                        val text=result.getOrNull().orEmpty()
                        draft=text.take(VisionText.LIMIT)
                        status=when{
                            result.isFailure->"تعذّر تشغيل القراءة المحلية"
                            text.isBlank()->"مفيش نص واضح أو الشاشة محمية"
                            text.length>VisionText.LIMIT->"معروض أول ٨٠٠٠ حرف"
                            else->"راجع النص والأرقام قبل الاستخدام"
                        }
                    }
                }){Text("استخراج النص محليًا")}
            }
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedTextField(draft,{draft=it.take(VisionText.LIMIT);response=""},Modifier.fillMaxWidth(),enabled=!busy,
                minLines=3,maxLines=10,label={Text("النص القابل للتصحيح")})
            if(draft.isNotBlank()&&!busy){
                if(VisionText.sensitive(draft))Text("فيه احتمال بيانات حساسة. احذفها قبل المشاركة أو التحويل.")
                else{
                    Column(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(18.dp)).padding(14.dp)){
                        Text("اقتراحات محلية",style=MaterialTheme.typography.titleMedium)
                        findings.phones.forEach{phone->TextButton(onClick={handoff(ActionSpec(Operation.DIAL,phone))}){Text("مراجعة رقم "+phone)}}
                        if(findings.day.isNotEmpty() || findings.time.isNotEmpty())TextButton(onClick={
                            handoff(ActionSpec(Operation.EVENT,"",day=findings.day,time=findings.time))
                        }){Text("مراجعة موعد "+findings.day+" "+findings.time)}
                        if(findings.address.isNotBlank())TextButton(onClick={
                            try{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("geo:0,0?q="+Uri.encode(findings.address))))}
                            catch(_:Exception){status="مفيش تطبيق خرائط متاح"}
                        }){Text("فتح الخريطة • "+findings.address)}
                        if(findings.rows.size>=2){
                            Text("جدول مقترح • أول ٢٠٠ صف بحد أقصى")
                            Text(findings.rows.take(5).joinToString("\n"){it.joinToString("  |  ")})
                            TextButton(onClick={export=VisionText.csv(findings.rows);save.launch("Vee-table.csv")}){Text("تصدير CSV")}
                        }
                        if(findings.phones.isEmpty()&&findings.day.isEmpty()&&findings.time.isEmpty()&&findings.address.isEmpty()&&findings.rows.size<2)
                            Text("جرّب كتابة العنوان بعد «العنوان:» أو الوقت بشكل 17:30.")
                        TextButton(onClick={
                            val lines=draft.split(Regex("""[\n.!؟]+""")).map{it.trim()}.filter{it.isNotEmpty()}
                            response=lines.take(3).joinToString("\n").take(600)
                            status="مقتطف محلي من بداية النص"
                        }){Text("مقتطف محلي")}
                    }
                    if(Cloud.enabled(c)){
                        Text("مراجعة قبل المشاركة السحابية")
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            Reading.entries.forEach{kind->OutlinedButton(onClick={
                                review=VisionText.offer(draft,kind,SystemClock.elapsedRealtime())
                                if(review==null)status="راجع البيانات الحساسة أو اختصر النص"
                            }){Text(kind.label)}}
                        }
                    }else Text("الترجمة والشرح والصياغة الموسّعة تحتاج تفعيل السحابة من إعدادات الذكاء.")
                    if(response.isNotBlank()){
                        Text(response)
                        TextButton(onClick={handoff(ActionSpec(Operation.CHAT,body=response,authored=true))}){Text("مراجعة كمسودة واتساب")}
                    }
                }
            }
        }
    }
}
