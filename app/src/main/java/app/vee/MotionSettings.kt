package app.vee

import android.app.role.RoleManager
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

fun Main.setWake(on: Boolean) {
    prefs.edit().putBoolean("wakeOptIn", on).apply()
    val intent = Intent(this, WakeService::class.java)
    if (on) startForegroundService(intent) else stopService(intent)
}

@Composable
fun Main.MotionSettings() {
    val vc = LocalVeeColors.current
    var on by remember { mutableStateOf(prefs.getBoolean("wakeOptIn", false)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        on = ok
        if (ok) setWake(true)
    }
    DisposableEffect(Unit) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
            if (key == "wakeOptIn") on = shared.getBoolean("wakeOptIn", false)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider(color = vc.cardBorder, modifier = Modifier.padding(vertical = 4.dp))
        Text("حركة Vee والنداء الصوتي", style = MaterialTheme.typography.titleSmall)
        Text(
            "بعد ١٥ ثانية تنعس وبعد ٤٥ ثانية تسيب طرف مضيء. ضغطة مطوّلة أو رمية للجنب تخبّيها فورًا.",
            style = MaterialTheme.typography.bodySmall,
            color = vc.muted
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Hey Vee / يا Vee", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Switch(checked = on, onCheckedChange = { enabled ->
                if (enabled && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                    permission.launch(android.Manifest.permission.RECORD_AUDIO)
                else { on = enabled; setWake(enabled) }
            })
        }
        Text(
            "اللمسة على الكرة بتشغّل الميكروفون لأمر واحد. لو فعّلت النداء، الميكروفون هيفضل شغّال محليًا عشان يسمع «يا Vee».",
            style = MaterialTheme.typography.bodySmall,
            color = vc.muted
        )
        if (on && WakeService.status.isNotBlank()) {
            StatusPill(WakeService.status, vc.accentSoft, vc.accent, dotColor = vc.accent)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { Bubble.running?.previewCharge() }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp), shape = CircleShape) {
                Text("شحن", style = MaterialTheme.typography.labelMedium)
            }
            FilledTonalButton(onClick = { Bubble.running?.wake() }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp), shape = CircleShape) {
                Text("نداء", style = MaterialTheme.typography.labelMedium)
            }
            FilledTonalButton(onClick = { Bubble.running?.peek(true) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp), shape = CircleShape) {
                Text("إطلالة", style = MaterialTheme.typography.labelMedium)
            }
        }
        TextButton(onClick = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) {
            Text("إدارة إذن التنبيهات المهمة")
        }
    }
}

@Composable
fun Main.ConversationSettings(voice: Voice, floating: Boolean) {
    val vc = LocalVeeColors.current
    var show by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(prefs.getString("chatMode", "SMART")) }
    var rate by remember { mutableFloatStateOf(prefs.getFloat("speechRate", 1f)) }
    var locked by remember { mutableStateOf(prefs.getBoolean("lockedWake", false)) }
    var selected by remember { mutableStateOf(prefs.getString("ttsName", "")) }
    var voices by remember { mutableStateOf(false) }
    val role = if (Build.VERSION.SDK_INT >= 29) getSystemService(RoleManager::class.java) else null
    val request = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}

    OutlinedButton(
        onClick = { show = true },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp)
    ) {
        Text("المحادثة والصوت • " + ChatMode.entries.firstOrNull { it.name == mode }?.label.orEmpty())
    }

    if (show) {
        Dialog(onDismissRequest = { show = false }) {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = vc.card,
                border = BorderStroke(1.dp, vc.cardBorder)
            ) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("المحادثة والصوت", style = MaterialTheme.typography.titleLarge, color = vc.text)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ChatMode.entries.forEach { m ->
                            FilterChip(
                                selected = mode == m.name,
                                onClick = { mode = m.name; prefs.edit().putString("chatMode", mode).apply() },
                                label = { Text(m.label, style = MaterialTheme.typography.labelMedium) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Text(
                        when (mode) {
                            "ONE" -> "تنجز طلب واحد وتختفي بعد الرد."
                            "OPEN" -> "تفضل سامعاك لحد ما تقول خلاص يا Vee أو تضغط إغلاق."
                            else -> "بعد الرد عندك ١٠ ثواني تكمّل كلامك."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = vc.muted
                    )
                    Text("لو طلبت توضيح، بعد ٣٠ ثانية من غير إجابة الطلب بيتلغي.", style = MaterialTheme.typography.bodySmall, color = vc.muted)
                    HorizontalDivider(color = vc.cardBorder)
                    Text("سرعة الكلام • ${(rate * 100).toInt()}٪", style = MaterialTheme.typography.titleSmall)
                    Slider(rate, { rate = it; prefs.edit().putFloat("speechRate", it).apply() }, valueRange = .7f..1.45f)
                    TextButton(onClick = { voices = !voices }) {
                        Text("الصوت العربي • " + selected.orEmpty().ifEmpty { "تلقائي" })
                    }
                    if (voices) {
                        (listOf("") + voice.options).forEach { option ->
                            TextButton(onClick = {
                                selected = option
                                prefs.edit().putString("ttsName", option).apply()
                                voices = false
                            }) { Text(option.ifEmpty { "تلقائي" }) }
                        }
                    }
                    FilledTonalButton(
                        onClick = { voice.say("أهلاً، أنا ڤي، سامعاك") },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("جرّب الصوت") }
                    if (floating) {
                        HorizontalDivider(color = vc.cardBorder)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("النداء وقت القفل", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            Switch(checked = locked, onCheckedChange = {
                                locked = it; prefs.edit().putBoolean("lockedWake", it).apply()
                            })
                        }
                        Text(
                            "الميكروفون يشتغل محليًا والشاشة مقفولة (سؤال الساعة فقط). ممكن يزيد استهلاك البطارية.",
                            style = MaterialTheme.typography.bodySmall,
                            color = vc.muted
                        )
                    }
                    if (Build.VERSION.SDK_INT >= 29 && role != null && role.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                        TextButton(
                            onClick = { request.launch(role.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT)) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (role.isRoleHeld(RoleManager.ROLE_ASSISTANT)) "Vee مساعد الجهاز" else "اختيار مساعد الجهاز")
                        }
                    }
                    Button(onClick = { show = false }, modifier = Modifier.fillMaxWidth(), shape = CircleShape) {
                        Text("تم")
                    }
                }
            }
        }
    }
}
