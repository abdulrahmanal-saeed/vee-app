package app.vee

import android.app.NotificationManager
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
                Text("الشخصية دلوقتي", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                StatusPill(style.title, vc.accentSoft, vc.accent)
            }
            Text(style.greeting, style = MaterialTheme.typography.bodySmall, color = vc.muted)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = mode == "AUTO",
                    onClick = { mode = "AUTO"; prefs.edit().putString("style", mode).apply(); onChange() },
                    label = { Text("تلقائي") }
                )
                Text("وقت المكالمات وعدم الإزعاج بتشتغل في وضع التركيز.", style = MaterialTheme.typography.bodySmall, color = vc.muted, modifier = Modifier.weight(1f))
            }
            Style.entries.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { option ->
                        FilterChip(
                            selected = mode == option.name,
                            onClick = { mode = option.name; prefs.edit().putString("style", mode).apply(); onChange() },
                            label = { Text(option.title) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            if (mode == "AUTO") {
                HorizontalDivider(color = vc.cardBorder)
                Text("أوقات الشغل (الأحد للخميس)", style = MaterialTheme.typography.titleSmall)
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
                Text("الليل من ١٠ مساءً لـ ٧ صباحًا، وباقي الوقت وضع البيت بدون تتبّع موقع.", style = MaterialTheme.typography.bodySmall, color = vc.muted)
            }
            HorizontalDivider(color = vc.cardBorder)
            Text("حركة الطفو • ${(strength * 100).roundToInt()}٪", style = MaterialTheme.typography.titleSmall)
            Slider(strength, { strength = it; prefs.edit().putFloat("motion", it).apply(); onChange() }, valueRange = 0f..1f)
        }

        VeeCard {
            Text("اسم الشخصية على الشاشة", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = edit,
                onValueChange = { edit = it.take(16) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                label = { Text("الاسم المعروض") },
                modifier = Modifier.fillMaxWidth()
            )
            Text("النداء الصوتي هيفضل «يا Vee» أو Hey Vee.", style = MaterialTheme.typography.bodySmall, color = vc.muted)
            Button(
                onClick = { onName(edit.trim()) },
                enabled = edit.isNotBlank() && edit.trim() != name,
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape
            ) { Text("حفظ الاسم") }
        }
    }
}

@Composable
fun Main.Designer(tone: Color) {
    val vc = LocalVeeColors.current
    var dark by remember { mutableStateOf(prefs.getBoolean("darkWall", vc.isDark)) }
    var status by remember { mutableStateOf("") }
    VeeCard {
        Text("خلفية بلون الشخصية", style = MaterialTheme.typography.titleMedium)
        Text("عاين الخلفية هنا، وبعدها اختار تطبيقها من شاشة النظام.", style = MaterialTheme.typography.bodySmall, color = vc.muted)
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
            AndroidView(
                factory = { Vee3DView(it) },
                modifier = Modifier.align(Alignment.TopCenter)
                    .offset(y = (254 * WallpaperArt.VEE_Y - 138 * WallpaperArt.VEE_SIZE / 2).dp)
                    .size((138 * WallpaperArt.VEE_SIZE).dp),
                update = { it.recolor(tone.toArgb()); it.show(Mood.Idle) }
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("خلفية داكنة", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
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
                    status = "المعاينة المباشرة مش متاحة على الجهاز."
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = CircleShape
        ) { Text("معاينة في النظام") }
        if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall, color = vc.warning)
        TextButton(
            onClick = {
                try { startActivity(Intent(Intent.ACTION_SET_WALLPAPER)) }
                catch (_: ActivityNotFoundException) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
            },
            modifier = Modifier.align(Alignment.CenterHorizontally)
        ) { Text("اختيار خلفية تانية من النظام") }
        Text("لو اخترت خلفية Vee، لونها بيتغيّر مع لون الشخصية.", style = MaterialTheme.typography.bodySmall, color = vc.muted)
    }
}
