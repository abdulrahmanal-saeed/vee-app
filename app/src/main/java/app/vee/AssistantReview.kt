package app.vee

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

fun Activity.assistantReview(command:String):Boolean {
    if(!command.startsWith("خططي ") && ScreenFind.parse(command)==null)return false
    if(TaskClock.unlocked(this))startActivity(Intent(this,AssistantReview::class.java).putExtra("command",command))
    return true
}

object LaunchReview {
    // Rebuild steps locally. Never execute arbitrary model parameters or recovery actions.
    fun checked(input:StructuredPlan,allowed:Set<String>):StructuredPlan? {
        if(input.steps.size !in 1..6 || input.steps.any { it.op!=PlanOp.APP_OPEN || it.risk!=PlanRisk.SAFE ||
            it.appHint !in allowed || PlanSchema.isBlockedPackage(it.appHint) }) return null
        val steps=input.steps.mapIndexed { i,s ->
            PlanStep("open$i",PlanOp.APP_OPEN,s.appHint,dependsOn=if(i==0)emptyList() else listOf("open"+(i-1)),
                expect=PlanExpect(ExpectType.PACKAGE_ANY,listOf(s.appHint)),onFail=OnFailPolicy.STOP_HANDOVER)
        }
        return StructuredPlan(PlanSchema.VERSION,java.util.UUID.randomUUID().toString(),tr("ظهرت التطبيقات المطلوبة", "The requested apps showed up"),PlanRisk.SAFE,true,steps)
    }
}

