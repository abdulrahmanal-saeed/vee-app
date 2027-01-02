package app.vee

import android.content.*
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

enum class ToolOutcome { VERIFIED, REVIEW, FAILED }
object Evidence {
    val writes=setOf("memo_create","memo_update","memo_mark_done","memo_delete","workflow_save","workflow_delete",
        "travel_plan_append_days","travel_plan_create","travel_plan_update")
    fun snapshot(c:Context,id:String):String?=when(id){
        "memo_create","memo_update","memo_mark_done","memo_delete"->c.prefs.getString("memos","[]")
        "workflow_save","workflow_delete"->AutomationStore.list(c).toString()
        "travel_plan_append_days","travel_plan_create","travel_plan_update"->c.prefs.getString("travelPlans","{}")
        else->null
    }
    fun classify(id:String,mood:Mood,handed:Boolean,changed:Boolean):ToolOutcome=when{
        mood==Mood.Confused || mood==Mood.Thinking->ToolOutcome.FAILED
        handed->ToolOutcome.REVIEW
        id in OpenTools.reads || (id in writes && changed)->ToolOutcome.VERIFIED
        else->ToolOutcome.REVIEW
    }
}

fun Context.observeSuccess(id:String){
    if(id !in MemoryBook.learnableTools || !TaskClock.unlocked(this) || !ToolCatalog.available(this,id) ||
        Domain.AUTO in SkillClock.off(this) || !book().canLearn(packageName))return
    runCatching{changeBook{it.verifiedTool(id,currentStyle().name,java.time.LocalDate.now().toEpochDay())}}
}

class OpenExecution:ComponentActivity(){
    private var preview by mutableStateOf<android.graphics.Bitmap?>(null)
    private var foreground by mutableStateOf(false)
    private var cursor by mutableIntStateOf(0)
    private var waiting by mutableStateOf(false)
    private var stopped by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var armed by mutableStateOf(false)
    private var armedUntil=0L
    @Volatile private var epoch=0
    private var deadline=0L
    private val grants=mutableMapOf<String,Long>()
    private val results=mutableStateListOf<String>()
    private lateinit var styleName:String
    private var goal by mutableStateOf("")
    private var invalid by mutableStateOf(false)
    private var calls by mutableStateOf<List<BoundTool>>(emptyList())
    private fun now()=SystemClock.elapsedRealtime()
    private fun ready()=foreground && !isFinishing && !isDestroyed && !stopped && now()<deadline &&
        TaskClock.unlocked(this) && currentStyle().name==styleName && !PlanRunner.isActive() && Handoff.current==null &&
        calls.drop(cursor).all{ToolCatalog.available(this,it.id)}
    override fun onResume(){
        super.onResume()
        foreground=TaskClock.unlocked(this)
        if(!foreground)finish()
        else if(waiting && ready()){
            val call=calls.getOrNull(cursor)
            if(call!=null && call.id in RadioEvidence.tools && RadioEvidence.matches(this,call)){
                results.add("اتأكدت إن حالة الاتصال مطابقة للطلب")
                observeSuccess(call.id)
                completed()
                waiting=false
            }
        }
    }
    override fun onPause(){
        foreground=false
        preview=null
        epoch++
        grants.clear()
        armed=false
        if(busy && !waiting)stopped=true
        super.onPause()
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if(state!=null || !TaskClock.unlocked(this)){finish();return}
        goal=intent.getStringExtra("goal").orEmpty().trim()
        setIntent(Intent())
        styleName=currentStyle().name
        deadline=now()+180000
        calls=runCatching{OpenTools.bindAll(this,goal)}.getOrNull().orEmpty()
        setContent { VeeTheme(accentColor=accent,themeMode=themeMode){if(foreground)Panel()} }
    }
    private fun completed(){
        cursor++
        if(cursor==calls.size && calls.size>1 && ready() && Domain.AUTO !in SkillClock.off(this) &&
            calls.all{ToolCatalog.available(this,it.id)}){
            runCatching{ changeBook{it.verifiedChain(calls.map{call->call.id},styleName,java.time.LocalDate.now().toEpochDay())} }
        }
    }
    private fun gate(call:BoundTool)=ToolGate.decide(call.tool,ToolCatalog.available(this,call.id),
        ToolCatalog.policyFor(this,call.tool),grants[call.id] ?: 0,now())

