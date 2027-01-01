package app.vee

import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * أدوات إعدادات النظام — الموجة 3.
 * سطوع/خط/مهلة شاشة/تدوير/أصوات لمس/اهتزاز/راحة عين + فتح صفحات إعدادات.
 */

private fun Context.fail(msg: String) = Reply(msg, Mood.Confused)

private fun Context.canWriteSettings(): Boolean = Settings.System.canWrite(this)

private fun Context.putSystemInt(key: String, value: Int): Boolean =
    runCatching { Settings.System.putInt(contentResolver, key, value) && Settings.System.getInt(contentResolver,key)==value }.getOrDefault(false)

private fun Context.getSystemInt(key: String, def: Int): Int =
    runCatching { Settings.System.getInt(contentResolver, key, def) }.getOrDefault(def)

private fun Context.setBrightness(percent: Int): Reply {
    if (!canWriteSettings()) return fail(tr("محتاجة إذن «تعديل إعدادات النظام». فعّله من الصلاحيات.", "I need Modify system settings. Enable it in permissions."))
    val value = (percent.coerceIn(0, 100) * 255 / 100).coerceIn(1, 255)
    return if (putSystemInt(Settings.System.SCREEN_BRIGHTNESS, value)) {
        Reply(tr("ظبطت السطوع $percent٪", "Set brightness to $percent%"), Mood.Wink)
    } else fail(tr("مش قادرة أظبط السطوع", "I can't set brightness"))
}

private fun Context.adjustBrightness(up: Boolean): Reply {
    if (!canWriteSettings()) return fail(tr("محتاجة إذن «تعديل إعدادات النظام»", "I need Modify system settings"))
    val current = getSystemInt(Settings.System.SCREEN_BRIGHTNESS, 128)
    val next = (current + if (up) 40 else -40).coerceIn(1, 255)
    return if (putSystemInt(Settings.System.SCREEN_BRIGHTNESS, next)) {
        Reply(if (up) tr("نوّرت الشاشة", "Brightened the screen") else tr("غمّقت الشاشة", "Dimmed the screen"), Mood.Wink)
    } else fail(tr("مش قادرة أظبط السطوع", "I can't set brightness"))
}

private fun Context.setScreenTimeout(seconds: Int): Reply {
    if (!canWriteSettings()) return fail(tr("محتاجة إذن «تعديل إعدادات النظام»", "I need Modify system settings"))
    val ms = (seconds.coerceIn(15, 600) * 1000)
    return if (putSystemInt(Settings.System.SCREEN_OFF_TIMEOUT, ms)) {
        Reply(tr("ظبطت مهلة الشاشة $seconds ثانية", "Set screen timeout to $seconds seconds"), Mood.Wink)
    } else fail(tr("مش قادرة أظبط مهلة الشاشة", "I can't set screen timeout"))
}

private fun Context.setAutoRotate(on: Boolean): Reply {
    if (!canWriteSettings()) return fail(tr("محتاجة إذن «تعديل إعدادات النظام»", "I need Modify system settings"))
    return if (putSystemInt(Settings.System.ACCELEROMETER_ROTATION, if (on) 1 else 0)) {
        Reply(if (on) tr("فعّلت التدوير التلقائي", "Auto-rotate on") else tr("قفلت التدوير", "Rotation locked"), Mood.Wink)
    } else fail(tr("مش قادرة أظبط التدوير", "I can't set rotation"))
}

private fun Context.setSoundEffects(on: Boolean): Reply {
    if (!canWriteSettings()) return fail(tr("محتاجة إذن «تعديل إعدادات النظام»", "I need Modify system settings"))
    return if (putSystemInt(Settings.System.SOUND_EFFECTS_ENABLED, if (on) 1 else 0)) {
        Reply(if (on) tr("شغّلت أصوات اللمس", "Touch sounds on") else tr("طفيته أصوات اللمس", "Touch sounds off"), Mood.Wink)
    } else fail(tr("مش قادرة أظبط أصوات اللمس", "I can't set touch sounds"))
}

private fun Context.setHaptic(on: Boolean): Reply {
    if(android.os.Build.VERSION.SDK_INT>=33)return openSystemSetting(Settings.ACTION_SOUND_SETTINGS,
        tr("راجع الاهتزاز من إعدادات الصوت","Review vibration in Sound settings"))
    if (!canWriteSettings()) return fail(tr("محتاجة إذن «تعديل إعدادات النظام»", "I need Modify system settings"))
    return if (putSystemInt(Settings.System.HAPTIC_FEEDBACK_ENABLED, if (on) 1 else 0)) {
        Reply(if (on) tr("شغّلت الاهتزاز", "Haptic feedback on") else tr("طفيته الاهتزاز", "Haptic feedback off"), Mood.Wink)
    } else fail(tr("مش قادرة أظبط الاهتزاز", "I can't set haptic feedback"))
}

