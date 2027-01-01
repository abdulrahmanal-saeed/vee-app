package app.vee

import android.graphics.Color as NativeColor
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import java.util.Locale

private fun hex(c: Int) = String.format(Locale.ROOT, "%06X", c and 0xffffff)

@Composable
fun Palette(tone: Color, choose: (Int) -> Unit) {
    val vc = LocalVeeColors.current
    val prefs = LocalContext.current.prefs
    var saved by remember { mutableStateOf(prefs.getString("palette", "").orEmpty().split(",").mapNotNull { it.toIntOrNull() }) }
    var editing by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(tr("لون التطبيق والشخصية", "App and Vee colour"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        TextButton(onClick = { editing = true }) {
            Icon(painterResource(R.drawable.ic_plus), contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(tr("لون جديد", "New colour"))
        }
    }
    Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        (themes + saved).chunked(5).forEach { group ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                group.forEach { c ->
                    val name = when (c) {
                        themes[0] -> tr("لافندر", "Lavender"); themes[1] -> tr("نعناعي", "Mint"); themes[2] -> tr("وردي", "Pink")
                        themes[3] -> tr("أزرق", "Blue"); themes[4] -> tr("نحاسي", "Copper"); themes[5] -> tr("جرافيت", "Graphite"); themes[6] -> tr("لؤلؤي", "Pearl")
                        else -> "#" + hex(c)
                    }
                    val selectedNow = tone == Color(c)
                    Box(Modifier.weight(1f).height(46.dp), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier
                                .sizeIn(maxWidth = 44.dp)
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(CircleShape)
                                .background(Color(c))
                                .border(
                                    width = if (selectedNow) 2.dp else 1.dp,
                                    color = if (selectedNow) vc.text else vc.cardBorder,
                                    shape = CircleShape
                                )
                                .clickable { choose(c) }
                                .semantics { contentDescription = name; selected = selectedNow },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selectedNow) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_check),
                                    contentDescription = null,
                                    tint = if (Color(c).luminance() > 0.35f) Color(0xFF1A1410) else Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
                repeat(5 - group.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    if (tone.toArgb() in saved) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            LtrText("#" + hex(tone.toArgb()), modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = vc.muted)
            TextButton(onClick = {
                saved = saved - tone.toArgb()
                prefs.edit().putString("palette", saved.joinToString(",")).apply()
                choose(themes.first())
            }) { Text(tr("حذف اللون", "Delete colour"), color = vc.danger) }
        }
    }
    if (editing) ColorPicker(tone.toArgb(), { editing = false }) { c ->
        if (c !in themes && c !in saved) {
            saved = listOf(c) + saved
            prefs.edit().putString("palette", saved.joinToString(",")).apply()
        }
        choose(c)
        editing = false
    }
}

private fun Modifier.trackColor(onPick: (Float, Float) -> Unit): Modifier = composed {
    val callback by rememberUpdatedState(onPick)
    pointerInput(Unit) {
        awaitEachGesture {
            var event = awaitFirstDown()
            while (true) {
                event.consume()
                callback((event.position.x / size.width).coerceIn(0f, 1f), (event.position.y / size.height).coerceIn(0f, 1f))
                if (!event.pressed) break
                event = awaitPointerEvent().changes.firstOrNull { it.id == event.id } ?: break
            }
        }
    }
}

@Composable
private fun ColorPicker(initial: Int, dismiss: () -> Unit, save: (Int) -> Unit) {
    val vc = LocalVeeColors.current
    val values = remember { FloatArray(3).also { NativeColor.colorToHSV(initial, it) } }
    var h by rememberSaveable { mutableFloatStateOf(values[0]) }
    var s by rememberSaveable { mutableFloatStateOf(values[1]) }
    var v by rememberSaveable { mutableFloatStateOf(values[2]) }
    var code by rememberSaveable { mutableStateOf(hex(initial)) }
    fun color() = NativeColor.HSVToColor(floatArrayOf(h, s, v))
    val selected = if (code.length == 6) NativeColor.parseColor("#$code") else color()
    Dialog(onDismissRequest = dismiss) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = vc.card,
            border = BorderStroke(1.dp, vc.cardBorder)
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(tr("اختار لون Vee", "Pick Vee's colour"), style = MaterialTheme.typography.titleLarge, color = vc.text)
                AndroidView(
                    factory = { Vee3DView(it,settleOnIdle=true) },
                    modifier = Modifier.size(132.dp),
                    update = { it.recolor(selected); it.show(Mood.Idle) }
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Canvas(
                        Modifier.fillMaxWidth().height(144.dp).clip(RoundedCornerShape(16.dp))
                            .semantics { contentDescription = tr("تشبّع اللون وسطوعه", "Colour saturation and brightness") }
                            .trackColor { x, y -> s = x; v = 1f - y; code = hex(color()) }
                    ) {
                        drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(h, 1f, 1f))))
                        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                        val p = Offset(size.width * s, size.height * (1f - v))
                        drawCircle(Color.Black.copy(.6f), 10.dp.toPx(), p, style = Stroke(4.dp.toPx()))
                        drawCircle(Color.White, 10.dp.toPx(), p, style = Stroke(2.dp.toPx()))
                    }
                    Canvas(
                        Modifier.fillMaxWidth().height(48.dp)
                            .semantics { contentDescription = tr("درجة اللون", "Hue") }
                            .trackColor { x, _ -> h = 359.99f * x; code = hex(color()) }
                    ) {
                        val r = 10.dp.toPx()
                        drawRoundRect(
                            Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f, 1f, 1f) }),
                            Offset(0f, center.y - r),
                            androidx.compose.ui.geometry.Size(size.width, r * 2),
                            androidx.compose.ui.geometry.CornerRadius(r)
                        )
                        val p = Offset((size.width * h / 360).coerceIn(r, size.width - r), center.y)
                        drawCircle(Color.Black.copy(.32f), r * 1.28f, p)
                        drawCircle(Color.White, r * 1.14f, p)
                        drawCircle(Color.hsv(h, 1f, 1f), r * .84f, p)
                    }
                    OutlinedTextField(
                        value = code,
                        onValueChange = { raw ->
                            val input = raw.trim().removePrefix("#").uppercase(Locale.ROOT)
                            if (input.length <= 6 && input.all { it in "0123456789ABCDEF" }) {
                                code = input
                                if (input.length == 6) {
                                    NativeColor.colorToHSV(NativeColor.parseColor("#$code"), values)
                                    h = values[0]; s = values[1]; v = values[2]
                                }
                            }
                        },
                        label = { Text("HEX") },
                        prefix = { Text("#") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        trailingIcon = {
                            Box(Modifier.size(26.dp).clip(CircleShape).background(Color(selected)).border(1.dp, vc.cardBorder, CircleShape))
                        },
                        shape = RoundedCornerShape(14.dp)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(onClick = { save(selected) }, enabled = code.length == 6, modifier = Modifier.weight(1f), shape = CircleShape) {
                        Text(tr("حفظ وتطبيق", "Save and apply"))
                    }
                    TextButton(onClick = dismiss, modifier = Modifier.weight(0.6f)) { Text(tr("إلغاء", "Cancel")) }
                }
            }
        }
    }
}
