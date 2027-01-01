package app.vee

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

// Shared pieces of the 2027-01 design: light first, Arabic RTL and English LTR, one accent colour
// taken from Vee's shell. Vee herself (model, moves, wardrobe) is unchanged.

/** The mode names of [Style] in the app language. */
val Style.label: String get() = when (this) {
    Style.HOME -> tr("البيت", "Home")
    Style.WORK -> tr("الشغل", "Work")
    Style.NIGHT -> tr("بالليل", "Night")
    Style.FOCUS -> tr("تركيز", "Focus")
}

/** The line under Vee on Home. Speech keeps the Arabic [Style.ready]. */
val Style.readyLine: String get() = if (!Lang.english) ready else when (this) {
    Style.HOME -> "I'm here. Tell me what's on your mind."
    Style.WORK -> "Ready. What should we start with?"
    Style.NIGHT -> "I'm with you. What do you need?"
    Style.FOCUS -> "With you."
}

/** Arrows and chevrons are drawn for right-to-left. Flip them in English. */
fun Modifier.mirrorInLtr(): Modifier = if (Lang.english) this.graphicsLayer { scaleX = -1f } else this

@Composable
fun QuickChip(label: String, iconRes: Int, compact:Boolean=false, onClick: () -> Unit) {
    val vc = LocalVeeColors.current
    Surface(
        shape = CircleShape,
        color = vc.card,
        border = BorderStroke(1.dp, vc.cardBorder),
        modifier = Modifier.clip(CircleShape).clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.heightIn(min = if(compact)36.dp else 44.dp).padding(horizontal = if(compact)10.dp else 14.dp, vertical = if(compact)6.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(painterResource(iconRes), null, tint = vc.accent, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = vc.text)
        }
    }
}

/** List row with an icon tile, title, optional second line and a chevron. */
@Composable
fun LinkRow(title: String, subtitle: String = "", iconRes: Int, trailing: String = "", onClick: () -> Unit) {
    val vc = LocalVeeColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(vc.accentSoft),
            contentAlignment = Alignment.Center
        ) {
            Icon(painterResource(iconRes), null, tint = vc.accent, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = vc.text)
            if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = vc.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (trailing.isNotEmpty()) Text(trailing, style = MaterialTheme.typography.labelMedium, color = vc.muted)
        Icon(
            painterResource(R.drawable.ic_chevron_left), null, tint = vc.muted,
            modifier = Modifier.size(16.dp).mirrorInLtr()
        )
    }
}

/** Row with a title, a second line and a switch that controls a setting. */
@Composable
fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val vc = LocalVeeColors.current
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = vc.text)
            if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = vc.muted)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Small set of equal choices (appearance, language). */
@Composable
fun ChoiceRow(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, label ->
            FilterChip(
                selected = i == selected,
                onClick = { onSelect(i) },
                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/** Pill-shaped segmented control at the top of a tab. */
@Composable
fun SegmentRow(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val vc = LocalVeeColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(vc.subtle)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .clip(CircleShape)
                    .background(if (on) vc.card else Color.Transparent)
                    .clickable { onSelect(i) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) vc.accent else vc.muted,
                    maxLines = 1
                )
            }
        }
    }
}

/** One-line warning with an action, e.g. missing permissions on Home. */
@Composable
fun NoticeCard(text: String, action: String, onClick: () -> Unit) {
    val vc = LocalVeeColors.current
    VeeCard(
        containerColor = vc.warningSoft,
        borderColor = vc.warning.copy(alpha = 0.35f),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(painterResource(R.drawable.ic_warning), null, tint = vc.warning, modifier = Modifier.size(18.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, color = vc.warning, modifier = Modifier.weight(1f))
            Text(action, style = MaterialTheme.typography.labelLarge, color = vc.warning)
        }
    }
}

