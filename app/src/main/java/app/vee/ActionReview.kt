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
            title = { Text("مسح سجل الإجراءات؟", style = MaterialTheme.typography.titleLarge) },
            text = { Text("هيمسح آخر ٣٠ سجل من الجهاز فقط. مش بيأثر على المهام أو الملاحظات.") },
            confirmButton = {
                TextButton(onClick = {
                    c.prefs.edit().remove("activityLog").apply()
                    lines = emptyList()
                    confirmClear = false
                }) { Text("مسح", color = vc.danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("إلغاء") }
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
                listOf(true to "آخر الإجراءات", false to "التطبيقات وتجهيز طلب").forEach { (isHist, label) ->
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
                            text = "آخر ٣٠ خطوة • بدون نصوص رسائل أو أرقام",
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
                                    contentDescription = "مسح السجل",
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
                            Text("لسه مفيش إجراءات", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "أول ما تنفّذ أمر من الرئيسية، نتيجته ومدته هيظهروا هنا.",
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
                    SectionHeader("تجهيز طلب سريع")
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
                                    Text(op.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                        SectionHeader("اقتراحات لوضع ${style.title}")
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
                    SectionHeader("التطبيقات المثبّتة (${filteredApps.size})")
                    OutlinedTextField(
                        value = filter,
                        onValueChange = { filter = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        label = { Text("ابحث بالاسم أو الوظيفة أو الحزمة") },
                        trailingIcon = if (filter.isNotEmpty()) {
                            {
                                IconButton(onClick = { filter = "" }) {
                                    Icon(painterResource(R.drawable.ic_close), contentDescription = "مسح البحث", modifier = Modifier.size(18.dp))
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
                            Text(AppKnowledge.description(app) ?: "الوظيفة مش محددة",style=MaterialTheme.typography.bodySmall,color=vc.muted)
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
                result.isFailure -> "مقدرش أقرأ الأسماء. اكتب الرقم بنفسك"
                people.isEmpty() -> "مفيش تطابق. راجع الاسم أو اكتب الرقم"
                people.size > 1 -> "فيه أكتر من رقم. اختار المقصود"
                else -> "اختار الرقم لتأكيد المستلم"
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok && Handoff.current === ticket) lookup() else status = "مش هقرأ جهات الاتصال. تقدر تكتب الرقم يدويًا"
    }

    fun cancel() {
        Handoff.cancel(c, ticket)
        finish("اتلغى الطلب")
    }

    LaunchedEffect(ticket) {
        while (isActive) {
            if(ticket.expires==Long.MAX_VALUE){delay(250); continue}
            remaining = ((ticket.expires - SystemClock.elapsedRealtime() + 999) / 1000).toInt().coerceAtLeast(0)
            if (remaining == 0) {
                Handoff.cancel(c, ticket, "انتهت المهلة")
                finish("انتهت المهلة واتلغى الطلب")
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
                    text = op.title,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                if(op==Operation.APP && initial.choices.size>1) StatusPill(
                    text = "$remaining ث",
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
                        Text("صياغة فقط عبر Cloudflare إلى", style = MaterialTheme.typography.labelMedium, color = vc.muted)
                        LtrText(cloud.destination, style = MaterialTheme.typography.titleSmall, color = vc.text)
                        Text(cloud.text, style = MaterialTheme.typography.bodyMedium)
                        Text("مش هنبعت الرقم أو الاسم من جهات الاتصال.", style = MaterialTheme.typography.bodySmall, color = vc.muted)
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
                    ) { Text("موافق على الصياغة فقط") }
                    TextButton(onClick = { offer = null }, modifier = Modifier.fillMaxWidth()) { Text("رجوع من غير مشاركة") }
                } else if (busy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("بجهّز المسودة…", style = MaterialTheme.typography.bodyMedium)
                    }
                } else if (review) {
                    VeeCard(containerColor = vc.subtle, borderColor = vc.cardBorder) {
                        Text("راجع البيانات قبل فتح التطبيق", style = MaterialTheme.typography.titleSmall)
                        if (chosen.isNotEmpty()) Text(chosen, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        if (draft.app.isNotBlank()) {
                            Text(apps.find { it.pkg == draft.app }?.label.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                            LtrText(draft.app, style = MaterialTheme.typography.labelSmall, color = vc.muted)
                        }
                        if (op == Operation.CHAT) LtrText("+$phone", style = MaterialTheme.typography.bodyMedium, color = vc.text)
                        else if (draft.target.isNotEmpty()) Text(draft.target, style = MaterialTheme.typography.bodyMedium)
                        if (op == Operation.EVENT) Text("$event • ساعة واحدة", style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        if (draft.body.isNotEmpty()) {
                            HorizontalDivider(color = vc.cardBorder)
                            Text(draft.body, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    TextButton(onClick = { confirmed = null }) { Text("تعديل وإعادة المراجعة") }
                } else {
                    if (op == Operation.CHAT) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Messenger.entries.forEach { m ->
                                val installed = apps.any { it.pkg == m.pkg } && m.pkg !in c.book().excluded
                                FilterChip(
                                    selected = draft.app == m.pkg,
                                    enabled = installed,
                                    onClick = { update(draft.copy(app = m.pkg)) },
                                    label = { Text(m.title + when { installed -> ""; DeviceIndex.apps.value == null -> " • جاري التحميل"; else -> " • غير متاح" }, maxLines = 1) }
                                )
                            }
                        }
                    }
                    if (op != Operation.PDF && op != Operation.APP) {
                        val fieldLabel = when (op) {
                            Operation.DIAL, Operation.CHAT -> "الاسم أو الرقم"
                            Operation.EMAIL -> "البريد الإلكتروني"
                            Operation.EVENT -> "عنوان الموعد"
                            else -> "الوجهة"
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
                            }) { Text("بحث محلي في جهات الاتصال") }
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
                            else Text("اكتب الرقم مع مفتاح الدولة أو موبايل مصري", style = MaterialTheme.typography.bodySmall, color = vc.muted)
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
                            label = { Text(if (draft.authored) "مسودة Vee • راجعها" else "نص الرسالة") }
                        )
                        val available = draft.app !in memory.excluded
                        val tone = if (available) memory.tone(audience) else Tone.default(audience)
                        Text("اختار أسلوب المسودة", style = MaterialTheme.typography.labelLarge)
                        AudiencePicker(audience) { audience = it }
                        Text(tone.describe(), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        if (autoApology) Text("تغيير المستلم هنا بيعدّل صيغة الاعتذار لحد ما تكتب بنفسك.", style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        else if (draft.body.isNotBlank()) Text("تغيير الأسلوب ينطبق على الصياغة الجديدة. نصك الحالي محفوظ.", style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        if (!available) Text("التطبيق مستبعد. بستخدم الأسلوب الافتراضي بس.", style = MaterialTheme.typography.bodySmall, color = vc.warning)
                        if (draft.body.isBlank()) {
                            TextButton(onClick = { autoApology = true; update(draft.copy(body = tone.apology(), authored = true)) }) {
                                Text("جهّزي اعتذار عن الحضور محليًا")
                            }
                        }
                        if (Cloud.enabled(c)) {
                            OutlinedTextField(
                                value = prompt,
                                onValueChange = { prompt = it },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                label = { Text("اختياري • تعليمات صياغة لـ Vee") }
                            )
                            TextButton(
                                enabled = prompt.isNotBlank(),
                                onClick = {
                                    offer = CloudPlan.create(tone.writingRequest(audience, prompt), false, SystemClock.elapsedRealtime())?.copy(until = minOf(ticket.expires,SystemClock.elapsedRealtime()+30000))
                                    if (offer == null) status = "راجع التعليمات واحذف أي أسرار"
                                }
                            ) { Text("مراجعة طلب الصياغة") }
                        }
                    }
                    if (op == Operation.EVENT) {
                        Text("وقت الجهاز • ${zone.id} • مدة الموعد ساعة", style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        val h = draft.time.substringBefore(":").toIntOrNull()
                        if (h != null && h in 0..23 && ":" in draft.time) {
                            val m = draft.time.substringAfter(":")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = h < 12, onClick = { update(draft.copy(time = "${h % 12}:$m")) }, label = { Text("صباحًا") })
                                FilterChip(selected = h >= 12, onClick = { update(draft.copy(time = "${h % 12 + 12}:$m")) }, label = { Text("مساءً") })
                            }
                        }
                        LtrOutlinedTextField(
                            value = draft.day,
                            onValueChange = { update(draft.copy(day = it)) },
                            label = "التاريخ YYYY-MM-DD",
                            placeholder = "2027-01-01"
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { update(draft.copy(day = LocalDate.now(zone).toString())) }) { Text("النهارده") }
                            TextButton(onClick = { update(draft.copy(day = LocalDate.now(zone).plusDays(1).toString())) }) { Text("بكرة") }
                        }
                        LtrOutlinedTextField(
                            value = draft.time,
                            onValueChange = { update(draft.copy(time = it)) },
                            label = "الساعة HH:mm (٢٤ ساعة)",
                            placeholder = "17:30"
                        )
                        if (event == null) Text("اختار وقت مستقبلي صالح في منطقتك", style = MaterialTheme.typography.bodySmall, color = vc.warning)
                    }
                    if (op == Operation.RIDE) {
                        Text("هفتح التطبيق بس. الوجهة مش هتتنقل تلقائيًا.", style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        if (initial.app.isNotEmpty()) Text("طلبت ${initial.app}، اختار التطبيق من القائمة", style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            value = filter,
                            onValueChange = { filter = it },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            label = { Text("اختار تطبيق التوصيل") }
                        )
                        val matches = apps.filter { a ->
                            if (filter.isBlank()) Regex("careem|uber|indrive|in.driver|didi|كريم|أوبر|ديدي|اندرايف", RegexOption.IGNORE_CASE).containsMatchIn(a.label + " " + a.pkg)
                            else a.label.contains(filter, true)
                        }
                        if (matches.isEmpty()) Text("ابحث باسم التطبيق المثبّت", style = MaterialTheme.typography.bodySmall, color = vc.muted)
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
                            Text("أنهي تطبيق تقصد بـ «"+draft.target+"»؟",style=MaterialTheme.typography.titleSmall)
                            if(c.book().enabled && MemoryBook.validAlias(initial.target)){
                                Row(verticalAlignment=Alignment.CenterVertically){
                                    Checkbox(draft.alias.isNotEmpty(),{ checked -> update(draft.copy(alias=if(checked)initial.target else "")) })
                                    Text("افتكري اختياري على الموبايل")
                                }
                            }
                            if(initial.choices.size>6) OutlinedTextField(value=filter,onValueChange={filter=it},label={Text("دور في تطبيقاتك")})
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
            ) { Text(if (review) "فتح التطبيق" else "مراجعة") }
        },
        dismissButton = {
            TextButton(onClick = { cancel() }) { Text("إلغاء") }
        }
    )
}
