package app.vee

import android.content.Context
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

data class CrossStep(val request:ScreenFind,val pkg:String,val alternative:String?,val backup:String?=null){
    val candidates get()=listOfNotNull(alternative,backup)
    fun validTargets()=SearchTrail.valid(pkg,candidates) && (backup==null || alternative!=null) &&
        (candidates.isEmpty() || (!request.navigate && request.term.isNotBlank() && request.direction.isEmpty() && request.followUp.isEmpty()))
    val tools get()=buildSet {
        add("launch_app")
        if(request.term.isBlank() && request.direction.isBlank())return@buildSet
        add("get_screen_info")
        if(request.navigate)add("tap_node")
        if(!request.navigate || request.direction.isNotBlank() || request.followUp.isNotBlank())add("scroll")
        if(request.navigate && (request.direction.isNotBlank() || request.followUp.isNotBlank()))add("screen_run_segment")
    }
    fun summary()=buildString{
        append(request.app+" • "+pkg)
        if(request.navigate)append(" • اختاري تبويب "+request.term)
        else if(request.term.isNotBlank())append(" • دوري على "+request.term)
        if(request.followUp.isNotBlank())append(" • دوري على "+request.followUp)
        if(request.direction.isNotBlank())append(if(request.direction=="up")" • لفوق" else " • لتحت")
        if(candidates.isNotEmpty())append(" • لو ملقتش النتيجة جرّبي "+candidates.joinToString(" ثم "))
    }
}

object CrossPlan {
    private val launch=Regex("""^(?:افتحي?|open) (.{1,44})$""",RegexOption.IGNORE_CASE)
    private val split=Regex("""\s+(?:وبعدين|وبعدها|وبعد كده|ثم|then)\s+(?=افتحي? |اختاري? (?:تبويب|قسم) |دوري |ابحثي |فين |انزلي فيه |اطلعي فيه |open |select |find |look for )""",RegexOption.IGNORE_CASE)
    fun parse(command:String):List<ScreenFind>?{
        if(command.length>1400)return null
        val parts=Spoken.commandText(command).removePrefix("خططي ").replace('،',' ').replace(Regex("""\s+""")," ").split(split)
        if(parts.size !in 2..6)return null
        var previous:ScreenFind?=null
        return parts.map{part->
            val continuation=Regex("""^(?:اختاري? (?:تبويب|قسم) |select )(.+)$""",RegexOption.IGNORE_CASE).matchEntire(part)
            val localSearch=Regex("""^(?:دوري فيه على|دوري فيها على|دوري جواه على|ابحثي فيه عن|find there) (.{2,60})$""",RegexOption.IGNORE_CASE).matchEntire(part)
            val relativeScroll=part=="انزلي فيه لتحت" || part=="اطلعي فيه لفوق"
            val found=if(localSearch!=null || relativeScroll){
                val prior=previous?.takeIf{it.alternative.isEmpty()} ?: return null
                if(relativeScroll)ScreenFind(prior.app,"",direction=if(part.endsWith("لفوق"))"up" else "down")
                else ScreenFind(prior.app,localSearch!!.groupValues[1].trim().takeIf(RouteLearning::safeTerm) ?: return null)
            }else if(continuation!=null){
                val prior=previous?.takeIf{it.alternative.isEmpty()} ?: return null
                val label=continuation.groupValues[1].trim()
                if(!ScreenMap.canRequest(label))return null
                ScreenFind(prior.app,label,true)
            }else ScreenFind.parse(part)
            previous=found
            if(found!=null){
                if(listOf(found.term,found.app,found.followUp,found.alternative,found.backup).any{OpenTools.separator.containsMatchIn(it)})return null
                found
            }else{
                val label=launch.matchEntire(part)?.groupValues?.get(1)?.trim() ?: return null
                if(label.isBlank() || OpenTools.separator.containsMatchIn(label) || UiLookup.hasSensitiveOrBidi(label) ||
                    PlanSchema.hasBlockedContent(label))return null
                ScreenFind(label,"").also{previous=it}
            }
        }
    }
    fun permitted(pkg:String)=pkg.isNotBlank() && pkg !in setOf("app.vee","android","com.android.systemui","com.android.settings") &&
        !pkg.contains("permissioncontroller") && !PlanSchema.isBlockedPackage(pkg)
    fun resolve(input:List<ScreenFind>,lookup:(String)->String?):List<CrossStep>?{
        if(input.size !in 2..6)return null
        return input.map{r->
            val pkg=lookup(r.app)?.takeIf(::permitted) ?: return null
            val other=if(r.alternative.isBlank())null else lookup(r.alternative)?.takeIf{permitted(it) && it!=pkg} ?: return null
            val backup=if(r.backup.isBlank())null else lookup(r.backup) ?: return null
            CrossStep(r,pkg,other,backup).takeIf{it.validTargets()} ?: return null
        }
    }
    fun allowed(c:Context,steps:List<CrossStep>):Boolean{
        if(!TaskClock.unlocked(c) || PlanRunner.isActive() || Handoff.current!=null || ChatAccess.current?.busy()!=false)return false
        val off=SkillClock.off(c)
        if(Domain.AUTO in off || Domain.VISION in off)return false
        val excluded=c.book().excluded
        return steps.isNotEmpty() && steps.all{step->
            !RouteLearning.needsInput(step.request) && step.validTargets() && step.tools.all{ToolCatalog.available(c,it)} && (listOf(step.pkg)+step.candidates).all{
                permitted(it) && it !in excluded && c.packageManager.getLaunchIntentForPackage(it)?.component?.packageName==it
            }
        }
    }
}

