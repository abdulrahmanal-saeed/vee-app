package app.vee

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun installedApps(c: Main): List<Installed> {
    LaunchedEffect(c) { DeviceIndex.start(c) }
    return DeviceIndex.apps.value.orEmpty()
}

@Composable
fun AppDirectory(c: Main, choose: (ActionSpec) -> Unit) {
    val vc = LocalVeeColors.current
    val apps = installedApps(c)
    val appLabels = remember(apps) { apps.associate { it.pkg to it.label } }
    var filter by remember { mutableStateOf("") }
    var history by remember { mutableStateOf(true) }
    var lines by remember { mutableStateOf(c.activityLog()) }
    var confirmClear by remember { mutableStateOf(false) }
    val parsedEntries = remember(lines) { lines.map(::parseAuditEntry) }
    val filteredApps = remember(apps, filter) {
        if (filter.isBlank()) apps
        else apps.filter { it.keys.any { k -> k.contains(Spoken.normalized(filter)) } || it.pkg.contains(filter, true) || AppKnowledge.description(it)?.contains(filter)==true }
    }
    val style = remember { c.currentStyle() }
    val suggestions = remember(apps, style) {
        c.book().suggestions(style.name).mapNotNull { m -> apps.find { it.pkg == m.value } }.take(4)
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = vc.card,
            titleContentColor = vc.text,
            textContentColor = vc.muted,
            shape = RoundedCornerShape(24.dp),
            title = { Text(tr("مسح سجل الإجراءات؟", "Clear the activity log?"), style = MaterialTheme.typography.titleLarge) },
            text = { Text(tr("هيمسح آخر ٣٠ سجل من الجهاز فقط. مش بيأثر على المهام أو الملاحظات.", "This clears the last 30 entries from the phone only. Tasks and notes aren't affected.")) },
            confirmButton = {
                TextButton(onClick = {
                    c.prefs.edit().remove("activityLog").apply()
                    lines = emptyList()
                    confirmClear = false
                }) { Text(tr("مسح", "Clear"), color = vc.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(tr("إلغاء", "Cancel")) }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "tabs") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(vc.subtle)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(true to tr("آخر الإجراءات", "Recent actions"), false to tr("التطبيقات وتجهيز طلب", "Apps and quick requests")).forEach { (isHist, label) ->
                    val selected = history == isHist
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) vc.card else Color.Transparent)
                            .clickable {
                                history = isHist
                                if (isHist) lines = c.activityLog()
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) vc.accent else vc.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (history) {
            item(key = "hist_header") {
                VeeCard(
                    containerColor = vc.accentSoft.copy(alpha = if (vc.isDark) 0.55f else 0.7f),
                    borderColor = vc.accent.copy(alpha = 0.2f),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_shield),
                            contentDescription = null,
                            tint = vc.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = tr("آخر ٣٠ خطوة • بدون نصوص رسائل أو أرقام", "Last 30 steps • no message text or numbers"),
                            style = MaterialTheme.typography.bodySmall,
                            color = vc.text,
                            modifier = Modifier.weight(1f)
                        )
                        if (lines.isNotEmpty()) {
                            IconButton(
                                onClick = { confirmClear = true },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_delete),
                                    contentDescription = tr("مسح السجل", "Clear log"),
                                    tint = vc.danger,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (parsedEntries.isEmpty()) {
                item(key = "hist_empty") {
                    VeeCard(contentPadding = PaddingValues(28.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(vc.subtle),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_log),
                                    contentDescription = null,
                                    tint = vc.muted,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Text(tr("لسه مفيش إجراءات", "No actions yet"), style = MaterialTheme.typography.titleMedium)
                            Text(
                                tr("أول ما تنفّذ أمر من الرئيسية، نتيجته ومدته هيظهروا هنا.", "Once you run a command from Home, its result and time show here."),
                                style = MaterialTheme.typography.bodySmall,
                                color = vc.muted
                            )
                        }
                    }
                }
            } else {
                items(parsedEntries.size) { index ->
                    val entry = parsedEntries[index]
                    AuditEntryCard(
                        entry = entry,
                        appLabel = entry.pkg.takeIf { it.isNotBlank() }?.let { appLabels[it] }
                    )
                }
            }
        } else {
            item(key = "ops") {
                VeeCard {
                    SectionHeader(tr("تجهيز طلب سريع", "Quick request"))
                    Operation.entries.filter { it != Operation.APP }.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { op ->
                                FilledTonalButton(
                                    onClick = { choose(ActionSpec(op)) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = vc.subtle,
                                        contentColor = vc.text
                                    ),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                                ) {
                                    Text(shown(op.title), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            if (suggestions.isNotEmpty()) {
                item(key = "suggestions") {
                    VeeCard {
                        SectionHeader(tr("اقتراحات لوضع ${style.title}", "Suggestions for ${style.label}"))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            suggestions.take(3).forEach { app ->
                                AssistChip(
                                    onClick = { choose(ActionSpec(Operation.APP, app.label, app = app.pkg)) },
                                    label = { Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    shape = CircleShape
                                )
                            }
                        }
                    }
                }
            }

            item(key = "search_header") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionHeader(tr("التطبيقات المثبّتة (${filteredApps.size})", "Installed apps (${filteredApps.size})"))
                    OutlinedTextField(
                        value = filter,
                        onValueChange = { filter = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        label = { Text(tr("ابحث بالاسم أو الوظيفة أو الحزمة", "Search by name, function or package")) },
                        trailingIcon = if (filter.isNotEmpty()) {
                            {
                                IconButton(onClick = { filter = "" }) {
                                    Icon(painterResource(R.drawable.ic_close), contentDescription = tr("مسح البحث", "Clear search"), modifier = Modifier.size(18.dp))
                                }
                            }
                        } else null
                    )
                }
            }

            items(items = filteredApps, key = { it.pkg }) { app ->
                VeeCard(
                    onClick = { choose(ActionSpec(Operation.APP, app.label, app = app.pkg)) },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(vc.accentSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_apps),
                                contentDescription = null,
                                tint = vc.accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.label,
                                style = MaterialTheme.typography.titleSmall,
                                color = vc.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(AppKnowledge.description(app) ?: tr("الوظيفة مش محددة", "Function not set"),style=MaterialTheme.typography.bodySmall,color=vc.muted)
                            LtrText(app.pkg, style = MaterialTheme.typography.labelSmall, color = vc.muted)
                        }
                        Icon(
                            painter = painterResource(R.drawable.ic_chevron_left),
                            contentDescription = null,
                            tint = vc.muted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ActionReview(c: Main, ticket: Ticket, finish: (String) -> Unit) {
    val vc = LocalVeeColors.current
    val initial = ticket.spec
    val op = initial.op
    val zone = remember { ZoneId.systemDefault() }
    var draft by remember { mutableStateOf(initial.copy(day = Actions.date(initial.day, LocalDate.now(zone))?.toString().orEmpty())) }
    val apps = installedApps(c)
    var filter by remember { mutableStateOf("") }
    var people by remember { mutableStateOf(emptyList<Person>()) }
    var chosen by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var confirmed by remember { mutableStateOf<ActionSpec?>(null) }
    var remaining by remember { mutableIntStateOf(30) }
    var busy by remember { mutableStateOf(false) }
    var audience by remember { mutableStateOf(if (c.currentStyle() == Style.WORK) Audience.CLIENT else Audience.FRIEND) }
    var autoApology by remember { mutableStateOf(initial.apology) }
    val memory = remember { c.book() }
    var prompt by remember { mutableStateOf("") }
    var offer by remember { mutableStateOf<CloudPlan?>(null) }
    val scope = rememberCoroutineScope()
    val communication = op == Operation.CHAT || op == Operation.DIAL

    fun update(s: ActionSpec) {
        draft = s
        confirmed = null
        status = ""
        offer = null
    }

    LaunchedEffect(audience, draft.app, autoApology) {
        if (autoApology) {
            val selected = if (draft.app in memory.excluded) Tone.default(audience) else memory.tone(audience)
            update(draft.copy(body = selected.apology(), authored = true))
        }
    }

    fun lookup() {
        val query = draft.target
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { c.searchPeople(query) } }
            if (draft.target != query || Handoff.current !== ticket) return@launch
            people = result.getOrDefault(emptyList())
            status = when {
                result.isFailure -> tr("مقدرش أقرأ الأسماء. اكتب الرقم بنفسك", "I can't read contacts. Type the number yourself")
                people.isEmpty() -> tr("مفيش تطابق. راجع الاسم أو اكتب الرقم", "No match. Check the name or type the number")
                people.size > 1 -> tr("فيه أكتر من رقم. اختار المقصود", "There's more than one number. Pick the right one")
                else -> tr("اختار الرقم لتأكيد المستلم", "Pick the number to confirm the recipient")
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok && Handoff.current === ticket) lookup() else status = tr("مش هقرأ جهات الاتصال. تقدر تكتب الرقم يدويًا", "I won't read contacts. You can type the number")
    }

    fun cancel() {
        Handoff.cancel(c, ticket)
        finish(tr("اتلغى الطلب", "Request cancelled"))
    }

    LaunchedEffect(ticket) {
        while (isActive) {
            if(ticket.expires==Long.MAX_VALUE){delay(250); continue}
            remaining = ((ticket.expires - SystemClock.elapsedRealtime() + 999) / 1000).toInt().coerceAtLeast(0)
            if (remaining == 0) {
                Handoff.cancel(c, ticket, tr("انتهت المهلة", "Timed out"))
                finish(tr("انتهت المهلة واتلغى الطلب", "Timed out and the request was cancelled"))
                break
            }
            delay(250)
        }
    }

    val event = Actions.event(draft.day, draft.time, zone, Instant.now())
    val phone = Actions.international(draft.target)
    val valid = when (op) {
        Operation.CHAT -> phone != null && draft.body.isNotBlank() && apps.any { it.pkg == draft.app }
        Operation.DIAL -> Actions.number(draft.target) != null
        Operation.EVENT -> event != null && draft.target.isNotBlank()
        Operation.EMAIL -> android.util.Patterns.EMAIL_ADDRESS.matcher(draft.target).matches() && draft.body.isNotBlank()
        Operation.RIDE -> draft.target.isNotBlank() && apps.any { it.pkg == draft.app }
        Operation.APP -> apps.any { it.pkg == draft.app }
        Operation.PDF -> true
    }
    val review = confirmed == draft
    val cloud = offer
    val urgent = remaining <= 10

    AlertDialog(
        onDismissRequest = { cancel() },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        containerColor = vc.card,
        titleContentColor = vc.text,
        textContentColor = vc.text,
        shape = RoundedCornerShape(26.dp),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = shown(op.title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                if(op==Operation.APP && initial.choices.size>1) StatusPill(
                    text = tr("$remaining ث", "$remaining s"),
                    container = if (urgent) vc.dangerSoft else vc.warningSoft,
                    contentColor = if (urgent) vc.danger else vc.warning
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(op.next, style = MaterialTheme.typography.bodySmall, color = vc.muted)
                if (cloud != null) {
                    VeeCard(containerColor = vc.accentSoft, borderColor = vc.accent.copy(alpha = 0.25f)) {
                        Text(tr("صياغة فقط عبر Cloudflare إلى", "Wording only, through Cloudflare to"), style = MaterialTheme.typography.labelMedium, color = vc.muted)
                        LtrText(cloud.destination, style = MaterialTheme.typography.titleSmall, color = vc.text)
                        Text(cloud.text, style = MaterialTheme.typography.bodyMedium)
                        Text(tr("مش هنبعت الرقم أو الاسم من جهات الاتصال.", "The number and contact name aren't sent."), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                    }
                    Button(
                        enabled = !busy,
                        onClick = {
                            offer = null
                            busy = true
                            scope.launch {
                                val r = withContext(Dispatchers.IO) { Cloud.ask(c, cloud) }
                                busy = false
                                if (Handoff.current !== ticket || SystemClock.elapsedRealtime() >= minOf(ticket.expires,cloud.until) || !Cloud.enabled(c)) return@launch
                                if (r.generated) { autoApology = false; update(draft.copy(body = r.text, authored = true)) } else status = r.text
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) { Text(tr("موافق على الصياغة فقط", "OK, wording only")) }
                    TextButton(onClick = { offer = null }, modifier = Modifier.fillMaxWidth()) { Text(tr("رجوع من غير مشاركة", "Back without sharing")) }
                } else if (busy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(tr("بجهّز المسودة…", "Preparing the draft…"), style = MaterialTheme.typography.bodyMedium)
                    }
                } else if (review) {
                    VeeCard(containerColor = vc.subtle, borderColor = vc.cardBorder) {
                        Text(tr("راجع البيانات قبل فتح التطبيق", "Check the details before opening the app"), style = MaterialTheme.typography.titleSmall)
                        if (chosen.isNotEmpty()) Text(chosen, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        if (draft.app.isNotBlank()) {
                            Text(apps.find { it.pkg == draft.app }?.label.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                            LtrText(draft.app, style = MaterialTheme.typography.labelSmall, color = vc.muted)
                        }
                        if (op == Operation.CHAT) LtrText("+$phone", style = MaterialTheme.typography.bodyMedium, color = vc.text)
                        else if (draft.target.isNotEmpty()) Text(draft.target, style = MaterialTheme.typography.bodyMedium)
                        if (op == Operation.EVENT) Text(tr("$event • ساعة واحدة", "$event • one hour"), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        if (draft.body.isNotEmpty()) {
                            HorizontalDivider(color = vc.cardBorder)
                            Text(draft.body, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    TextButton(onClick = { confirmed = null }) { Text(tr("تعديل وإعادة المراجعة", "Edit and review again")) }
                } else {
                    if (op == Operation.CHAT) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Messenger.entries.forEach { m ->
                                val installed = apps.any { it.pkg == m.pkg } && m.pkg !in c.book().excluded
                                FilterChip(
                                    selected = draft.app == m.pkg,
                                    enabled = installed,
                                    onClick = { update(draft.copy(app = m.pkg)) },
                                    label = { Text(m.title + when { installed -> ""; DeviceIndex.apps.value == null -> tr(" • جاري التحميل", " • loading"); else -> tr(" • غير متاح", " • not available") }, maxLines = 1) }
                                )
                            }
                        }
                    }
                    if (op != Operation.PDF && op != Operation.APP) {
                        val fieldLabel = when (op) {
                            Operation.DIAL, Operation.CHAT -> tr("الاسم أو الرقم", "Name or number")
                            Operation.EMAIL -> tr("البريد الإلكتروني", "Email")
                            Operation.EVENT -> tr("عنوان الموعد", "Event title")
                            else -> tr("الوجهة", "Destination")
                        }
                        if (op == Operation.EMAIL) {
                            LtrOutlinedTextField(
                                value = draft.target,
                                onValueChange = {
                                    chosen = ""; people = emptyList()
                                    update(draft.copy(target = it))
                                },
                                label = fieldLabel
                            )
                        } else {
                            OutlinedTextField(
                                value = draft.target,
                                onValueChange = {
                                    chosen = ""; people = emptyList()
                                    update(draft.copy(target = it))
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                label = { Text(fieldLabel) },
                                singleLine = true
                            )
                        }
                    }
                    if (communication) {
                        if (chosen.isNotEmpty()) StatusPill(chosen, vc.accentSoft, vc.accent, iconRes = R.drawable.ic_check)
                        if (draft.target.isNotBlank() && Actions.number(draft.target) == null) {
                            TextButton(onClick = {
                                if (c.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) lookup()
                                else permission.launch(Manifest.permission.READ_CONTACTS)
                            }) { Text(tr("بحث محلي في جهات الاتصال", "Search contacts on the phone")) }
                            people.forEach { person ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(vc.subtle)
                                        .clickable {
                                            chosen = person.name; people = emptyList()
                                            update(draft.copy(target = person.number))
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(person.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                    LtrText(person.number, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        } else if (op == Operation.CHAT) {
                            if (phone != null) LtrText("WhatsApp +$phone", style = MaterialTheme.typography.labelMedium, color = vc.success)
                            else Text(tr("اكتب الرقم مع مفتاح الدولة أو موبايل مصري", "Type the number with the country code, or an Egyptian mobile"), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        }
                    }
                    if (op == Operation.CHAT || op == Operation.EMAIL) {
                        OutlinedTextField(
                            value = draft.body,
                            onValueChange = { autoApology = false; update(draft.copy(body = it)) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            minLines = 2,
                            maxLines = 5,
                            label = { Text(if (draft.authored) tr("مسودة Vee • راجعها", "Vee's draft • check it") else tr("نص الرسالة", "Message text")) }
                        )
                        val available = draft.app !in memory.excluded
                        val tone = if (available) memory.tone(audience) else Tone.default(audience)
                        Text(tr("اختار أسلوب المسودة", "Pick the draft's style"), style = MaterialTheme.typography.labelLarge)
                        AudiencePicker(audience) { audience = it }
                        Text(tone.describe(), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        if (autoApology) Text(tr("تغيير المستلم هنا بيعدّل صيغة الاعتذار لحد ما تكتب بنفسك.", "Changing the recipient here updates the apology wording until you write your own."), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        else if (draft.body.isNotBlank()) Text(tr("تغيير الأسلوب ينطبق على الصياغة الجديدة. نصك الحالي محفوظ.", "The new style applies to new wording. Your current text is kept."), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        if (!available) Text(tr("التطبيق مستبعد. بستخدم الأسلوب الافتراضي بس.", "This app is excluded. I only use the default style."), style = MaterialTheme.typography.bodySmall, color = vc.warning)
                        if (draft.body.isBlank()) {
                            TextButton(onClick = { autoApology = true; update(draft.copy(body = tone.apology(), authored = true)) }) {
                                Text(tr("جهّزي اعتذار عن الحضور محليًا", "Prepare an apology on the phone"))
                            }
                        }
                        if (Cloud.enabled(c)) {
                            OutlinedTextField(
                                value = prompt,
                                onValueChange = { prompt = it },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                label = { Text(tr("اختياري • تعليمات صياغة لـ Vee", "Optional • wording notes for Vee")) }
                            )
                            TextButton(
                                enabled = prompt.isNotBlank(),
                                onClick = {
                                    offer = CloudPlan.create(tone.writingRequest(audience, prompt), false, SystemClock.elapsedRealtime())?.copy(until = minOf(ticket.expires,SystemClock.elapsedRealtime()+30000))
                                    if (offer == null) status = tr("راجع التعليمات واحذف أي أسرار", "Check the notes and remove any secrets")
                                }
                            ) { Text(tr("مراجعة طلب الصياغة", "Review the wording request")) }
                        }
                    }
                    if (op == Operation.EVENT) {
                        Text(tr("وقت الجهاز • ${zone.id} • مدة الموعد ساعة", "Phone time • ${zone.id} • one-hour event"), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        val h = draft.time.substringBefore(":").toIntOrNull()
                        if (h != null && h in 0..23 && ":" in draft.time) {
                            val m = draft.time.substringAfter(":")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = h < 12, onClick = { update(draft.copy(time = "${h % 12}:$m")) }, label = { Text(tr("صباحًا", "AM")) })
                                FilterChip(selected = h >= 12, onClick = { update(draft.copy(time = "${h % 12 + 12}:$m")) }, label = { Text(tr("مساءً", "PM")) })
                            }
                        }
                        LtrOutlinedTextField(
                            value = draft.day,
                            onValueChange = { update(draft.copy(day = it)) },
                            label = tr("التاريخ YYYY-MM-DD", "Date YYYY-MM-DD"),
                            placeholder = "2027-01-01"
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { update(draft.copy(day = LocalDate.now(zone).toString())) }) { Text(tr("النهارده", "Today")) }
                            TextButton(onClick = { update(draft.copy(day = LocalDate.now(zone).plusDays(1).toString())) }) { Text(tr("بكرة", "Tomorrow")) }
                        }
                        LtrOutlinedTextField(
                            value = draft.time,
                            onValueChange = { update(draft.copy(time = it)) },
                            label = tr("الساعة HH:mm (٢٤ ساعة)", "Time HH:mm (24 hours)"),
                            placeholder = "17:30"
                        )
                        if (event == null) Text(tr("اختار وقت مستقبلي صالح في منطقتك", "Pick a valid future time in your time zone"), style = MaterialTheme.typography.bodySmall, color = vc.warning)
                    }
                    if (op == Operation.RIDE) {
                        Text(tr("هفتح التطبيق بس. الوجهة مش هتتنقل تلقائيًا.", "I'll only open the app. The destination won't be passed on."), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        if (initial.app.isNotEmpty()) Text(tr("طلبت ${initial.app}، اختار التطبيق من القائمة", "You asked for ${initial.app}. Pick the app from the list"), style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            value = filter,
                            onValueChange = { filter = it },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            label = { Text(tr("اختار تطبيق التوصيل", "Pick the ride app")) }
                        )
                        val matches = apps.filter { a ->
                            if (filter.isBlank()) Regex("careem|uber|indrive|in.driver|didi|كريم|أوبر|ديدي|اندرايف", RegexOption.IGNORE_CASE).containsMatchIn(a.label + " " + a.pkg)
                            else a.label.contains(filter, true)
                        }
                        if (matches.isEmpty()) Text(tr("ابحث باسم التطبيق المثبّت", "Search installed apps by name"), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        matches.forEach { a ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (a.pkg == draft.app) vc.accentSoft else vc.subtle)
                                    .clickable { update(draft.copy(app = a.pkg)) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(a.label, style = MaterialTheme.typography.bodyMedium)
                                    LtrText(a.pkg, style = MaterialTheme.typography.labelSmall)
                                }
                                if (a.pkg == draft.app) Icon(painterResource(R.drawable.ic_check), null, tint = vc.accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    if (op == Operation.APP) {
                        if(initial.choices.isNotEmpty()){
                            Text(tr("أنهي تطبيق تقصد بـ «", "Which app do you mean by «")+draft.target+"»؟",style=MaterialTheme.typography.titleSmall)
                            if(c.book().enabled && MemoryBook.validAlias(initial.target)){
                                Row(verticalAlignment=Alignment.CenterVertically){
                                    Checkbox(draft.alias.isNotEmpty(),{ checked -> update(draft.copy(alias=if(checked)initial.target else "")) })
                                    Text(tr("افتكري اختياري على الموبايل", "Remember my choice on the phone"))
                                }
                            }
                            if(initial.choices.size>6) OutlinedTextField(value=filter,onValueChange={filter=it},label={Text(tr("دور في تطبيقاتك", "Search your apps"))})
                        } else Text(draft.target, style = MaterialTheme.typography.titleSmall)
                        apps.filter { a ->
                            if (initial.choices.isNotEmpty()) a.pkg in initial.choices && a.keys.any { it.contains(Spoken.normalized(filter)) }
                            else if (initial.alias == "واتس الشغل") Messenger.entries.any { it.pkg == a.pkg }
                            else if (initial.app.isEmpty()) Actions.key(a.label) == Actions.key(initial.target)
                            else a.pkg == initial.app
                        }.forEach { app ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (app.pkg == draft.app) vc.accentSoft else vc.subtle)
                                    .clickable { update(draft.copy(app = app.pkg)) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) { Text(app.label); LtrText(app.pkg, style = MaterialTheme.typography.bodySmall, color = vc.muted) }
                                if (app.pkg == draft.app) Icon(painterResource(R.drawable.ic_check), null, tint = vc.accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall, color = vc.accent)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = valid && !busy && offer == null,
                onClick = {
                    if (!review) { ticket.review(SystemClock.elapsedRealtime()); confirmed = draft } else finish(Handoff.dispatch(c, ticket, draft, zone))
                },
                shape = CircleShape
            ) { Text(if (review) tr("فتح التطبيق", "Open app") else tr("مراجعة", "Review")) }
        },
        dismissButton = {
            TextButton(onClick = { cancel() }) { Text(tr("إلغاء", "Cancel")) }
        }
    )
}
