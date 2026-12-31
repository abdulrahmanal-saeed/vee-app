package app.vee

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

enum class ThemeMode(val key: String, val label: String) {
    SYSTEM("SYSTEM", "تلقائي"),
    LIGHT("LIGHT", "فاتح"),
    DARK("DARK", "داكن");

    companion object {
        fun fromKey(raw: String?): ThemeMode =
            entries.firstOrNull { it.key == raw } ?: SYSTEM
    }
}

val Context.themeMode: ThemeMode
    get() = ThemeMode.fromKey(prefs.getString("themeMode", ThemeMode.SYSTEM.key))

fun Context.setThemeMode(mode: ThemeMode) {
    prefs.edit().putString("themeMode", mode.key).apply()
}

fun Context.isDarkUi(mode: ThemeMode = themeMode): Boolean = when (mode) {
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM ->
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
}

@Immutable
data class VeeColors(
    val isDark: Boolean,
    val bg: Color,
    val bgAlt: Color,
    val card: Color,
    val cardElevated: Color,
    val cardBorder: Color,
    val subtle: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val navContainer: Color,
    val success: Color,
    val successSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val danger: Color,
    val dangerSoft: Color
) {
    val backgroundBrush: Brush
        get() = Brush.verticalGradient(listOf(bg, bgAlt))
}

fun veeColors(accentInt: Int, isDark: Boolean): VeeColors {
    val rawTone = Color(accentInt)
    return if (isDark) {
        val lifted = if (rawTone.luminance() < 0.24f) lerp(rawTone, Color.White, 0.34f) else lerp(rawTone, Color.White, 0.14f)
        val onAcc = if (lifted.luminance() > 0.48f) Color(0xFF1A1410) else Color(0xFFFFFFFF)
        VeeColors(
            isDark = true,
            bg = Color(0xFF12100E),
            bgAlt = Color(0xFF181512),
            card = Color(0xFF1E1A16),
            cardElevated = Color(0xFF26211C),
            cardBorder = Color(0xFF332C26),
            subtle = Color(0xFF28231E),
            text = Color(0xFFF5EFE8),
            muted = Color(0xFFA89E93),
            accent = lifted,
            onAccent = onAcc,
            accentSoft = lerp(Color(0xFF1E1A16), lifted, 0.22f),
            navContainer = Color(0xFF171411),
            success = Color(0xFF5CD19A),
            successSoft = Color(0xFF142E22),
            warning = Color(0xFFFBBF24),
            warningSoft = Color(0xFF33260F),
            danger = Color(0xFFF87171),
            dangerSoft = Color(0xFF361A1A)
        )
    } else {
        val crispAccent = if (rawTone.luminance() > 0.72f) lerp(rawTone, Color.Black, 0.32f) else rawTone
        val onAcc = if (crispAccent.luminance() > 0.56f) Color(0xFF1C1814) else Color.White
        VeeColors(
            isDark = false,
            bg = Color(0xFFF7F3EE),
            bgAlt = Color(0xFFEFE9E1),
            card = Color(0xFFFFFFFF),
            cardElevated = Color(0xFFFCF9F5),
            cardBorder = Color(0xFFE8E1D8),
            subtle = Color(0xFFF1ECE5),
            text = Color(0xFF1C1814),
            muted = Color(0xFF6E645A),
            accent = crispAccent,
            onAccent = onAcc,
            accentSoft = lerp(Color.White, crispAccent, 0.14f),
            navContainer = Color(0xFFFFFFFF),
            success = Color(0xFF18794E),
            successSoft = Color(0xFFE6F4EC),
            warning = Color(0xFFB45309),
            warningSoft = Color(0xFFFEF3D6),
            danger = Color(0xFFB91C1C),
            dangerSoft = Color(0xFFFDECEC)
        )
    }
}

val LocalVeeColors = staticCompositionLocalOf { veeColors(themes.first(), false) }

