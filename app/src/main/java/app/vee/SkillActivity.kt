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
        if (state == null && TaskClock.unlocked(this)) draft = if(intent.getStringExtra("id")=="scheduled_task_create")Routine("",emptyList()) else Skills.proposal(intent.getStringExtra("command").orEmpty())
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
        val operation=when{
            old==null -> "create"
            new==null -> "delete"
            old.enabled!=new.enabled -> "set_enabled"
            else -> "run_now"
        }
        val ok = live() && ToolCatalog.available(this,"scheduled_task_"+operation) && SkillClock.update(this, old, new)
        message = if (ok) success else tr("الحالة اتغيّرت أو الحفظ فشل. راجع المهارة", "Something changed or saving failed. Check the skill")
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
        if (!live() || !ToolCatalog.available(this,"scheduled_task_run_now") || r !in SkillClock.load(this)) { message = tr("الحالة اتغيّرت. راجع المهارة", "Something changed. Check the skill"); return false }
        if(!PlanAccess.moveAllowed(this,r.next?.move)){message="الأداة المطلوبة للخطوة مقفولة";return false}
        val reason = r.block(SkillClock.off(this), TaskClock.allowed(this), ZoneId.systemDefault())
        if (reason != null) { message = reason; return false }
        return true
    }

    private fun prepare(r: Routine) {
        if (!checkStep(r)) return
        val step = r.next!!
        if (step.move in listOf(Move.REPORT, Move.POWER)) {
            change(r, r.complete(SkillClock.local(this, step.move)), tr("اكتملت الخطوة", "Step done"))
            return
        }
        try {
            expected = if (step.move.external) requireNotNull(target(r).resolveActivity(packageManager)) else null
            until = SystemClock.elapsedRealtime() + 30000
            review = r
        } catch (_: Exception) {
            message = if (step.move == Move.ALARM) tr("راجع تطبيق الساعة. لازم يكون التنبيه هو أقرب مرة للساعة المطلوبة", "Check the clock app. The alarm must be the closest one to the time you asked for")
            else tr("التطبيق أو الهدف أو التوقيت مش متاح", "The app, target or time isn't available")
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
                change(r, r.complete(tr("اتحفظ في مهامي", "Saved in my tasks")), tr("راجع التذكير في مهامي", "Check the reminder in my tasks"))
                return
            }
            val intent = target(r)
            require(intent.resolveActivity(packageManager) == expected)
            require(expected?.packageName !in book().excluded)
            val waiting = r.copy(pending = true)
            if (!change(r, waiting, tr("راجع النتيجة بعد الرجوع", "Check the result when you come back"))) return
            try { startActivity(intent) }
            catch (_: Exception) { change(waiting, r, tr("تعذّر فتح التطبيق. راجع الهدف", "Couldn't open the app. Check the target")) }
        } catch (_: Exception) { message = tr("الإذن أو الهدف أو التوقيت اتغيّر. اتوقفت الخطوة", "The permission, target or time changed. The step stopped") }
    }

    @Composable
    private fun Panel() {
        val vc = LocalVeeColors.current
        val c = this
        val version = SkillClock.revision
        val rows = remember(version) { if(ToolCatalog.available(c,"scheduled_task_list"))SkillClock.load(c) else emptyList() }
        val off = remember(version) { SkillClock.off(c) }
        val edit = draft
        val req = review
        var library by remember { mutableStateOf(false) }
        var preview by remember { mutableStateOf<List<String>>(emptyList()) }
        var removing by remember { mutableStateOf<Routine?>(null) }

        if (req != null) {
            LaunchedEffect(req) {
                delay((until - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                if (review === req) { review = null; message = tr("انتهت المهلة. اتلغى الطلب", "Timed out. The request was cancelled") }
            }
            AlertDialog(
                onDismissRequest = { review = null },
                containerColor = vc.card,
                title = { Text(shown(req.next!!.title), color = vc.text) },
                text = {
                    Text(
                        details(req) + "\n" +
                            (if (req.next!!.move == Move.ROUTE) tr("مشاركة الوجهة مع خرائط Google عبر التطبيق أو المتصفح", "Share the destination with Google Maps in the app or the browser") else expected?.packageName ?: tr("مهامي", "My tasks")) +
                            tr("\nراجع الحساب والهدف بنفسك. لو الشاشة اتغيرت ارجع من غير تنفيذ.", "\nCheck the account and target yourself. If the screen changed, come back without running it."),
                        color = vc.muted
                    )
                },
                confirmButton = {
                    TextButton(onClick = { execute(req) }) {
                        Text(if (req.next!!.move.external) tr("فتح للمراجعة", "Open to review") else tr("حفظ التذكير", "Save reminder"))
                    }
                },
                dismissButton = { TextButton(onClick = { review = null }) { Text(tr("إلغاء", "Cancel")) } }
            )
        }
        removing?.let { r ->
            AlertDialog(
                onDismissRequest = { removing = null },
                containerColor = vc.card,
                title = { Text(tr("حذف ${r.name}؟", "Delete ${r.name}?"), color = vc.text) },
                text = { Text(tr("أي تذكير أو موعد اتحفظ قبل كده هيفضل موجود.", "Any reminder or event saved before stays."), color = vc.muted) },
                confirmButton = {
                    TextButton(onClick = { change(r, null, tr("اتحذفت المهارة", "Skill deleted")); removing = null }) {
                        Text(tr("حذف", "Delete"), color = vc.danger)
                    }
                },
                dismissButton = { TextButton(onClick = { removing = null }) { Text(tr("رجوع", "Back")) } }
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
                    Icon(painterResource(R.drawable.ic_back), contentDescription = tr("رجوع", "Back"), tint = vc.text)
                }
                Text(
                    if (edit == null) tr("مهاراتي والروتينات", "My skills and routines") else tr("علّمني مهارة", "Teach me a skill"),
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
                                tr("اختار خطة جاهزة أو علّمني خطوة بخطوة. كل خطوة بتستنى نتيجة اللي قبلها.", "Pick a ready plan or teach me step by step. Each step waits for the result of the one before."),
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
                                Text(tr("علّمني مهارة جديدة", "Teach me a new skill"))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                FilledTonalButton(
                                    onClick = { draft = Routine(tr("اجتماع", "Meeting"), Skills.meeting()) },
                                    modifier = Modifier.weight(1f),
                                    shape = CircleShape
                                ) { Text(tr("خطة اجتماع", "Meeting plan")) }
                                FilledTonalButton(
                                    onClick = { draft = Skills.morning() },
                                    modifier = Modifier.weight(1f),
                                    shape = CircleShape
                                ) { Text(tr("تقرير الصبح", "Morning report")) }
                            }
                            OutlinedButton(onClick = {
                                preview=if(preview.isEmpty())Skills.morningPreview() else emptyList()
                            }) { Text(if(preview.isEmpty())tr("جرّب تقرير الصبح من غير تفعيل", "Try the morning report without turning it on") else tr("اقفل المعاينة", "Close preview")) }
                            if(preview.isNotEmpty()){
                                VeeCard {
                                    Text(tr("مثال ببيانات تجريبية • مفيش تنبيه اتحفظ", "Example with sample data • no alert saved"),color=vc.muted)
                                    preview.forEach { Text(it) }
                                }
                            }
                            TextButton(onClick = { library = !library }) {
                                Text(tr("مكتبة المهارات • ${Domain.entries.size - off.size} نطاق شغال", "Skill library • ${Domain.entries.size - off.size} areas on"))
                            }
                            if (library) {
                                Text(tr("تعطيل الأتمتة بيوقف الروتينات. مفاتيح الخرائط والرؤية والتواصل بتتحكم كمان في مساعد الطريق والبحث على الشاشة.", "Turning off automation stops routines. The maps, vision and messaging switches also control the trip helper and on-screen search."), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                                Domain.entries.forEach { d -> Toggle(shown(d.label), d !in off) { if (live()) SkillClock.toggle(c, d, it) } }
                            }
                        }

                        if(Domain.AUTO !in off && Domain.VISION !in off){
                            val today=java.time.LocalDate.now().toEpochDay()
                            val learned=book()
                            RouteLearning.ideas(learned,currentStyle().name,today).forEach { item->
                                val route=RouteLearning.replay(learned,item,currentStyle().name,today) ?: return@forEach
                                val apps=directory().associateBy{it.pkg}
                                if(route.all{it.pkg in apps})VeeCard{
                                    Text("الخطة دي نجحت في "+item.count+" أيام مختلفة. تحب تراجعها؟")
                                    Text(route.joinToString(" ← "){apps[it.pkg]!!.label+" "+it.request.term.replace(RouteLearning.SLOT,"بحث متغيّر")},color=vc.muted)
                                    Button(onClick={
                                        if(live())startActivity(android.content.Intent(this@SkillActivity,CrossReview::class.java)
                                            .putExtra("learned",item.key))
                                    }){Text("راجعي الخطة")}
                                    TextButton(onClick={if(live()){changeBook{it.forget(item)};message="نسيت اقتراح الخطة"}}){Text("نسيان الاقتراح")}
                                }
                            }
                            book().tabs(currentStyle().name).take(3).forEach { item ->
                                val app=directory().firstOrNull { it.pkg==item.value } ?: return@forEach
                                val tab=item.tabDescription()
                                VeeCard {
                                    Text(tr("كررت اختيار $tab في ", "You used $tab in ")+app.label+tr(" في ", " in ")+item.count+tr(" أيام مختلفة.", " different days."))
                                    Text(tr("أفتحه تاني؟ هراجع التبويب من الشاشة الحالية.", "Open it again? I'll check the tab from the current screen."),color=vc.muted)
                                    Button(onClick={
                                        val resolved=(deviceMatch(app.label) as? AppMatch.Exact)?.app
                                        if(live() && resolved?.pkg==item.value && item in book().tabs(currentStyle().name)){
                                            val request=item.tabRequest()!!.copy(app=app.label)
                                            val suffix=if(request.direction.isEmpty())"" else " then scroll "+request.direction
                                            val command="open "+app.label+" and select "+request.term+suffix
                                            if(ScreenFind.parse(command)==request)assistantReview(command)
                                            else message=tr("محتاج أتأكد من اسم التطبيق","Please check the app name")
                                        }else message=tr("اسم التطبيق أو تفضيلاتك اتغيرت، راجع الطلب", "The app name or your preferences changed, check the request")
                                    }){Text(tr("راجعي الاختصار", "Review the shortcut"))}
                                    TextButton(onClick={changeBook { it.forget(item) };message=tr("نسيت اقتراح التبويب", "Forgot the tab suggestion")}){Text(tr("نسيان الاقتراح", "Forget suggestion"))}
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
                                        val labels=apps.joinToString(tr(" ثم ", " then ")) { pkg -> directory().find { it.pkg==pkg }?.label ?: pkg }
                                        VeeCard {
                                            Text(tr("فتحت $labels بالترتيب في ${item.count} أيام مختلفة. أجهّزهم كمهارة؟", "You opened $labels in order on ${item.count} different days. Set them up as a skill?"))
                                            Text(tr("مش هتشتغل لوحدها. راجع الخطوات واختار التوقيت الأول.", "It won't run by itself. Check the steps and pick the timing first."),color=vc.muted)
                                            Button(onClick={draft=Routine(labels.take(60),steps)}){Text(tr("مراجعة الاقتراح", "Review suggestion"))}
                                            TextButton(onClick={changeBook { it.forget(item) };message=tr("نسيت ترتيب التطبيقين", "Forgot the two-app order")}){Text(tr("نسيان الاقتراح", "Forget suggestion"))}
                                        }
                                    }
                                }
                            }
                        }
                        rows.reversed().forEach { r ->
                            VeeCard {
                                Toggle(r.name, r.enabled) { change(r, r.copy(enabled = it), if (it) tr("اتفعّلت", "Turned on") else tr("اتوقفت", "Stopped")) }
                                Text(details(r), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                                r.steps.forEachIndexed { i, s ->
                                    val result = r.done.getOrNull(i)
                                        ?: if (i > r.done.size) tr("بعد خطوة $i", "After step $i") else if (r.pending) tr("محتاجة تأكيد", "Needs confirmation") else tr("الحالية", "Current")
                                    Text("${i + 1} · ${shown(s.title)} — $result", style = MaterialTheme.typography.bodySmall, color = vc.text)
                                }
                                val stop = r.block(off, TaskClock.allowed(c), ZoneId.systemDefault())
                                if (stop != null) Text(stop, style = MaterialTheme.typography.bodySmall, color = vc.warning)
                                if (r.pending && r.enabled && Domain.AUTO !in off && r.next!!.scope !in off && (!r.dated || r.zone == ZoneId.systemDefault().id)) {
                                    Text(tr("اتأكد إن الشاشة والحساب والهدف صح. لو مش متأكد سيبها متوقفة.", "Make sure the screen, account and target are right. If you're not sure, leave it stopped."), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                                    Button(onClick = { change(r, r.complete(tr("أكدت النتيجة", "Result confirmed")), tr("اتسجل التأكيد", "Confirmation saved")) }, shape = CircleShape) {
                                        Text(tr("اتنفذت على الهدف الصح", "Done on the right target"))
                                    }
                                    TextButton(onClick = { change(r, r.copy(pending = false), tr("اتوقفت من غير إعادة", "Stopped without retrying")) }) {
                                        Text(tr("متأكد إنها ما اتنفذتش", "I'm sure it didn't run"))
                                    }
                                } else if (stop == null) {
                                    Button(onClick = { prepare(r) }, shape = CircleShape) { Text(tr("ابدأ • ${r.next!!.title}", "Start • ${shown(r.next!!.title)}")) }
                                } else if (r.next == null && !r.dated && r.enabled && Domain.AUTO !in off) {
                                    TextButton(onClick = { change(r, r.restart(), tr("جاهزة لتشغيل جديد", "Ready for a new run")) }) { Text(tr("تجهيز تشغيل جديد", "Prepare a new run")) }
                                }
                                if(!r.pending && (r.done.isEmpty() || r.next==null)){
                                    TextButton(onClick={ editing=r;draft=r.restart() }){Text(tr("تعديل الخطوات والتوقيت", "Edit steps and timing"))}
                                    SkillClock.previous(c,r)?.let { prior ->
                                        TextButton(onClick={ editing=r;draft=prior.restart() }){Text(tr("مراجعة النسخة السابقة", "Review the previous version"))}
                                    }
                                }
                                TextButton(onClick = { removing = r }) { Text(tr("حذف المهارة", "Delete skill"), color = vc.danger) }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun details(r: Routine) = shown(r.rule.label) + (if (r.timed) " ${r.clock}" else "") +
        (if (r.dated) tr("\n${r.day} • ${r.time} • قبلها ${r.lead} دقيقة", "\n${r.day} • ${r.time} • ${r.lead} minutes before") else "") +
        (if (r.place.isNotBlank()) "\n${r.place}" else "")

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Editor(r: Routine) {
        val vc = LocalVeeColors.current
        var apps by remember { mutableStateOf(false) }
        var scope by remember { mutableStateOf(Domain.WORK) }
        var query by remember { mutableStateOf("") }
        fun add(s: SkillStep) {
            if (r.steps.size < 12) { draft = r.copy(steps = r.steps + s); message = "" } else message = tr("الحد ١٢ خطوة", "Up to 12 steps")
        }

        VeeCard {
            Text(tr("الجلسة بتسجل اختياراتك هنا بس بدون تسجيل الشاشة أو بيانات دخول.", "This only records your choices here, with no screen recording or sign-in details."), style = MaterialTheme.typography.bodySmall, color = vc.muted)
            Field(tr("اسم المهارة", "Skill name"), r.name) { draft = r.copy(name = it.take(60)) }
            Text(tr("التشغيل", "Runs"), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StartRule.entries.forEach { rule ->
                    FilterChip(r.rule == rule, { draft = r.copy(rule = rule) }, label = { Text(shown(rule.label)) })
                }
            }
            if (r.timed) LtrOutlinedTextField(r.clock, { draft = r.copy(clock = Signals.digits(it).take(5)) }, tr("الساعة (08:00)", "Time (08:00)"))
            Text(
                if (r.timed || r.power) tr("التقرير والطاقة تلقائيين مع إشعار. باقي الخطوات بتستنى فتحك للمهارة.", "The report and power steps run by themselves with a notification. Other steps wait for you to open the skill.")
                else if (r.rule != StartRule.MANUAL) tr("ابدأ الروتين بنفسك في الموقف المناسب بدون تتبّع موقع.", "Start the routine yourself at the right moment, with no location tracking.")
                else tr("تشغيل يدوي عند الحاجة.", "Run it by hand when needed."),
                style = MaterialTheme.typography.bodySmall,
                color = vc.muted
            )
            HorizontalDivider(color = vc.cardBorder)
            Text(tr("الخطوات بالترتيب", "Steps in order"), style = MaterialTheme.typography.titleSmall)
            r.steps.forEachIndexed { i, s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1} • ${shown(s.title)}"+if(s.move==Move.APP)" • "+s.component.substringBefore("/") else "", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { draft = r.copy(steps = r.steps.filterIndexed { j, _ -> i != j }) }) {
                        Text(tr("إزالة", "Remove"), color = vc.danger)
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Move.entries.filter { it != Move.APP }.forEach { m ->
                    OutlinedButton(onClick = { add(SkillStep(m)) }, shape = CircleShape) { Text("+ ${shown(m.label)}") }
                }
            }
            TextButton(onClick = { apps = !apps }) { Text(tr("اختيار تطبيق لنطاق معين", "Pick an app for an area")) }
            if (apps) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Domain.entries.forEach { d -> FilterChip(scope == d, { scope = d }, label = { Text(shown(d.label)) }) }
                }
                Field(tr("بحث في التطبيقات", "Search apps"), query) { query = it }
                val installed = remember { directory() }
                installed.filter { it.label.contains(query, true) && !PlanSchema.isBlockedPackage(it.pkg) && it.pkg !in book().excluded }.take(6).forEach { app ->
                    TextButton(onClick = {
                        val target = packageManager.getLaunchIntentForPackage(app.pkg)?.component
                        if (target == null) message = tr("التطبيق مش متاح", "The app isn't available")
                        else { add(SkillStep(Move.APP, scope, target.flattenToString())); apps = false; query = "" }
                    }) {
                        Text("${app.label} • ")
                        LtrText(app.pkg, style = MaterialTheme.typography.labelSmall, color = vc.muted)
                    }
                }
            }
            if (r.dated) {
                LtrOutlinedTextField(r.day, { draft = r.copy(day = Signals.digits(it).take(10)) }, tr("التاريخ (2030-06-18)", "Date (2030-06-18)"))
                LtrOutlinedTextField(r.time, { draft = r.copy(time = Signals.digits(it).take(5)) }, tr("الساعة (17:30)", "Time (17:30)"))
                LtrOutlinedTextField(if (r.lead == 0) "" else r.lead.toString(), { draft = r.copy(lead = Signals.digits(it).take(4).toIntOrNull() ?: 0) }, tr("دقائق قبل الموعد", "Minutes before the event"))
            }
            if (r.steps.any { it.move == Move.ROUTE || it.move == Move.MEET }) {
                Field(tr("الوجهة", "Destination"), r.place) { draft = r.copy(place = it.take(150)) }
            }
            Text(tr("متكتبش أسرار أو بيانات دخول. الحفظ محلي.", "Don't write secrets or sign-in details. Saved on the phone."), style = MaterialTheme.typography.bodySmall, color = vc.muted)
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
                        if(live() && ToolCatalog.available(this@SkillActivity,"scheduled_task_update") && SkillClock.revise(this@SkillActivity,requireNotNull(editing),clean.copy(enabled=true))){
                            editing=null;draft=null;message=tr("اتحفظ التعديل والنسخة السابقة متاحة للمراجعة", "Edit saved. The previous version is there to review")
                        }else message=tr("حالة المهارة اتغيّرت، ارجع وراجعها", "The skill changed, go back and check it")
                    }
                    else if (change(null, clean, tr("اتحفظت المهارة", "Skill saved"))) draft = null
                }
            ) { Text(tr("حفظ وتفعيل", "Save and turn on")) }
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
