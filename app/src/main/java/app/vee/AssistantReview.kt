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
        return StructuredPlan(PlanSchema.VERSION,java.util.UUID.randomUUID().toString(),"ظهرت التطبيقات المطلوبة",PlanRisk.SAFE,true,steps)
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
            outcome=ScreenVisit.takeResult() ?: "البحث اتوقف قبل ما أتأكد"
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
            Text(if(find==null)"مراجعة خطة فتح التطبيقات" else if(find.navigate)"اختيار تبويب" else "بحث محلي على الشاشة",style=MaterialTheme.typography.headlineSmall,color=vc.text)
            Text(command,color=vc.text)
            if(find!=null){
                val target=remember { (deviceMatch(find.app) as? AppMatch.Exact)?.app }
                if(target==null) Text("راجع اسم التطبيق والاستثناءات",color=vc.text)
                else {
                    Text(if(find.navigate)"هفتح "+target.label+" وأختار تبويب "+find.term+" مرة واحدة لو لقيته بوضوح. هراجع الاختيار محليًا خلال ١٢ ثانية." else "هفتح "+target.label+" وأدوّر على النص الظاهر محليًا لمدة ١٢ ثانية، بحد أقصى تمريرتين. مش هضغط على أي نتيجة.",color=vc.text)
                    Button(onClick={
                        if(ready() && ScreenVisit.begin(this@AssistantReview,target.pkg,find.term,find.navigate))searching=true
                        else message="اتأكد من تفعيل تسهيل الاستخدام والرؤية وإن مفيش طلب تاني شغّال"
                    }){Text(if(find.navigate)"اختاري التبويب مرة واحدة" else "السماح بالبحث مرة واحدة")}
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
                    Text("اكتب طلب فتح بأسماء التطبيقات زي ما هي على الموبايل ومن غير بيانات خاصة.",color=vc.text)
                else if(current==null){
                    Text("لو وافقت، هبعت الطلب لخادم Vee وOpenAI مع أسماء وحزم التطبيقات دي بس، ضمن سقف الاستخدام. مفيش صور أو أسماء بديلة.",color=vc.muted)
                    Text(hints.joinToString("\n"){it.label+" • "+it.pkg},color=vc.text)
                    Button(enabled=!busy,onClick={
                        if(!ready() || !Cloud.enabled(this@AssistantReview)){message="راجع الربط السحابي وتسهيل الاستخدام أو استخدم الفتح المباشر";return@Button}
                        busy=true
                        scope.launch {
                            val result=withContext(Dispatchers.IO){Cloud.requestPlan(this@AssistantReview,text,true,hints)}
                            if(!ready())return@launch
                            busy=false
                            plan=result.plan?.let { LaunchReview.checked(it,hints.map{a->a.pkg}.toSet()) }
                            message=if(plan!=null)"" else if(result.plan==null) result.message else "الخطة فيها عمليات غير مدعومة هنا. مفيش خطوة اتنفّذت."
                        }
                    }){Text(if(busy)"بجهّز الخطة…" else "موافقة على التحليل مرة واحدة")}
                }else{
                    Text(current.steps.mapIndexed { i,s -> (i+1).toString()+" • "+s.appHint }.joinToString("\n"),color=vc.text)
                    Button(onClick={
                        if(ready() && current.steps.none { it.appHint in book().excluded }){
                            PlanRunner.start(this@AssistantReview,current)
                            finish()
                        }else message="الهدف أو الإذن اتغيّر، وقفت الخطة"
                    }){Text("ابدئي الفتح بالترتيب")}
                }
            }
            if(message.isNotEmpty())Text(message,color=vc.text)
            TextButton(onClick={finish()}){Text("إلغاء")}
        }
    }
}
