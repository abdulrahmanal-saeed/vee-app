package app.vee

import android.content.*
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import java.util.Calendar

private data class NavTab(val route: String, val ar: String, val en: String, val iconRes: Int) {
    fun label() = tr(ar, en)
}

// Design 2027-01: Home, Tasks (with notes), Skills, Vee (studio, memory, activity, screen reading,
// wallpaper and bubble, settings).
private val primaryTabs = listOf(
    NavTab("home", "الرئيسية", "Home", R.drawable.ic_home),
    NavTab("tasks", "المهام", "Tasks", R.drawable.ic_tasks),
    NavTab("skills", "المهارات", "Skills", R.drawable.ic_star),
    NavTab("vee", "Vee", "Vee", R.drawable.ic_spark)
)

private val veeSubPages = setOf("studio", "memory", "actions", "designer", "settings")
private val settingsSubPages = setOf("personality", "intelligence")

class Main : ComponentActivity() {
    companion object {
        class Heard(val text:String,val until:Long=android.os.SystemClock.elapsedRealtime()+30000)
        var transcript by mutableStateOf<Heard?>(null)
        @Volatile var foreground = false
            private set
    }

    val pickDocument = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        val status = when {
            result.resultCode != RESULT_OK || uri == null -> tr("اتلغى الاختيار", "Choice cancelled")
            uri.scheme != "content" -> tr("ملف غير مدعوم", "File not supported")
            else -> try {
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                tr("طلبت عرض الملف", "Asked to show the file")
            } catch (_: ActivityNotFoundException) {
                tr("مفيش قارئ PDF", "No PDF reader")
            } catch (_: SecurityException) {
                tr("النظام رفض عرض الملف", "The system refused to show the file")
            }
        }
        recordAction("PDF", status)
        android.widget.Toast.makeText(this, status, android.widget.Toast.LENGTH_SHORT).show()
    }

    private var tasksOpen by mutableIntStateOf(0)
    private var floating by mutableStateOf(false)
    private var ask by mutableIntStateOf(0)
    private var resumeTick by mutableIntStateOf(0)
    private val understanding = Understanding()
    private var pending = false
    private var assistRequested = false
    private var style by mutableStateOf(Style.HOME)
    private var motion by mutableFloatStateOf(1f)

    private fun updateStyle() {
        style = currentStyle()
        motion = prefs.getFloat("motion", 1f) * style.motion
        Bubble.running?.refreshStyle()
    }

    private val voice by lazy { Voice(this) }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) Bubble.running?.look(event.rawX, event.rawY)
        return super.dispatchTouchEvent(event)
    }

    override fun onStop() {
        ToolGate.end(this)
        understanding.clear()
        Handoff.current?.takeIf { it.spec.op==Operation.CHAT }?.let { Handoff.cancel(this,it) }
        voice.stop()
        foreground = false
        transcript=null
        Bubble.running?.keyboardHeight(0)
        super.onStop()
    }

    override fun onDestroy() {
        WakeService.paused = false
        voice.close()
        super.onDestroy()
    }

    private fun toggle(on: Boolean) {
        if (on && !Settings.canDrawOverlays(this)) {
            pending = true
            try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
            catch (_: ActivityNotFoundException) { pending = false }
            return
        }
        floating = on
        prefs.edit().putBoolean("float", on).apply()
        val service = Intent(this, Bubble::class.java)
        if (on) startForegroundService(service) else { setWake(false); stopService(service) }
    }

    override fun onResume() {
        super.onResume()
        foreground = true
        resumeTick++
        TaskClock.tick(this)
        updateStyle()
        if (pending || prefs.getBoolean("float", false)) toggle(Settings.canDrawOverlays(this))
        else floating = false
        pending = false
        if (floating && prefs.getBoolean("wakeOptIn", false)) setWake(true)
        if (assistRequested) {
            // External ASSIST intents only reveal the input UI. Audio needs an in-app action.
            assistRequested = false
            ask++
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == "app.vee.ask") ask++
        if (intent.action == "app.vee.tasks") tasksOpen++
        if (intent.action == Intent.ACTION_ASSIST) assistRequested = true
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Lang.load(this)
        DeviceIndex.start(this)
        voice.start()
        if (intent.action == "app.vee.ask") ask++
        if (intent.action == "app.vee.tasks") tasksOpen++
        if (intent.action == Intent.ACTION_ASSIST) assistRequested = true
        setContent {
            val density = LocalDensity.current
            val imeHeight = (WindowInsets.ime.getBottom(density) - WindowInsets.navigationBars.getBottom(density)).coerceAtLeast(0)
            LaunchedEffect(imeHeight) { delay(90); Bubble.running?.keyboardHeight(imeHeight) }

            var color by remember { mutableIntStateOf(accent) }
            var selectedTheme by remember { mutableStateOf(themeMode) }

            VeeTheme(accentColor = color, themeMode = selectedTheme) {
                val vc = LocalVeeColors.current
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(vc.backgroundBrush)
                        .safeDrawingPadding()
                        .imePadding()
                ) {
                    Screen(
                        tone = Color(color),
                        ink = vc.text,
                        selectedTheme = selectedTheme,
                        onThemeMode = { mode ->
                            selectedTheme = mode
                            setThemeMode(mode)
                        },
                        choose = { nextColor ->
                            color = nextColor
                            prefs.edit().putInt("accent", nextColor).apply()
                            if (floating) toggle(true)
                        }
                    )
                }
            }
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    fun Screen(
        tone: Color,
        ink: Color,
        selectedTheme: ThemeMode,
        onThemeMode: (ThemeMode) -> Unit,
        choose: (Int) -> Unit
    ) {
        val vc = LocalVeeColors.current
        val haptic = LocalHapticFeedback.current
        var page by rememberSaveable { mutableStateOf("home") }
        var tasksSection by rememberSaveable { mutableIntStateOf(0) }
        var name by remember { mutableStateOf(prefs.getString("displayName", "Vee") ?: "Vee") }
        var jitConfirm by remember { mutableStateOf(prefs.getBoolean("jitPlanConfirm", false)) }
        var directSend by remember { mutableStateOf(prefs.getBoolean("directSend", false)) }
        var systemSpeech by remember { mutableStateOf(prefs.getBoolean("dotSystemSpeech",false)) }
        var speechOptions by remember { mutableStateOf(false) }
        if(speechOptions){
            AlertDialog(
                onDismissRequest={speechOptions=false},
                title={Text(tr("السماع","Listening"))},
                text={Text(tr("بعد لمس الدوت، محرّك النظام بالمصري ممكن يبعت صوت الأمر لـ Google أو مزوّد السماع على جهازك. من غير نت هنستخدم السماع المحلي. النداء في الخلفية منفصل، وصوت الردود من إعدادات الصوت.",
                    "After you tap the dot, the system speech engine may send your command audio to Google or the speech provider on your phone. Without internet I use on-phone listening. The wake word is separate, and spoken replies are in Voice settings."))},
                confirmButton={ TextButton(onClick={
                    prefs.edit().putBoolean("dotSystemSpeech",true).apply()
                    systemSpeech=true; speechOptions=false
                }){Text(tr("تفعيل سماع النظام","Use system listening"))} },
                dismissButton={ TextButton(onClick={
                    prefs.edit().putBoolean("dotSystemSpeech",false).apply()
                    systemSpeech=false; speechOptions=false
                }){Text(tr("محلي فقط","On the phone only"))} }
            )
        }
        var memoryTick by remember { mutableIntStateOf(0) }
        var logTick by remember { mutableIntStateOf(0) }

        val lifecycle = this@Main.lifecycle
        LaunchedEffect(lifecycle) {
            lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                while (isActive) { updateStyle(); delay(15000) }
            }
        }

        DisposableEffect(Unit) {
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
                when (key) {
                    "jitPlanConfirm" -> jitConfirm = shared.getBoolean("jitPlanConfirm", false)
                    "directSend" -> directSend = shared.getBoolean("directSend", false)
                    "displayName" -> name = shared.getString("displayName", "Vee") ?: "Vee"
                    "activity" -> logTick++
                    "veeMemory1",GuideStore.KEY -> memoryTick++
                }
            }
            prefs.registerOnSharedPreferenceChangeListener(listener)
            onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
        }

        var input by remember { mutableStateOf("") }
        var reply by remember { mutableStateOf("") }
        var mood by remember { mutableStateOf(Mood.Idle) }
        val interacting = mood == Mood.Thinking || mood == Mood.Listening || voice.speaking
        LaunchedEffect(interacting) { Bubble.running?.engaged(interacting) }
        DisposableEffect(Unit) { onDispose { Bubble.running?.engaged(false) } }

        var preview by remember { mutableStateOf(Mood.Listening) }
        var vee by remember { mutableStateOf<Vee3DView?>(null) }
        var audible by remember { mutableStateOf(prefs.getBoolean("voice", true)) }
        var saved by remember { mutableStateOf(notes()) }
        var job by remember { mutableStateOf<Job?>(null) }
        val scope = rememberCoroutineScope()
        val focus = LocalFocusManager.current
        val request = remember { FocusRequester() }
        val prompt = if (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < 12) tr("صباح الخير", "Good morning") else tr("مساء الخير", "Good evening")

        fun react(m: Mood, message: String) {
            job?.cancel()
            mood = m
            reply = message
            job = scope.launch { delay(3800); mood = Mood.Idle }
        }

        LaunchedEffect(reply) {
            delay(30000)
            if (understanding.expire(android.os.SystemClock.elapsedRealtime())) {
                reply = tr("انتهت المهلة واتلغى الطلب", "Timed out and the request was cancelled")
                mood = Mood.Idle
            }
        }

        val heard = transcript
        val timeout = Handoff.expired
        LaunchedEffect(timeout) {
            if (timeout != null) {
                voice.stop()
                react(Mood.Idle, tr("انتهت المهلة واتلغى الطلب", "Timed out and the request was cancelled"))
            }
        }

        val ticket = Handoff.current
        if (ticket != null) key(ticket) {
            ActionReview(this@Main, ticket) { result ->
                logTick++
                react(Mood.Wink, result)
            }
        }

        val secure = page == "tasks" || ticket != null || page == "actions" || page == "memory" ||
            page == "intelligence" || heard != null || Cloud.enabled(this@Main)
        SideEffect {
            val flag = android.view.WindowManager.LayoutParams.FLAG_SECURE
            if ((window.attributes.flags and flag != 0) != secure) {
                if (secure) window.addFlags(flag) else window.clearFlags(flag)
            }
        }

        fun submit(source:String = input) {
            if (source.isBlank() || mood == Mood.Thinking || Handoff.current != null) return
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            if (WakeService.phase != Turn.IDLE) WakeService.current?.end()
            val command = DeviceLanguage.clean(source)
            focus.clearFocus()
            voice.stop()
            input = ""
            job?.cancel()
            mood = Mood.Thinking
            reply = tr("بفكّر…", "Thinking…")
            job = scope.launch {
                yield()
                if (!foreground) { mood = Mood.Idle; reply = ""; return@launch }
                if(Spoken.stop(command)){
                    ScreenVisit.cancel()
                    TripVisit.clear()
                    TripDraft.cancel()
                    if(PlanRunner.isActive())PlanRunner.cancel()
                }
                localControl(command)?.let { result ->
                    ClockContext.live.clear()
                    understanding.clear()
                    react(if(result.mood==Mood.Thinking)Mood.Idle else result.mood,result.text)
                    if(style!=Style.FOCUS && result.mood==Mood.Speaking)voice.say(result.text)
                    return@launch
                }
                if (startTrip(command) || assistantReview(command)) {
                    ClockContext.live.clear()
                    understanding.clear()
                    mood=Mood.Idle;reply=""
                    return@launch
                }
                if (Skills.requested(command)) {
                    mood = Mood.Idle; reply = ""; understanding.clear()
                    startActivity(Intent(this@Main, SkillActivity::class.java).putExtra("command", command))
                    return@launch
                }
                if (VisionText.requested(command)) {
                    mood = Mood.Idle; reply = ""; understanding.clear()
                    startActivity(Intent(this@Main, Vision::class.java))
                    return@launch
                }
                val taskDraft = TaskDraft.parse(command, java.time.LocalDate.now())
                if (taskDraft != null) {
                    understanding.clear()
                    if (TaskClock.quick(this@Main, taskDraft, command)) { react(Mood.Wink, tr("اتحفظ التذكير", "Reminder saved")); return@launch }
                    TaskClock.propose(taskDraft)
                    mood = Mood.Idle; reply = ""
                    return@launch
                }
                val start=android.os.SystemClock.elapsedRealtime()
                val local=decideLocal(understanding,command,start)
                val decision=IntentKnowledge.route(this@Main,command,local,start)
                if(!foreground || !TaskClock.unlocked(this@Main))return@launch
                if(sendIfExplicit(command,decision){foreground && hasWindowFocus()}){
                    mood=Mood.Wink;reply=tr("فتحت واتساب", "Opened WhatsApp");return@launch
                }
                if(!foreground)return@launch
                val answer = handle(decision)
                saved = notes()
                logTick++
                react(answer.mood, answer.text)
                if (style != Style.FOCUS && !decision.quiet(answer)) voice.say(answer.text)
            }
        }

        if (heard != null) key(heard) {
            var corrected by remember { mutableStateOf(heard.text) }
            LaunchedEffect(heard) {
                delay((heard.until-android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0))
                if(transcript===heard) transcript=null
            }
            AlertDialog(
                properties=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn),
                onDismissRequest={ transcript=null },
                title={Text(tr("ده اللي سمعته","This is what I heard"))},
                text={
                    Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                        Text(tr("عدّل لو فيه غلطة أو اكتب التفاصيل الناقصة.","Fix any mistake or add what's missing."),style=MaterialTheme.typography.bodySmall)
                        OutlinedTextField(value=corrected,onValueChange={corrected=it},label={Text(tr("الأمر","Command"))},maxLines=5)
                    }
                },
                confirmButton={ TextButton(enabled=corrected.isNotBlank(),onClick={
                    if(transcript===heard && foreground && android.os.SystemClock.elapsedRealtime()<heard.until &&
                        !getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked) {
                        transcript=null
                        submit(corrected)
                    } else transcript=null
                }) { Text(tr("نفّذ","Run")) } },
                dismissButton={ TextButton(onClick={transcript=null}) { Text(tr("إلغاء","Cancel")) } }
            )
        }

        fun startManual() {
            if(prefs.getBoolean("wakeOptIn",false)) startForegroundService(Intent(this, WakeService::class.java).setAction("manual"))
            else startActivity(Intent(this,TapVoice::class.java))
        }

        val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            resumeTick++
            if (ok) startManual() else react(Mood.Confused, tr("ممكن تكتب طلبك من غير الميكروفون", "You can type your request without the mic"))
        }

        val contactsPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            resumeTick++
        }

        val notifyPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            resumeTick++
        }

        fun listen() {
            if (Handoff.current != null) return
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            understanding.clear()
            voice.stop()
            job?.cancel()
            mood = Mood.Idle
            reply = ""
            if (WakeService.phase != Turn.IDLE) { WakeService.current?.end(); return }
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) startManual()
            else mic.launch(android.Manifest.permission.RECORD_AUDIO)
        }

        fun enablePermission(id: String) {
            when (id) {
                "mic" -> mic.launch(android.Manifest.permission.RECORD_AUDIO)
                "contacts" -> contactsPerm.launch(android.Manifest.permission.READ_CONTACTS)
                "notifications" -> {
                    if (android.os.Build.VERSION.SDK_INT >= 33 &&
                        checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                    ) notifyPerm.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    else openPermissionSetting(this@Main, id)
                }
                else -> openPermissionSetting(this@Main, id)
            }
        }

        val session = WakeService.phase
        LaunchedEffect(session) {
            if (session == Turn.IDLE) { saved = notes(); logTick++ }
            else { understanding.clear(); job?.cancel(); voice.stop(); mood = Mood.Idle }
        }

        val isPrimaryTab = page in primaryTabs.map { it.route }
        fun parentOf(p: String) = when (p) {
            in settingsSubPages -> "settings"
            in veeSubPages -> "vee"
            else -> "home"
        }
        BackHandler(page != "home") {
            if (page == "tasks") TaskClock.clear()
            page = parentOf(page)
        }

        LaunchedEffect(tasksOpen, TaskClock.request) {
            if (tasksOpen > 0 || TaskClock.request != null) { page = "tasks"; tasksSection = 0; tasksOpen = 0 }
        }
        LaunchedEffect(ask) {
            if (ask > 0) {
                page = "home"
                react(Mood.Wink, tr("اكتب طلبك…", "Type your request…"))
                withFrameNanos { }
                request.requestFocus()
            }
        }

        val permissions = remember(resumeTick, floating) { checkAppPermissions(this@Main) }
        val coreMissing = remember(permissions) {
            permissions.count { it.id in setOf("mic", "overlay", "accessibility", "notifications") && !it.granted }
        }
        val latestAudit = remember(logTick, page) { activityLog().firstOrNull()?.let { parseAuditEntry(it) } }
        val installed=installedApps(this@Main)
        val installedLabels=remember(installed){installed.associate{it.pkg to it.label}}
        var dismissedRoute by remember{mutableStateOf<String?>(null)}
        val timely=remember(resumeTick,style,memoryTick,installedLabels,page){
            val now=java.time.LocalDateTime.now()
            if(page!="home" || !TaskClock.unlocked(this@Main) ||
                SkillClock.off(this@Main).any{it==Domain.AUTO || it==Domain.VISION})null
            else RouteLearning.timely(book(),style.name,now.toLocalDate().toEpochDay(),now.hour)?.takeIf{item->
                RouteLearning.decode(item.key)?.all{it.pkg in installedLabels && it.tools.all{id->ToolCatalog.available(this@Main,id)}}==true
            }
        }
        val searchIdea=remember(resumeTick,style,memoryTick,installedLabels,page) {
            if(!TaskClock.unlocked(this@Main) || SkillClock.off(this@Main).any { it==Domain.AUTO || it==Domain.VISION })null
            else book().searchIdeas(style.name,java.time.LocalDate.now().toEpochDay()).firstOrNull { it.value in installedLabels }
        }
        val cloudOn = Cloud.publicVoice(this@Main)
        val planRunning = PlanRunner.isActive()
        val owner = prefs.getString("ownerName", null)?.takeIf { it.isNotBlank() } ?: tr("بيبو", "Bebo")

        // First run (or "Show welcome again" in Settings). An install that already has settings skips it.
        var onboarding by remember {
            mutableStateOf(!prefs.getBoolean("onboarded", prefs.contains("float") || prefs.contains("accent")))
        }
        if (onboarding) {
            Onboarding(
                tone = tone,
                permissions = permissions,
                onEnable = ::enablePermission,
                floating = floating,
                onFloating = { toggle(it) },
                onDone = {
                    prefs.edit().putBoolean("onboarded", true).apply()
                    onboarding = false
                    page = "home"
                }
            )
            return
        }

        Column(Modifier.fillMaxSize()) {
            // Top bar: a big title on the four tabs, a back button and title on inner pages.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isPrimaryTab) {
                    Column(Modifier.weight(1f)) {
                        if(page=="home")Text(tr("$prompt يا $owner","$prompt, $owner"),
                            style=MaterialTheme.typography.bodySmall,color=vc.muted,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(
                            text = when (page) {
                                "home" -> name
                                "tasks" -> tr("المهام", "Tasks")
                                "skills" -> tr("المهارات", "Skills")
                                else -> name
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            color = vc.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val sub = when (page) {
                            "tasks" -> tr("تذكيرات ومتابعات وملاحظات", "Reminders, follow-ups and notes")
                            "skills" -> skillsSubtitle()
                            "vee" -> "${style.label} • ${tr("معاك", "With you")}"
                            else -> ""
                        }
                        if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = vc.muted, maxLines = 1)
                    }
                    if (page == "home") {
                        StatusPill(
                            text = "${style.label} • ${tr("معاك", "With you")}",
                            container = vc.card,contentColor = vc.text,borderColor = vc.cardBorder,
                            dotColor = vc.success,onClick = { page = "personality" }
                        )
                        IconButton(onClick={page="actions"},modifier=Modifier.size(44.dp)
                            .background(vc.card,RoundedCornerShape(14.dp))){
                            Icon(painterResource(R.drawable.ic_log),tr("السجل","Activity"),tint=vc.text,modifier=Modifier.size(20.dp))
                        }
                    }
                } else {
                    IconButton(
                        onClick = { if (page == "tasks") TaskClock.clear(); page = parentOf(page) },
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(vc.card)
                            .border(1.dp, vc.cardBorder, CircleShape)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_back),
                            contentDescription = tr("رجوع", "Back"),
                            tint = vc.text,
                            modifier = Modifier.size(20.dp).mirrorInLtr()
                        )
                    }
                    Text(
                        text = when (page) {
                            "memory" -> tr("الذاكرة", "Memory")
                            "intelligence" -> tr("الذكاء والخصوصية", "AI and privacy")
                            "studio" -> tr("استوديو Vee", "Vee studio")
                            "personality" -> tr("الشخصية والأوقات", "Personality and hours")
                            "designer" -> tr("الخلفية والكرة", "Wallpaper and bubble")
                            "actions" -> tr("السجل", "Activity")
                            "settings" -> tr("الإعدادات", "Settings")
                            else -> name
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = vc.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Content area — NO outer verticalScroll so LazyColumn pages (actions, memory) never nest-scroll
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                AnimatedContent(
                    targetState = page,
                    transitionSpec = {
                        fadeIn(tween(200)) togetherWith fadeOut(tween(140))
                    },
                    label = "pageTransition"
                ) { currentPage ->
                    when (currentPage) {
                        "actions" -> {
                            Column(Modifier.fillMaxSize()) {
                                Text(
                                    tr("بسجّل اسم العملية والتطبيق والنتيجة والمدة بس، من غير نصوص رسائل أو أرقام",
                                        "I only log the action, app, result and time. No message text or numbers."),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = vc.muted,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )
                                var sample by remember(resumeTick){mutableStateOf(MotionSample.bubble.report())}
                                Text("توقيت الدوت • "+sample.count+" تحديث، "+sample.late+" اتأخروا ٢٤ مللي ثانية أو أكتر. أكبر تأخير "+sample.worst+
                                    " مللي ثانية، وأطول حساب للحركة "+sample.work+" مللي ثانية.",style=MaterialTheme.typography.bodySmall,color=vc.muted)
                                Row{
                                    TextButton(onClick={sample=MotionSample.bubble.report()}){Text("حدّث القياس")}
                                    TextButton(onClick={MotionSample.bubble.reset();sample=MotionSample.bubble.report()}){Text("صفّر العدّاد")}
                                }
                                AppDirectory(this@Main) { spec ->
                                    page = "home"
                                    Handoff.begin(this@Main, spec)
                                }
                            }
                        }

                        "memory" -> {
                            MemoryPanel()
                        }

                        "tasks" -> {
                            Column(Modifier.fillMaxSize()) {
                                SegmentRow(
                                    options = listOf(tr("المهام", "Tasks"), tr("ملاحظات", "Notes") + if (saved.isNotEmpty()) " ${saved.size}" else ""),
                                    selected = tasksSection,
                                    onSelect = { tasksSection = it; if (it == 1) TaskClock.clear() }
                                )
                                Spacer(Modifier.height(4.dp))
                                if (tasksSection == 0) TasksPanel()
                                else NotesList(
                                    notes = saved,
                                    onDelete = { index ->
                                        saved = saved.filterIndexed { i, _ -> i != index }
                                        prefs.edit().putString("notes", org.json.JSONArray(saved).toString()).apply()
                                    }
                                )
                            }
                        }

                        "skills" -> {
                            SkillsTab(
                                onTeach = { startActivity(Intent(this@Main, SkillActivity::class.java)) },
                                onExample = { text ->
                                    page = "home"
                                    input = text
                                    request.requestFocus()
                                }
                            )
                        }

                        "vee" -> {
                            VeeHub(
                                tone = tone,
                                styleLabel = style.label,
                                latestCount = remember(logTick) { activityLog().size },
                                floating = floating,
                                open = { target ->
                                    when (target) {
                                        "vision" -> startActivity(Intent(this@Main, Vision::class.java))
                                        else -> page = target
                                    }
                                }
                            )
                        }

                        "personality" -> {
                            Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 24.dp)
                            ) {
                                Personality(
                                    style = style,
                                    name = name,
                                    onName = {
                                        name = it
                                        prefs.edit().putString("displayName", it).apply()
                                    },
                                    onChange = { updateStyle() }
                                )
                            }
                        }

                        "designer" -> {
                            Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                SectionHeader(tr("الكرة العايمة", "Floating bubble"))
                                VeeCard {
                                    SwitchRow(
                                        title = tr("الكرة العايمة", "Floating bubble"),
                                        subtitle = if (floating) tr("من غير خلفية. لما تناديها تكبر في نص الشاشة.", "No background. She grows to the middle of the screen when you call her.")
                                            else tr("اسمح بالظهور فوق التطبيقات للتشغيل.", "Allow display over other apps to turn it on."),
                                        checked = floating,
                                        onChange = { toggle(it) }
                                    )
                                    if (floating) MotionSettings()
                                }
                                SectionHeader(tr("الخلفية الحية", "Live wallpaper"))
                                Designer(tone)
                            }
                        }

                        "intelligence" -> {
                            Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 24.dp)
                            ) {
                                IntelligenceSettings()
                            }
                        }

                        "tools" -> {
                            Box(Modifier.fillMaxSize().padding(top = 6.dp)) {
                                ToolSettings()
                            }
                        }

                        "studio" -> {
                            Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    tr("اسحب عشان تلف • دوستين ترجع قدامك", "Drag to turn • double tap to face you"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = vc.muted
                                )
                                Box(Modifier.size(280.dp)) {
                                    AndroidView(
                                        factory = { Vee3DView(it).also { v -> vee = v } },
                                        modifier = Modifier.fillMaxSize(),
                                        update = { it.recolor(tone.toArgb()); it.orbit = true }
                                    )
                                }
                                VeeStudio(vee, ink, vc.card, tone.toArgb(), choose)
                            }
                        }

                        "settings" -> {
                            Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 20.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                // Vee: colour, appearance, language, personality, bubble
                                SectionHeader("Vee")
                                VeeCard {
                                    Text(tr("الشكل واللون", "Look and colour"), style = MaterialTheme.typography.titleSmall)
                                    Palette(tone, choose)
                                    HorizontalDivider(color = vc.cardBorder)
                                    Text(tr("المظهر", "Appearance"), style = MaterialTheme.typography.titleSmall)
                                    ChoiceRow(
                                        options = ThemeMode.entries.map { it.label },
                                        selected = ThemeMode.entries.indexOf(selectedTheme),
                                        onSelect = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onThemeMode(ThemeMode.entries[it])
                                        }
                                    )
                                    HorizontalDivider(color = vc.cardBorder)
                                    Text(tr("اللغة", "Language"), style = MaterialTheme.typography.titleSmall)
                                    ChoiceRow(
                                        options = UiLang.entries.map { it.label },
                                        selected = UiLang.entries.indexOf(Lang.choice),
                                        onSelect = { Lang.set(this@Main, UiLang.entries[it]) }
                                    )
                                    HorizontalDivider(color = vc.cardBorder)
                                    LinkRow(
                                        title = tr("الشخصية والأوقات", "Personality and hours"),
                                        subtitle = tr("تلقائي • شغل، بيت، ليل", "Auto • work, home, night"),
                                        iconRes = R.drawable.ic_star
                                    ) { page = "personality" }
                                    LinkRow(
                                        title = tr("الكرة العايمة", "Floating bubble"),
                                        subtitle = if (floating) tr("شغّالة", "On") else tr("مقفولة", "Off"),
                                        iconRes = R.drawable.ic_hud
                                    ) { page = "designer" }
                                    LinkRow(
                                        title = tr("شاشات الترحيب", "Welcome screens"),
                                        subtitle = tr("الأذونات وإزاي تناديني", "Permissions and how to call me"),
                                        iconRes = R.drawable.ic_spark
                                    ) { onboarding = true }
                                }

                                // Voice
                                SectionHeader(tr("الصوت", "Voice"))
                                VeeCard {
                                    SwitchRow(
                                        title = tr("نطق الردود", "Spoken replies"),
                                        subtitle = voice.status,
                                        checked = audible,
                                        onChange = {
                                            audible = it
                                            prefs.edit().putBoolean("voice", it).apply()
                                            if (!it) voice.stop()
                                        }
                                    )
                                    TextButton(
                                        enabled = voice.ready && audible,
                                        onClick = { voice.say("أهلاً، أنا ڤي. تحب أساعدك في إيه النهارده؟") }
                                    ) { Text(tr("جرّب صوت الجهاز", "Try the phone voice")) }
                                    HorizontalDivider(color = vc.cardBorder)
                                    LinkRow(
                                        title = tr("السماع", "Listening"),
                                        subtitle = if (systemSpeech) tr("النظام • مصري", "System • Egyptian") else tr("محلي بس", "On the phone only"),
                                        iconRes = R.drawable.ic_mic
                                    ) { speechOptions = true }
                                    if (Voice.lastSource.isNotEmpty()) {
                                        Text(tr("آخر صوت • ", "Last voice • ") + Voice.lastSource, style = MaterialTheme.typography.labelSmall, color = vc.muted)
                                    }
                                    if (IntentKnowledge.status.isNotEmpty()) {
                                        Text(IntentKnowledge.status, style = MaterialTheme.typography.labelSmall, color = vc.muted)
                                    }
                                    HorizontalDivider(color = vc.cardBorder)
                                    ConversationSettings(voice, floating)
                                }

                                // Safety and AI
                                SectionHeader(tr("الأمان والذكاء", "Safety and AI"))
                                VeeCard {
                                    SwitchRow(
                                        title = tr("تأكيد قبل الخطوات الحسّاسة", "Confirm before sensitive steps"),
                                        subtitle = if (jitConfirm) tr("بنفّذ الآمن وأقف قبل كل خطوة حسّاسة", "I run safe steps and stop before each sensitive one")
                                            else tr("مراجعة واحدة للخطة كلها قبل البدء", "One review for the whole plan before starting"),
                                        checked = jitConfirm,
                                        onChange = {
                                            jitConfirm = it
                                            prefs.edit().putBoolean("jitPlanConfirm", it).apply()
                                        }
                                    )
                                    HorizontalDivider(color = vc.cardBorder)
                                    SwitchRow(
                                        title = tr("إرسال مباشر في واتساب بعد التحقق", "Send in WhatsApp after checking"),
                                        subtitle = tr("بتأكد من اسم المحادثة وخانة الكتابة، ولو فشلت بسيب المسودة.", "I check the chat name and the text box. If that fails I leave a draft."),
                                        checked = directSend,
                                        onChange = {
                                            directSend = it
                                            prefs.edit().putBoolean("directSend", it).apply()
                                        }
                                    )
                                    HorizontalDivider(color = vc.cardBorder)
                                    LinkRow(
                                        title = tr("الذكاء والخصوصية", "AI and privacy"),
                                        subtitle = if (Cloud.enabled(this@Main)) tr("متصل", "Connected") else tr("محلي بس", "On the phone only"),
                                        iconRes = R.drawable.ic_spark
                                    ) { page = "intelligence" }
                                    HorizontalDivider(color = vc.cardBorder)
                                    LinkRow(
                                        title = tr("إدارة الأدوات", "Tool management"),
                                        subtitle = tr("فعّل/عطّل الأدوات واضبط موافقتها", "Enable tools and set their approval"),
                                        iconRes = R.drawable.ic_eye
                                    ) { page = "tools" }
                                    val growth=remember(memoryTick, resumeTick){
                                        runCatching { if(ToolCatalog.available(this@Main,"list_skill_proposals"))GuideStore.load(this@Main).proposals.count { GuideStore.relevant(this@Main,it) } else 0 }.getOrDefault(0)
                                    }
                                    LinkRow(tr("إدارة المهارات","Skill management"),tr("تعليمات ومراجعات • $growth اقتراح","Guides and revisions • $growth proposals"),R.drawable.ic_eye){
                                        extraTool("list_skills")
                                    }
                                }

                                SectionHeader(
                                    tr("الأذونات", "Permissions") + " • " +
                                        tr("${permissions.count { it.granted }} من ${permissions.size}", "${permissions.count { it.granted }} of ${permissions.size}")
                                )
                                PermissionsReadinessCard(items = permissions, onEnable = ::enablePermission)
                                VeeCard {
                                    LinkRow(tr("الصلاحيات والأدوات","Permissions and tools"),tr("راجع كل مصدر لوحده","Review each source separately"),R.drawable.ic_eye){
                                        startActivity(Intent(this@Main,AccessHub::class.java))
                                    }
                                }

                                Text(
                                    "Vee ${BuildConfig.VERSION_NAME}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = vc.muted,
                                    modifier = Modifier.fillMaxWidth(),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        else -> {
                            val homeScroll=rememberScrollState()
                            var characterVisible by remember { mutableStateOf(true) }
                            val scrolling by remember(homeScroll) { derivedStateOf { homeScroll.isScrollInProgress } }
                            LaunchedEffect(reply){
                                if(reply.isNotBlank() && input.isBlank())homeScroll.animateScrollTo(0)
                            }
                            // HOME
                            val expression = if (session != Turn.IDLE) when (session) {
                                Turn.SPEAKING -> Mood.Speaking
                                Turn.DECODING -> Mood.Thinking
                                else -> Mood.Listening
                            } else if (voice.speaking) Mood.Speaking else mood

                            Column(Modifier.fillMaxSize()) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .verticalScroll(homeScroll)
                                        .padding(top = 2.dp, bottom = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    // Live active plan chip (tap to cancel immediately)
                                    if (planRunning) {
                                        StatusPill(
                                            text = tr("خطة شغّالة • المس للإيقاف", "Plan running • tap to stop"),
                                            container = vc.warningSoft,
                                            contentColor = vc.warning,
                                            borderColor = vc.warning.copy(alpha = 0.35f),
                                            dotColor = vc.warning,
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                PlanRunner.cancel("المستخدم وقف الخطة من الرئيسية")
                                            }
                                        )
                                    }

                                    if (coreMissing > 0) {
                                        NoticeCard(
                                            text = tr("ناقص $coreMissing أذونات أساسية", "$coreMissing core permissions missing"),
                                            action = tr("راجع", "Review"),
                                            onClick = { page = "settings" }
                                        )
                                    }

                                    // Vee, her mode and her line
                                    Box(
                                        Modifier
                                            .size(210.dp)
                                            .clip(CircleShape)
                                            .background(vc.accentSoft)
                                            .padding(10.dp)
                                            .clickable {
                                                if (session != Turn.IDLE) WakeService.current?.interrupt()
                                                else if (voice.speaking) voice.stop()
                                                else if (mood != Mood.Thinking) {
                                                    if (WakeService.current != null) WakeService.current?.begin()
                                                    else {
                                                        react(Mood.Surprised, style.readyLine)
                                                        if (style != Style.FOCUS) voice.say(style.ready)
                                                    }
                                                }
                                            }
                                            .semantics { contentDescription = tr("كلّم Vee", "Talk to Vee") }
                                    ) {
                                        AndroidView(
                                            factory = { Vee3DView(it,settleOnIdle=true).also { v -> vee = v } },
                                            modifier = Modifier.fillMaxSize().onGloballyPositioned { coords ->
                                                characterVisible=!coords.boundsInWindow().isEmpty
                                            },
                                            update = {
                                                it.recolor(tone.toArgb())
                                                it.orbit = false
                                                it.show(expression)
                                                it.setInViewport(characterVisible && !scrolling)
                                            }
                                        )
                                    }
                                    Surface(
                                        color=vc.card,border=BorderStroke(1.dp,vc.cardBorder),
                                        shape=RoundedCornerShape(20.dp,20.dp,20.dp,6.dp)
                                    ){
                                        Text(
                                            text = if (session != Turn.IDLE) WakeService.caption.ifBlank { name }
                                                else if (reply.isEmpty()) tr("جاهزة، نبدأ بإيه؟","Ready. Where should we start?") else reply,
                                            modifier=Modifier.padding(horizontal=16.dp,vertical=10.dp),
                                            style = MaterialTheme.typography.bodyMedium, color = vc.text,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                    if(timely!=null && timely.key!=dismissedRoute && session==Turn.IDLE && input.isBlank() &&
                                        reply.isBlank() && !planRunning && TaskClock.unlocked(this@Main)){
                                        VeeCard{
                                            Text("غالبًا بتبدأ بـ "+installedLabels[timely.value]+" في الوقت ده. نراجع الخطة؟")
                                            Text("اتكررت في نفس الفترة في "+timely.timeHits+" أيام مختلفة.",color=vc.muted)
                                            Row{
                                                TextButton(onClick={
                                                    if(TaskClock.unlocked(this@Main)){
                                                        dismissedRoute=timely.key
                                                        startActivity(Intent(this@Main,CrossReview::class.java).putExtra("learned",timely.key))
                                                    }
                                                }){Text("راجعي الخطة")}
                                                TextButton(onClick={dismissedRoute=timely.key}){Text("مش دلوقتي")}
                                                TextButton(onClick={if(TaskClock.unlocked(this@Main))changeBook{it.forget(timely)}}){Text("انسيها")}
                                            }
                                        }
                                    }else if(searchIdea!=null && session==Turn.IDLE && TaskClock.unlocked(this@Main)){
                                        val label=installedLabels[searchIdea.value].orEmpty()
                                        val term=searchIdea.key.substringAfter('|')
                                        VeeCard(contentPadding=PaddingValues(14.dp)){
                                            Text(tr("أدور على $term في $label؟","Look for $term in $label?"),color=vc.text)
                                            Text(tr("لقيته هناك في ${searchIdea.count} أيام مختلفة.","Found it there on ${searchIdea.count} different days."),style=MaterialTheme.typography.bodySmall,color=vc.muted)
                                            Row {
                                                TextButton(onClick={
                                                    if(!reviewSearchIdea(searchIdea))memoryTick++
                                                }){Text(tr("راجعي الخطة","Review plan"))}
                                                TextButton(onClick={
                                                    if(TaskClock.unlocked(this@Main))changeBook { it.forget(searchIdea) }
                                                }){Text(tr("انسي الاقتراح","Forget suggestion"))}
                                            }
                                        }
                                    }
                                    if(latestAudit!=null){
                                        VeeCard(onClick={page="actions"},contentPadding=PaddingValues(14.dp)){
                                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                                val done=latestAudit.tone==AuditTone.OK
                                                Box(Modifier.size(36.dp).background(if(done)vc.successSoft else vc.subtle,RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center){
                                                    Icon(painterResource(if(done)R.drawable.ic_check else R.drawable.ic_log),null,tint=if(done)vc.success else vc.muted,modifier=Modifier.size(18.dp))
                                                }
                                                Column(Modifier.weight(1f)){
                                                    Text(tr("آخر حاجة","Latest"),style=MaterialTheme.typography.bodySmall,color=vc.muted)
                                                    Text(latestAudit.opLabel+" • "+latestAudit.resultLabel,style=MaterialTheme.typography.bodyMedium,color=vc.text,maxLines=2,overflow=TextOverflow.Ellipsis)
                                                }
                                                Text(tr("السجل","Activity"),color=vc.accent,style=MaterialTheme.typography.labelLarge)
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        QuickChip(tr("رسالة", "Message"), R.drawable.ic_chat,compact=true) {
                                            input = tr("افتحي واتساب وابعتي ", "Open WhatsApp and send "); request.requestFocus()
                                        }
                                        QuickChip(tr("منبّه", "Alarm"), R.drawable.ic_alarm,compact=true) {
                                            input = tr("منبه ", "Alarm "); request.requestFocus()
                                        }
                                        QuickChip(tr("اقري الشاشة", "Read screen"), R.drawable.ic_eye,compact=true) {
                                            startActivity(Intent(this@Main, Vision::class.java))
                                        }
                                        QuickChip(tr("وديني", "Take me"), R.drawable.ic_map,compact=true) {
                                            input = tr("وديني ", "Take me to "); request.requestFocus()
                                        }
                                        QuickChip(tr("جرّب مثال", "Try an example"), R.drawable.ic_spark,compact=true) {
                                            input = TripPlan.EXAMPLE; request.requestFocus()
                                        }
                                    }
                                }

                                // Composer pinned above the tabs
                                Composer(
                                    value = input,
                                    onValueChange = { input = it },
                                    listening = session != Turn.IDLE,
                                    busy = mood == Mood.Thinking,
                                    focus = request,
                                    onMic = { listen() },
                                    onSend = { submit() }
                                )
                            }
                        }
                    }
                }
            }

            // Four tabs: Home, Tasks, Skills, Vee
            if (isPrimaryTab) {
                Surface(
                    color = vc.navContainer,
                    tonalElevation = 0.dp,
                    border = BorderStroke(1.dp, vc.cardBorder)
                ) {
                    NavigationBar(
                        containerColor = Color.Transparent,
                        tonalElevation = 0.dp,
                        windowInsets = WindowInsets(0, 0, 0, 0)
                    ) {
                        primaryTabs.forEach { tab ->
                            val selected = page == tab.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (page != tab.route) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        if (page == "tasks") TaskClock.clear()
                                        page = tab.route
                                    }
                                },
                                icon = {
                                    Icon(
                                        painter = painterResource(tab.iconRes),
                                        contentDescription = tab.label(),
                                        modifier = Modifier.size(22.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label(),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = vc.accent,
                                    selectedTextColor = vc.accent,
                                    indicatorColor = vc.accentSoft,
                                    unselectedIconColor = vc.muted,
                                    unselectedTextColor = vc.muted
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    /** "3 routines • 2 on" for the Skills tab title. */
    private fun skillsSubtitle(): String {
        val rows = SkillClock.load(this)
        val on = rows.count { it.enabled }
        return tr("${rows.size} روتينات • $on شغّالين", "${rows.size} routines • $on on")
    }

}