internal fun Context.openSystemSetting(action: String, label: String): Reply =
    try {
        startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Reply(label, Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مش قادرة أفتح الإعداد ده", "I can't open that setting"))
    }

private fun Context.systemSettingsStatus(): Reply {
    val brightness = getSystemInt(Settings.System.SCREEN_BRIGHTNESS, -1)
    val timeout = getSystemInt(Settings.System.SCREEN_OFF_TIMEOUT, -1)
    val rotate = getSystemInt(Settings.System.ACCELEROMETER_ROTATION, -1)
    val parts = mutableListOf<String>()
    if (brightness >= 0) parts.add(tr("السطوع ", "brightness ") + (brightness * 100 / 255).toString() + "%")
    if (timeout > 0) parts.add(tr("مهلة الشاشة ", "screen timeout ") + (timeout / 1000).toString() + tr(" ثانية", "s"))
    if (rotate >= 0) parts.add(tr("التدوير ", "rotate ") + (if (rotate == 1) tr("تلقائي", "auto") else tr("مقفول", "locked")))
    return if (parts.isEmpty()) Reply(tr("مش قادرة أقرا الإعدادات", "I can't read settings"), Mood.Speaking)
    else Reply(parts.joinToString(" • "), Mood.Speaking)
}

fun Context.systemTool(command: String): Reply? {
    if (!TaskClock.unlocked(this) || PlanRunner.isActive() || Handoff.current != null) return null
    val line = Spoken.normalized(Spoken.commandText(command))
    if (line.isBlank()) return null

    // السطوع بالنسبة
    val brightPercent = Regex("""(?:سطوع|خلي السطوع|ظبط السطوع)(?: +|)(\d{1,3})""").find(line)
    if (brightPercent != null) return guarded("system_settings_set_brightness", command) { setBrightness(brightPercent.groupValues[1].toIntOrNull() ?: return@guarded fail("راجع الرقم")) }

    // سطوع لأعلى/أسفل
    if (line.contains("نور الشاشة") || line.contains("نوري الشاشه") || line.contains("زود السطوع") || line.contains("علّي السطوع")) return guarded("system_settings_set_brightness", command) { adjustBrightness(true) }
    if (line.contains("غمق الشاشة") || line.contains("غمقي الشاشه") || line.contains("قلل السطوع") || line.contains("وطّي السطوع")) return guarded("system_settings_set_brightness", command) { adjustBrightness(false) }

    // مهلة الشاشة
    val timeout = Regex("""(?:مهلة الشاشه|مهلة الشاشة|مهله الشاشه)(?: +|)(\d{1,3})""").find(line)
    if (timeout != null) return guarded("system_settings_set_screen_timeout", command) { setScreenTimeout(timeout.groupValues[1].toIntOrNull() ?: return@guarded fail("راجع الرقم")) }

    // التدوير
    if (line.contains("فعلي التدوير") || line.contains("شغلي التدوير") || line.contains("التدوير التلقائي")) return guarded("system_settings_set_auto_rotate", command) { setAutoRotate(true) }
    if (line.contains("قفلي التدوير") || line.contains("اقفلي التدوير") || line.contains("ثبتي الشاشه") || line.contains("ثبتي الشاشة")) return guarded("system_settings_set_auto_rotate", command) { setAutoRotate(false) }

    // أصوات اللمس
    if (line.contains("شغلي اصوات اللمس") || line.contains("شغلي صوت اللمس")) return guarded("system_settings_set_touch_sounds", command) { setSoundEffects(true) }
    if (line.contains("طفي اصوات اللمس") || line.contains("طفي صوت اللمس") || line.contains("اقفلي اصوات اللمس")) return guarded("system_settings_set_touch_sounds", command) { setSoundEffects(false) }

    // الاهتزاز
    if (line.contains("شغلي الاهتزاز")) return guarded("system_settings_set_haptic_feedback", command) { setHaptic(true) }
    if (line.contains("طفي الاهتزاز") || line.contains("اقفلي الاهتزاز")) return guarded("system_settings_set_haptic_feedback", command) { setHaptic(false) }

    // حالة الإعدادات
    if (line in setOf("حالة الاعدادات", "حالة الإعدادات", "الاعدادات كام", "الإعدادات كام")) return guarded("system_settings_status", command) { systemSettingsStatus() }

    // فتح صفحات إعدادات
    if (line.contains("راحة العين") || line.contains("وضع القراءة") || line.contains("الفلتر الازرق")) return guarded("system_settings_set_eye_comfort", command) { openSystemSetting(Settings.ACTION_DISPLAY_SETTINGS, tr("فتحت إعدادات الشاشة لراحة العين", "Opened display settings for eye comfort")) }
    if (line.contains("نقطة الاتصال") || line.contains("هوت سبوت") || line.contains("هوتسبوت")) return guarded("system_settings_open_hotspot_entry", command) { openSystemSetting("android.settings.TETHER_SETTINGS", tr("فتحت إعدادات نقطة الاتصال", "Opened hotspot settings")) }
    if (line.contains("اعدادات الوقت") || line.contains("اعدادات التاريخ")) return guarded("system_settings_open_date_time_settings", command) { openSystemSetting(Settings.ACTION_DATE_SETTINGS, tr("فتحت إعدادات الوقت", "Opened date & time settings")) }
    if (line.contains("تحسين البطاريه") || line.contains("تحسين البطارية") || line.contains("استثناء البطاريه")) return guarded("system_settings_open_battery_optimization_entry", command) { openSystemSetting(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, tr("فتحت إعدادات تحسين البطارية", "Opened battery optimization settings")) }

    return null
}