class CrossReview:ComponentActivity(){
    private var active by mutableStateOf(false)
    private var started=false
    private var result by mutableStateOf("")
    private var deadline=0L
    private var steps by mutableStateOf<List<CrossStep>?>(null)
    private var scopeName=""
    override fun onResume(){
        super.onResume()
        active=TaskClock.unlocked(this)
        if(!active){finish();return}
        if(started){
            result=ScreenVisit.takeResult() ?: "رجعت قبل تأكيد النتيجة. وقفت باقي الخطة."
            ScreenVisit.cancel()
        }
    }
    override fun onPause(){active=false;super.onPause()}
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if(savedInstanceState!=null || !TaskClock.unlocked(this)){finish();return}
        val goal=intent.getStringExtra("goal").orEmpty()
        val learned=intent.getStringExtra("learned")
        setIntent(Intent())
        scopeName=currentStyle().name
        fun learnedSteps():List<CrossStep>?{
            val memory=book()
            val item=memory.items.singleOrNull{it.type==MemoryType.ROUTE && it.scope==scopeName && it.key==learned} ?: return null
            return RouteLearning.replay(memory,item,scopeName,java.time.LocalDate.now().toEpochDay())
        }
        val parsed=if(learned==null)CrossPlan.parse(goal) else null
        if(parsed==null && (learned==null || learnedSteps()==null)){finish();return}
        fun resolveSteps():List<CrossStep>?{
            if(parsed==null)return learnedSteps()
            return CrossPlan.resolve(parsed){(resolveApp(it) as? AppMatch.Exact)?.app?.pkg}
        }
        deadline=SystemClock.elapsedRealtime()+60000
        setContent { VeeTheme(accentColor=accent,themeMode=themeMode){
            if(active){
                val vc=LocalVeeColors.current
                var base by remember{mutableStateOf<List<CrossStep>?>(null)}
                var allowSuggested by remember{mutableStateOf(true)}
                LaunchedEffect(Unit){
                    if(!started){
                        val pair=withContext(Dispatchers.Default){
                            runCatching{
                                val initial=resolveSteps() ?: return@runCatching null
                                initial to RouteLearning.suggest(initial,directory(),book(),scopeName,java.time.LocalDate.now().toEpochDay())
                            }.getOrNull()
                        }
                        base=pair?.first
                        steps=pair?.second
                        if(steps==null)result="مش قادرة أحدد كل التطبيقات بدقة. راجع الأسماء والاستبعادات."
                    }
                }
                Column(Modifier.fillMaxSize().background(vc.backgroundBrush).safeDrawingPadding()
                    .verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
                    Text("خطة بين التطبيقات",color=vc.text,style=MaterialTheme.typography.headlineSmall)
                    Text(if(learned==null)goal else "خطة متعلّمة من خطوات مؤكدة. راجع التطبيقات قبل التشغيل.",color=vc.muted)
                    if(base!=null && steps!=base)TextButton(onClick={allowSuggested=!allowSuggested}){
                        Text(if(allowSuggested)"استبعدي البدائل المقترحة" else "اعرضي البدائل المقترحة")
                    }
                    val template=if(allowSuggested)steps else base
                    val answers=remember(template){mutableStateMapOf<Int,String>()}
                    val list=template?.let{RouteLearning.bind(it,answers)}
                    template?.forEachIndexed{i,s->
                        val summary=(list?.get(i) ?: s).summary().replace(RouteLearning.SLOT,"عبارة جديدة")
                        Text("${i+1} • "+summary,color=vc.text)
                        if(RouteLearning.needsInput(s.request) && result.isEmpty()){
                            OutlinedTextField(value=answers[i].orEmpty(),onValueChange={if(it.length<=60)answers[i]=it},
                                singleLine=true,label={Text("أدوّر على إيه؟ مش هحفظ النص")})
                        }
                    }
                    if(result.isNotEmpty())Text(result,color=vc.text)
                    else if(list!=null){
                        Text("هراجع ظهور كل تطبيق ونتيجة كل خطوة قبل اللي بعدها. البحث محلي بحد أقصى تمريرتين رأسي أو أفقي لكل بحث في التطبيق. الرجوع لـ Vee بيوقف الخطة.",color=vc.muted)
                        var visual by remember(list){mutableStateOf(false)}
                        var canvasIndex by remember(list,visual){mutableIntStateOf(-1)}
                        if(list.any{it.request.term.isNotBlank()})VisualConsent(visual){visual=it}
                        if(visual && WindowReader.available(this@CrossReview)){
                            list.forEachIndexed{i,step->
                                if(CanvasAction.eligible(step.request)){
                                    TextButton(onClick={canvasIndex=if(canvasIndex==i)-1 else i}){
                                        Text((if(canvasIndex==i)"✓ " else "")+"تفويض إضافي لضغطة مرسومة واحدة • خطوة "+(i+1)+" • "+step.request.term)
                                    }
                                }
                            }
                            if(canvasIndex>=0)Text("لو التبويب مش متاح كعنصر، هخصص اللقطتين للخطوة دي وأضغط على الرمز لو ثابت. هقف لو النتيجة مش مؤكدة.",color=vc.muted)
                        }
                        Button(onClick={
                            if(started)return@Button
                            if(SystemClock.elapsedRealtime()>=deadline || currentStyle().name!=scopeName ||
                                (learned!=null && learnedSteps()!=base) || !CrossPlan.allowed(this@CrossReview,list)){
                                result="راجع تفعيل الأدوات وتسهيل الاستخدام وأسماء التطبيقات أو اطلب الخطة من جديد."
                            }else{
                                started=true
                                if(!ScreenVisit.chain(this@CrossReview,list,visual,canvasIndex))result="مقدرتش أبدأ الخطة."
                            }
                        }){Text("موافقة مرة واحدة على الخطوات المعروضة")}
                    }else Text(if(template==null)"براجع التطبيقات…" else "اكتب عبارة بحث واضحة لكل خطوة من غير أرقام خاصة أو أوامر إضافية.",color=vc.text)
                    TextButton(onClick={if(started)ScreenVisit.cancel();finish()}){Text("إغلاق")}
                }
            }
        }}
    }
}
