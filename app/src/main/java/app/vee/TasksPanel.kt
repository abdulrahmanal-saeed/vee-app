package app.vee

import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun moment(ms: Long) =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM/yyyy • HH:mm"))

private fun fresh(): TaskDraft {
    val at = LocalDateTime.now().plusHours(1)
    return TaskDraft(date = at.toLocalDate().toString(), time = at.toLocalTime().toString().take(5))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Main.TasksPanel() {
    val vc = LocalVeeColors.current
    val pending = TaskClock.request
    var edit by remember { mutableStateOf<Reminder?>(null) }
    var draft by remember { mutableStateOf<TaskDraft?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("") }
    val scroll = rememberScrollState()
    var saving by remember { mutableStateOf(false) }
    var remaining by remember { mutableIntStateOf(30) }
    var permissionRefresh by remember { mutableIntStateOf(0) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionRefresh++; message = if (it) tr("التنبيهات متاحة", "Notifications are on") else tr("التنبيهات مقفولة، راجع الإذن", "Notifications are off, check the permission")
    }
    val rows = remember(TaskClock.version) { TaskClock.load(this) }
    val allowed = remember(TaskClock.version, permissionRefresh) { TaskClock.allowed(this) }
    val access = remember(TaskClock.version, permissionRefresh) { TaskClock.access(this) }
    val apps = installedApps(this)

    fun close() { TaskClock.clear(); edit = null; draft = null; filter = ""; saving = false }
    fun replace(r: Reminder, next: Reminder?) {
        message = if (TaskClock.replace(this, next, r)) next?.result ?: tr("اتمسحت المهمة", "Task deleted") else TaskClock.warning
    }
    fun start(r: Reminder?) {
        TaskClock.clear(); message = ""; filter = ""; edit = r
        draft = if (r == null) fresh() else TaskDraft.edit(r, ZoneId.systemDefault(), System.currentTimeMillis())
    }

    LaunchedEffect(pending) {
        if (pending != null) {
            edit = null; message = ""; draft = pending.draft
            while (true) {
                remaining = ((pending.expires - SystemClock.elapsedRealtime() + 999) / 1000).toInt().coerceAtLeast(0)
                if (remaining == 0) { close(); message = tr("انتهت المهلة من غير حفظ", "Timed out without saving"); break }
                delay(200)
            }
        }
    }
    var timed by remember { mutableStateOf(false) }
    LaunchedEffect(pending, draft != null) {
        if (pending != null) timed = true
        else if (timed && draft != null) { close(); message = tr("انتهت المهلة من غير حفظ", "Timed out without saving"); timed = false }
        else timed = false
    }
    LaunchedEffect(draft != null, tab) { scroll.scrollTo(0) }
    LaunchedEffect(Unit) { while (true) { delay(2500); permissionRefresh++ } }
    BackHandler(draft != null) { close(); message = tr("اتلغى التعديل", "Edit cancelled") }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(top = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!allowed) {
            VeeCard(containerColor = vc.warningSoft, borderColor = vc.warning.copy(alpha = 0.35f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(painterResource(R.drawable.ic_warning), null, tint = vc.warning, modifier = Modifier.size(18.dp))
                    Text(tr("التنبيهات مقفولة", "Notifications are off"), style = MaterialTheme.typography.titleSmall, color = vc.warning)
                }
                Text(tr("تقدر تراجع المواعيد هنا حتى لو التنبيه ما ظهرش.", "You can still check times here if an alert doesn't show."), style = MaterialTheme.typography.bodySmall, color = vc.text)
                FilledTonalButton(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                            askPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        else startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
                    },
                    shape = CircleShape
                ) { Text(tr("تفعيل التنبيهات", "Turn on notifications")) }
            }
        }

        if (message.isNotBlank()) {
            StatusPill(message, vc.accentSoft, vc.accent, dotColor = vc.accent)
        }
        if (TaskClock.warning.isNotBlank()) {
            Text(TaskClock.warning, style = MaterialTheme.typography.bodySmall, color = vc.warning)
        }

        val d = draft
        if (d != null) {
            VeeCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (edit == null) tr("تذكير أو متابعة جديدة", "New reminder or follow-up") else tr("تعديل المهمة", "Edit task"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    if (pending != null) {
                        StatusPill(tr("$remaining ث", "$remaining s"), vc.warningSoft, vc.warning, dotColor = vc.warning)
                    }
                }
                OutlinedTextField(
                    value = d.title,
                    onValueChange = { draft = d.copy(title = it.take(120)) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(tr("عنوان التذكير", "Reminder title")) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp)
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Cycle.entries.forEach { type ->
                        FilterChip(
                            selected = d.cycle == type,
                            onClick = {
                                draft = d.copy(
                                    cycle = type,
                                    minutes = if (type == Cycle.ONCE) d.minutes else "",
                                    pkg = if (type.watch) d.pkg else ""
                                )
                            },
                            label = { Text(type.shown) }
                        )
                    }
                }
                if (d.cycle.condition) {
                    LtrOutlinedTextField(
                        value = d.duration,
                        onValueChange = { draft = d.copy(duration = it) },
                        label = tr("مدة المتابعة بالساعات (1–720)", "Follow-up length in hours (1–720)")
                    )
                    if (d.cycle == Cycle.LOW || d.cycle == Cycle.PRICE) {
                        LtrOutlinedTextField(
                            value = d.threshold,
                            onValueChange = { draft = d.copy(threshold = it) },
                            label = if (d.cycle == Cycle.LOW) tr("البطارية عند أو أقل من %", "Battery at or below %") else tr("السعر أقل من كام جنيه؟", "Price below how much?")
                        )
                    }
                    if (d.cycle.battery) {
                        Text(tr("فحص محلي عند الحفظ وبعدها كل ١٥ دقيقة تقريبًا.", "Checked on the phone when saved, then about every 15 minutes."), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                    }
                    if (d.cycle.watch) {
                        Text(tr("متابعة إشعارات تطبيق واحد وقت فتح القفل بدون حفظ نص الرسائل.", "Follows one app's notifications while unlocked, without saving message text."), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        if (!access) {
                            TextButton(onClick = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) {
                                Text(tr("إدارة إذن قراءة الإشعارات", "Manage notification access"))
                            }
                        }
                        val selected = apps.find { it.pkg == d.pkg }
                        if (selected == null) {
                            OutlinedTextField(
                                value = filter,
                                onValueChange = { filter = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(tr("ابحث باسم تطبيق المصدر", "Search the source app by name")) },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp)
                            )
                            if (filter.isNotBlank()) {
                                apps.filter { it.label.contains(filter, true) || it.pkg.contains(filter, true) }.take(5).forEach { a ->
                                    TextButton(
                                        enabled = book().copy(enabled = true).canLearn(a.pkg),
                                        onClick = { draft = d.copy(pkg = a.pkg) }
                                    ) {
                                        Text("${a.label} • ")
                                        LtrText(a.pkg, style = MaterialTheme.typography.labelSmall, color = vc.muted)
                                    }
                                }
                            }
                        } else {
                            FilledTonalButton(onClick = { draft = d.copy(pkg = "") }, shape = CircleShape) {
                                Text("${selected.label} • " + tr("تغيير المصدر", "Change source"))
                            }
                        }
                        OutlinedTextField(
                            value = d.word,
                            onValueChange = { draft = d.copy(word = it.take(80)) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(if (d.cycle == Cycle.DOWNLOAD) tr("كلمة اختيارية", "Optional word") else tr("كلمة أو عبارة مطابقة", "Matching word or phrase")) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp)
                        )
                        if (d.cycle != Cycle.ABSENT) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(0, 15, 60, 1440).forEach { m ->
                                    FilterChip(
                                        selected = d.cooldown == m,
                                        onClick = { draft = d.copy(cooldown = m) },
                                        label = {
                                            Text(when (m) { 0 -> tr("مرة", "Once"); 15 -> tr("كل ١٥ د", "Every 15 min"); 60 -> tr("كل ساعة", "Hourly"); else -> tr("كل يوم", "Daily") })
                                        }
                                    )
                                }
                            }
                        }
                    }
                } else {
                    if (d.cycle == Cycle.ONCE) {
                        LtrOutlinedTextField(
                            value = d.minutes,
                            onValueChange = { draft = d.copy(minutes = it) },
                            label = tr("بعد كام دقيقة؟ (سيبه فاضي لتاريخ)", "In how many minutes? (leave empty for a date)")
                        )
                    }
                    if (d.minutes.isBlank()) {
                        // Design: pick the day and the hour instead of typing YYYY-MM-DD and HH:mm.
                        DayPicker(selected = d.date, onPick = { draft = d.copy(date = it) })
                        TimeButton(time = d.time, onPick = { draft = d.copy(time = it) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("تنبيه محلي حسب توقيت", "Local alert in time zone"), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        LtrText(ZoneId.systemDefault().id, style = MaterialTheme.typography.labelSmall, color = vc.muted)
                    }
                }
                val preview = d.build(System.currentTimeMillis(), ZoneId.systemDefault(), edit)
                val valid = preview != null && (!d.cycle.watch || access && apps.any { it.pkg == d.pkg } && book().copy(enabled = true).canLearn(d.pkg))
                if (preview != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(if (d.cycle.condition) tr("تنتهي:", "Ends:") else tr("المرة الجاية:", "Next time:"), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        LtrText(moment(preview.due), style = MaterialTheme.typography.labelLarge, color = vc.accent)
                    }
                }
                if (!valid) {
                    Text(tr("راجع العنوان والموعد أو شروط المتابعة والإذن. ما تضيفش أسرار.", "Check the title and time, or the follow-up conditions and permission. Don't add secrets."), style = MaterialTheme.typography.bodySmall, color = vc.warning)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        enabled = valid && !saving,
                        modifier = Modifier.weight(1f),
                        shape = CircleShape,
                        onClick = {
                            if (saving || draft !== d) return@Button
                            val live = d.build(System.currentTimeMillis(), ZoneId.systemDefault(), edit)
                            if (live == null || !Main.foreground || !TaskClock.unlocked(this@TasksPanel)) return@Button
                            if ((pending != null || timed) && (pending == null || pending !== TaskClock.request || pending.expires <= SystemClock.elapsedRealtime())) {
                                close(); message = tr("انتهت المهلة", "Timed out"); return@Button
                            }
                            if (live.cycle.watch && (!TaskClock.access(this@TasksPanel) || !book().copy(enabled = true).canLearn(live.pkg))) return@Button
                            saving = true
                            if (TaskClock.replace(this@TasksPanel, live, edit)) {
                                close(); tab = if (live.cycle.condition) 1 else 0; message = tr("حفظت المهمة على الجهاز", "Saved the task on the phone")
                            } else saving = false
                        }
                    ) { Text(tr("حفظ", "Save")) }
                    TextButton(onClick = { close(); message = tr("اتلغى التعديل", "Edit cancelled") }) { Text(tr("إلغاء", "Cancel")) }
                }
            }
        } else {
            Button(
                onClick = { start(null) },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = CircleShape
            ) {
                Icon(painterResource(R.drawable.ic_plus), null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr("تذكير أو متابعة جديدة", "New reminder or follow-up"))
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(tr("القادمة", "Upcoming"), tr("المتابعات", "Follow-ups"), tr("السابقة", "Past")).forEachIndexed { i, s ->
                    FilterChip(
                        selected = tab == i,
                        onClick = { tab = i; message = "" },
                        label = { Text(s) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (tab == 1) {
                VeeCard { TaskAudio() }
            }

            val visible = rows.filter { r ->
                when (tab) {
                    0 -> !r.cycle.condition && r.state in setOf(Life.ACTIVE, Life.PAUSED)
                    1 -> r.cycle.condition && r.state in setOf(Life.ACTIVE, Life.PAUSED)
                    else -> r.state in setOf(Life.DONE, Life.CANCELLED) || r.lastHit > 0 || r.result.contains(tr("التنبيه", "Alert"))
                }
            }.sortedWith(
                compareBy<Reminder> { if (tab == 2 && it.result.contains(tr("مهم •", "Important •"))) 0 else 1 }
                    .thenBy { if (tab == 2) -it.stamp else it.next }
            )

            if (visible.isEmpty()) {
                VeeCard {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(painterResource(R.drawable.ic_tasks), null, tint = vc.muted, modifier = Modifier.size(28.dp))
                        Text(tr("مفيش مهام هنا دلوقتي", "Nothing here right now"), style = MaterialTheme.typography.titleSmall, color = vc.muted)
                    }
                }
            }

            if (tab == 2) {
                val counts = visible.filter { it.lastHit > 0 }.groupBy { it.pkg }
                counts.forEach { (pkg, hits) ->
                    val top = hits.count { it.result.startsWith(tr("مهم •", "Important •")) }
                    VeeCard(containerColor = vc.subtle) {
                        Text(
                            "${apps.find { it.pkg == pkg }?.label ?: pkg} • " + tr("${hits.size} متابعات مطابقة، منها $top مهمة", "${hits.size} matching follow-ups, $top important"),
                            style = MaterialTheme.typography.bodySmall,
                            color = vc.text
                        )
                    }
                }
            }

            visible.forEach { r ->
                VeeCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(r.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        StatusPill(
                            text = if (r.state == Life.PAUSED) tr("متوقفة", "Stopped") else r.cycle.shown,
                            container = if (r.state == Life.PAUSED) vc.warningSoft else vc.accentSoft,
                            contentColor = if (r.state == Life.PAUSED) vc.warning else vc.accent
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (r.cycle.condition) Text(tr("لحد", "Until"), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        LtrText(moment(r.next), style = MaterialTheme.typography.labelMedium, color = vc.muted)
                    }
                    if (r.cycle.watch) {
                        Text("${apps.find { it.pkg == r.pkg }?.label ?: r.pkg} • ${r.word}", style = MaterialTheme.typography.bodySmall, color = vc.muted)
                    }
                    if (r.result.isNotBlank()) {
                        Text(r.result, style = MaterialTheme.typography.bodySmall, color = vc.text)
                    }
                    if (r.stamp > 0) {
                        LtrText(moment(r.stamp), style = MaterialTheme.typography.labelSmall, color = vc.muted)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (tab != 2) {
                            TextButton(onClick = { start(r) }) { Text(tr("تعديل", "Edit")) }
                            TextButton(onClick = {
                                val now = System.currentTimeMillis()
                                if (r.active) replace(r, r.change(now, tr("متوقفة مؤقتًا", "Paused"), Life.PAUSED))
                                else if (r.cycle.watch && !TaskClock.access(this@TasksPanel)) message = tr("راجع إذن المتابعة الأول", "Check the follow-up permission first")
                                else if (r.next <= now && !r.cycle.periodic) start(r)
                                else {
                                    val resumed = if (r.next <= now) r.advance(now, ZoneId.systemDefault()) else r
                                    replace(r, resumed.copy(started = now).change(now, tr("رجعت تشتغل", "Running again"), Life.ACTIVE))
                                }
                            }) { Text(if (r.active) tr("إيقاف", "Pause") else tr("استئناف", "Resume")) }
                            if (!r.cycle.condition && r.active) {
                                TextButton(onClick = { replace(r, r.snooze(System.currentTimeMillis())) }) { Text(tr("تأجيل ١٠ د", "Snooze 10 min")) }
                                if (r.cycle.periodic) {
                                    TextButton(onClick = {
                                        val now = System.currentTimeMillis()
                                        replace(r, r.advance(now, ZoneId.systemDefault()).change(now, tr("تخطيت مرة", "Skipped once")))
                                    }) { Text(tr("تخطي", "Skip")) }
                                }
                            }
                            TextButton(onClick = { replace(r, r.change(System.currentTimeMillis(), tr("اتلغت", "Cancelled"), Life.CANCELLED)) }) {
                                Text(tr("إلغاء", "Cancel"), color = vc.danger)
                            }
                        } else if (!r.active && r.state != Life.PAUSED) {
                            if (!r.cycle.condition) {
                                TextButton(onClick = { replace(r, r.snooze(System.currentTimeMillis())); tab = 0 }) {
                                    Text(tr("تذكير بعد ١٠ د", "Remind in 10 min"))
                                }
                            }
                            TextButton(onClick = { replace(r, null) }) { Text(tr("حذف", "Delete"), color = vc.danger) }
                        }
                    }
                }
            }
        }
    }
}

/** Seven day chips starting today. Stores the ISO date the draft already understands. */
@Composable
private fun DayPicker(selected: String, onPick: (String) -> Unit) {
    val today = LocalDate.now()
    val locale = if (Lang.english) java.util.Locale.ENGLISH else java.util.Locale("ar")
    Text(tr("اليوم", "Day"), style = MaterialTheme.typography.titleSmall)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        (0L..6L).forEach { add ->
            val day = today.plusDays(add)
            val name = when (add) {
                0L -> tr("النهارده", "Today")
                1L -> tr("بكرة", "Tomorrow")
                else -> day.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, locale)
            }
            FilterChip(
                selected = selected == day.toString(),
                onClick = { onPick(day.toString()) },
                label = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(name, style = MaterialTheme.typography.labelMedium)
                        Text(day.dayOfMonth.toString(), style = MaterialTheme.typography.titleSmall)
                    }
                }
            )
        }
    }
}

/** Opens the system time picker and stores HH:mm. */
@Composable
private fun TimeButton(time: String, onPick: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val vc = LocalVeeColors.current
    val parsed = runCatching { java.time.LocalTime.parse(Signals.digits(time).padStart(5, '0')) }.getOrNull()
    val shown = parsed?.format(
        DateTimeFormatter.ofPattern("h:mm a", if (Lang.english) java.util.Locale.ENGLISH else java.util.Locale("ar"))
    ) ?: tr("اختار الساعة", "Pick a time")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr("الساعة", "Time"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        FilledTonalButton(
            onClick = {
                val start = parsed ?: java.time.LocalTime.now().plusHours(1).withMinute(0)
                android.app.TimePickerDialog(
                    context,
                    { _, h, m -> onPick("%02d:%02d".format(java.util.Locale.ROOT, h, m)) },
                    start.hour,
                    start.minute,
                    android.text.format.DateFormat.is24HourFormat(context)
                ).show()
            },
            shape = CircleShape
        ) { Text(shown, color = if (parsed == null) vc.muted else vc.text) }
    }
}