val VeeTypography = Typography(
    headlineSmall = TextStyle(fontSize = 23.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 19.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 23.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
)

val VeeShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun VeeTheme(
    accentColor: Int = LocalContext.current.accent,
    themeMode: ThemeMode = LocalContext.current.themeMode,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val tokens = remember(accentColor, dark) { veeColors(accentColor, dark) }
    val activity = LocalContext.current as? ComponentActivity
    SideEffect {
        activity?.let { act ->
            val style = if (dark) {
                SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
            }
            act.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        }
    }
    val scheme = remember(tokens) {
        if (dark) {
            darkColorScheme(
                primary = tokens.accent,
                onPrimary = tokens.onAccent,
                primaryContainer = tokens.accentSoft,
                onPrimaryContainer = tokens.text,
                secondary = tokens.accent,
                onSecondary = tokens.onAccent,
                secondaryContainer = tokens.subtle,
                onSecondaryContainer = tokens.text,
                background = tokens.bg,
                onBackground = tokens.text,
                surface = tokens.card,
                onSurface = tokens.text,
                surfaceVariant = tokens.subtle,
                onSurfaceVariant = tokens.muted,
                outline = tokens.cardBorder,
                outlineVariant = tokens.cardBorder,
                error = tokens.danger,
                onError = Color.White,
                errorContainer = tokens.dangerSoft,
                onErrorContainer = tokens.danger
            )
        } else {
            lightColorScheme(
                primary = tokens.accent,
                onPrimary = tokens.onAccent,
                primaryContainer = tokens.accentSoft,
                onPrimaryContainer = tokens.text,
                secondary = tokens.accent,
                onSecondary = tokens.onAccent,
                secondaryContainer = tokens.subtle,
                onSecondaryContainer = tokens.text,
                background = tokens.bg,
                onBackground = tokens.text,
                surface = tokens.card,
                onSurface = tokens.text,
                surfaceVariant = tokens.subtle,
                onSurfaceVariant = tokens.muted,
                outline = tokens.cardBorder,
                outlineVariant = tokens.cardBorder,
                error = tokens.danger,
                onError = Color.White,
                errorContainer = tokens.dangerSoft,
                onErrorContainer = tokens.danger
            )
        }
    }
    CompositionLocalProvider(
        LocalVeeColors provides tokens,
        LocalLayoutDirection provides LayoutDirection.Rtl
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = VeeTypography,
            shapes = VeeShapes
        ) {
            CompositionLocalProvider(LocalContentColor provides tokens.text) {
                content()
            }
        }
    }
}

@Composable
fun VeeCard(
    modifier: Modifier = Modifier,
    containerColor: Color = LocalVeeColors.current.card,
    borderColor: Color = LocalVeeColors.current.cardBorder,
    shape: RoundedCornerShape = RoundedCornerShape(22.dp),
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val surfaceMod = if (onClick != null) modifier.clip(shape).clickable(onClick = onClick) else modifier
    Surface(
        modifier = surfaceMod.fillMaxWidth(),
        shape = shape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val c = LocalVeeColors.current
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = c.muted,
            modifier = Modifier.weight(1f)
        )
        if (actionLabel != null && onAction != null) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelLarge,
                color = c.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    container: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    dotColor: Color? = null,
    iconRes: Int? = null,
    borderColor: Color? = null,
    onClick: (() -> Unit)? = null
) {
    val shape = CircleShape
    val mod = modifier
        .clip(shape)
        .background(container, shape)
        .let { if (borderColor != null) it.border(1.dp, borderColor, shape) else it }
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .padding(horizontal = 11.dp, vertical = 6.dp)
    Row(
        modifier = mod,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (dotColor != null) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
        }
        if (iconRes != null) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun LtrText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodySmall,
    color: Color = LocalVeeColors.current.muted,
    maxLines: Int = 1
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Text(
            text = text,
            modifier = modifier,
            style = style.copy(textDirection = TextDirection.Ltr),
            color = color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun LtrOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    placeholder: String? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    prefix: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier.fillMaxWidth(),
            singleLine = singleLine,
            enabled = enabled,
            shape = RoundedCornerShape(14.dp),
            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
            label = { Text(label) },
            placeholder = placeholder?.let { { Text(it) } },
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            prefix = prefix,
            trailingIcon = trailingIcon
        )
    }
}

data class PermissionItem(
    val id: String,
    val title: String,
    val hint: String,
    val granted: Boolean
)

fun isChatAccessibilityEnabled(context: Context): Boolean = runCatching {
    val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        .orEmpty()
    val full = ComponentName(context, ChatAccess::class.java).flattenToString()
    val short = ComponentName(context, ChatAccess::class.java).flattenToShortString()
    enabled.split(':').any { it.equals(full, ignoreCase = true) || it.equals(short, ignoreCase = true) }
}.getOrDefault(false)