/** Home composer: one pill with the text field, the mic and send. */
@Composable
fun Composer(
    value: String,
    onValueChange: (String) -> Unit,
    listening: Boolean,
    busy: Boolean,
    focus: FocusRequester,
    onMic: () -> Unit,
    onSend: () -> Unit
) {
    val vc = LocalVeeColors.current
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = vc.card,
        border = BorderStroke(1.dp, vc.cardBorder),
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
    ) {
        Row(
            Modifier.padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f).focusRequester(focus),
                maxLines = 4,
                placeholder = {
                    Text(
                        tr("اكتب طلبك أو اضغط واتكلم…", "Type or tap to talk…"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = vc.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() })
            )
            if (value.isNotBlank()) {
                IconButton(
                    onClick = onSend,
                    enabled = !busy,
                    modifier = Modifier.size(48.dp).clip(CircleShape).background(vc.accent)
                ) {
                    Icon(
                        painterResource(R.drawable.ic_send), tr("نفّذ", "Run"), tint = vc.onAccent,
                        modifier = Modifier.size(20.dp).mirrorInLtr()
                    )
                }
            } else {
                IconButton(
                    onClick = onMic,
                    modifier = Modifier.size(48.dp).clip(CircleShape).background(if (listening) vc.danger else vc.accent)
                ) {
                    Icon(
                        painterResource(if (listening) R.drawable.ic_close else R.drawable.ic_mic),
                        if (listening) tr("إنهاء المحادثة", "End conversation") else tr("اتكلم", "Talk"),
                        tint = if (listening) Color.White else vc.onAccent,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

/** Notes, now a part of Tasks. */
@Composable
fun NotesList(notes: List<String>, onDelete: (Int) -> Unit) {
    val vc = LocalVeeColors.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (notes.isEmpty()) {
            VeeCard {
                Text(tr("مفيش ملاحظات", "No notes yet"), style = MaterialTheme.typography.titleSmall)
                Text(
                    tr("قولي «ملاحظة» وبعدها اللي عايز تحفظه.", "Say \"note\" and then what you want to keep."),
                    style = MaterialTheme.typography.bodySmall,
                    color = vc.muted
                )
            }
        }
        notes.forEachIndexed { index, n ->
            VeeCard(contentPadding = PaddingValues(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(n, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { onDelete(index) }) { Text(tr("حذف", "Delete"), color = vc.danger) }
                }
            }
        }
    }
}

/** Skills tab: teach a skill, your routines, and ready examples. Editing opens the skill builder. */
@Composable
fun SkillsTab(onTeach: () -> Unit, onExample: (String) -> Unit) {
    val vc = LocalVeeColors.current
    val c = androidx.compose.ui.platform.LocalContext.current
    val version = SkillClock.revision
    val rows = remember(version) { SkillClock.load(c) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        VeeCard(containerColor = vc.accentSoft, borderColor = vc.accent.copy(alpha = .25f), onClick = onTeach) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(vc.accent), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_plus), null, tint = vc.onAccent, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(tr("علّمني مهارة", "Teach me a skill"), style = MaterialTheme.typography.titleMedium, color = vc.text)
                    Text(
                        tr("خطوة بخطوة، وكل خطوة بتستنى اللي قبلها", "Step by step. Each step waits for the one before."),
                        style = MaterialTheme.typography.bodySmall,
                        color = vc.muted
                    )
                }
            }
        }

        SectionHeader(tr("روتيناتي", "My routines"), actionLabel = if (rows.isNotEmpty()) tr("إدارة", "Manage") else null, onAction = onTeach)
        if (rows.isEmpty()) {
            VeeCard {
                Text(tr("لسه مفيش روتينات", "No routines yet"), style = MaterialTheme.typography.titleSmall)
                Text(
                    tr("قولي «علّمني…» أو ابدأ من «علّمني مهارة».", "Say \"teach me…\" or start from Teach me a skill."),
                    style = MaterialTheme.typography.bodySmall,
                    color = vc.muted
                )
            }
        } else VeeCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
            rows.forEachIndexed { i, r ->
                if (i > 0) HorizontalDivider(color = vc.cardBorder)
                LinkRow(
                    title = r.name,
                    subtitle = shown(r.rule.label) + (if (r.timed) " • ${r.clock}" else ""),
                    iconRes = R.drawable.ic_star,
                    trailing = if (r.enabled) tr("شغّال", "On") else tr("واقف", "Off"),
                    onClick = onTeach
                )
            }
        }

        SectionHeader(tr("خطط جاهزة", "Ready plans"))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickChip(tr("مشوار", "Trip"), R.drawable.ic_map) { onExample(TripPlan.EXAMPLE) }
            QuickChip(tr("منبّه", "Alarm"), R.drawable.ic_alarm) { onExample(tr("منبه ", "Alarm ")) }
            QuickChip(tr("رسالة", "Message"), R.drawable.ic_chat) { onExample(tr("افتحي واتساب وابعتي ", "Open WhatsApp and send ")) }
        }
        Text(
            tr("الخطوات الحسّاسة بتستنى موافقتك حتى في الروتين", "Sensitive steps wait for your yes, even in a routine"),
            style = MaterialTheme.typography.bodySmall,
            color = vc.muted
        )
    }
}