    private suspend fun advance(approved:Boolean){
        if(busy || !ready())return
        busy=true
        val session=epoch
        var permit=approved
        try{
            while(cursor<calls.size && session==epoch && ready()){
                val call=calls[cursor]
                val decision=gate(call)
                if(decision==Gate.STOP){stopped=true;break}
                val manual=call.id in WebRead.ids || call.id in ReviewedMedia.ids || call.id in ReviewedWrite.ids || call.action==null || call.handoff || call.tool.domain==ToolDomain.SCREEN
                if(!permit && (manual || decision==Gate.ASK))break
                if(permit && call.tool.risk!=ToolRisk.DESTRUCTIVE && ToolCatalog.policyFor(this,call.tool)==ToolPolicy.ASK_ONCE)
                    grants[call.id]=now()+60000
                permit=false
                armed=false
                if(call.id in WebRead.ids){
                    val data=withContext(Dispatchers.IO){
                        runCatching{WebRead.read(call.id,call.command.substringAfter(':').trim()){epoch==session && ready()}}
                    }
                    if(epoch!=session || !ready()){stopped=true;break}
                    if(data.isFailure){
                        results.add("تعذّرت القراءة. ممكن الموقع محتاج متصفح أو تحويل أو مش بيرجع نص متاح. ما كملتش الخطوات.")
                        stopped=true
                        break
                    }
                    results.add(data.getOrThrow())
                    observeSuccess(call.id)
                    completed()
                    yield()
                    continue
                }
                if(call.id in ReviewedMedia.ids){
                    preview=null
                    val bitmap=withContext(Dispatchers.IO){
                        ReviewedMedia.load(this@OpenExecution,call.id,call.command.substringAfter(':',"").trim())
                    }
                    if(epoch!=session || !ready() || !allowedSource(Source.GALLERY)){
                        bitmap.recycle()
                        stopped=true
                        break
                    }
                    preview=bitmap
                    results.add(call.tool.nameAr+" • حمّلت الصورة للمعاينة داخل Vee")
                    observeSuccess(call.id)
                    completed()
                    yield()
                    continue
                }
                val run=call.action
                if(run==null){
                    waiting=true
                    val reply=extraTool(call.id)
                    if(reply.mood==Mood.Confused){waiting=false;stopped=true}
                    results.add(reply.text)
                    break
                }
                if(call.id in RadioEvidence.tools && RadioEvidence.matches(this,call)){
                    results.add(call.tool.nameAr+" • الحالة المطلوبة موجودة بالفعل")
                    observeSuccess(call.id)
                    completed()
                    continue
                }
                val before=Evidence.snapshot(this,call.id)
                val reply=if(call.id in ReviewedWrite.ids){
                    withContext(Dispatchers.IO){
                        Reply(ReviewedWrite.execute(this@OpenExecution,call.id,call.command.substringAfter(':').trim()){
                            session==epoch && ready()
                        },Mood.Idle)
                    }
                }else if(call.id in OpenTools.reads || call.id.startsWith("travel_plan_"))
                    withContext(Dispatchers.IO){
                        check(session==epoch && ready())
                        run()
                    } else run()
                if(!foreground || epoch!=session){stopped=true;break}
                if(!ready()){stopped=true;break}
                results.add(call.tool.nameAr+" • "+reply.text.take(2400))
                when(if(call.id in ReviewedWrite.ids)ToolOutcome.VERIFIED else Evidence.classify(call.id,reply.mood,call.handoff,before!=Evidence.snapshot(this,call.id))){
                    ToolOutcome.FAILED->{stopped=true;break}
                    ToolOutcome.REVIEW->{waiting=true;break}
                    ToolOutcome.VERIFIED->{observeSuccess(call.id);completed()}
                }
                yield()
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){results.add("مقدرتش أتأكد من النتيجة. وقفت من غير إعادة.");stopped=true}
        finally{busy=false}
    }
    @Composable private fun Panel(){
        val vc=LocalVeeColors.current
        val scope=rememberCoroutineScope()
        LaunchedEffect(Unit){delay((deadline-now()).coerceAtLeast(0));finish()}
        Column(Modifier.fillMaxSize().background(vc.backgroundBrush).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text("خطة الأدوات",color=vc.text,style=MaterialTheme.typography.headlineMedium)
            Text(goal,color=vc.muted)
            calls.forEachIndexed{i,call->
                Text("${i+1} • "+call.tool.nameAr+" • "+when{
                    i<cursor->"تمت المراجعة"
                    !ToolCatalog.available(this@OpenExecution,call.id)->"مقفولة"
                    call.id=="web_fetch"->"طلب HTTPS مباشر للرابط المعروض، من غير متابعة تحويلات"
                    call.id=="web_search"->"هشارك عبارة البحث مع DuckDuckGo وأعرض عناوين النتائج"
                    call.id in RadioEvidence.tools->"هراجع الحالة قبل فتح الإعدادات وبعد الرجوع لو القراءة متاحة"
                    call.id in ReviewedMedia.ids->"معاينة محلية بعد الموافقة"
                    call.id==ContactInsert.ID->ContactInsert.warning
                    call.id in ReviewedWrite.ids->"تقويم محلي • تأكيد قبل الكتابة"
                    call.action==null || call.handoff->"تسليم للمراجعة"
                    gate(call)==Gate.ASK->"بموافقتك"
                    else->"تلقائي"
                },color=vc.text)
            }
            results.forEach{Text(it,color=vc.text)}
            preview?.let{image->
                Image(image.asImageBitmap(),"معاينة الصورة",Modifier.fillMaxWidth().heightIn(max=460.dp))
                TextButton(onClick={preview=null}){Text("إخفاء الصورة")}
            }
            when{
                calls.isEmpty()->{
                    Text("في خطوة مش واضحة أو محتاجة تفاصيل. ما بدأتش التنفيذ. افصل الخطوات بكلمة وبعدين.",color=vc.text)
                    ToolEditor(goal){newGoal->
                        if(ready()){
                            goal=newGoal
                            calls=runCatching{OpenTools.bindAll(this@OpenExecution,goal)}.getOrNull().orEmpty()
                            invalid=calls.isEmpty()
                        }
                    }
                    if(invalid)Text("راجع كل المعاملات. الحد ٨ خطوات.",color=vc.text)
                    SelectTools(goal)
                }
                stopped || !ready()->Text("الخطة وقفت. راجع آخر نتيجة والصلاحيات.",color=vc.text)
                cursor==calls.size->Text("وصلنا لآخر الخطة",color=vc.text)
                waiting->{
                    val radio=calls[cursor].id in RadioEvidence.tools
                    Text(if(radio)"لسه ما اتأكدتش من حالة الاتصال. تقدر تعيد الفحص من غير ما أكرر التنفيذ." else "النتيجة محتاجة تأكيد منك. لو الخطوة ما تمتش اقفل الخطة.",color=vc.text)
                    Text(calls[cursor].tool.nameAr,color=vc.text)
                    Button(enabled=!busy,onClick={
                        if(ready() && waiting && !busy && calls.getOrNull(cursor)!=null){
                            if(radio && !RadioEvidence.matches(this@OpenExecution,calls[cursor],approved=true)){
                                if(results.lastOrNull()!="الحالة مختلفة أو القراءة غير متاحة")results.add("الحالة مختلفة أو القراءة غير متاحة")
                                return@Button
                            }
                            observeSuccess(calls[cursor].id)
                            completed();waiting=false
                            scope.launch(start=CoroutineStart.UNDISPATCHED){advance(false)}
                        }
                    }){Text(if(radio)"راجعي الحالة وكمّلي" else "اتأكدت إنها تمّت • كمّلي")}
                }
                else->{
                    val call=calls[cursor]
                    Text(call.command,color=vc.text)
                    Text("هكمّل الخطوات المسموحة تلقائيًا لحد ما أحتاجك أو النتيجة تبقى غير مؤكدة.",color=vc.muted)
                    if(armed)LaunchedEffect(cursor){delay(30000);armed=false}
                    Button(enabled=!busy,onClick={
                        if(!busy && ready() && calls.getOrNull(cursor)==call){
                            if((call.tool.risk==ToolRisk.DESTRUCTIVE || call.id in ReviewedWrite.ids) && (!armed || now()>=armedUntil)){armed=true;armedUntil=now()+30000}
                            else scope.launch(start=CoroutineStart.UNDISPATCHED){advance(true)}
                        }
                    }){Text(if(armed)"تأكيد نهائي • "+call.tool.nameAr else "نفّذي • "+call.tool.nameAr)}
                }
            }
            TextButton(onClick={stopped=true;finish()}){Text(if(cursor==calls.size)"إغلاق" else "وقّفي الخطة")}
        }
    }
}