fun checkAppPermissions(context: Context): List<PermissionItem> {
    val mic = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val overlay = Settings.canDrawOverlays(context)
    val access = isChatAccessibilityEnabled(context)
    val contacts = context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    val notify = TaskClock.allowed(context)
    val listener = TaskClock.access(context)
    return listOf(
        PermissionItem("mic", "الميكروفون", "للأوامر الصوتية والنداء", mic),
        PermissionItem("overlay", "الظهور فوق التطبيقات", "للكرة العايمة وشريط الخطة", overlay),
        PermissionItem("accessibility", "إمكانية الوصول (Vee • WhatsApp)", "للتنفيذ والتحقق داخل التطبيقات", access),
        PermissionItem("contacts", "جهات الاتصال", "للبحث المحلي بالأسماء فقط", contacts),
        PermissionItem("notifications", "الإشعارات", "للتذكيرات وزر الإيقاف الفوري", notify),
        PermissionItem("listener", "قراءة الإشعارات", "لمتابعة التنبيهات المهمة محليًا", listener)
    )
}

fun openPermissionSetting(context: Context, id: String) {
    val intent = when (id) {
        "overlay" -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
        "accessibility" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        "notifications" -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        "listener" -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
    }
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

@Composable
fun PermissionRow(
    item: PermissionItem,
    onEnable: () -> Unit
) {
    val c = LocalVeeColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (item.granted) c.subtle.copy(alpha = 0.55f) else c.warningSoft.copy(alpha = 0.55f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(if (item.granted) c.success else c.warning)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = item.hint,
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (item.granted) {
            StatusPill(
                text = "مفعّل",
                container = c.successSoft,
                contentColor = c.success,
                iconRes = R.drawable.ic_check
            )
        } else {
            FilledTonalButton(
                onClick = onEnable,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = c.warningSoft,
                    contentColor = c.warning
                ),
                modifier = Modifier.height(34.dp)
            ) {
                Text("فعّل", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
fun PermissionsReadinessCard(
    items: List<PermissionItem>,
    onEnable: (String) -> Unit
) {
    val c = LocalVeeColors.current
    val readyCount = items.count { it.granted }
    val allReady = readyCount == items.size
    VeeCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                painter = painterResource(if (allReady) R.drawable.ic_shield else R.drawable.ic_warning),
                contentDescription = null,
                tint = if (allReady) c.success else c.warning,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "حالة الأذونات",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            StatusPill(
                text = "$readyCount / ${items.size}",
                container = if (allReady) c.successSoft else c.warningSoft,
                contentColor = if (allReady) c.success else c.warning
            )
        }
        Text(
            text = if (allReady) "كل الأذونات جاهزة للتحكم الكامل." else "فعّل الأذونات الناقصة علشان Vee تشتغل بسلاسة.",
            style = MaterialTheme.typography.bodySmall,
            color = c.muted
        )
        items.forEach { item ->
            PermissionRow(item = item, onEnable = { onEnable(item.id) })
        }
    }
}

enum class AuditTone { OK, WARNING, DANGER, MUTED }

data class AuditEntry(
    val opKey: String,
    val opLabel: String,
    val pkg: String,
    val resultKey: String,
    val resultLabel: String,
    val tone: AuditTone,
    val durationMs: Long,
    val isLegacy: Boolean
)

private val auditOpLabels = mapOf(
    "app_open" to "فتح تطبيق",
    "open_deeplink" to "فتح رابط مباشر",
    "ui_search" to "بحث داخل التطبيق",
    "ui_tap_nav" to "تنقل داخل الشاشة",
    "ui_scroll" to "تمرير الشاشة",
    "ui_back" to "رجوع",
    "ui_home" to "الشاشة الرئيسية",
    "ui_type_text" to "كتابة نص",
    "ui_tap" to "ضغطة على عنصر",
    "ui_find_and_act" to "بحث وتنفيذ عنصر",
    "media_control" to "تحكم في الوسائط",
    "wait_for" to "انتظار",
    "note_save" to "حفظ ملاحظة",
    "time_read" to "قراءة الوقت",
    "map_open" to "فتح الخريطة",
    "chat_prepare" to "تجهيز رسالة",
    "chat_send" to "إرسال رسالة",
    "email_draft" to "مسودة بريد",
    "dial_prepare" to "تجهيز اتصال",
    "calendar_insert" to "إضافة موعد",
    "alarm_set" to "ضبط منبّه",
    "reminder_create" to "إنشاء تذكير",
    "ride_open" to "تجهيز توصيلة",
    "pdf_open" to "عرض ملف PDF",
    "plan" to "تنفيذ خطة",
    "action" to "إجراء"
)

fun parseAuditEntry(raw: String): AuditEntry {
    val trimmed = raw.trim()
    if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
        val parsed = runCatching { JSONObject(trimmed) }.getOrNull()
        if (parsed != null) {
            val opKey = parsed.optString("op", "action").ifBlank { "action" }
            val pkg = AuditLog.sanitizePkg(parsed.optString("pkg", ""))
            val resultKey = parsed.optString("result", "event").ifBlank { "event" }.lowercase()
            val durationMs = parsed.optLong("duration_ms", 0L).coerceAtLeast(0L)
            val (resultLabel, tone) = mapAuditResult(resultKey)
            return AuditEntry(
                opKey = opKey,
                opLabel = auditOpLabels[opKey] ?: opKey.replace('_', ' '),
                pkg = pkg,
                resultKey = resultKey,
                resultLabel = resultLabel,
                tone = tone,
                durationMs = durationMs,
                isLegacy = false
            )
        }
    }
    val fallbackResult = AuditLog.sanitizeResult(trimmed)
    val (label, tone) = mapAuditResult(fallbackResult)
    val cleanOp = trimmed.substringBefore("—").substringBefore("•").trim().take(28).ifBlank { "إجراء سابق" }
    return AuditEntry(
        opKey = "legacy",
        opLabel = auditOpLabels[AuditLog.sanitizeOp(cleanOp)] ?: cleanOp,
        pkg = "",
        resultKey = fallbackResult,
        resultLabel = label,
        tone = tone,
        durationMs = 0L,
        isLegacy = true
    )
}

private fun mapAuditResult(key: String): Pair<String, AuditTone> = when {
    key in setOf("ok", "success", "done", "sent") -> "تم" to AuditTone.OK
    key == "cancelled" || "cancel" in key -> "ملغي" to AuditTone.MUTED
    key == "blocked" || key == "locked" || "reject" in key || "denied" in key -> "مقفول" to AuditTone.WARNING
    key == "awaiting_approval" -> "انتظار" to AuditTone.WARNING
    key == "timeout" -> "مهلة" to AuditTone.WARNING
    key == "redacted" -> "محجوب" to AuditTone.WARNING
    key == "failed" || "error" in key || "fail" in key -> "خطأ" to AuditTone.DANGER
    else -> "سجل" to AuditTone.MUTED
}

@Composable
fun AuditEntryCard(
    entry: AuditEntry,
    appLabel: String? = null,
    onClick: (() -> Unit)? = null
) {
    val c = LocalVeeColors.current
    val (pillBg, pillFg, iconRes) = when (entry.tone) {
        AuditTone.OK -> Triple(c.successSoft, c.success, R.drawable.ic_check)
        AuditTone.WARNING -> Triple(c.warningSoft, c.warning, R.drawable.ic_warning)
        AuditTone.DANGER -> Triple(c.dangerSoft, c.danger, R.drawable.ic_close)
        AuditTone.MUTED -> Triple(c.subtle, c.muted, R.drawable.ic_log)
    }
    VeeCard(
        onClick = onClick,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(pillBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = pillFg,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = entry.opLabel,
                    style = MaterialTheme.typography.titleSmall,
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!appLabel.isNullOrBlank()) {
                    Text(
                        text = appLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (entry.pkg.isNotBlank() || entry.durationMs > 0L) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (entry.pkg.isNotBlank()) {
                            LtrText(entry.pkg, style = MaterialTheme.typography.labelSmall, color = c.muted)
                        }
                        if (entry.durationMs > 0L) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(c.subtle)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                LtrText(
                                    "${entry.durationMs} ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.muted
                                )
                            }
                        }
                    }
                }
            }
            StatusPill(
                text = entry.resultLabel,
                container = pillBg,
                contentColor = pillFg
            )
        }
    }
}