/** The Vee tab: her card, then studio, memory, activity, screen reading, wallpaper and settings. */
@Composable
fun VeeHub(tone: Color, styleLabel: String, latestCount: Int, floating: Boolean, open: (String) -> Unit) {
    val vc = LocalVeeColors.current
    val wearing = VeeLook.worn.values.mapNotNull { VeeLook.item(it)?.title?.let(::shown) }.take(2)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        VeeCard(onClick = { open("studio") }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(96.dp)) {
                    AndroidView(
                        factory = { Vee3DView(it,settleOnIdle=true) },
                        modifier = Modifier.fillMaxSize(),
                        update = { it.recolor(tone.toArgb()); it.orbit = false; it.show(Mood.Idle) }
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Vee", style = MaterialTheme.typography.titleLarge, color = vc.text)
                    StatusPill(styleLabel, vc.accentSoft, vc.accent, dotColor = vc.success)
                    Text(
                        if (wearing.isEmpty()) tr("لابسة: من غير إكسسوار", "Wearing: nothing extra")
                        else tr("لابسة: ", "Wearing: ") + wearing.joinToString(tr("، ", ", ")),
                        style = MaterialTheme.typography.bodySmall,
                        color = vc.muted
                    )
                }
            }
        }
        VeeCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
            LinkRow(tr("استوديو Vee", "Vee studio"), tr("الدولاب والحركات", "Wardrobe and moves"), R.drawable.ic_palette) { open("studio") }
            HorizontalDivider(color = vc.cardBorder)
            LinkRow(tr("الذاكرة", "Memory"), tr("اللي اتعلمته وأسلوب الكتابة", "What I learned and writing style"), R.drawable.ic_hud) { open("memory") }
            HorizontalDivider(color = vc.cardBorder)
            LinkRow(tr("السجل", "Activity"), tr("$latestCount تنفيذ محفوظ", "$latestCount saved runs"), R.drawable.ic_log) { open("actions") }
            HorizontalDivider(color = vc.cardBorder)
            LinkRow(tr("فهم الشاشة", "Read the screen"), tr("صورة، PDF، لقطة", "Picture, PDF, screenshot"), R.drawable.ic_eye) { open("vision") }
            HorizontalDivider(color = vc.cardBorder)
            LinkRow(
                tr("الخلفية والكرة", "Wallpaper and bubble"),
                if (floating) tr("الكرة العايمة شغّالة", "Floating bubble is on") else tr("الكرة العايمة مقفولة", "Floating bubble is off"),
                R.drawable.ic_apps
            ) { open("designer") }
            HorizontalDivider(color = vc.cardBorder)
            LinkRow(tr("الإعدادات", "Settings"), tr("الأمان والصوت والذكاء", "Safety, voice and AI"), R.drawable.ic_settings) { open("settings") }
        }
    }
}

/** Reminder repeat names for the screen. [Cycle.label] stays Arabic because saved text uses it. */
val Cycle.shown: String get() = if (!Lang.english) label else when (this) {
    Cycle.ONCE -> "Once"
    Cycle.DAILY -> "Daily"
    Cycle.WEEKLY -> "Weekly"
    Cycle.MONTHLY -> "Monthly"
    Cycle.WORK -> "Sun to Thu"
    Cycle.LOW -> "Low battery"
    Cycle.CHARGE -> "On charger"
    Cycle.MATCH -> "Notification arrives"
    Cycle.ABSENT -> "No notification"
    Cycle.PRICE -> "Price drops"
    Cycle.DOWNLOAD -> "Download done"
}

/**
 * First run: welcome and privacy promise, permissions one by one with the reason, and how to call Vee.
 * Shown once (pref "onboarded"); "Later" skips and everything stays in Settings.
 */
