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

private data class NavTab(val route: String, val label: String, val iconRes: Int)

private val primaryTabs = listOf(
    NavTab("home", "الرئيسية", R.drawable.ic_home),
    NavTab("tasks", "المهام", R.drawable.ic_tasks),
    NavTab("actions", "السجل", R.drawable.ic_log),
    NavTab("settings", "الإعدادات", R.drawable.ic_settings)
)

private val settingsSubPages = setOf("faces", "personality", "designer", "intelligence", "memory")
private val homeSubPages = setOf("notes")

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
            result.resultCode != RESULT_OK || uri == null -> "اتلغى الاختيار"
            uri.scheme != "content" -> "ملف غير مدعوم"
            else -> try {
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                "طلبت عرض الملف"
            } catch (_: ActivityNotFoundException) {
                "مفيش قارئ PDF"
            } catch (_: SecurityException) {
                "النظام رفض عرض الملف"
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
        var name by remember { mutableStateOf(prefs.getString("displayName", "Vee") ?: "Vee") }
        var jitConfirm by remember { mutableStateOf(prefs.getBoolean("jitPlanConfirm", false)) }
        var directSend by remember { mutableStateOf(prefs.getBoolean("directSend", false)) }
        var systemSpeech by remember { mutableStateOf(prefs.getBoolean("dotSystemSpeech",false)) }
        var speechOptions by remember { mutableStateOf(false) }
        if(speechOptions){
            AlertDialog(
                onDismissRequest={speechOptions=false},
                title={Text("سماع الدوت")},
                text={Text("بعد لمس الدوت، محرّك النظام بالمصري ممكن يبعت صوت الأمر لـ Google أو مزوّد السماع على جهازك. من غير نت هنستخدم السماع المحلي. النداء في الخلفية منفصل، وصوت الردود من إعدادات الصوت.")},
                confirmButton={ TextButton(onClick={
                    prefs.edit().putBoolean("dotSystemSpeech",true).apply()
                    systemSpeech=true; speechOptions=false
                }){Text("تفعيل سماع النظام")} },
                dismissButton={ TextButton(onClick={
                    prefs.edit().putBoolean("dotSystemSpeech",false).apply()
                    systemSpeech=false; speechOptions=false
                }){Text("محلي فقط")} }
            )
        }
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
        val prompt = if (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < 12) "صباح الخير" else "مساء الخير"

        fun react(m: Mood, message: String) {
            job?.cancel()
            mood = m
            reply = message
            job = scope.launch { delay(3800); mood = Mood.Idle }
        }

        LaunchedEffect(reply) {
            delay(30000)
            if (understanding.expire(android.os.SystemClock.elapsedRealtime())) {
                reply = "انتهت المهلة واتلغى الطلب"
                mood = Mood.Idle
            }
        }

        val heard = transcript
        val timeout = Handoff.expired
        LaunchedEffect(timeout) {
            if (timeout != null) {
                voice.stop()
                react(Mood.Idle, "انتهت المهلة واتلغى الطلب")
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
            reply = "بفكّر…"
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
                    react(result.mood,result.text)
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
                    if (TaskClock.quick(this@Main, taskDraft, command)) { react(Mood.Wink, "اتحفظ التذكير"); return@launch }
                    TaskClock.propose(taskDraft)
                    mood = Mood.Idle; reply = ""
                    return@launch
                }
                val start=android.os.SystemClock.elapsedRealtime()
                val local=decideLocal(understanding,command,start)
                val decision=IntentKnowledge.route(this@Main,command,local,start)
                if(!foreground || !TaskClock.unlocked(this@Main))return@launch
                if(sendIfExplicit(command,decision){foreground && hasWindowFocus()}){
                    mood=Mood.Wink;reply="فتحت واتساب";return@launch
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
                title={Text("ده اللي سمعته")},
                text={
                    Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                        Text("عدّل اللي سمعته أو اكتب التفاصيل الناقصة.",style=MaterialTheme.typography.bodySmall)
                        OutlinedTextField(value=corrected,onValueChange={corrected=it},label={Text("الأمر")},maxLines=5)
                    }
                },
                confirmButton={ TextButton(enabled=corrected.isNotBlank(),onClick={
                    if(transcript===heard && foreground && android.os.SystemClock.elapsedRealtime()<heard.until &&
                        !getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked) {
                        transcript=null
                        submit(corrected)
                    } else transcript=null
                }) { Text("نفّذ") } },
                dismissButton={ TextButton(onClick={transcript=null}) { Text("إلغاء") } }
            )
        }

        fun startManual() {
            if(prefs.getBoolean("wakeOptIn",false)) startForegroundService(Intent(this, WakeService::class.java).setAction("manual"))
            else startActivity(Intent(this,TapVoice::class.java))
        }

        val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            resumeTick++
            if (ok) startManual() else react(Mood.Confused, "ممكن تكتب طلبك من غير الميكروفون")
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
        BackHandler(page != "home") {
            if (page == "tasks") TaskClock.clear()
            page = when (page) {
                in settingsSubPages -> "settings"
                in homeSubPages -> "home"
                else -> "home"
            }
        }

        LaunchedEffect(tasksOpen, TaskClock.request) {
            if (tasksOpen > 0 || TaskClock.request != null) { page = "tasks"; tasksOpen = 0 }
        }
        LaunchedEffect(ask) {
            if (ask > 0) {
                page = "home"
                react(Mood.Wink, "اكتب طلبك…")
                withFrameNanos { }
                request.requestFocus()
            }
        }

        val permissions = remember(resumeTick, floating) { checkAppPermissions(this@Main) }
        val coreMissing = remember(permissions) {
            permissions.count { it.id in setOf("mic", "overlay", "accessibility", "notifications") && !it.granted }
        }
        val latestAudit = remember(logTick, page) { activityLog().firstOrNull()?.let { parseAuditEntry(it) } }
        val installedLabels = installedApps(this@Main).associate { it.pkg to it.label }
        val cloudOn = Cloud.publicVoice(this@Main)
        val planRunning = PlanRunner.isActive()

        Column(Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isPrimaryTab) {
                    Text(
                        text = when (page) {
                            "home" -> name
                            "tasks" -> "المهام والمتابعة"
                            "actions" -> "السجل والتطبيقات"
                            else -> "الإعدادات"
                        },
                        style = if (page == "home") MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                        color = vc.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (page == "home") {
                        StatusPill(
                            text = if(cloudOn) "محلي + صوت" else "محلي",
                            container = if (cloudOn) vc.accentSoft else vc.card,
                            contentColor = if (cloudOn) vc.accent else vc.muted,
                            borderColor = vc.cardBorder,
                            dotColor = if (cloudOn) vc.success else vc.muted,
                            onClick = { page = "intelligence" }
                        )
                        StatusPill(
                            text = if (jitConfirm) "JIT" else "مجمّعة",
                            container = if (jitConfirm) vc.warningSoft else vc.card,
                            contentColor = if (jitConfirm) vc.warning else vc.muted,
                            borderColor = vc.cardBorder,
                            onClick = { page = "settings" }
                        )
                    }
                } else {
                    IconButton(
                        onClick = {
                            page = if (page in settingsSubPages) "settings" else "home"
                        },
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(vc.card)
                            .border(1.dp, vc.cardBorder, CircleShape)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_back),
                            contentDescription = "رجوع",
                            tint = vc.text,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = when (page) {
                            "memory" -> "ذاكرة Vee"
                            "intelligence" -> "الذكاء والخصوصية"
                            "faces" -> "استوديو Vee"
                            "personality" -> "شخصية Vee"
                            "designer" -> "خلفية Vee"
                            "notes" -> "ملاحظاتي"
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
                        fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                    },
                    label = "pageTransition"
                ) { currentPage ->
                    when (currentPage) {
                        "actions" -> {
                            AppDirectory(this@Main) { spec ->
                                page = "home"
                                Handoff.begin(this@Main, spec)
                            }
                        }

                        "memory" -> {
                            MemoryPanel()
                        }

                        "tasks" -> {
                            TasksPanel()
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
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 24.dp)
                            ) {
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

                        "notes" -> {
                            Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (saved.isEmpty()) {
                                    VeeCard {
                                        Text(
                                            "اكتب «ملاحظة» وبعدها اللي عايز تحفظه.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = vc.muted
                                        )
                                    }
                                }
                                saved.forEachIndexed { index, n ->
                                    VeeCard(contentPadding = PaddingValues(14.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(n, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                            TextButton(onClick = {
                                                saved = saved.filterIndexed { i, _ -> i != index }
                                                prefs.edit().putString("notes", org.json.JSONArray(saved).toString()).apply()
                                            }) { Text("حذف", color = vc.danger) }
                                        }
                                    }
                                }
                            }
                        }

                        "faces" -> {
                            Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    Modifier
                                        .size(280.dp)
                                        .background(Brush.radialGradient(listOf(tone.copy(alpha = .24f), Color.Transparent)))
                                        .clip(CircleShape)
                                ) {
                                    AndroidView(
                                        factory = { Vee3DView(it).also { v -> vee = v } },
                                        modifier = Modifier.fillMaxSize(),
                                        update = { it.recolor(tone.toArgb()); it.orbit = true }
                                    )
                                }
                                VeeStudio(vee, ink, vc.card.copy(alpha = 0.85f), tone.toArgb(), choose)
                            }
                        }

                        "settings" -> {
                            Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 20.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                // Appearance & Character
                                SectionHeader("المظهر والشخصية")
                                VeeCard {
                                    Text("وضع الألوان", style = MaterialTheme.typography.titleSmall)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        ThemeMode.entries.forEach { m ->
                                            FilterChip(
                                                selected = selectedTheme == m,
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onThemeMode(m)
                                                },
                                                label = { Text(m.label) },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                    Text(
                                        "الافتراضي: تلقائي حسب النظام (فاتح/داكن).",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = vc.muted
                                    )
                                    HorizontalDivider(color = vc.cardBorder)
                                    Palette(tone, choose)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(
                                            onClick = { page = "personality" },
                                            modifier = Modifier.weight(1f),
                                            shape = CircleShape
                                        ) { Text("الشخصية") }
                                        FilledTonalButton(
                                            onClick = { page = "designer" },
                                            modifier = Modifier.weight(1f),
                                            shape = CircleShape
                                        ) { Text("الخلفية") }
                                    }
                                    Button(
                                        onClick = { page = "faces" },
                                        modifier = Modifier.fillMaxWidth().height(48.dp),
                                        shape = CircleShape
                                    ) {
                                        Icon(painterResource(R.drawable.ic_palette), null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("استوديو Vee 3D")
                                    }
                                }

                                // Top-level Safety & Execution Controls (Stage 4)
                                SectionHeader("الأمان وتنفيذ الخطط")
                                VeeCard {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("تأكيد قبل كل خطوة حسّاسة (JIT)", style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                if (jitConfirm) "ينفّذ الآمن ويقف قبل كل خطوة حسّاسة"
                                                else "الافتراضي: مراجعة مجمّعة واحدة قبل البدء",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = vc.muted
                                            )
                                        }
                                        Switch(
                                            checked = jitConfirm,
                                            onCheckedChange = {
                                                jitConfirm = it
                                                prefs.edit().putBoolean("jitPlanConfirm", it).apply()
                                            }
                                        )
                                    }
                                    HorizontalDivider(color = vc.cardBorder)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("إرسال مباشر في واتساب بعد التحقق", style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                "يتحقق من عنوان المحادثة وخانة الكتابة، ولو فشل يسيب المسودة.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = vc.muted
                                            )
                                        }
                                        Switch(
                                            checked = directSend,
                                            onCheckedChange = {
                                                directSend = it
                                                prefs.edit().putBoolean("directSend", it).apply()
                                            }
                                        )
                                    }
                                    HorizontalDivider(color = vc.cardBorder)
                                    SettingsLinkRow("الذكاء والخصوصية والربط السحابي", R.drawable.ic_spark) { page = "intelligence" }
                                }

                                // Permissions Readiness
                                SectionHeader("الأذونات والجاهزية")
                                PermissionsReadinessCard(items = permissions, onEnable = ::enablePermission)

                                // Voice & Bubble
                                SectionHeader("الصوت والكرة العايمة")
                                VeeCard {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("الكرة العايمة", style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                if (floating) "اسحبها لأي جنب، المسها للمقاطعة أو التحدث."
                                                else "اسمح بالظهور فوق التطبيقات للتشغيل.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = vc.muted
                                            )
                                        }
                                        Switch(checked = floating, onCheckedChange = { toggle(it) })
                                    }
                                    HorizontalDivider(color = vc.cardBorder)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("نطق الردود", style = MaterialTheme.typography.titleSmall)
                                            Text(voice.status, style = MaterialTheme.typography.bodySmall, color = vc.muted)
                                        }
                                        Switch(
                                            checked = audible,
                                            onCheckedChange = {
                                                audible = it
                                                prefs.edit().putBoolean("voice", it).apply()
                                                if (!it) voice.stop()
                                            }
                                        )
                                    }
                                    TextButton(
                                        enabled = voice.ready && audible,
                                        onClick = { voice.say("أهلاً، أنا ڤي. تحب أساعدك في إيه النهارده؟") }
                                    ) { Text("جرّب صوت الجهاز") }
                                    ConversationSettings(voice, floating)
                                    if (floating) MotionSettings()
                                }

                                // Tools & Data
                                SectionHeader("الأدوات والبيانات")
                                VeeCard {
                                    SettingsLinkRow("مهاراتي والروتينات (علّمني)", R.drawable.ic_star) {
                                        startActivity(Intent(this@Main, SkillActivity::class.java))
                                    }
                                    HorizontalDivider(color = vc.cardBorder)
                                    SettingsLinkRow("فهم الشاشة والصور والمستندات", R.drawable.ic_eye) {
                                        startActivity(Intent(this@Main, Vision::class.java))
                                    }
                                    HorizontalDivider(color = vc.cardBorder)
                                    SettingsLinkRow("الذاكرة وأسلوب الكتابة", R.drawable.ic_hud) { page = "memory" }
                                    HorizontalDivider(color = vc.cardBorder)
                                    SettingsLinkRow("ملاحظاتي المحفوظة", R.drawable.ic_note) { page = "notes" }
                                }
                            }
                        }

                        else -> {
                            val homeScroll=rememberScrollState()
                            LaunchedEffect(reply){
                                if(reply.isNotBlank() && input.isBlank())homeScroll.animateScrollTo(0)
                            }
                            // HOME HUB
                            val expression = if (session != Turn.IDLE) when (session) {
                                Turn.SPEAKING -> Mood.Speaking
                                Turn.DECODING -> Mood.Thinking
                                else -> Mood.Listening
                            } else if (voice.speaking) Mood.Speaking else mood

                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(homeScroll)
                                    .padding(top = 4.dp, bottom = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                // Live active plan chip (tap to cancel immediately)
                                if (planRunning) {
                                    StatusPill(
                                        text = "خطة قيد التنفيذ • اضغط للإيقاف",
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

                                // Compact missing permissions banner
                                if (coreMissing > 0) {
                                    VeeCard(
                                        containerColor = vc.warningSoft,
                                        borderColor = vc.warning.copy(alpha = 0.35f),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                        onClick = { page = "settings" }
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_warning),
                                                contentDescription = null,
                                                tint = vc.warning,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = "فيه $coreMissing أذونات ناقصة — اضغط للمراجعة",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = vc.warning,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Icon(
                                                painter = painterResource(R.drawable.ic_chevron_left),
                                                contentDescription = null,
                                                tint = vc.warning,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }

                                // Compact 3D Vee character stage + greeting
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Box(
                                        Modifier
                                            .size(186.dp)
                                            .background(Brush.radialGradient(listOf(vc.accent.copy(alpha = .20f), Color.Transparent)))
                                            .clip(CircleShape)
                                            .clickable {
                                                if (session != Turn.IDLE) WakeService.current?.interrupt()
                                                else if (voice.speaking) voice.stop()
                                                else if (mood != Mood.Thinking) {
                                                    if (WakeService.current != null) WakeService.current?.begin()
                                                    else {
                                                        react(Mood.Surprised, style.ready)
                                                        if (style != Style.FOCUS) voice.say(style.ready)
                                                    }
                                                }
                                            }
                                    ) {
                                        AndroidView(
                                            factory = { Vee3DView(it).also { v -> vee = v } },
                                            modifier = Modifier.fillMaxSize().onGloballyPositioned { coords ->
                                                vee?.setInViewport(!coords.boundsInWindow().isEmpty)
                                            },
                                            update = { it.recolor(tone.toArgb()); it.orbit = false; it.show(expression) }
                                        )
                                    }
                                    Text(
                                        text = if (session != Turn.IDLE) WakeService.caption.ifBlank { name }
                                        else if (reply.isEmpty()) prompt else reply,
                                        style = MaterialTheme.typography.titleLarge,
                                        color = vc.text,
                                        textAlign = TextAlign.Center
                                    )
                                    StatusPill(
                                        text = "${style.title} • ${style.greeting}",
                                        container = vc.subtle,
                                        contentColor = vc.muted,
                                        onClick = { page = "personality" }
                                    )
                                }

                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                                    TextButton(onClick={speechOptions=true}){
                                        Text(if(systemSpeech)"سماع الدوت • النظام" else "سماع الدوت • محلي",style=MaterialTheme.typography.labelMedium)
                                    }
                                    if(Voice.lastSource.isNotEmpty()) Text("آخر صوت • "+Voice.lastSource,style=MaterialTheme.typography.labelSmall,color=vc.muted,modifier=Modifier.weight(1f),textAlign=TextAlign.End)
                                }
                                if(IntentKnowledge.status.isNotEmpty()) Text(IntentKnowledge.status,style=MaterialTheme.typography.labelSmall,color=vc.muted)
                                // Main expandable Command Composer Card
                                VeeCard(
                                    shape = RoundedCornerShape(26.dp),
                                    contentPadding = PaddingValues(14.dp)
                                ) {
                                    OutlinedTextField(
                                        value = input,
                                        onValueChange = { input = it },
                                        modifier = Modifier.fillMaxWidth().focusRequester(request),
                                        minLines = 2,
                                        maxLines = 4,
                                        placeholder = {
                                            Text(
                                                "اكتب طلبك… مثلًا: افتحي واتساب وابعتي لأحمد أنا وصلت",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = vc.muted
                                            )
                                        },
                                        shape = RoundedCornerShape(18.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedContainerColor = vc.subtle.copy(alpha = 0.65f),
                                            unfocusedContainerColor = vc.subtle.copy(alpha = 0.65f),
                                            focusedBorderColor = vc.accent,
                                            unfocusedBorderColor = Color.Transparent
                                        ),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                        keyboardActions = KeyboardActions(onSend = { submit() })
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        IconButton(
                                            onClick = { listen() },
                                            modifier = Modifier
                                                .size(46.dp)
                                                .clip(CircleShape)
                                                .background(if (session != Turn.IDLE) vc.danger else vc.accentSoft)
                                        ) {
                                            Icon(
                                                painter = painterResource(if (session != Turn.IDLE) R.drawable.ic_close else R.drawable.ic_mic),
                                                contentDescription = if (session != Turn.IDLE) "إنهاء المحادثة" else "تحدث",
                                                tint = if (session != Turn.IDLE) Color.White else vc.accent,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                input = TripPlan.EXAMPLE
                                                request.requestFocus()
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Text("جرّب مثال", style = MaterialTheme.typography.labelLarge, color = vc.muted)
                                        }
                                        Spacer(Modifier.weight(1f))
                                        Button(
                                            onClick = { submit() },
                                            enabled = input.isNotBlank() && mood != Mood.Thinking,
                                            shape = CircleShape,
                                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                                        ) {
                                            Text("نفّذ", style = MaterialTheme.typography.labelLarge)
                                            Spacer(Modifier.width(6.dp))
                                            Icon(
                                                painter = painterResource(R.drawable.ic_send),
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }

                                // Quick Action Chips
                                SectionHeader("أوامر سريعة")
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    QuickChip("رسالة واتساب", R.drawable.ic_chat) {
                                        input = "افتحي واتساب وابعتي "; request.requestFocus()
                                    }
                                    QuickChip("حالة البطارية", R.drawable.ic_star) {
                                        input = "البطارية كام؟"; request.requestFocus()
                                    }
                                    QuickChip("توقيت القاهرة", R.drawable.ic_alarm) {
                                        input = "الساعة كام في القاهرة؟"; request.requestFocus()
                                    }
                                    QuickChip("زوّدي ٩٠ دقيقة وافتحي الحاسبة", R.drawable.ic_alarm) {
                                        input = "زودي عليها ٩٠ دقيقة وافتحي الحاسبة"; request.requestFocus()
                                    }
                                    QuickChip("بحث على الشاشة", R.drawable.ic_apps) {
                                        input = "افتحي الإعدادات ودوري على البطارية"; request.requestFocus()
                                    }
                                    QuickChip("خطة فتح", R.drawable.ic_star) {
                                        input = "خططي لفتح "; request.requestFocus()
                                    }
                                    QuickChip("فتح تطبيق ومهمة", R.drawable.ic_apps) {
                                        input = "افتحي "; request.requestFocus()
                                    }
                                    QuickChip("منبّه", R.drawable.ic_alarm) {
                                        input = "منبه "; request.requestFocus()
                                    }
                                    QuickChip("خريطة", R.drawable.ic_map) {
                                        input = "وديني "; request.requestFocus()
                                    }
                                    QuickChip("مهاراتي", R.drawable.ic_star) {
                                        startActivity(Intent(this@Main, SkillActivity::class.java))
                                    }
                                    QuickChip("ملاحظاتي", R.drawable.ic_note) {
                                        page = "notes"
                                    }
                                }

                                // Last Execution Summary Card
                                SectionHeader(
                                    title = "آخر تنفيذ",
                                    actionLabel = "السجل الكامل",
                                    onAction = { page = "actions" }
                                )
                                if (latestAudit != null) {
                                    AuditEntryCard(
                                        entry = latestAudit,
                                        appLabel = installedLabels[latestAudit.pkg],
                                        onClick = { page = "actions" }
                                    )
                                } else {
                                    VeeCard(
                                        onClick = { page = "actions" },
                                        contentPadding = PaddingValues(14.dp)
                                    ) {
                                        Text(
                                            "لسه مفيش تنفيذات مسجلة. السجل يحفظ اسم العملية والتطبيق والنتيجة والمدة فقط بدون نصوص رسائل أو أرقام.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = vc.muted
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Persistent 4-tab RTL Material 3 NavigationBar on primary screens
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
                                        contentDescription = tab.label,
                                        modifier = Modifier.size(22.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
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

    @Composable
    private fun QuickChip(label: String, iconRes: Int, onClick: () -> Unit) {
        val vc = LocalVeeColors.current
        Surface(
            shape = CircleShape,
            color = vc.card,
            border = BorderStroke(1.dp, vc.cardBorder),
            modifier = Modifier.clip(CircleShape).clickable(onClick = onClick)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = vc.accent,
                    modifier = Modifier.size(16.dp)
                )
                Text(label, style = MaterialTheme.typography.labelLarge, color = vc.text)
            }
        }
    }

    @Composable
    private fun SettingsLinkRow(title: String, iconRes: Int, onClick: () -> Unit) {
        val vc = LocalVeeColors.current
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onClick)
                .padding(vertical = 8.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(vc.accentSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = vc.accent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(title, style = MaterialTheme.typography.bodyMedium, color = vc.text, modifier = Modifier.weight(1f))
            Icon(
                painter = painterResource(R.drawable.ic_chevron_left),
                contentDescription = null,
                tint = vc.muted,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
