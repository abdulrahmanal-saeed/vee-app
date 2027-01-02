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

fun Activity.reviewSearchIdea(item:MemoryItem):Boolean {
    if(!TaskClock.unlocked(this) || SkillClock.off(this).any { it==Domain.AUTO || it==Domain.VISION } ||
        item !in book().searchIdeas(currentStyle().name,java.time.LocalDate.now().toEpochDay()))return false
    val label=directory().firstOrNull { it.pkg==item.value }?.label ?: return false
    val term=item.key.substringAfter('|')
    val request=tr("دوري على $term في $label","find $term in $label")
    if(ScreenFind.parse(request)!=ScreenFind(label,term) ||
        (deviceMatch(label) as? AppMatch.Exact)?.app?.pkg!=item.value)return false
    startActivity(Intent(this,AssistantReview::class.java).putExtra("command",request)
        .putExtra("suggestedPkg",item.value).putExtra("suggestedScope",item.scope))
    return true
}

fun Activity.assistantReview(command:String):Boolean {
    if(TaskClock.unlocked(this))SearchPlan.shortLabel(command)?.let { label ->
        val idea=book().searchIdeas(currentStyle().name,java.time.LocalDate.now().toEpochDay())
            .singleOrNull { it.key.substringAfter('|')==label }
        if(idea!=null && reviewSearchIdea(idea))return true
        startActivity(Intent(this,AssistantReview::class.java).putExtra("command",command))
        return true
    }
    if(!command.startsWith("خططي ") && ScreenFind.parse(command)==null)return false
    if(TaskClock.unlocked(this))startActivity(Intent(this,AssistantReview::class.java).putExtra("command",command))
    return true
}

