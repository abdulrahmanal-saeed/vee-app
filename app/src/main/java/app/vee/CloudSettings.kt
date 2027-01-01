package app.vee

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun CloudSettings() {
    val vc = LocalVeeColors.current
    val c = LocalContext.current
    val prefs = c.prefs
    val scope = rememberCoroutineScope()
    var paired by remember { mutableStateOf(prefs.contains("paired")) }
    var active by remember { mutableStateOf(prefs.getBoolean("cloud", false)) }
    var speech by remember { mutableStateOf(prefs.getBoolean("aiVoice", true)) }
    var code by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    @Composable
    fun setting(key: String, label: String, hint: String? = null, initial: Boolean = true) {
        var value by remember(key) { mutableStateOf(prefs.getBoolean(key, initial)) }
        DisposableEffect(key) {
            val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { shared, changed ->
                if (changed == key) value = shared.getBoolean(key, initial)
            }
            prefs.registerOnSharedPreferenceChangeListener(listener)
            onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(value, { value = it; prefs.edit().putBoolean(key, it).apply() })
            }
            if (!hint.isNullOrBlank()) {
                Text(hint, style = MaterialTheme.typography.bodySmall, color = vc.muted)
            }
        }
    }

    val contacts = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) {
        status = if (it) "البحث بالأسماء متاح" else "استخدم رقم دولي بدل الاسم"
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        VeeCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(painterResource(R.drawable.ic_shield), null, tint = vc.accent, modifier = Modifier.size(18.dp))
                Text("الأمان والتحكم في واتساب والخطط", style = MaterialTheme.typography.titleMedium)
            }
            setting(
                "jitPlanConfirm",
                "تأكيد قبل كل خطوة حسّاسة (JIT)",
                "الافتراضي: مراجعة مجمّعة واحدة قبل البدء. وضع JIT ينفّذ الآمن ويقف قبل كل خطوة حسّاسة.",
                false
            )
            HorizontalDivider(color = vc.cardBorder)
            setting(
                "directSend",
                "إرسال إملائي مباشر بعد التحقق",
                "خدمة Vee • WhatsApp بتفحص عنوان المحادثة وخانة الكتابة والزر وقت الإرسال فقط، ولو التحقق فشل بتسيب المسودة.",
                false
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = { contacts.launch(android.Manifest.permission.READ_CONTACTS) },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) { Text("إذن الأسماء", style = MaterialTheme.typography.labelMedium) }
                FilledTonalButton(
                    onClick = { openPermissionSetting(c, "accessibility") },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) { Text("إمكانية الوصول", style = MaterialTheme.typography.labelMedium) }
            }
        }

        VeeCard {
            Text("سرعة الاستجابة", style = MaterialTheme.typography.titleMedium)
            setting(
                "quickDecode",
                "تسريع التعرّف على الأوامر القصيرة",
                "لو الدقة قلت اقفل التسريع. مع الإرسال المباشر بنستخدم الدقة الكاملة."
            )
            if (WakeService.timing.isNotBlank()) {
                Box(modifier = Modifier.padding(top = 2.dp)) {
                    LtrText(WakeService.timing, style = MaterialTheme.typography.labelSmall, color = vc.accent)
                }
            }
        }

        VeeCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(painterResource(R.drawable.ic_spark), null, tint = vc.accent, modifier = Modifier.size(18.dp))
                Text("ربط Vee الخاص", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                StatusPill(
                    text = if (paired && active) "متصل" else if (paired) "موقوف" else "محلي",
                    container = if (paired && active) vc.successSoft else vc.subtle,
                    contentColor = if (paired && active) vc.success else vc.muted
                )
            }
            Text(
                "السقف ١٩ دولار شهريًا للمزوّدين التلاتة (١٠ لكل مزوّد). ElevenLabs منفصل بحد ٢٤ ألف حرف شهريًا.",
                style = MaterialTheme.typography.bodySmall,
                color = vc.muted
            )
            if (!paired) {
                Text(
                    "أدخل رمز الربط من الكمبيوتر لتفعيل الرد السحابي. مفاتيح المزوّدين تفضل على الخادم.",
                    style = MaterialTheme.typography.bodySmall,
                    color = vc.muted
                )
                LtrOutlinedTextField(
                    value = code,
                    onValueChange = { code = it.take(32) },
                    label = "رمز الربط",
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = !busy
                )
            }
            val token = code.replace("-", "").trim().lowercase()
            Button(
                enabled = !busy && (paired || token.matches(Regex("[a-f0-9]{24}"))),
                onClick = {
                    busy = true
                    scope.launch {
                        try {
                            status = withContext(Dispatchers.IO) { Cloud.usage(c, if (paired) null else token) }
                            if (!paired) {
                                Cloud.save(c, token); paired = true; code = ""; active = true
                                prefs.edit().putBoolean("cloud", true).apply()
                            }
                        } catch (_: Exception) {
                            status = "راجع الرمز واتصال الإنترنت وإعداد المفاتيح"
                        } finally {
                            busy = false
                        }
                    }
                },
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (busy) "جاري التحقق…" else if (paired) "تحديث الاستهلاك" else "تحقق واربط بدون استهلاك")
            }
            if (status.isNotEmpty()) {
                Text(status, style = MaterialTheme.typography.bodySmall, color = vc.accent)
            }
            if (paired) {
                HorizontalDivider(color = vc.cardBorder)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("تفعيل الذكاء السحابي", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Switch(active, { active = it; prefs.edit().putBoolean("cloud", it).apply() })
                }
                if (active) {
                    setting("intentAI","فهم الأوامر العامة الجديدة","بعد الذاكرة، عبارات عامة فقط إلى OpenAI عبر Cloudflare من رصيدك. من غير قائمة تطبيقات أو رسائل أو أسماء. التطبيق بيتعلّم بعد التحقق من الفتح.")
                    setting("publicSpeech","ElevenLabs للردود العامة","جمل ثابتة فقط من رصيد الحروف. الأسماء والرسائل والتفاصيل الخاصة تفضل على الجهاز.")
                    if (Voice.lastSource.isNotBlank()) Text("آخر صوت اشتغل • "+Voice.lastSource)
                    HorizontalDivider(color = vc.cardBorder)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("صوت مولّد بالذكاء الاصطناعي", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Switch(speech, { speech = it; prefs.edit().putBoolean("aiVoice", it).apply() })
                    }
                    if (speech) {
                        val demo = remember { Voice(c) }
                        DisposableEffect(demo) { demo.start(); onDispose { demo.close() } }
                        FilledTonalButton(
                            enabled = !busy && !demo.speaking,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                if (!Cloud.publicVoice(c)) { status="فعّل صوت ElevenLabs والردود العامة ونطق الردود واخرج من وضع التركيز"; return@FilledTonalButton }
                                busy = true
                                status = "بجهّز العينة…"
                                scope.launch {
                                    try {
                                        val reply=withContext(Dispatchers.IO){ Cloud.publicClip(c,"hello") }
                                        if(!Main.foreground || !Cloud.publicVoice(c)){reply?.discard(); return@launch}
                                        if(reply==null) status="تعذّر جلب صوت ElevenLabs. راجع الربط ورصيد الحروف."
                                        else {
                                            status="وصلت التحية من ElevenLabs"
                                            demo.play(reply)
                                        }
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        ) { Text("جرّب تحية قصيرة (تستهلك رصيد)") }
                        setting(
                            "eleven",
                            "صوتي على ElevenLabs • Flash",
                            "للردود العامة فقط. لو الصوت مش متاح هتسمع صوت الجهاز."
                        )
                    }
                }
                TextButton(
                    enabled = !busy,
                    onClick = {
                        active = false; paired = false; status = ""
                        prefs.edit().remove("paired").putBoolean("cloud", false).apply()
                    },
                    modifier = Modifier.align(Alignment.End)
                ) { Text("فصل الموبايل", color = vc.danger) }
            }
        }
    }
}
