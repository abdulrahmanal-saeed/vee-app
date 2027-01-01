package app.vee

import android.app.NotificationManager
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import android.content.*
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import java.util.Calendar
import kotlin.math.roundToInt

fun Context.currentStyle(): Style {
    val cal = Calendar.getInstance()
    val audio = getSystemService(AudioManager::class.java)
    val quiet = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION ||
        getSystemService(NotificationManager::class.java).currentInterruptionFilter in 2..4
    return resolveStyle(
        prefs.getString("style", "AUTO") ?: "AUTO",
        cal.get(Calendar.HOUR_OF_DAY),
        cal.get(Calendar.DAY_OF_WEEK),
        prefs.getInt("start", 9),
        prefs.getInt("end", 17),
        quiet
    )
}

@Composable
fun Main.Personality(style: Style, name: String, onName: (String) -> Unit, onChange: () -> Unit) {
    val vc = LocalVeeColors.current
    var mode by remember { mutableStateOf(prefs.getString("style", "AUTO") ?: "AUTO") }
    var start by remember { mutableIntStateOf(prefs.getInt("start", 9)) }
    var end by remember { mutableIntStateOf(prefs.getInt("end", 17)) }
    var strength by remember { mutableFloatStateOf(prefs.getFloat("motion", 1f)) }
    var edit by remember { mutableStateOf(name) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        VeeCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("الشخصية دلوقتي", "Personality now"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                StatusPill(style.label, vc.accentSoft, vc.accent)
            }
            Text(style.greeting, style = MaterialTheme.typography.bodySmall, color = vc.muted)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = mode == "AUTO",
                    onClick = { mode = "AUTO"; prefs.edit().putString("style", mode).apply(); onChange() },
                    label = { Text(tr("تلقائي", "Auto")) }
                )
                Text(tr("وقت المكالمات وعدم الإزعاج بتشتغل في وضع التركيز.", "During calls and Do Not Disturb she runs in Focus mode."), style = MaterialTheme.typography.bodySmall, color = vc.muted, modifier = Modifier.weight(1f))
            }
            Style.entries.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { option ->
                        FilterChip(
                            selected = mode == option.name,
                            onClick = { mode = option.name; prefs.edit().putString("style", mode).apply(); onChange() },
                            label = { Text(option.label) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            if (mode == "AUTO") {
                HorizontalDivider(color = vc.cardBorder)
                Text(tr("أوقات الشغل (الأحد للخميس)", "Work hours (Sunday to Thursday)"), style = MaterialTheme.typography.titleSmall)
                LtrText("$start:00 – $end:00", style = MaterialTheme.typography.labelLarge, color = vc.accent)
                RangeSlider(
                    value = start.toFloat()..end.toFloat(),
                    onValueChange = {
                        val a = it.start.roundToInt()
                        val b = it.endInclusive.roundToInt()
                        if (a < b) {
                            start = a; end = b
                            prefs.edit().putInt("start", a).putInt("end", b).apply()
                            onChange()
                        }
                    },
                    valueRange = 7f..22f,
                    steps = 14
                )
                Text(tr("الليل من ١٠ مساءً لـ ٧ صباحًا، وباقي الوقت وضع البيت بدون تتبّع موقع.", "Night is 10 PM to 7 AM. The rest is Home mode, with no location tracking."), style = MaterialTheme.typography.bodySmall, color = vc.muted)
            }
            HorizontalDivider(color = vc.cardBorder)
            Text(tr("حركة الطفو • ${(strength * 100).roundToInt()}٪", "Float motion • ${(strength * 100).roundToInt()}%"), style = MaterialTheme.typography.titleSmall)
            Slider(strength, { strength = it; prefs.edit().putFloat("motion", it).apply(); onChange() }, valueRange = 0f..1f)
        }

        VeeCard {
            Text(tr("اسم الشخصية على الشاشة", "Name shown on screen"), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = edit,
                onValueChange = { edit = it.take(16) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                label = { Text(tr("الاسم المعروض", "Display name")) },
                modifier = Modifier.fillMaxWidth()
            )
            Text(tr("النداء الصوتي هيفضل «يا Vee» أو Hey Vee.", "The wake word stays Hey Vee."), style = MaterialTheme.typography.bodySmall, color = vc.muted)
            Button(
                onClick = { onName(edit.trim()) },
                enabled = edit.isNotBlank() && edit.trim() != name,
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape
            ) { Text(tr("حفظ الاسم", "Save name")) }
        }
    }
}

@Composable
fun Main.Designer(tone: Color) {
    val vc = LocalVeeColors.current
    var dark by remember { mutableStateOf(prefs.getBoolean("darkWall", vc.isDark)) }
    var status by remember { mutableStateOf("") }
    VeeCard {
        Text(tr("خلفية بلون الشخصية", "Wallpaper in Vee's colour"), style = MaterialTheme.typography.titleMedium)
        Text(tr("عاين الخلفية هنا، وبعدها اختار تطبيقها من شاشة النظام.", "Preview the wallpaper here, then apply it from the system screen."), style = MaterialTheme.typography.bodySmall, color = vc.muted)
        Box(
            Modifier.align(Alignment.CenterHorizontally)
                .padding(vertical = 8.dp)
                .size(142.dp, 258.dp)
                .border(1.dp, vc.cardBorder, RoundedCornerShape(20.dp))
                .padding(2.dp)
        ) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp))) {
                drawContext.canvas.nativeCanvas.let { WallpaperArt.draw(it, size.width, size.height, tone.toArgb(), dark) }
            }
            var visible by remember { mutableStateOf(true) }
            AndroidView(
                factory = { Vee3DView(it,settleOnIdle=true) },
                modifier = Modifier.align(Alignment.TopCenter)
                    .offset(y = (254 * WallpaperArt.VEE_Y - 138 * WallpaperArt.VEE_SIZE / 2).dp)
                    .size((138 * WallpaperArt.VEE_SIZE).dp)
                    .onGloballyPositioned { visible = !it.boundsInWindow().isEmpty },
                update = { it.recolor(tone.toArgb()); it.show(Mood.Idle); it.setInViewport(visible) }
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("خلفية داكنة", "Dark wallpaper"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(dark, { dark = it })
        }
        Button(
            onClick = {
                prefs.edit().putBoolean("darkWall", dark).apply()
                try {
                    startActivity(
                        Intent(android.app.WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                            .putExtra(android.app.WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(this@Designer, VeeWallpaper::class.java))
                    )
                } catch (_: ActivityNotFoundException) {
                    status = tr("المعاينة المباشرة مش متاحة على الجهاز.", "Live preview isn't available on this phone.")
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = CircleShape
        ) { Text(tr("معاينة في النظام", "Preview in system")) }
        if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall, color = vc.warning)
        TextButton(
            onClick = {
                try { startActivity(Intent(Intent.ACTION_SET_WALLPAPER)) }
                catch (_: ActivityNotFoundException) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
            },
            modifier = Modifier.align(Alignment.CenterHorizontally)
        ) { Text(tr("اختيار خلفية تانية من النظام", "Pick another wallpaper from the system")) }
        Text(tr("لو اخترت خلفية Vee، لونها بيتغيّر مع لون الشخصية.", "If you pick the Vee wallpaper, its colour follows Vee's colour."), style = MaterialTheme.typography.bodySmall, color = vc.muted)
    }
}
