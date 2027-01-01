package app.vee

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class SkillActivity : ComponentActivity() {
    private var active by mutableStateOf(false)
    private var message by mutableStateOf("")
    private var draft by mutableStateOf<Routine?>(null)
    private var editing:Routine?=null
    private var review by mutableStateOf<Routine?>(null)
    private var until = 0L
    private var expected: ComponentName? = null
    private fun live() = active && TaskClock.unlocked(this)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (state == null && TaskClock.unlocked(this)) draft = Skills.proposal(intent.getStringExtra("command").orEmpty())
        setIntent(Intent())
        setContent {
            VeeTheme(accentColor = accent, themeMode = themeMode) {
                if (active) Panel()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        active = TaskClock.unlocked(this)
        SkillClock.tick(this)
    }

    override fun onPause() {
        review = null
        active = false
        super.onPause()
    }

    private fun change(old: Routine?, new: Routine?, success: String): Boolean {
        val ok = live() && SkillClock.update(this, old, new)
        message = if (ok) success else "الحالة اتغيّرت أو الحفظ فشل. راجع المهارة"
        return ok
    }

    private fun target(r: Routine): Intent {
        val step = requireNotNull(r.next)
        return when (step.move) {
            Move.READ -> Intent(this, Vision::class.java)
            Move.APP -> {
                val component = requireNotNull(ComponentName.unflattenFromString(step.component))
                require(component.packageName !in book().excluded && !PlanSchema.isBlockedPackage(component.packageName))
                val launch = requireNotNull(packageManager.getLaunchIntentForPackage(component.packageName))
                require(launch.component == component)
                launch
            }
            Move.ROUTE -> Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/maps/dir/?api=1")
                    .buildUpon().appendQueryParameter("destination", r.place).build()
            )
            Move.MEET -> {
                val start = requireNotNull(Actions.event(r.day, r.time, ZoneId.systemDefault(), Instant.now()))
                Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                    .putExtra(CalendarContract.Events.TITLE, r.name)
                    .putExtra(CalendarContract.Events.EVENT_LOCATION, r.place)
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start.toInstant().toEpochMilli())
                    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start.plusHours(1).toInstant().toEpochMilli())
            }
            Move.ALARM -> {
                val at = before(r)
                val now = ZonedDateTime.now()
                val first = now.toLocalDate().atTime(at.toLocalTime()).atZone(now.zone)
                require((if (first > now) first else first.plusDays(1)).toInstant() == at.toInstant())
                Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, at.hour)
                    .putExtra(AlarmClock.EXTRA_MINUTES, at.minute)
                    .putExtra(AlarmClock.EXTRA_MESSAGE, r.name)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            }
            else -> error("local")
        }
    }

    private fun before(r: Routine): ZonedDateTime {
        val at = requireNotNull(Actions.event(r.day, r.time, ZoneId.systemDefault(), Instant.now())).minusMinutes(r.lead.toLong())
        require(at.toInstant() > Instant.now())
        return at
    }

    private fun checkStep(r: Routine): Boolean {
        if (!live() || r !in SkillClock.load(this)) { message = "الحالة اتغيّرت. راجع المهارة"; return false }
        val reason = r.block(SkillClock.off(this), TaskClock.allowed(this), ZoneId.systemDefault())
        if (reason != null) { message = reason; return false }
        return true
    }

    private fun prepare(r: Routine) {
        if (!checkStep(r)) return
        val step = r.next!!
        if (step.move in listOf(Move.REPORT, Move.POWER)) {
            change(r, r.complete(SkillClock.local(this, step.move)), "اكتملت الخطوة")
            return
        }
        try {
            expected = if (step.move.external) requireNotNull(target(r).resolveActivity(packageManager)) else null
            until = SystemClock.elapsedRealtime() + 30000
            review = r
        } catch (_: Exception) {
            message = if (step.move == Move.ALARM) "راجع تطبيق الساعة. لازم يكون التنبيه هو أقرب مرة للساعة المطلوبة"
            else "التطبيق أو الهدف أو التوقيت مش متاح"
        }
    }

    private fun execute(r: Routine) {
        if (review !== r) return
        review = null
        if (SystemClock.elapsedRealtime() >= until || !checkStep(r)) return
        try {
            if (r.next!!.move == Move.REMIND) {
                val old = TaskClock.load(this).firstOrNull { it.id == r.reminderId }
                if (old == null) {
                    val at = before(r)
                    val item = Reminder(r.name, Cycle.ONCE, at.toInstant().toEpochMilli(), at.toLocalDateTime().toString(), id = r.reminderId)
                    check(TaskClock.replace(this, item))
                }
                change(r, r.complete("اتحفظ في مهامي"), "راجع التذكير في مهامي")
                return
            }
            val intent = target(r)
            require(intent.resolveActivity(packageManager) == expected)
            require(expected?.packageName !in book().excluded)
            val waiting = r.copy(pending = true)
            if (!change(r, waiting, "راجع النتيجة بعد الرجوع")) return
            try { startActivity(intent) }
            catch (_: Exception) { change(waiting, r, "تعذّر فتح التطبيق. راجع الهدف") }
        } catch (_: Exception) { message = "الإذن أو الهدف أو التوقيت اتغيّر. اتوقفت الخطوة" }
    }

    @Composable
    private fun Panel() {
        val vc = LocalVeeColors.current
        val c = this
        val version = SkillClock.revision
        val rows = remember(version) { SkillClock.load(c) }
        val off = remember(version) { SkillClock.off(c) }
        val edit = draft
        val req = review
        var library by remember { mutableStateOf(false) }
        var preview by remember { mutableStateOf<List<String>>(emptyList()) }
        var removing by remember { mutableStateOf<Routine?>(null) }

        if (req != null) {
            LaunchedEffect(req) {
                delay((until - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                if (review === req) { review = null; message = "انتهت المهلة. اتلغى الطلب" }
            }
            AlertDialog(
                onDismissRequest = { review = null },
                containerColor = vc.card,
                title = { Text(req.next!!.title, color = vc.text) },
                text = {
                    Text(
                        details(req) + "\n" +
                            (if (req.next!!.move == Move.ROUTE) "مشاركة الوجهة مع خرائط Google عبر التطبيق أو المتصفح" else expected?.packageName ?: "مهامي") +
                            "\nراجع الحساب والهدف بنفسك. لو الشاشة اتغيرت ارجع من غير تنفيذ.",
                        color = vc.muted
                    )
                },
                confirmButton = {
                    TextButton(onClick = { execute(req) }) {
                        Text(if (req.next!!.move.external) "فتح للمراجعة" else "حفظ التذكير")
                    }
                },
                dismissButton = { TextButton(onClick = { review = null }) { Text("إلغاء") } }
            )
        }
        removing?.let { r ->
            AlertDialog(
                onDismissRequest = { removing = null },
                containerColor = vc.card,
                title = { Text("حذف ${r.name}؟", color = vc.text) },
                text = { Text("أي تذكير أو موعد اتحفظ قبل كده هيفضل موجود.", color = vc.muted) },
                confirmButton = {
                    TextButton(onClick = { change(r, null, "اتحذفت المهارة"); removing = null }) {
                        Text("حذف", color = vc.danger)
                    }
                },
                dismissButton = { TextButton(onClick = { removing = null }) { Text("رجوع") } }
            )
        }

        Column(
            Modifier
                .fillMaxSize()
                .background(vc.backgroundBrush)
                .safeDrawingPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onClick = { if (edit != null) { draft = null; editing = null; message = "" } else finish() }) {
                    Icon(painterResource(R.drawable.ic_back), contentDescription = "رجوع", tint = vc.text)
                }
                Text(
                    if (edit == null) "مهاراتي والروتينات" else "علّمني مهارة",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    color = vc.text
                )
            }
            if (message.isNotEmpty()) StatusPill(message, vc.accentSoft, vc.accent, dotColor = vc.accent)
            if (SkillClock.warning.isNotEmpty()) Text(SkillClock.warning, style = MaterialTheme.typography.bodySmall, color = vc.warning)
            key(edit?.id) {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (edit != null) Editor(edit)
                    else {
                        VeeCard {
                            Text(
                                "اختار خطة جاهزة أو علّمني خطوة بخطوة. كل خطوة بتستنى نتيجة اللي قبلها.",
                                style = MaterialTheme.typography.bodySmall,
                                color = vc.muted
                            )
                            Button(
                                onClick = { draft = Routine("", emptyList()); message = "" },
                                shape = CircleShape,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(painterResource(R.drawable.ic_plus), null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("علّمني مهارة جديدة")
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                FilledTonalButton(
                                    onClick = { draft = Routine("اجتماع", Skills.meeting()) },
                                    modifier = Modifier.weight(1f),
                                    shape = CircleShape
                                ) { Text("خطة اجتماع") }
                                FilledTonalButton(
                                    onClick = { draft = Skills.morning() },
                                    modifier = Modifier.weight(1f),
                                    shape = CircleShape
                                ) { Text("تقرير الصبح") }
                            }
                            OutlinedButton(onClick = {
                                preview=if(preview.isEmpty())Skills.morningPreview() else emptyList()
                            }) { Text(if(preview.isEmpty())"جرّب تقرير الصبح من غير تفعيل" else "اقفل المعاينة") }
                            if(preview.isNotEmpty()){
                                VeeCard {
                                    Text("مثال ببيانات تجريبية • مفيش تنبيه اتحفظ",color=vc.muted)
                                    preview.forEach { Text(it) }
                                }
                            }
                            TextButton(onClick = { library = !library }) {
                                Text("مكتبة المهارات • ${Domain.entries.size - off.size} نطاق شغال")
                            }
                            if (library) {
                                Text("تعطيل الأتمتة بيوقف الروتينات. مفاتيح الخرائط والرؤية والتواصل بتتحكم كمان في مساعد الطريق والبحث على الشاشة.", style = MaterialTheme.typography.bodySmall, color = vc.muted)
                                Domain.entries.forEach { d -> Toggle(d.label, d !in off) { if (live()) SkillClock.toggle(c, d, it) } }
                            }
                        }

                        if(Domain.AUTO !in off && Domain.VISION !in off){
                            book().tabs(currentStyle().name).take(3).forEach { item ->
                                val app=directory().firstOrNull { it.pkg==item.value } ?: return@forEach
                                val tab=item.key.substringAfter('|')
                                VeeCard {
                                    Text("فتحت تبويب $tab في "+app.label+" في "+item.count+" أيام مختلفة.")
                                    Text("أفتحه تاني؟ هراجع التبويب من الشاشة الحالية.",color=vc.muted)
                                    Button(onClick={
                                        val resolved=(deviceMatch(app.label) as? AppMatch.Exact)?.app
                                        if(live() && resolved?.pkg==item.value && item in book().tabs(currentStyle().name)){
                                            assistantReview("open "+app.label+" and select "+tab)
                                        }else message="اسم التطبيق أو تفضيلاتك اتغيرت، راجع الطلب"
                                    }){Text("راجعي الاختصار")}
                                    TextButton(onClick={changeBook { it.forget(item) };message="نسيت اقتراح التبويب"}){Text("نسيان الاقتراح")}
                                }
                            }
                        }
                        if(Domain.AUTO !in off && Domain.WORK !in off){
                            val memory=book()
                            memory.sequences(currentStyle().name).take(3).forEach { item ->
                                val apps=listOf(item.firstApp,item.value)
                                val targets=apps.mapNotNull { pkg ->
                                    if(PlanSchema.isBlockedPackage(pkg))null else packageManager.getLaunchIntentForPackage(pkg)?.component
                                }
                                if(targets.size==2 && targets.map { it.packageName }==apps){
                                    val steps=targets.map { SkillStep(Move.APP,Domain.WORK,it.flattenToString()) }
                                    if(rows.none { it.steps==steps }){
                                        val labels=apps.joinToString(" ثم ") { pkg -> directory().find { it.pkg==pkg }?.label ?: pkg }
                                        VeeCard {
                                            Text("فتحت $labels بالترتيب في ${item.count} أيام مختلفة. أجهّزهم كمهارة؟")
                                            Text("مش هتشتغل لوحدها. راجع الخطوات واختار التوقيت الأول.",color=vc.muted)
                                            Button(onClick={draft=Routine(labels.take(60),steps)}){Text("مراجعة الاقتراح")}
                                            TextButton(onClick={changeBook { it.forget(item) };message="نسيت ترتيب التطبيقين"}){Text("نسيان الاقتراح")}
                                        }
                                    }
                                }
                            }
                        }
                        rows.reversed().forEach { r ->
                            VeeCard {
                                Toggle(r.name, r.enabled) { change(r, r.copy(enabled = it), if (it) "اتفعّلت" else "اتوقفت") }
                                Text(details(r), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                                r.steps.forEachIndexed { i, s ->
                                    val result = r.done.getOrNull(i)
                                        ?: if (i > r.done.size) "بعد خطوة $i" else if (r.pending) "محتاجة تأكيد" else "الحالية"
                                    Text("${i + 1} · ${s.title} — $result", style = MaterialTheme.typography.bodySmall, color = vc.text)
                                }
                                val stop = r.block(off, TaskClock.allowed(c), ZoneId.systemDefault())
                                if (stop != null) Text(stop, style = MaterialTheme.typography.bodySmall, color = vc.warning)
                                if (r.pending && r.enabled && Domain.AUTO !in off && r.next!!.scope !in off && (!r.dated || r.zone == ZoneId.systemDefault().id)) {
                                    Text("اتأكد إن الشاشة والحساب والهدف صح. لو مش متأكد سيبها متوقفة.", style = MaterialTheme.typography.bodySmall, color = vc.muted)
                                    Button(onClick = { change(r, r.complete("أكدت النتيجة"), "اتسجل التأكيد") }, shape = CircleShape) {
                                        Text("اتنفذت على الهدف الصح")
                                    }
                                    TextButton(onClick = { change(r, r.copy(pending = false), "اتوقفت من غير إعادة") }) {
                                        Text("متأكد إنها ما اتنفذتش")
                                    }
                                } else if (stop == null) {
                                    Button(onClick = { prepare(r) }, shape = CircleShape) { Text("ابدأ • ${r.next!!.title}") }
                                } else if (r.next == null && !r.dated && r.enabled && Domain.AUTO !in off) {
                                    TextButton(onClick = { change(r, r.restart(), "جاهزة لتشغيل جديد") }) { Text("تجهيز تشغيل جديد") }
                                }
                                if(!r.pending && (r.done.isEmpty() || r.next==null)){
                                    TextButton(onClick={ editing=r;draft=r.restart() }){Text("تعديل الخطوات والتوقيت")}
                                    SkillClock.previous(c,r)?.let { prior ->
                                        TextButton(onClick={ editing=r;draft=prior.restart() }){Text("مراجعة النسخة السابقة")}
                                    }
                                }
                                TextButton(onClick = { removing = r }) { Text("حذف المهارة", color = vc.danger) }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun details(r: Routine) = r.rule.label + (if (r.timed) " ${r.clock}" else "") +
        (if (r.dated) "\n${r.day} • ${r.time} • قبلها ${r.lead} دقيقة" else "") +
        (if (r.place.isNotBlank()) "\n${r.place}" else "")

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Editor(r: Routine) {
        val vc = LocalVeeColors.current
        var apps by remember { mutableStateOf(false) }
        var scope by remember { mutableStateOf(Domain.WORK) }
        var query by remember { mutableStateOf("") }
        fun add(s: SkillStep) {
            if (r.steps.size < 12) { draft = r.copy(steps = r.steps + s); message = "" } else message = "الحد ١٢ خطوة"
        }

        VeeCard {
            Text("الجلسة بتسجل اختياراتك هنا بس بدون تسجيل الشاشة أو بيانات دخول.", style = MaterialTheme.typography.bodySmall, color = vc.muted)
            Field("اسم المهارة", r.name) { draft = r.copy(name = it.take(60)) }
            Text("التشغيل", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StartRule.entries.forEach { rule ->
                    FilterChip(r.rule == rule, { draft = r.copy(rule = rule) }, label = { Text(rule.label) })
                }
            }
            if (r.timed) LtrOutlinedTextField(r.clock, { draft = r.copy(clock = Signals.digits(it).take(5)) }, "الساعة (08:00)")
            Text(
                if (r.timed || r.power) "التقرير والطاقة تلقائيين مع إشعار. باقي الخطوات بتستنى فتحك للمهارة."
                else if (r.rule != StartRule.MANUAL) "ابدأ الروتين بنفسك في الموقف المناسب بدون تتبّع موقع."
                else "تشغيل يدوي عند الحاجة.",
                style = MaterialTheme.typography.bodySmall,
                color = vc.muted
            )
            HorizontalDivider(color = vc.cardBorder)
            Text("الخطوات بالترتيب", style = MaterialTheme.typography.titleSmall)
            r.steps.forEachIndexed { i, s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1} • ${s.title}"+if(s.move==Move.APP)" • "+s.component.substringBefore("/") else "", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { draft = r.copy(steps = r.steps.filterIndexed { j, _ -> i != j }) }) {
                        Text("إزالة", color = vc.danger)
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Move.entries.filter { it != Move.APP }.forEach { m ->
                    OutlinedButton(onClick = { add(SkillStep(m)) }, shape = CircleShape) { Text("+ ${m.label}") }
                }
            }
            TextButton(onClick = { apps = !apps }) { Text("اختيار تطبيق لنطاق معين") }
            if (apps) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Domain.entries.forEach { d -> FilterChip(scope == d, { scope = d }, label = { Text(d.label) }) }
                }
                Field("بحث في التطبيقات", query) { query = it }
                val installed = remember { directory() }
                installed.filter { it.label.contains(query, true) && !PlanSchema.isBlockedPackage(it.pkg) && it.pkg !in book().excluded }.take(6).forEach { app ->
                    TextButton(onClick = {
                        val target = packageManager.getLaunchIntentForPackage(app.pkg)?.component
                        if (target == null) message = "التطبيق مش متاح"
                        else { add(SkillStep(Move.APP, scope, target.flattenToString())); apps = false; query = "" }
                    }) {
                        Text("${app.label} • ")
                        LtrText(app.pkg, style = MaterialTheme.typography.labelSmall, color = vc.muted)
                    }
                }
            }
            if (r.dated) {
                LtrOutlinedTextField(r.day, { draft = r.copy(day = Signals.digits(it).take(10)) }, "التاريخ (2030-06-18)")
                LtrOutlinedTextField(r.time, { draft = r.copy(time = Signals.digits(it).take(5)) }, "الساعة (17:30)")
                LtrOutlinedTextField(if (r.lead == 0) "" else r.lead.toString(), { draft = r.copy(lead = Signals.digits(it).take(4).toIntOrNull() ?: 0) }, "دقائق قبل الموعد")
            }
            if (r.steps.any { it.move == Move.ROUTE || it.move == Move.MEET }) {
                Field("الوجهة", r.place) { draft = r.copy(place = it.take(150)) }
            }
            Text("متكتبش أسرار أو بيانات دخول. الحفظ محلي.", style = MaterialTheme.typography.bodySmall, color = vc.muted)
            Button(
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape,
                onClick = {
                    val clean = r.copy(
                        name = r.name.trim(),
                        place = r.place.trim(),
                        clock = if (r.timed) r.clock else "08:00",
                        day = if (r.dated) r.day else "",
                        time = if (r.dated) r.time else "",
                        zone = ZoneId.systemDefault().id
                    )
                    val error = clean.error(Instant.now(), ZoneId.systemDefault())
                    if (error != null) message = error
                    else if(editing!=null){
                        if(live() && SkillClock.revise(this@SkillActivity,requireNotNull(editing),clean.copy(enabled=true))){
                            editing=null;draft=null;message="اتحفظ التعديل والنسخة السابقة متاحة للمراجعة"
                        }else message="حالة المهارة اتغيّرت، ارجع وراجعها"
                    }
                    else if (change(null, clean, "اتحفظت المهارة")) draft = null
                }
            ) { Text("حفظ وتفعيل") }
        }
    }

    @Composable
    private fun Field(label: String, value: String, update: (String) -> Unit) {
        OutlinedTextField(
            value = value,
            onValueChange = update,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            label = { Text(label) }
        )
    }

    @Composable
    private fun Toggle(label: String, on: Boolean, update: (Boolean) -> Unit) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Switch(on, update)
        }
    }
}
