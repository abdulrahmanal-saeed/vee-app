package app.vee

import android.content.*
import android.net.Uri
import android.os.Bundle
import android.provider.Settings

import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.*
import androidx.lifecycle.repeatOnLifecycle
import java.util.Calendar

class Main:ComponentActivity(){
    companion object { var foreground=false; private set }
    val pickDocument=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){result->
        val uri=result.data?.data
        val status=when {
            result.resultCode!=RESULT_OK || uri==null -> "اتلغى الاختيار"
            uri.scheme!="content" -> "ملف غير مدعوم"
            else -> try{
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                "طلبت عرض الملف"
            }catch(_:ActivityNotFoundException){"مفيش قارئ PDF"}catch(_:SecurityException){"النظام رفض عرض الملف"}
        }
        recordAction("PDF",status)
        android.widget.Toast.makeText(this,status,android.widget.Toast.LENGTH_SHORT).show()
    }
    private var tasksOpen by mutableIntStateOf(0)
    private var floating by mutableStateOf(false)
    private var ask by mutableIntStateOf(0)
    private val understanding=Understanding()
    private var pending=false
    private var assistRequested=false
    private var style by mutableStateOf(Style.HOME)
    private var motion by mutableFloatStateOf(1f)
    private fun updateStyle(){
        style=currentStyle()
        motion=prefs.getFloat("motion",1f)*style.motion
        Bubble.running?.refreshStyle()
    }
    private val voice by lazy { Voice(this) }
    override fun dispatchTouchEvent(event:android.view.MotionEvent):Boolean{
        if(event.actionMasked==android.view.MotionEvent.ACTION_DOWN) Bubble.running?.look(event.rawX,event.rawY)
        return super.dispatchTouchEvent(event)
    }
    override fun onStop(){
        understanding.clear()
        voice.stop()
        foreground=false
        Bubble.running?.keyboardHeight(0)
        super.onStop()
    }
    override fun onDestroy(){
        WakeService.paused=false
        voice.close()
        super.onDestroy()
    }
    private fun toggle(on:Boolean){
        if(on && !Settings.canDrawOverlays(this)){
            pending=true
            try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName"))) }
            catch (_:ActivityNotFoundException){ pending=false }
            return
        }
        floating=on
        prefs.edit().putBoolean("float",on).apply()
        val service=Intent(this,Bubble::class.java)
        if(on) startForegroundService(service) else { setWake(false);stopService(service) }
    }
    override fun onResume(){
        super.onResume()
        foreground=true
        TaskClock.tick(this)
        updateStyle()
        if(pending || prefs.getBoolean("float",false)) toggle(Settings.canDrawOverlays(this))
        else floating=false
        pending=false
        if(floating && prefs.getBoolean("wake",false)) setWake(true)
        if(assistRequested){
            // External ASSIST intents only reveal the input UI. Audio needs an in-app action.
            assistRequested=false
            ask++
        }
    }
    override fun onNewIntent(intent:Intent){
        super.onNewIntent(intent)
        if(intent.action=="app.vee.ask") ask++
        if(intent.action=="app.vee.tasks") tasksOpen++
        if(intent.action==Intent.ACTION_ASSIST) assistRequested=true
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        voice.start()
        enableEdgeToEdge(statusBarStyle=androidx.activity.SystemBarStyle.light(0,0))
        if(intent.action=="app.vee.ask") ask++
        if(intent.action=="app.vee.tasks") tasksOpen++
        if(intent.action==Intent.ACTION_ASSIST) assistRequested=true
        setContent {
            val density=LocalDensity.current
            val imeHeight=(WindowInsets.ime.getBottom(density)-WindowInsets.navigationBars.getBottom(density)).coerceAtLeast(0)
            LaunchedEffect(imeHeight){ delay(90); Bubble.running?.keyboardHeight(imeHeight) }
            var color by remember { mutableIntStateOf(accent) }
            val tone=Color(color)
            val ink=if(color==themes.first()) Color(0xff30294f) else lerp(tone,Color.Black,if(tone.luminance()>.5f) .68f else .48f)
            val base=if(color==themes.first()) Color(0xffeae4ff) else lerp(Color.White,tone,.16f)
            MaterialTheme(colorScheme=lightColorScheme(primary=ink,secondary=tone,onSurface=ink,surface=Color.White)){
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl,LocalContentColor provides ink){
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xfffff9f2),base)))
                        .safeDrawingPadding().imePadding().padding(horizontal=20.dp)){
                        Screen(tone,ink){ color=it; prefs.edit().putInt("accent",it).apply(); if(floating) toggle(true) }
                    }
                }
            }
        }
    }

    @Composable fun Screen(tone:Color,ink:Color,choose:(Int)->Unit){
        var page by rememberSaveable { mutableStateOf("home") }
        var name by remember { mutableStateOf(prefs.getString("displayName","Vee") ?: "Vee") }
        val lifecycle=this@Main.lifecycle
        LaunchedEffect(lifecycle){
            lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED){
                while(isActive){ updateStyle(); delay(15000) }
            }
        }
        var input by remember { mutableStateOf("") }
        var reply by remember { mutableStateOf("") }
        var mood by remember { mutableStateOf(Mood.Idle) }
        val interacting=mood==Mood.Thinking || mood==Mood.Listening || voice.speaking
        LaunchedEffect(interacting) { Bubble.running?.engaged(interacting) }
        DisposableEffect(Unit){ onDispose { Bubble.running?.engaged(false) } }
        var preview by remember { mutableStateOf(Mood.Listening) }
        var vee by remember { mutableStateOf<Vee3DView?>(null) }
        var audible by remember { mutableStateOf(prefs.getBoolean("voice",true)) }
        var saved by remember { mutableStateOf(notes()) }
        var job by remember { mutableStateOf<Job?>(null) }
        val scope=rememberCoroutineScope()
        val focus=LocalFocusManager.current
        val request=remember { FocusRequester() }
        val prompt=if(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)<12) "صباح الخير" else "مساء الخير"
        fun react(m:Mood,message:String){
            job?.cancel()
            mood=m
            reply=message
            job=scope.launch { delay(3800); mood=Mood.Idle }
        }
        LaunchedEffect(reply){
            delay(30000)
            if(understanding.expire(android.os.SystemClock.elapsedRealtime())){
                reply="انتهت المهلة واتلغى الطلب"
                mood=Mood.Idle
            }
        }
        var typedPlan by remember { mutableStateOf<CloudPlan?>(null) }
        val plan=WakeService.review ?: typedPlan
        val timeout=Handoff.expired
        LaunchedEffect(timeout){if(timeout!=null){voice.stop();react(Mood.Idle,"انتهت المهلة واتلغى الطلب")}}
        val ticket=Handoff.current
        if(ticket!=null)key(ticket){
            ActionReview(this@Main,ticket){result->react(Mood.Wink,result)}
        }
        val secure=page=="tasks" || ticket!=null || page=="actions" || page=="memory" || page=="intelligence" || plan!=null || Cloud.enabled(this@Main)
        SideEffect {
            val flag=android.view.WindowManager.LayoutParams.FLAG_SECURE
            if((window.attributes.flags and flag!=0)!=secure){
                if(secure)window.addFlags(flag) else window.clearFlags(flag)
            }
        }
        if(plan!=null){
            fun decide(yes:Boolean){
                if(WakeService.review===plan){
                    WakeService.current?.approve(plan,yes)
                    return
                }
                if(typedPlan!==plan)return
                typedPlan=null
                if(!yes || !foreground || android.os.SystemClock.elapsedRealtime()>=plan.until){
                    react(Mood.Idle,"اتلغى الطلب قبل الإرسال")
                    return
                }
                mood=Mood.Thinking
                reply="بجهّز الرد…"
                job=scope.launch {
                    val result=withContext(Dispatchers.IO){Cloud.ask(this@Main,plan)}
                    if(!foreground || !Cloud.enabled(this@Main)){result.discard();mood=Mood.Idle;reply="";return@launch}
                    react(Mood.Wink,result.text)
                    if(style!=Style.FOCUS)voice.play(result) else result.discard()
                }
            }
            val auto=typedPlan===plan && Cloud.direct(this@Main,plan)
            LaunchedEffect(plan){
                if(auto){decide(true);return@LaunchedEffect}
                delay((plan.until-android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0))
                decide(false)
            }
            if(!auto)AlertDialog(onDismissRequest={decide(false)},title={Text("مراجعة قبل الإرسال")},
                properties=androidx.compose.ui.window.DialogProperties(securePolicy=androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
                text={Column(Modifier.verticalScroll(rememberScrollState())){
                    Text("عن طريق خادم Vee على Cloudflare إلى "+plan.destination)
                    if(plan.audio) Text("هنبعت نص الرد لمزوّد الصوت الموضح فوق.")
                    HorizontalDivider(Modifier.padding(vertical=10.dp))
                    Text(plan.text)
                }},confirmButton={TextButton(onClick={decide(true)}){Text("موافق مرة واحدة")}},
                dismissButton={TextButton(onClick={decide(false)}){Text("إلغاء")}})
        }
        fun submit(){
            if(input.isBlank() || mood==Mood.Thinking || Handoff.current!=null) return
            if(WakeService.phase!=Turn.IDLE) WakeService.current?.end()
            val command=input
            focus.clearFocus()
            voice.stop()
            input=""
            job?.cancel()
            mood=Mood.Thinking
            reply="بفكّر…"
            job=scope.launch {
                yield()
                if(!foreground) { mood=Mood.Idle;reply="";return@launch }
                if(Skills.requested(command)){
                    mood=Mood.Idle;reply="";understanding.clear()
                    startActivity(Intent(this@Main,SkillActivity::class.java).putExtra("command",command))
                    return@launch
                }
                if(VisionText.requested(command)){
                    mood=Mood.Idle;reply="";understanding.clear()
                    startActivity(Intent(this@Main,Vision::class.java))
                    return@launch
                }
                val taskDraft=TaskDraft.parse(command,java.time.LocalDate.now())
                if(taskDraft!=null){
                    understanding.clear()
                    if(TaskClock.quick(this@Main,taskDraft,command)){react(Mood.Wink,"اتحفظ التذكير");return@launch}
                    TaskClock.propose(taskDraft)
                    mood=Mood.Idle;reply=""
                    return@launch
                }
                val decision=decideLocal(understanding,command,android.os.SystemClock.elapsedRealtime())
                if(decision is Decision.Say && decision.unknown){
                    val proposal=Cloud.propose(this@Main,command)
                    if(proposal!=null){
                        typedPlan=proposal
                        mood=Mood.Listening
                        reply="مستنية موافقتك"
                        return@launch
                    }
                }
                val answer=handle(decision)
                saved=notes()
                react(answer.mood,answer.text)
                if(style!=Style.FOCUS && !decision.quiet(answer)) voice.say(answer.text)
            }
        }
        fun startManual(){
            startForegroundService(Intent(this,WakeService::class.java).setAction("manual"))
        }
        val mic=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ ok ->
            if(ok) startManual() else react(Mood.Confused,"ممكن تكتب طلبك من غير الميكروفون")
        }
        fun listen(){
            if(Handoff.current!=null)return
            understanding.clear()
            voice.stop()
            job?.cancel()
            mood=Mood.Idle
            reply=""
            if(WakeService.phase!=Turn.IDLE){WakeService.current?.end();return}
            if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED) startManual()
            else mic.launch(android.Manifest.permission.RECORD_AUDIO)
        }
        val session=WakeService.phase
        LaunchedEffect(session){ if(session==Turn.IDLE) saved=notes() else {understanding.clear();typedPlan=null;job?.cancel();voice.stop();mood=Mood.Idle} }
        BackHandler(page!="home"){ page=if(page in listOf("faces","personality","designer","intelligence","memory")) "settings" else "home" }
        LaunchedEffect(tasksOpen,TaskClock.request){
            if(tasksOpen>0 || TaskClock.request!=null){page="tasks";tasksOpen=0}
        }
        LaunchedEffect(ask){ if(ask>0){ page="home"; react(Mood.Wink,"اكتب طلبك…"); withFrameNanos { }; request.requestFocus() } }
        val glass=Color.White.copy(alpha=.72f)
        val scroll=rememberScrollState()
        LaunchedEffect(page){ scroll.scrollTo(0) }
        Column(Modifier.fillMaxSize().verticalScroll(scroll),horizontalAlignment=Alignment.CenterHorizontally){
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                if(page=="home"){
                    IconButton(onClick={page="settings"},modifier=Modifier.background(glass,CircleShape)){
                        Text("⚙",fontSize=26.sp,modifier=Modifier.semantics { contentDescription="الإعدادات" })
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick={page="tasks"}){Text("مهامي")}
                    Text(if(Cloud.enabled(this@Main))"ذكاء خاص" else "أوامر محلية",fontSize=13.sp,modifier=Modifier.clip(CircleShape).background(glass)
                        .clickable { page="intelligence" }.padding(14.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(name,maxLines=1,modifier=Modifier.widthIn(max=125.dp),overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,fontSize=25.sp,fontWeight=FontWeight.Bold)
                } else {
                    Text(when(page){"tasks"->"المهام والمتابعة";"memory"->"ذاكرة Vee";"actions"->"التطبيقات والسجل";"intelligence"->"الذكاء والخصوصية";"faces"->"استوديو Vee";"personality"->"شخصية Vee";"designer"->"Vee Designer";"notes"->"ملاحظاتي";else->"إعدادات Vee"},fontSize=22.sp,fontWeight=FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick={if(page=="tasks")TaskClock.clear();page=if(page in listOf("faces","personality","designer","intelligence","memory")) "settings" else "home"}){Text("رجوع")}
                }
            }
            if(page=="personality" || page=="designer"){
                Spacer(Modifier.height(14.dp))
                if(page=="personality") Personality(style,name,{
                    name=it
                    prefs.edit().putString("displayName",it).apply()
                },{updateStyle()}) else Designer(tone)
                Spacer(Modifier.height(20.dp))
                return@Column
            }
            if(page=="tasks"){
                TasksPanel()
                return@Column
            }
            if(page=="memory"){
                MemoryPanel()
                return@Column
            }
            if(page=="actions"){
                AppDirectory(this@Main){page="home";Handoff.begin(this@Main,it)}
                return@Column
            }
            if(page=="intelligence"){
                IntelligenceSettings()
                return@Column
            }
            if(page=="notes"){
                if(saved.isEmpty()) Text("اكتب «ملاحظة» وبعدها اللي عايز تحفظه",Modifier.padding(24.dp))
                saved.forEachIndexed { index,n ->
                    Row(Modifier.padding(top=10.dp).fillMaxWidth().background(glass,RoundedCornerShape(22.dp)).padding(12.dp),
                        verticalAlignment=Alignment.CenterVertically){
                        Text(n,Modifier.weight(1f))
                        TextButton(onClick={
                            saved=saved.filterIndexed { i,_->i!=index }
                            prefs.edit().putString("notes",org.json.JSONArray(saved).toString()).apply()
                        }){ Text("حذف") }
                    }
                }
                return@Column
            }
            val home=page=="home"
            Spacer(if(home) Modifier.weight(1f) else Modifier.height(6.dp))
            val expression=if(page=="home" && session!=Turn.IDLE) when(session){
                Turn.SPEAKING->Mood.Speaking
                Turn.DECODING->Mood.Thinking
                else->Mood.Listening
            } else if(voice.speaking && page!="faces") Mood.Speaking else when(page){"faces"->preview;"settings"->Mood.Idle;else->mood}
            val studio=page=="faces"
            Box(Modifier.size(if(home) 248.dp else if(studio) 300.dp else 186.dp)
                .background(Brush.radialGradient(listOf(tone.copy(alpha=.24f),Color.Transparent)))
                .clip(CircleShape).clickable(enabled=!studio) { if(session!=Turn.IDLE) WakeService.current?.interrupt()
                    else if(voice.speaking) voice.stop()
                    else if(home && mood!=Mood.Thinking){
                        if(WakeService.current!=null)WakeService.current?.begin()
                        else {react(Mood.Surprised,style.ready);if(style!=Style.FOCUS)voice.say(style.ready)}
                    } else if(!home) page="faces" }){
                // Vee in 3D (assets/vee.glb). Her own idle bob replaces the old hover offset.
                AndroidView(factory={ Vee3DView(it).also { v -> vee=v } },modifier=Modifier.fillMaxSize(),
                    update={ it.recolor(tone.toArgb()); it.orbit=studio; if(!studio) it.show(expression) })
            }
            if(page=="faces"){
                VeeStudio(vee,ink,glass,tone.toArgb(),choose)
            } else if(page=="settings"){
                Column(Modifier.fillMaxWidth().background(glass,RoundedCornerShape(26.dp)).padding(20.dp)){
                    Palette(tone,choose)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        FilledTonalButton(onClick={page="personality"},modifier=Modifier.weight(1f),contentPadding=PaddingValues(6.dp)){Text("الشخصية")}
                        FilledTonalButton(onClick={page="designer"},modifier=Modifier.weight(1f),contentPadding=PaddingValues(6.dp)){Text("الخلفية")}
                    }
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
                        Text("الكرة العايمة",Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.Bold)
                        Switch(checked=floating,onCheckedChange={toggle(it)})
                    }
                    Text(if(floating) "اسحبها لأي جنب. المسها عشان تسمعك لو النداء شغال، واضغط تاني لمقاطعة الرد." else "اسمح بالظهور فوق التطبيقات، وبعدها ارجع هنا.",fontSize=14.sp)
                    Spacer(Modifier.height(18.dp))
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        Text("نطق الردود",Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.Bold)
                        Switch(checked=audible,onCheckedChange={
                            audible=it
                            prefs.edit().putBoolean("voice",it).apply()
                            if(!it) voice.stop()
                        })
                    }
                    Text(voice.status,fontSize=13.sp)
                    TextButton(enabled=voice.ready && audible,onClick={voice.say("أهلاً، أنا ڤي. تحب أساعدك في إيه النهارده؟")}){Text("جرّب صوت الجهاز")}
                    Button(onClick={page="faces"},modifier=Modifier.fillMaxWidth().height(52.dp)){Text("استوديو Vee 3D")}
                    FilledTonalButton(onClick={startActivity(Intent(this@Main,SkillActivity::class.java))},modifier=Modifier.fillMaxWidth()){Text("مهاراتي والروتينات • علّمني")}
                    FilledTonalButton(onClick={startActivity(Intent(this@Main,Vision::class.java))},modifier=Modifier.fillMaxWidth()){Text("فهم الشاشة والصور والمستندات")}
                    FilledTonalButton(onClick={page="tasks"},modifier=Modifier.fillMaxWidth()){Text("المهام والمتابعة")}
                    FilledTonalButton(onClick={page="memory"},modifier=Modifier.fillMaxWidth()){Text("الذاكرة وأسلوب الكتابة")}
                    FilledTonalButton(onClick={page="intelligence"},modifier=Modifier.fillMaxWidth()){Text("الذكاء والخصوصية")}
                    ConversationSettings(voice,floating)
                    if(floating) MotionSettings()
                }
            } else {
                Text(if(session!=Turn.IDLE) WakeService.caption.ifBlank { "Vee" } else if(reply.isEmpty()) prompt else reply,fontSize=22.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
                Text(style.greeting,Modifier.padding(top=6.dp),fontSize=15.sp)
                TextButton(onClick={page="personality"}){Text("الوضع الحالي • "+style.title,color=tone.takeIf { it.luminance()<.25f } ?: ink)}
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth().padding(top=14.dp).background(glass,CircleShape),horizontalArrangement=Arrangement.SpaceEvenly){
                    TextButton(onClick={page="actions"},contentPadding=PaddingValues(3.dp)){Text("تطبيقاتي")}
                    TextButton(onClick={page="notes"},contentPadding=PaddingValues(3.dp)){ Text("ملاحظاتي") }
                    TextButton(onClick={input="منبه ";request.requestFocus()}){Text("منبّه")}
                    TextButton(onClick={input="وديني ";request.requestFocus()}){Text("خريطة")}
                }
                Spacer(Modifier.height(12.dp))
                TextField(input,{input=it},Modifier.fillMaxWidth().focusRequester(request),singleLine=true,
                    placeholder={Text("اكتب طلبك…")},shape=CircleShape,
                    colors=TextFieldDefaults.colors(focusedContainerColor=glass,unfocusedContainerColor=glass,
                        focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent),
                    keyboardOptions=KeyboardOptions(imeAction=ImeAction.Send),keyboardActions=KeyboardActions(onSend={submit()}),
                    trailingIcon={TextButton(enabled=input.isNotBlank(),onClick={submit()}){Text("إرسال")}})
                Spacer(Modifier.height(16.dp))
                IconButton(onClick={listen()},modifier=Modifier.size(82.dp).background(glass,CircleShape).padding(6.dp).background(ink,CircleShape)){
                    Canvas(Modifier.size(26.dp).semantics{contentDescription="تحدث"}){
                        val w=size.width
                        val pen=androidx.compose.ui.graphics.drawscope.Stroke(w*.09f,cap=StrokeCap.Round)
                        drawRoundRect(Color.White,androidx.compose.ui.geometry.Offset(.36f*w,.06f*w),androidx.compose.ui.geometry.Size(.28f*w,.53f*w),androidx.compose.ui.geometry.CornerRadius(.14f*w),style=pen)
                        drawArc(Color.White,0f,180f,false,androidx.compose.ui.geometry.Offset(.19f*w,.15f*w),androidx.compose.ui.geometry.Size(.62f*w,.62f*w),style=pen)
                        drawLine(Color.White,androidx.compose.ui.geometry.Offset(.5f*w,.77f*w),androidx.compose.ui.geometry.Offset(.5f*w,.95f*w),w*.09f,StrokeCap.Round)
                    }
                }
                Text(if(session!=Turn.IDLE)"اضغط لإنهاء المحادثة" else "اضغط للتكلم",fontSize=13.sp)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}