class AssistantReview:ComponentActivity(){
    private var active by mutableStateOf(false)
    private var searching=false
    private var outcome by mutableStateOf("")
    override fun onResume(){
        super.onResume()
        active=TaskClock.unlocked(this)
        if(searching){
            outcome=ScreenVisit.takeResult() ?: tr("البحث اتوقف قبل ما أتأكد", "The search stopped before I could confirm")
            ScreenVisit.cancel()
            searching=false
        }
    }
    override fun onPause(){active=false;super.onPause()}
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val command=intent.getStringExtra("command") ?: run { finish();return }
        setIntent(Intent())
        setContent { VeeTheme(accentColor=accent,themeMode=themeMode){ if(active) Panel(command) } }
    }

    @Composable private fun Panel(command:String){
        val vc=LocalVeeColors.current
        val scope=rememberCoroutineScope()
        var message by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var plan by remember { mutableStateOf<StructuredPlan?>(null) }
        val find=remember { ScreenFind.parse(command) }
        val until=remember(plan){ SystemClock.elapsedRealtime()+30000 }
        LaunchedEffect(until){ delay((until-SystemClock.elapsedRealtime()).coerceAtLeast(0));finish() }
        fun ready()=active && !isFinishing && TaskClock.unlocked(this) && !PlanRunner.isActive() &&
            SystemClock.elapsedRealtime()<until && Handoff.current==null && ChatAccess.current?.busy()==false
        Column(Modifier.fillMaxSize().background(vc.backgroundBrush).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
            Text(if(find==null)tr("مراجعة خطة فتح التطبيقات", "Review the app opening plan") else if(find.navigate && find.direction.isNotEmpty())tr("اختيار تبويب وتمرير","Select a tab and scroll") else if(find.direction.isNotEmpty())tr("تمرير مرة واحدة","Scroll once") else if(find.navigate)tr("اختيار تبويب", "Pick a tab") else tr("بحث محلي على الشاشة", "On-screen search on the phone"),style=MaterialTheme.typography.headlineSmall,color=vc.text)
            Text(command,color=vc.text)
            if(find!=null){
                val target=remember { (deviceMatch(find.app) as? AppMatch.Exact)?.app }
                if(target==null) Text(tr("راجع اسم التطبيق والاستثناءات", "Check the app name and exclusions"),color=vc.text)
                else {
                    Text(if(!find.navigate && find.direction.isNotEmpty())target.label+tr(" • هحرّك قائمة واحدة بس، من غير ضغط على أي عنصر"," • I'll scroll one list once without tapping an item")
                        else if(find.navigate)tr("هفتح ", "I'll open ")+target.label+tr(" وأختار تبويب ", " and pick the tab ")+find.term+tr(" مرة واحدة لو لقيته بوضوح. هراجع الاختيار محليًا خلال ١٢ ثانية.", " once if I find it clearly. I'll check the choice on the phone within 12 seconds.") else tr("هفتح ", "I'll open ")+target.label+tr(" وأدوّر على النص الظاهر محليًا لمدة ١٢ ثانية، بحد أقصى تمريرتين. مش هضغط على أي نتيجة.", " and look for the visible text on the phone for 12 seconds, at most two scrolls. I won't tap any result."),color=vc.text)
                    if(find.navigate && find.direction.isNotEmpty())Text(
                        if(find.direction=="down")tr("بعد التأكد هنزل لتحت مرة واحدة.","After verification, I’ll scroll down once.")
                        else tr("بعد التأكد هطلع لفوق مرة واحدة.","After verification, I’ll scroll up once."),color=vc.muted)
                    if(find.followUp.isNotBlank())Text(
                        tr("بعد التأكد هدور على «"+find.followUp+"» محليًا بتمريرتين بالكتير من غير الضغط على النتائج.",
                            "After verification, I’ll look for “"+find.followUp+"” locally with up to two scrolls and no result taps."),color=vc.muted)
                    Button(onClick={
                        if(ready() && (deviceMatch(find.app) as? AppMatch.Exact)?.app?.pkg==target.pkg && ScreenVisit.begin(this@AssistantReview,target.pkg,find.term,find.navigate,find.direction,find.followUp))searching=true
                        else message=tr("اتأكد من تفعيل تسهيل الاستخدام والرؤية وإن مفيش طلب تاني شغّال", "Check that accessibility and vision are on and no other request is running")
                    }){Text(if(find.navigate && find.direction.isNotEmpty())tr("اختاري ومرّري مرة","Select and scroll once") else if(find.direction.isNotEmpty())tr("مرّري مرة واحدة","Scroll once") else if(find.navigate)tr("اختاري التبويب مرة واحدة", "Pick the tab once") else tr("السماح بالبحث مرة واحدة", "Allow the search once"))}
                    if(outcome.isNotBlank())Text(outcome,color=vc.text)
                }
            }else{
                val text=command.removePrefix("خططي ").trim()
                val hints=remember {
                    val spoken=" "+Spoken.normalized(text)+" "
                    PlanSchema.sanitizeApps(directory(),book()).filter { a ->
                        (" "+Spoken.normalized(a.label)+" ") in spoken
                    }.map { it.copy(aliases=emptyList()) }
                }
                val current=plan
                if(hints.isEmpty() || PlanSchema.hasSensitiveData(text) || PlanSchema.hasBlockedContent(text))
                    Text(tr("اكتب طلب فتح بأسماء التطبيقات زي ما هي على الموبايل ومن غير بيانات خاصة.", "Write an open request with app names as they are on the phone and no private data."),color=vc.text)
                else if(current==null){
                    Text(tr("لو وافقت، هبعت الطلب لخادم Vee وOpenAI مع أسماء وحزم التطبيقات دي بس، ضمن سقف الاستخدام. مفيش صور أو أسماء بديلة.", "If you approve, I'll send the request to Vee's server and OpenAI with only these app names and packages, within the usage cap. No pictures or other names."),color=vc.muted)
                    Text(hints.joinToString("\n"){it.label+" • "+it.pkg},color=vc.text)
                    Button(enabled=!busy,onClick={
                        if(!ready() || !Cloud.enabled(this@AssistantReview)){message=tr("راجع الربط السحابي وتسهيل الاستخدام أو استخدم الفتح المباشر", "Check the cloud link and accessibility, or open directly");return@Button}
                        busy=true
                        scope.launch {
                            val result=withContext(Dispatchers.IO){Cloud.requestPlan(this@AssistantReview,text,true,hints)}
                            if(!ready())return@launch
                            busy=false
                            plan=result.plan?.let { LaunchReview.checked(it,hints.map{a->a.pkg}.toSet()) }
                            message=if(plan!=null)"" else if(result.plan==null) result.message else tr("الخطة فيها عمليات غير مدعومة هنا. مفيش خطوة اتنفّذت.", "The plan has actions not supported here. No step ran.")
                        }
                    }){Text(if(busy)tr("بجهّز الخطة…", "Preparing the plan…") else tr("موافقة على التحليل مرة واحدة", "Approve the analysis once"))}
                }else{
                    Text(current.steps.mapIndexed { i,s -> (i+1).toString()+" • "+s.appHint }.joinToString("\n"),color=vc.text)
                    Button(onClick={
                        if(ready() && current.steps.none { it.appHint in book().excluded }){
                            PlanRunner.start(this@AssistantReview,current)
                            finish()
                        }else message=tr("الهدف أو الإذن اتغيّر، وقفت الخطة", "The target or permission changed, I stopped the plan")
                    }){Text(tr("ابدئي الفتح بالترتيب", "Start opening in order"))}
                }
            }
            if(message.isNotEmpty())Text(message,color=vc.text)
            TextButton(onClick={finish()}){Text(tr("إلغاء", "Cancel"))}
        }
    }
}
