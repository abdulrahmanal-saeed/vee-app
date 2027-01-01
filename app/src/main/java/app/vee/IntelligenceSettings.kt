package app.vee

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.time.YearMonth

class MonthlyMeter(private val prefs: SharedPreferences) : Meter {
    private fun key() = "demoUnits-" + YearMonth.now()
    override fun used() = prefs.getInt(key(), 0)
    override fun reserve(units: Int, limit: Int): Boolean = synchronized(prefs) {
        val month = key()
        val before = prefs.getInt(month, 0)
        units > 0 && before.toLong() + units <= limit && prefs.edit().putInt(month, before + units).commit()
    }
}

@Composable
fun IntelligenceSettings() {
    val vc = LocalVeeColors.current
    val prefs = LocalContext.current.prefs
    val meter = remember { MonthlyMeter(prefs) }
    var used by remember { mutableIntStateOf(meter.used()) }
    var limit by remember { mutableStateOf(prefs.getInt("demoCap", 0).toString()) }
    var local by remember { mutableStateOf(true) }
    var allowed by remember { mutableStateOf(emptySet<Provider>()) }
    var result by remember { mutableStateOf<Route?>(null) }
    var outage by remember { mutableStateOf(false) }
    var demo by remember { mutableStateOf(false) }

    val router = remember {
        val offers = Provider.entries.mapIndexed { index, p -> Offer(p, "demo", index + 1, Purpose.entries.toSet()) }
        Router(offers, { Policy(local, limit.toIntOrNull() ?: 0, allowed) }, meter, Transport {
            if (outage && it.provider == Provider.OpenAI) throw java.io.IOException()
            val summary = tr("تمت المحاكاة مع ${it.provider} من غير اتصال", "Simulated with ${it.provider} offline")
            when (it.provider) {
                Provider.OpenAI -> """{"choices":[{"message":{"content":"$summary"}}]}"""
                Provider.Claude -> """{"content":[{"text":"$summary"}]}"""
                Provider.Gemini -> """{"candidates":[{"content":{"parts":[{"text":"$summary"}]}}]}"""
            }
        }, SystemClock::elapsedRealtime)
    }

    fun reset() { router.cancel(); result = null }
    val review = result as? Route.Review
    LaunchedEffect(review?.id) {
        if (review != null) {
            delay((review.expires - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            if (result == review) { reset(); result = Route.Closed(tr("انتهت المهلة واتلغى الطلب", "Timed out and the request was cancelled")) }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CloudSettings()

        VeeCard {
            Text(tr("فهم الأوامر", "Understanding commands"), style = MaterialTheme.typography.titleMedium)
            Text(
                tr("جرّب «فكريني الساعة خمسة» وبعدها «لا خليها ستة». أكّد الوقت خلال ٣٠ ثانية أو قول إلغاء.", "Try remind me at five, then no make it six. Confirm the time within 30 seconds or say cancel."),
                style = MaterialTheme.typography.bodySmall,
                color = vc.muted
            )
        }

        VeeCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { demo = !demo; reset() }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = tr("محاكاة الخصوصية والتكلفة (أوفلاين)", "Privacy and cost simulation (offline)"),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    painter = painterResource(if (demo) R.drawable.ic_close else R.drawable.ic_chevron_left),
                    contentDescription = null,
                    tint = vc.muted,
                    modifier = Modifier.size(18.dp)
                )
            }
            AnimatedVisibility(visible = demo) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Text(
                        tr("محاكاة فقط منفصلة عن الحساب الحقيقي بدون أي خصم.", "Simulation only, separate from the real account, with no charge."),
                        style = MaterialTheme.typography.bodySmall,
                        color = vc.muted
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("محلي فقط في التجربة", "On the phone only in the test"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Switch(local, { reset(); local = it })
                    }
                    Text(tr("استهلاك الشهر في المحاكاة: $used وحدة", "This month in the simulation: $used units"), style = MaterialTheme.typography.labelLarge, color = vc.accent)
                    LtrOutlinedTextField(
                        value = limit,
                        onValueChange = { value ->
                            if (value.length <= 6 && value.all { it.isDigit() }) {
                                reset()
                                limit = value
                                prefs.edit().putInt("demoCap", value.toIntOrNull() ?: 0).apply()
                            }
                        },
                        label = tr("سقف شهري بوحدات تجريبية", "Monthly cap in test units")
                    )
                    if (!local) {
                        Provider.entries.forEachIndexed { i, p ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(p in allowed, { on -> reset(); allowed = if (on) allowed + p else allowed - p })
                                Text(tr("${p.name} • ${i + 1} وحدة", "${p.name} • ${i + 1} units"), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(outage, { reset(); outage = it })
                            Text(tr("جرّب انقطاع OpenAI", "Try an OpenAI outage"), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Button(
                        onClick = { result = router.start(Payload(Purpose.SUMMARY, tr("اتفقنا على الاجتماع يوم الخميس الساعة ١٠.", "We agreed to meet on Thursday at 10."), Privacy.PERSONAL)) },
                        enabled = review == null,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(tr("جرّب تلخيص رسالة وهمية", "Try summarising a sample message")) }
                    when (val r = result) {
                        is Route.Review -> {
                            VeeCard(containerColor = vc.warningSoft, borderColor = vc.warning.copy(alpha = 0.3f)) {
                                Text(tr("محاكاة مع ${r.offer.provider} مقابل ${r.offer.units} وحدة (٣٠ ثانية)", "Simulate with ${r.offer.provider} for ${r.offer.units} units (30 seconds)"), style = MaterialTheme.typography.labelLarge)
                                Text(r.payload.text, style = MaterialTheme.typography.bodySmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { result = router.decide(r.id, true); used = meter.used() }, shape = CircleShape) {
                                        Text(tr("موافق", "OK"))
                                    }
                                    TextButton(onClick = { result = router.decide(r.id, false) }) { Text(tr("رفض", "Decline")) }
                                }
                            }
                        }
                        is Route.Answer -> Text(r.text, style = MaterialTheme.typography.bodySmall, color = vc.success)
                        is Route.Closed -> Text(r.reason, style = MaterialTheme.typography.bodySmall, color = vc.warning)
                        null -> Unit
                    }
                }
            }
        }
    }
}
