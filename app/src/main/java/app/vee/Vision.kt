package app.vee

import android.app.KeyguardManager
import android.content.*
import android.graphics.Bitmap
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class Vision : ComponentActivity() {
    private var live by mutableStateOf(false)
    private var owner = 0L
    private var draft by mutableStateOf("")
    private var photo by mutableStateOf<Bitmap?>(null)
    private var uri by mutableStateOf<Uri?>(null)
    private var status by mutableStateOf("")
    private var response by mutableStateOf("")
    private var generation by mutableIntStateOf(0)
    private var busy by mutableStateOf(false)
    private var review by mutableStateOf<CloudPlan?>(null)
    private var count by mutableIntStateOf(1)
    private var page by mutableIntStateOf(1)
    private var export: String? = null
    private fun unlocked() = !getSystemService(KeyguardManager::class.java).isDeviceLocked

    private fun reset() {
        generation++; photo = null; uri = null; draft = ""; response = ""; status = ""; review = null; busy = false
        page = 1; count = 1; export = null
        if (owner != 0L && owner == SingleFrame.token) {
            SingleFrame.clear()
            stopService(Intent(this, ScreenGrab::class.java))
        }
        owner = 0
    }

    override fun onResume() { super.onResume(); live = true }
    override fun onPause() { live = false; super.onPause() }
    override fun onStop() { if (!unlocked()) reset(); super.onStop() }

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) reset()
        }
    }

    override fun onDestroy() { unregisterReceiver(screenOff); reset(); super.onDestroy() }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (intent.action == Intent.ACTION_SEND && unlocked()) {
            runCatching {
                if (intent.type == "text/plain") draft = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty().take(VisionText.LIMIT)
                else if (intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                    uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.takeIf { it.scheme == "content" }
            }
            status = tr("محتوى مشترك • راجعه قبل أي استخدام", "Shared content • check it before using it")
        }
        setIntent(Intent())
        setContent {
            VeeTheme(accentColor = accent, themeMode = themeMode) {
                Panel()
            }
        }
    }

    private fun handoff(spec: ActionSpec) {
        if (!live || !unlocked()) return
        Handoff.begin(this, spec)
        startActivity(Intent(this, Main::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Panel() {
        val vc = LocalVeeColors.current
        val c = this
        val scope = rememberCoroutineScope()
        val scroll = rememberScrollState()
        val active = SingleFrame.active
        val captured = SingleFrame.image

        LaunchedEffect(captured, active, live) {
            if (!live) return@LaunchedEffect
            if (!unlocked()) { reset(); return@LaunchedEffect }
            if (owner != 0L && owner != SingleFrame.token) {
                owner = 0
                status = tr("انتهت مهلة اللقطة", "The screenshot timed out")
            }
            if (owner != 0L && owner == SingleFrame.token && !active) {
                val expired = SystemClock.elapsedRealtime() >= SingleFrame.until
                photo = if (expired) null else captured
                status = if (expired) tr("انتهت مهلة اللقطة", "The screenshot timed out") else SingleFrame.status
                SingleFrame.clear()
                owner = 0
            }
        }

        fun load(source: Uri, number: Int) {
            generation++
            val id = generation
            busy = true; photo = null; draft = ""; response = ""; status = tr("بجهّز المعاينة…", "Preparing the preview…")
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { VisionOcr.load(c, source, number) } }
                if (generation != id) return@launch
                busy = false
                if (!unlocked()) { reset(); return@launch }
                val image = result.getOrNull()
                if (image == null) { status = tr("الملف محمي أو مش قابل للقراءة", "The file is protected or can't be read"); return@launch }
                photo = image.first; count = image.second; page = number
                status = tr("اتأكد إن الصورة واضحة، وبعدها اضغط استخراج النص", "Make sure the picture is clear, then tap Extract text")
            }
        }

        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { chosen ->
            if (chosen != null) { reset(); uri = chosen; load(chosen, 1) }
        }
        val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { dest ->
            val csv = export
            export = null
            if (dest != null && csv != null && unlocked()) {
                status = runCatching {
                    requireNotNull(contentResolver.openOutputStream(dest, "wt")).bufferedWriter().use { it.write("\uFEFF" + csv) }
                    tr("حفظت الجدول", "Table saved")
                }.getOrDefault(tr("تعذّر حفظ الملف", "Couldn't save the file"))
            }
        }
        val capture = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val grant = res.data
            if (res.resultCode != RESULT_OK || grant == null || !unlocked() || !ToolCatalog.available(c,"screenshot_take")) {
                status = tr("اتلغى التصريح. مفيش التقاط", "Permission cancelled. No screenshot"); return@rememberLauncherForActivityResult
            }
            reset()
            SingleFrame.clear()
            owner = SingleFrame.token
            SingleFrame.active = true
            try {
                startForegroundService(Intent(c, ScreenGrab::class.java).putExtra("token", owner).putExtra("grant", grant))
                moveTaskToBack(true)
            } catch (_: Exception) { reset(); status = tr("تعذّر تشغيل خدمة اللقطة", "Couldn't start the screenshot service") }
        }

        val req = review
        if (req != null) {
            LaunchedEffect(req) {
                delay((req.until - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                if (review === req) { review = null; status = tr("انتهت المهلة", "Timed out") }
            }
            AlertDialog(
                onDismissRequest = { review = null },
                containerColor = vc.card,
                properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
                title = { Text(tr("موافقة لمرة واحدة", "One-time approval"), color = vc.text) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr("النص فقط عبر Cloudflare إلى ${req.destination}", "Only the text, through Cloudflare to ${req.destination}"), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        Text(req.text, color = vc.text)
                    }
                },
                dismissButton = { TextButton(onClick = { review = null; status = tr("اتلغى الطلب", "Request cancelled") }) { Text(tr("رفض", "Decline")) } },
                confirmButton = {
                    TextButton(onClick = {
                        if (!live || review !== req || !unlocked()) return@TextButton
                        review = null
                        val id = ++generation
                        busy = true; status = tr("مستنية الرد…", "Waiting for the reply…")
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { Cloud.ask(c, req) }
                            if (id != generation) return@launch
                            busy = false
                            if (!live || !Cloud.enabled(c)) { reset(); return@launch }
                            response = if (result.generated) result.text else ""
                            status = if (result.generated) tr("رد للمراجعة فقط", "Reply for review only") else result.text
                        }
                    }) { Text(tr("إرسال النص", "Send text")) }
                }
            )
        }

        val findings = remember(draft) { VisionText.find(draft) }
        Column(
            Modifier
                .fillMaxSize()
                .background(vc.backgroundBrush)
                .safeDrawingPadding()
                .imePadding()
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(onClick = { finish() }) {
                    Icon(painterResource(R.drawable.ic_back), contentDescription = tr("رجوع", "Back"), tint = vc.text)
                }
                Text(tr("فهم المحتوى والشاشة", "Read the screen and content"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = vc.text)
                TextButton(onClick = { reset() }) { Text(tr("مسح", "Clear")) }
            }

            VeeCard {
                Text(
                    tr("اختار صورة أو PDF، أو شارك نص من تطبيق تاني. القراءة محلية ومفيش تنفيذ تلقائي.", "Pick a picture or PDF, or share text from another app. Reading happens on the phone and nothing runs by itself."),
                    style = MaterialTheme.typography.bodySmall,
                    color = vc.muted
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !busy && !active,
                        shape = CircleShape,
                        onClick = { pick.launch(arrayOf("image/*", "application/pdf")) }
                    ) { Text(tr("صورة أو PDF", "Picture or PDF")) }
                    FilledTonalButton(
                        enabled = !busy && !active,
                        shape = CircleShape,
                        onClick = {
                            if(ToolCatalog.available(c,"screenshot_take") && unlocked())
                                capture.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
                            else status=tr("التقاط الشاشة متوقّف","Screen capture disabled")
                        }
                    ) { Text(tr("لقطة واحدة", "One screenshot")) }
                    OutlinedButton(
                        enabled = !busy && !active,
                        shape = CircleShape,
                        onClick = {
                            reset()
                            photo = VisionOcr.sample()
                            status = tr("دي صورة تجريبية. جرّب استخراج النص وراجع الموعد.", "This is a sample picture. Try extracting the text and check the appointment.")
                        }
                    ) { Text(tr("صورة تجريبية", "Sample picture")) }
                }
                Text(
                    tr("ارجع لـ Vee خلال دقيقة بعد اللقطة. الشاشات المحمية ممكن تظهر فاضية.", "Come back to Vee within a minute after the screenshot. Protected screens may show empty."),
                    style = MaterialTheme.typography.bodySmall,
                    color = vc.muted
                )
                if (active) TextButton(onClick = { reset() }) { Text(tr("إلغاء الالتقاط", "Cancel screenshot"), color = vc.danger) }
            }

            if (status.isNotEmpty()) {
                StatusPill(status, vc.accentSoft, vc.accent, dotColor = vc.accent)
            }

            val source = uri
            if (source != null && !busy && photo == null) {
                Button(onClick = { load(source, 1) }, shape = CircleShape, modifier = Modifier.fillMaxWidth()) {
                    Text(tr("معاينة الملف المشترك", "Shared file preview"))
                }
            }

            val image = photo
            if (image != null) {
                var screenSummary by remember(image){mutableStateOf("")}
                VeeCard {
                    Image(
                        image.asImageBitmap(),
                        tr("معاينة المصدر", "Source preview"),
                        Modifier.fillMaxWidth().heightIn(max = 280.dp).clip(RoundedCornerShape(14.dp))
                    )
                    if (count > 1 && source != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            TextButton(enabled = !busy && page > 1, onClick = { load(source, page - 1) }) { Text(tr("السابق", "Previous")) }
                            LtrText("$page / $count", style = MaterialTheme.typography.labelLarge, color = vc.muted)
                            TextButton(enabled = !busy && page < count, onClick = { load(source, page + 1) }) { Text(tr("التالي", "Next")) }
                        }
                    }
                    Button(
                        enabled = !busy,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val id = ++generation
                            busy = true; status = tr("بقرأ عربي وإنجليزي…", "Reading Arabic and English…"); response = ""
                            scope.launch {
                                val result = withContext(Dispatchers.Default) { runCatching { VisionOcr.scan(c, image) } }
                                if (id != generation) return@launch
                                busy = false
                                if (!unlocked()) { reset(); return@launch }
                                val text = result.getOrNull().orEmpty()
                                draft = text.take(VisionText.LIMIT)
                                status = when {
                                    result.isFailure -> tr("تعذّر تشغيل القراءة المحلية", "Couldn't start on-phone reading")
                                    text.isBlank() -> tr("مفيش نص واضح أو الشاشة محمية", "No clear text, or the screen is protected")
                                    text.length > VisionText.LIMIT -> tr("معروض أول ٨٠٠٠ حرف", "Showing the first 8,000 characters")
                                    else -> tr("راجع النص والأرقام قبل الاستخدام", "Check the text and numbers before using them")
                                }
                            }
                        }
                    ) { Text(tr("استخراج النص محليًا", "Extract text on the phone")) }
                    OutlinedButton(enabled=!busy,onClick={
                        val id=generation
                        busy=true
                        status="براجع أماكن العناوين على الجهاز…"
                        scope.launch{
                            val layout=withContext(Dispatchers.Default){
                                runCatching{LocalFrame.describe(LocalFrame.analyze(c,image))}.getOrNull()
                            }
                            if(id!=generation)return@launch
                            busy=false
                            if(!unlocked() || !live){reset();return@launch}
                            screenSummary=layout.orEmpty()
                            status=if(screenSummary.isEmpty())"مفيش عناوين واضحة وآمنة للعرض" else "أماكن العناوين والأيقونات التقريبية • قراءة محلية"
                        }
                    }){Text("حلّلي توزيع الشاشة")}
                    if(screenSummary.isNotBlank())Text(screenSummary,color=vc.text)
                }
            }

            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

            VeeCard {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.take(VisionText.LIMIT); response = "" },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    minLines = 3,
                    maxLines = 10,
                    shape = RoundedCornerShape(14.dp),
                    label = { Text(tr("النص القابل للتصحيح", "Editable text")) }
                )
            }

            if (draft.isNotBlank() && !busy) {
                if (VisionText.sensitive(draft)) {
                    VeeCard(containerColor = vc.dangerSoft, borderColor = vc.danger.copy(alpha = 0.35f)) {
                        Text(tr("فيه احتمال بيانات حساسة. احذفها قبل المشاركة أو التحويل.", "It may contain sensitive data. Remove it before sharing or converting."), style = MaterialTheme.typography.bodySmall, color = vc.danger)
                    }
                } else {
                    VeeCard {
                        Text(tr("اقتراحات محلية", "On-phone suggestions"), style = MaterialTheme.typography.titleSmall)
                        findings.phones.forEach { phone ->
                            FilledTonalButton(onClick = { handoff(ActionSpec(Operation.DIAL, phone)) }, shape = CircleShape) {
                                Text(tr("مراجعة رقم ", "Review number "))
                                LtrText(phone, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        if (findings.day.isNotEmpty() || findings.time.isNotEmpty()) {
                            FilledTonalButton(
                                onClick = { handoff(ActionSpec(Operation.EVENT, "", day = findings.day, time = findings.time)) },
                                shape = CircleShape
                            ) {
                                Text(tr("مراجعة موعد ", "Review appointment "))
                                LtrText("${findings.day} ${findings.time}".trim(), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        if (findings.address.isNotBlank()) {
                            FilledTonalButton(
                                onClick = {
                                    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(findings.address)))) }
                                    catch (_: Exception) { status = tr("مفيش تطبيق خرائط متاح", "No maps app available") }
                                },
                                shape = CircleShape
                            ) { Text(tr("فتح الخريطة • ${findings.address}", "Open map • ${findings.address}")) }
                        }
                        if (findings.rows.size >= 2) {
                            Text(tr("جدول مقترح (أول ٢٠٠ صف)", "Suggested table (first 200 rows)"), style = MaterialTheme.typography.labelMedium, color = vc.muted)
                            Text(findings.rows.take(5).joinToString("\n") { it.joinToString("  |  ") }, style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { export = VisionText.csv(findings.rows); save.launch("Vee-table.csv") }) {
                                Text(tr("تصدير CSV", "Export CSV"))
                            }
                        }
                        if (findings.phones.isEmpty() && findings.day.isEmpty() && findings.time.isEmpty() && findings.address.isEmpty() && findings.rows.size < 2) {
                            Text(tr("جرّب كتابة العنوان بعد «العنوان:» أو الوقت بشكل 17:30.", "Try writing the address after Address: or the time as 17:30."), style = MaterialTheme.typography.bodySmall, color = vc.muted)
                        }
                        TextButton(onClick = {
                            val lines = draft.split(Regex("""[\n.!؟]+""")).map { it.trim() }.filter { it.isNotEmpty() }
                            response = lines.take(3).joinToString("\n").take(600)
                            status = tr("مقتطف محلي من بداية النص", "On-phone excerpt from the start of the text")
                        }) { Text(tr("مقتطف محلي", "On-phone excerpt")) }
                    }

                    VeeCard {
                        if (Cloud.enabled(c)) {
                            Text(tr("مراجعة قبل المشاركة السحابية", "Review before cloud sharing"), style = MaterialTheme.typography.titleSmall)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Reading.entries.forEach { kind ->
                                    OutlinedButton(
                                        shape = CircleShape,
                                        onClick = {
                                            review = VisionText.offer(draft, kind, SystemClock.elapsedRealtime())
                                            if (review == null) status = tr("راجع البيانات الحساسة أو اختصر النص", "Check the sensitive data or shorten the text")
                                        }
                                    ) { Text(kind.label) }
                                }
                            }
                        } else {
                            Text(
                                tr("الترجمة والشرح والصياغة الموسّعة تحتاج تفعيل السحابة من إعدادات الذكاء.", "Translating, explaining and rewriting need cloud AI turned on in AI settings."),
                                style = MaterialTheme.typography.bodySmall,
                                color = vc.muted
                            )
                        }
                        if (response.isNotBlank()) {
                            HorizontalDivider(color = vc.cardBorder)
                            Text(response, style = MaterialTheme.typography.bodyMedium, color = vc.text)
                            TextButton(onClick = { handoff(ActionSpec(Operation.CHAT, body = response, authored = true)) }) {
                                Text(tr("مراجعة كمسودة واتساب", "Review as a WhatsApp draft"))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