object ScreenProposal {
    // Accept only a single named app and a linear plan. Rebuild the action from user words.
    fun checked(plan:StructuredPlan,text:String,hints:List<AppHint>):ScreenFind? {
        if(plan.version!=PlanSchema.VERSION || plan.risk!=PlanRisk.SAFE || plan.steps.size !in 1..3 ||
            PlanSchema.hasBlockedContent(text) || PlanSchema.hasSensitiveData(text))return null
        val pkg=plan.steps.first().appHint
        val app=hints.singleOrNull { it.pkg==pkg } ?: return null
        val words=" "+Spoken.normalized(text)+" "
        fun mentioned(s:String)=(" "+Spoken.normalized(s)+" ") in words
        if(!mentioned(app.label) || PlanSchema.isBlockedPackage(pkg))return null
        plan.steps.forEachIndexed { i,s ->
            val deps=if(i==0)emptyList() else listOf(plan.steps[i-1].id)
            if(s.appHint!=pkg || s.risk!=PlanRisk.SAFE || s.dependsOn!=deps)return null
        }
        val actions=plan.steps.drop(if(plan.steps.first().op==PlanOp.APP_OPEN)1 else 0)
        if(actions.isEmpty() || actions.size>2)return null
        val tab=actions.first().takeIf { it.op==PlanOp.UI_TAP_NAV }
        fun exact(s:PlanStep,key:String):String? {
            if(s.params.keys!=setOf(key))return null
            val value=s.params[key] as? String ?: return null
            return value.takeIf { it.length in 2..60 && Spoken.normalized(it).length>=2 &&
                mentioned(it) && !UiLookup.hasSensitiveOrBidi(it) && !PlanSchema.hasBlockedContent(it) }
        }
        val label=if(tab==null)"" else exact(tab,"label")?.takeIf { TabNavigation.key(it)!=null } ?: return null
        if(actions.size==2 && tab==null)return null
        return when(actions.last().op){
            PlanOp.UI_TAP_NAV -> if(actions.size==1)ScreenFind(app.label,label,true) else null
            PlanOp.UI_SEARCH -> {
                val term=exact(actions.last(),"query") ?: return null
                if(tab==null)ScreenFind(app.label,term) else ScreenFind(app.label,label,true,followUp=term)
            }
            PlanOp.UI_SCROLL -> {
                val p=actions.last().params
                if(p.keys!=setOf("direction"))return null
                val up=listOf("up","لفوق","اطلعي").any(::mentioned)
                val down=listOf("down","لتحت","انزلي").any(::mentioned)
                if(up==down)return null
                val dir=if(up)"up" else "down"
                if(p["direction"]!=dir)return null
                ScreenFind(app.label,label,tab!=null,dir)
            }
            else -> null
        }
    }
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
    private var suggestedPkg:String?=null
    private var suggestedScope:String?=null
    private fun ideaValid(pkg:String,term:String):Boolean {
        if(suggestedPkg==null)return true
        return suggestedPkg==pkg && suggestedScope==currentStyle().name && Domain.AUTO !in SkillClock.off(this) &&
            book().searchIdeas(currentStyle().name,java.time.LocalDate.now().toEpochDay()).any {
                it.value==pkg && it.key.substringAfter('|')==term
            }
    }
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
        suggestedPkg=intent.getStringExtra("suggestedPkg")
        suggestedScope=intent.getStringExtra("suggestedScope")
        setIntent(Intent())
        setContent { VeeTheme(accentColor=accent,themeMode=themeMode){ if(active) Panel(command) } }
    }

    @Composable private fun Panel(command:String){
        val vc=LocalVeeColors.current
        val scope=rememberCoroutineScope()
        var message by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        val goal=command.removePrefix("خططي ").trim()
        val guide=remember { GuideStore.match(this@AssistantReview,goal) }
        var include by remember { mutableStateOf(false) }
        val prompt=if(include && guide!=null)goal+"\nOptional guidance only. Preserve the user goal and named apps.\n"+guide.guide.markdown else goal
        var plan by remember { mutableStateOf<StructuredPlan?>(null) }
        var proposal by remember { mutableStateOf<ScreenFind?>(null) }
        var proposedPkg by remember { mutableStateOf<String?>(null) }
        val short=remember { SearchPlan.shortLabel(command) }
        val options=remember(short) { if(short==null) emptyList() else SearchPlan.options(short,directory(),book()) }
        var chosen by remember {
            val known=if(short==null || Domain.AUTO in SkillClock.off(this@AssistantReview))false
                else book().searchHistory(currentStyle().name,java.time.LocalDate.now().toEpochDay())
                    .any { it.key.substringAfter('|')==short }
            mutableStateOf(if(known)null else short?.let { SearchPlan.preferred(it,options) })
        }
        var filter by remember { mutableStateOf("") }
        val find=if(short!=null)chosen?.let { ScreenFind(it.label,short) }
            else proposal ?: remember { ScreenFind.parse(command) }
        val until=remember(plan){ SystemClock.elapsedRealtime()+30000 }
        LaunchedEffect(until){ delay((until-SystemClock.elapsedRealtime()).coerceAtLeast(0));finish() }
        fun ready()=(!include || GuideStore.match(this,goal)==guide) && active && !isFinishing && TaskClock.unlocked(this) && !PlanRunner.isActive() &&
            SystemClock.elapsedRealtime()<until && Handoff.current==null && ChatAccess.current?.busy()==false
        Column(Modifier.fillMaxSize().background(vc.backgroundBrush).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
            Text(if(find==null)tr("مراجعة خطة التطبيقات", "Review app plan") else if(find.navigate && find.direction.isNotEmpty())tr("اختيار تبويب وتمرير","Select a tab and scroll") else if(find.direction.isNotEmpty())tr("تمرير مرة واحدة","Scroll once") else if(find.navigate)tr("اختيار تبويب", "Pick a tab") else tr("بحث محلي على الشاشة", "On-screen search on the phone"),style=MaterialTheme.typography.headlineSmall,color=vc.text)
            Text(command,color=vc.text)
            if(guide!=null && plan==null && proposal==null){
                Text("مهارة مناسبة • "+guide.guide.name+" • "+guide.guide.description,color=vc.text)
                var expanded by remember{mutableStateOf(false)}
                TextButton(onClick={expanded=!expanded}){Text(if(expanded)"إخفاء التعليمات" else "مراجعة التعليمات")}
                if(expanded)Text(guide.guide.markdown,color=vc.text)
                if(guide.pkg.isNotBlank()){
                    Text(guide.pkg,color=vc.muted)
                    if(find==null && GuideStore.learned(this@AssistantReview,guide)!=null){
                        Button(onClick={
                            val item=GuideStore.learned(this@AssistantReview,guide)
                            if(item==null || GuideStore.match(this@AssistantReview,goal)!=guide)return@Button
                            if(item.type==MemoryType.SEARCH)reviewSearchIdea(item)
                            else{
                                val label=directory().singleOrNull{it.pkg==item.value}?.label ?: return@Button
                                val request=item.tabRequest()!!.copy(app=label)
                                val suffix=if(request.direction.isEmpty())"" else " then scroll "+request.direction
                                val cmd="open "+label+" and select "+request.term+suffix
                                if(ScreenFind.parse(cmd)==request && (deviceMatch(label) as? AppMatch.Exact)?.app?.pkg==item.value)
                                    assistantReview(cmd)
                            }
                        }){Text("راجعي الخطوات اللي اتعلمتيها")}
                    }
                }
                for(id in guide.guide.tools)if(id in ExtraRequests.labels)
                    TextButton(enabled=!busy,onClick={
                        if(GuideStore.match(this@AssistantReview,goal)==guide)extraTool(id)
                    }){Text("مراجعة محلية • "+ExtraRequests.labels[id])}
            }
            if(proposal!=null && find!=null){
                if(!find.navigate && find.direction.isEmpty())Text(tr("بحث عن ","Find ")+find.term,color=vc.text)
                if(!find.navigate && find.direction.isNotEmpty())Text(if(find.direction=="up")tr("لفوق","Up") else tr("لتحت","Down"),color=vc.text)
            }
            if(outcome.isNotBlank()){
                Text(outcome,color=vc.text)
                Button(onClick={finish()}){Text(tr("تمام","Done"))}
                return@Column
            }
            if(short!=null && chosen==null){
                Text(tr("أدور في أنهي تطبيق؟","Which app should I check?"),color=vc.text)
                OutlinedTextField(value=filter,onValueChange={ filter=it.take(50) },singleLine=true,
                    label={ Text(tr("اسم التطبيق","App name")) },modifier=Modifier.fillMaxWidth())
                val matches=options.filter { Spoken.normalized(it.label).contains(Spoken.normalized(filter)) ||
                    it.pkg.contains(filter,true) }
                if(matches.isEmpty())Text(tr("مفيش تطبيق مطابق متاح","No available app matches"),color=vc.muted)
                matches.take(8).forEach { app ->
                    TextButton(onClick={ chosen=app }){
                        Text(app.label+" • "+app.pkg)
                    }
                }
                if(matches.size>8)Text(tr("اكتب جزء من الاسم عشان تقلل الاختيارات","Type part of the name to narrow the list"),color=vc.muted)
            }else if(find!=null){
                val target=remember(find,chosen) { chosen ?: (deviceMatch(find.app) as? AppMatch.Exact)?.app }
                if(short!=null){
                    Text(tr("بحث عن ","Find ")+short+" • "+chosen?.pkg.orEmpty(),color=vc.muted)
                    TextButton(onClick={chosen=null}){Text(tr("اختار تطبيق تاني","Choose another app"))}
                }
                if(suggestedPkg!=null)Text(tr("اقترحت التطبيق ده عشان البحث نجح فيه في ٣ أيام مختلفة على الأقل.","Suggested after successful searches on at least three different days."),color=vc.muted)
                if(target!=null && proposal==null && Domain.AUTO !in SkillClock.off(this@AssistantReview) &&
                    Domain.VISION !in SkillClock.off(this@AssistantReview)){
                    val memory=book()
                    val idea=remember(memory,find,target){
                        RouteLearning.continuation(memory,currentStyle().name,java.time.LocalDate.now().toEpochDay(),target.pkg,find)
                    }
                    if(idea!=null)TextButton(onClick={
                        if(ready()){
                            startActivity(Intent(this@AssistantReview,CrossReview::class.java).putExtra("learned",idea.key))
                            finish()
                        }
                    }){Text("دي أول خطوة في خطة اتكررت قبل كده. تحب تراجع باقي الخطوات؟")}
                }
                val explicit=remember(find){find.alternative.takeIf{it.isNotBlank()}?.let{(deviceMatch(it) as? AppMatch.Exact)?.app}}
                val explicitBackup=remember(find){find.backup.takeIf{it.isNotBlank()}?.let{(deviceMatch(it) as? AppMatch.Exact)?.app}}
                fun recommendations(primary:String)=if(find.alternative.isBlank() && !find.navigate && find.direction.isBlank() &&
                    proposal==null && Domain.AUTO !in SkillClock.off(this@AssistantReview))
                    SearchPlan.alternatives(find.term,primary,directory(),book(),currentStyle().name,java.time.LocalDate.now().toEpochDay())
                    else emptyList()
                val auto=remember(find,target){target?.let{recommendations(it.pkg)}.orEmpty()}
                var omitted by remember(find,target){mutableStateOf(emptySet<String>())}
                val others=if(find.alternative.isNotEmpty())listOfNotNull(explicit,explicitBackup) else auto.filterNot{it.pkg in omitted}
                if(target==null || (proposedPkg!=null && target.pkg!=proposedPkg) ||
                    (find.alternative.isNotEmpty() && explicit==null) || (find.backup.isNotEmpty() && explicitBackup==null) ||
                    !SearchTrail.valid(target.pkg,others.map{it.pkg}))Text(tr("راجع اسم التطبيق والاستثناءات", "Check the app name and exclusions"),color=vc.text)
                else {
                    Text(if(!find.navigate && find.direction.isNotEmpty())target.label+tr(" • هحرّك قائمة واحدة بس، من غير ضغط على أي عنصر"," • I'll scroll one list once without tapping an item")
                        else if(find.navigate)tr("هفتح ", "I'll open ")+target.label+tr(" وأختار تبويب ", " and pick the tab ")+find.term+tr(" مرة واحدة لو لقيته بوضوح. هراجع الاختيار محليًا خلال ١٢ ثانية.", " once if I find it clearly. I'll check the choice on the phone within 12 seconds.") else tr("هفتح ", "I'll open ")+target.label+tr(" وأدوّر على النص الظاهر محليًا لمدة ١٢ ثانية، بحد أقصى تمريرتين رأسي أو أفقي. مش هضغط على أي نتيجة.", " and look for the visible text on the phone for 12 seconds, at most two vertical or horizontal scrolls. I won't tap any result."),color=vc.text)
                    auto.forEach{candidate->
                        val on=candidate.pkg !in omitted
                        TextButton(onClick={omitted=if(on)omitted+candidate.pkg else omitted-candidate.pkg}){
                            Text((if(on)"✓ بديل تلقائي • " else "فعّل البديل • ")+candidate.label+" • "+candidate.pkg)
                        }
                    }
                    if(others.isNotEmpty())Text("لو ملقتش المطلوب هجرّب "+others.joinToString(" ثم "){it.label+" ("+it.pkg+")"}+
                        ". المهلة ١٢ ثانية للبحث كله وتمريرتين بالكتير لكل تطبيق.",color=vc.muted)
                    if(find.navigate && find.direction.isNotEmpty())Text(
                        if(find.direction=="down")tr("بعد التأكد هنزل لتحت مرة واحدة.","After verification, I’ll scroll down once.")
                        else tr("بعد التأكد هطلع لفوق مرة واحدة.","After verification, I’ll scroll up once."),color=vc.muted)
                    if(find.followUp.isNotBlank())Text(
                        tr("بعد التأكد هدور على «"+find.followUp+"» محليًا بتمريرتين بالكتير من غير الضغط على النتائج.",
                            "After verification, I’ll look for “"+find.followUp+"” locally with up to two scrolls and no result taps."),color=vc.muted)
                    var visual by remember(find,target,others){mutableStateOf(false)}
                    if(find.direction.isBlank() || find.navigate)VisualConsent(visual){visual=it}
                    Button(onClick={
                        val matches=if(short==null)(deviceMatch(find.app) as? AppMatch.Exact)?.app?.pkg==target.pkg
                            else directory().any { it.pkg==target.pkg && it.label==target.label }
                        if(ready() && matches && ideaValid(target.pkg,find.term) &&
                            (if(explicit!=null)(deviceMatch(find.alternative) as? AppMatch.Exact)?.app==explicit &&
                                (explicitBackup==null || (deviceMatch(find.backup) as? AppMatch.Exact)?.app==explicitBackup)
                            else others.isEmpty() || recommendations(target.pkg).filterNot{it.pkg in omitted}==others) &&
                            ScreenVisit.begin(this@AssistantReview,target.pkg,find.term,find.navigate,find.direction,find.followUp,
                                others.firstOrNull()?.pkg,visual,others.getOrNull(1)?.pkg))searching=true
                        else message=tr("اتأكد من تفعيل تسهيل الاستخدام والرؤية وإن مفيش طلب تاني شغّال", "Check that accessibility and vision are on and no other request is running")
                    }){Text(if(find.navigate && find.direction.isNotEmpty())tr("اختاري ومرّري مرة","Select and scroll once") else if(find.direction.isNotEmpty())tr("مرّري مرة واحدة","Scroll once") else if(find.navigate)tr("اختاري التبويب مرة واحدة", "Pick the tab once") else tr("السماح بالبحث مرة واحدة", "Allow the search once"))}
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
                if(current==null && !busy)SelectTools(text)
                if(current==null && !busy){
                    val forms=remember(text){PlanAccess.forms(text)}
                    if(forms.isNotEmpty()){
                        Text("خطة محلية • راجع كل خطوة بنفسك وارجع هنا بعد التنفيذ",color=vc.text)
                        forms.forEachIndexed{index,id->
                            Button(enabled=ToolCatalog.available(this@AssistantReview,id),onClick={extraTool(id)}){
                                Text("${index+1} • "+ExtraRequests.labels[id])
                            }
                        }
                        return@Column
                    }
                }
                if(hints.isEmpty() || PlanSchema.hasSensitiveData(text) || PlanSchema.hasBlockedContent(text))
                    Text(tr("اكتب طلب فتح بأسماء التطبيقات زي ما هي على الموبايل ومن غير بيانات خاصة.", "Write an open request with app names as they are on the phone and no private data."),color=vc.text)
                else if(current==null){
                    Text(tr("لو وافقت، هبعت الطلب لخادم Vee وOpenAI مع أسماء وحزم التطبيقات دي بس، ضمن سقف الاستخدام. مفيش صور أو أسماء بديلة.", "If you approve, I'll send the request to Vee's server and OpenAI with only these app names and packages, within the usage cap. No pictures or other names."),color=vc.muted)
                    if(guide!=null && guide.pkg.isEmpty() && "launch_app" in guide.guide.tools){
                        TextButton(enabled=!busy,onClick={include=!include}){Text(if(include)"إلغاء إرفاق المهارة" else "إرفاق تعليمات المهارة بالطلب السحابي ده")}
                        if(include)Text("النص اللي هيتبعت بعد الموافقة\n"+prompt,color=vc.text)
                    }
                    Text(hints.joinToString("\n"){it.label+" • "+it.pkg},color=vc.text)
                    Button(enabled=!busy,onClick={
                        if(!ready() || !Cloud.enabled(this@AssistantReview)){message=tr("راجع الربط السحابي وتسهيل الاستخدام أو استخدم الفتح المباشر", "Check the cloud link and accessibility, or open directly");return@Button}
                        busy=true
                        scope.launch {
                            val result=withContext(Dispatchers.IO){Cloud.requestPlan(this@AssistantReview,prompt,true,hints)}
                            if(!ready())return@launch
                            busy=false
                            if(include && guide!=null && result.plan!=null && !GuideStore.permits(guide,result.plan.steps)){
                                message="الخطة خرجت عن أدوات المهارة";return@launch
                            }
                            plan=result.plan?.let { LaunchReview.checked(it,hints.map{a->a.pkg}.toSet()) }
                            if(plan==null && result.plan!=null){
                                proposal=ScreenProposal.checked(result.plan,text,hints)
                                if(proposal!=null)proposedPkg=result.plan.steps.first().appHint
                            }
                            message=if(plan!=null || proposal!=null)"" else if(result.plan==null) result.message else tr("الخطة فيها عمليات غير مدعومة هنا. مفيش خطوة اتنفّذت.", "The plan has actions not supported here. No step ran.")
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
