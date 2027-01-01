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
        status = if (it) tr("البحث بالأسماء متاح", "Name search is on") else tr("استخدم رقم دولي بدل الاسم", "Use an international number instead of a name")
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        VeeCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(painterResource(R.drawable.ic_shield), null, tint = vc.accent, modifier = Modifier.size(18.dp))
                Text(tr("الأمان والتحكم في واتساب والخطط", "Safety and control in WhatsApp and plans"), style = MaterialTheme.typography.titleMedium)
            }
            setting(
                "jitPlanConfirm",
                tr("تأكيد قبل كل خطوة حسّاسة (JIT)", "Confirm before each sensitive step"),
                tr("الافتراضي: مراجعة مجمّعة واحدة قبل البدء. وضع JIT ينفّذ الآمن ويقف قبل كل خطوة حسّاسة.", "Default: one review before starting. This mode runs safe steps and stops before each sensitive one."),
                false
            )
            HorizontalDivider(color = vc.cardBorder)
            setting(
                "directSend",
                tr("إرسال إملائي مباشر بعد التحقق", "Send dictated messages after checking"),
                tr("خدمة Vee • WhatsApp بتفحص عنوان المحادثة وخانة الكتابة والزر وقت الإرسال فقط، ولو التحقق فشل بتسيب المسودة.", "Vee checks the chat name, text box and button only when sending. If a check fails it leaves a draft."),
                false
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = { contacts.launch(android.Manifest.permission.READ_CONTACTS) },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) { Text(tr("إذن الأسماء", "Contacts permission"), style = MaterialTheme.typography.labelMedium) }
                FilledTonalButton(
                    onClick = { openPermissionSetting(c, "accessibility") },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) { Text(tr("إمكانية الوصول", "Accessibility"), style = MaterialTheme.typography.labelMedium) }
            }
        }

        VeeCard {
            Text(tr("سرعة الاستجابة", "Response speed"), style = MaterialTheme.typography.titleMedium)
            setting(
                "quickDecode",
                tr("تسريع التعرّف على الأوامر القصيرة", "Faster recognition of short commands"),
                tr("لو الدقة قلت اقفل التسريع. مع الإرسال المباشر بنستخدم الدقة الكاملة.", "If accuracy drops, turn this off. Direct sending always uses full accuracy.")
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
                Text(tr("ربط Vee الخاص", "Vee's private link"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                StatusPill(
                    text = if (paired && active) tr("متصل", "Connected") else if (paired) tr("موقوف", "Paused") else tr("محلي", "Local"),
                    container = if (paired && active) vc.successSoft else vc.subtle,
                    contentColor = if (paired && active) vc.success else vc.muted
                )
            }
            Text(
                tr("السقف ١٩ دولار شهريًا للمزوّدين التلاتة (١٠ لكل مزوّد). ElevenLabs منفصل بحد ٢٤ ألف حرف شهريًا.", "The cap is $19 a month for the three providers (10 each). ElevenLabs is separate, at 24,000 characters a month."),
                style = MaterialTheme.typography.bodySmall,
                color = vc.muted
            )
            if (!paired) {
                Text(
                    tr("أدخل رمز الربط من الكمبيوتر لتفعيل الرد السحابي. مفاتيح المزوّدين تفضل على الخادم.", "Enter the link code from the computer to turn on cloud replies. Provider keys stay on the server."),
                    style = MaterialTheme.typography.bodySmall,
                    color = vc.muted
                )
                LtrOutlinedTextField(
                    value = code,
                    onValueChange = { code = it.take(32) },
                    label = tr("رمز الربط", "Link code"),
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
                            status = tr("راجع الرمز واتصال الإنترنت وإعداد المفاتيح", "Check the code, the internet connection and the key setup")
                        } finally {
                            busy = false
                        }
                    }
                },
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (busy) tr("جاري التحقق…", "Checking…") else if (paired) tr("تحديث الاستهلاك", "Refresh usage") else tr("تحقق واربط بدون استهلاك", "Check and link without using credit"))
            }
            if (status.isNotEmpty()) {
                Text(status, style = MaterialTheme.typography.bodySmall, color = vc.accent)
            }
            if (paired) {
                HorizontalDivider(color = vc.cardBorder)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("تفعيل الذكاء السحابي", "Turn on cloud AI"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Switch(active, { active = it; prefs.edit().putBoolean("cloud", it).apply() })
                }
                if (active) {
                    setting("intentAI",tr("فهم الأوامر العامة الجديدة", "Understand new general commands"),tr("بعد الذاكرة، عبارات عامة فقط إلى OpenAI عبر Cloudflare من رصيدك. من غير قائمة تطبيقات أو رسائل أو أسماء. التطبيق بيتعلّم بعد التحقق من الفتح.", "After memory, only general phrases go to OpenAI through Cloudflare on your credit. No app list, messages or names. The app learns after it checks the app opened."))
                    setting("publicSpeech",tr("ElevenLabs للردود العامة", "ElevenLabs for general replies"),tr("جمل ثابتة فقط من رصيد الحروف. الأسماء والرسائل والتفاصيل الخاصة تفضل على الجهاز.", "Fixed phrases only, from the character credit. Names, messages and private details stay on the phone."))
                    if (Voice.lastSource.isNotBlank()) Text(tr("آخر صوت اشتغل • ", "Last voice used • ")+Voice.lastSource)
                    HorizontalDivider(color = vc.cardBorder)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("صوت مولّد بالذكاء الاصطناعي", "AI-generated voice"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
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
                                if (!Cloud.publicVoice(c)) { status=tr("فعّل صوت ElevenLabs والردود العامة ونطق الردود واخرج من وضع التركيز", "Turn on the ElevenLabs voice, general replies and spoken replies, and leave Focus mode"); return@FilledTonalButton }
                                busy = true
                                status = tr("بجهّز العينة…", "Preparing the sample…")
                                scope.launch {
                                    try {
                                        val reply=withContext(Dispatchers.IO){ Cloud.publicClip(c,"hello") }
                                        if(!Main.foreground || !Cloud.publicVoice(c)){reply?.discard(); return@launch}
                                        if(reply==null) status=tr("تعذّر جلب صوت ElevenLabs. راجع الربط ورصيد الحروف.", "Couldn't get the ElevenLabs voice. Check the link and the character credit.")
                                        else {
                                            status=tr("وصلت التحية من ElevenLabs", "The greeting arrived from ElevenLabs")
                                            demo.play(reply)
                                        }
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        ) { Text(tr("جرّب تحية قصيرة (تستهلك رصيد)", "Try a short greeting (uses credit)")) }
                        setting(
                            "eleven",
                            tr("صوتي على ElevenLabs • Flash", "My ElevenLabs voice • Flash"),
                            tr("للردود العامة فقط. لو الصوت مش متاح هتسمع صوت الجهاز.", "General replies only. If the voice isn't available you'll hear the phone's voice.")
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
                ) { Text(tr("فصل الموبايل", "Unlink this phone"), color = vc.danger) }
            }
        }
    }
}