@Composable
fun Onboarding(
    tone: Color,
    permissions: List<PermissionItem>,
    onEnable: (String) -> Unit,
    floating: Boolean,
    onFloating: (Boolean) -> Unit,
    onDone: () -> Unit
) {
    val vc = LocalVeeColors.current
    var step by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    androidx.activity.compose.BackHandler(step > 0) { step-- }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
        if (step > 0) {
            Text(
                tr("خطوة ${step + 1} من ٣", "Step ${step + 1} of 3"),
                style = MaterialTheme.typography.labelMedium,
                color = vc.muted
            )
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = if (step == 0) Alignment.CenterHorizontally else Alignment.Start
        ) {
            when (step) {
                0 -> {
                    Spacer(Modifier.height(24.dp))
                    Box(Modifier.size(220.dp)) {
                        AndroidView(
                            factory = { Vee3DView(it) },
                            modifier = Modifier.fillMaxSize(),
                            update = { it.recolor(tone.toArgb()); it.orbit = false; it.show(Mood.Wink) }
                        )
                    }
                    Text(tr("أهلاً، أنا ڤي", "Hi, I'm Vee"), style = MaterialTheme.typography.headlineMedium, color = vc.text)
                    Text(
                        tr("بفهم المصري، بفتح التطبيقات وبجهّز طلباتك، وبتأكد إن الحاجة اتعملت قبل ما أقولك خلصت.",
                            "I understand Egyptian Arabic, open apps and prepare what you ask, and I check it's done before I say so."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = vc.muted,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    VeeCard {
                        Promise(R.drawable.ic_lock, tr("الذاكرة والسجل على موبايلك بس", "Memory and activity stay on your phone"))
                        Promise(R.drawable.ic_shield, tr("مفيش إرسال أو حجز من غير ما تشوفه", "Nothing is sent or booked without you seeing it"))
                        Promise(R.drawable.ic_close, tr("تقدر توقّفني في أي لحظة", "You can stop me at any moment"))
                    }
                }
                1 -> {
                    Text(tr("الأذونات اللي محتاجاها", "Permissions I need"), style = MaterialTheme.typography.headlineSmall, color = vc.text)
                    Text(
                        tr("الأربعة الأولانيين أساسيين. الباقي ممكن تسيبه دلوقتي وتفعّله بعدين من الإعدادات.",
                            "The first four are the core ones. You can leave the rest for later in Settings."),
                        style = MaterialTheme.typography.bodySmall,
                        color = vc.muted
                    )
                    val core = setOf("mic", "overlay", "accessibility", "notifications")
                    val ordered = permissions.sortedBy { if (it.id in core) 0 else 1 }
                    VeeCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                        ordered.forEachIndexed { i, item ->
                            if (i > 0) HorizontalDivider(color = vc.cardBorder)
                            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(item.title, style = MaterialTheme.typography.titleSmall, color = vc.text)
                                    Text(item.hint, style = MaterialTheme.typography.bodySmall, color = vc.muted)
                                }
                                if (item.granted) StatusPill(tr("مسموح", "Allowed"), vc.successSoft, vc.success, dotColor = vc.success)
                                else if (item.id in core) FilledTonalButton(onClick = { onEnable(item.id) }, shape = CircleShape) { Text(tr("اسمح", "Allow")) }
                                else TextButton(onClick = { onEnable(item.id) }) { Text(tr("اختياري", "Optional"), color = vc.muted) }
                            }
                        }
                    }
                    val ready = permissions.count { it.id in core && it.granted }
                    Text(
                        tr("$ready من ٤ أساسيين • تقدر تسحب أي إذن من إعدادات أندرويد", "$ready of 4 core • you can remove any permission in Android settings"),
                        style = MaterialTheme.typography.bodySmall,
                        color = vc.muted
                    )
                }
                else -> {
                    Text(tr("إزاي تناديني", "How to call me"), style = MaterialTheme.typography.headlineSmall, color = vc.text)
                    VeeCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                        SwitchRow(
                            title = tr("لمسة على الكرة العايمة", "Tap the floating bubble"),
                            subtitle = tr("أمر واحد وبعدها الميكروفون يتقفل. لما تناديني بكبر في نص الشاشة.", "One command, then the mic closes. When you call me I grow to the middle of the screen."),
                            checked = floating,
                            onChange = onFloating
                        )
                        HorizontalDivider(color = vc.cardBorder)
                        Column(Modifier.padding(vertical = 10.dp)) {
                            Text(tr("النداء «يا Vee» / Hey Vee", "The wake word \"Hey Vee\""), style = MaterialTheme.typography.titleSmall, color = vc.text)
                            Text(
                                tr("الميكروفون شغّال محليًا والشاشة مفتوحة، وبياكل بطارية أكتر. تفعّله من الإعدادات › الصوت.",
                                    "The mic listens on the phone while the screen is on, and uses more battery. Turn it on in Settings › Voice."),
                                style = MaterialTheme.typography.bodySmall,
                                color = vc.muted
                            )
                        }
                        HorizontalDivider(color = vc.cardBorder)
                        Column(Modifier.padding(vertical = 10.dp)) {
                            Text(tr("زرار المساعد في الموبايل", "The phone's assistant button"), style = MaterialTheme.typography.titleSmall, color = vc.text)
                            Text(tr("ضغطة طويلة على زرار الهوم", "Long press the home button"), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (step == 1) {
                TextButton(onClick = { step = 2 }, modifier = Modifier.weight(1f).height(52.dp)) { Text(tr("بعدين", "Later")) }
            }
            Button(
                onClick = { if (step < 2) step++ else onDone() },
                modifier = Modifier.weight(if (step == 1) 1f else 2f).height(52.dp),
                shape = CircleShape
            ) {
                Text(
                    when (step) {
                        0 -> tr("يلا نبدأ", "Let's start")
                        1 -> tr("كمّل", "Continue")
                        else -> tr("خلصنا، ادخل على Vee", "Done, open Vee")
                    }
                )
            }
        }
    }
}

@Composable
private fun Promise(iconRes: Int, text: String) {
    val vc = LocalVeeColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(painterResource(iconRes), null, tint = vc.accent, modifier = Modifier.size(18.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = vc.text)
    }
}
