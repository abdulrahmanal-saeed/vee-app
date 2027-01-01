package app.vee

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.provider.CalendarContract

/**
 * أدوات معقدة — تعبئة المتبقي «قريبًا».
 * فحص تطبيقات مخفية + شبكات واي فاي محفوظة + عمليات إشعارات + تسليم تقويم/بريد.
 */

private fun Context.fail(msg: String) = Reply(msg, Mood.Confused)

/** فحص التطبيقات اللي مالهاش أيقونة فتح (بدون MAIN/LAUNCHER). */
private fun Context.hiddenAppCheck(): Reply {
    return try {
        val pm = packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val launchable = pm.queryIntentActivities(main, 0).map { it.activityInfo.packageName }.toSet()
        val all = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            .filter { it.packageName != packageName }
        val hidden = all.filter { it.packageName !in launchable && !it.packageName.startsWith("com.android.") && !it.packageName.startsWith("com.google.") }
        if (hidden.isEmpty()) Reply(tr("مفيش تطبيقات مخفية واضحة", "No obvious hidden apps"), Mood.Speaking)
        else {
            val names = hidden.take(10).map { runCatching { pm.getApplicationLabel(it).toString() }.getOrDefault(it.packageName.substringAfterLast('.')) }
            Reply(tr("تطبيقات بدون أيقونة فتح: ", "Apps without a launcher icon: ") + names.joinToString(" • "), Mood.Speaking)
        }
    } catch (_: Exception) {
        fail(tr("مش قادرة أفحص التطبيقات المخفية", "I can't check hidden apps"))
    }
}

/** الشبكات المحفوظة (مش محظور على Android 10+). */
private fun Context.configuredWifi(): Reply {
    val w = applicationContext.getSystemService(WifiManager::class.java) ?: return fail(tr("مفيش واي فاي", "No Wi-Fi"))
    return try {
        @Suppress("DEPRECATION")
        val nets = w.configuredNetworks ?: emptyList()
        if (nets.isEmpty()) {
            Reply(tr("النظام بيمنع قراءة الشبكات المحفوظة على أندرويد 10+", "Android 10+ blocks reading saved networks"), Mood.Speaking)
        } else {
            val names = nets.mapNotNull { it.SSID?.trim('"') }.filter { it.isNotBlank() }.take(8)
            Reply(tr("الشبكات المحفوظة: ", "Saved networks: ") + names.joinToString(" • "), Mood.Speaking)
        }
    } catch (_: Exception) {
        fail(tr("مش قادرة أقرا الشبكات المحفوظة", "I can't read saved networks"))
    }
}

private fun Context.clearNotifications(): Reply {
    val before = NotificationLog.snapshot().size
    NotificationLog.clear()
    return Reply(tr("مسحت $before إشعار من السجل", "Cleared $before notifications"), Mood.Wink)
}

private fun Context.calendarEditHandoff(): Reply {
    return try {
        startActivity(Intent(Intent.ACTION_VIEW, CalendarContract.Events.CONTENT_URI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Reply(tr("فتحت التقويم للتعديل", "Opened the calendar to edit"), Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مفيش تطبيق تقويم", "No calendar app"))
    }
}

private fun Context.mailHandoff(): Reply {
    return try {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Reply(tr("فتحت تطبيق البريد، اقرأ وعدّل بنفسك", "Opened the email app, read and edit yourself"), Mood.Wink)
    } catch (_: Exception) {
        // fallback: mailto with empty
        try {
            startActivity(Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Reply(tr("فتحت البريد", "Opened email"), Mood.Wink)
        } catch (_: Exception) {
            fail(tr("مفيش تطبيق بريد", "No email app"))
        }
    }
}

fun Context.complexTool(command: String): Reply? {
    if (!TaskClock.unlocked(this) || PlanRunner.isActive() || Handoff.current != null) return null
    val line = Spoken.normalized(Spoken.commandText(command))
    if (line.isBlank()) return null

    // فحص تطبيقات مخفية
    if (line.contains("تطبيقات مخفيه") || line.contains("تطبيقات مخفية") || line.contains("تطبيقات من غير ايقونه") || line.contains("تطبيقات من غير أيقونة")) {
        return guarded("device_hidden_app_check", command) { hiddenAppCheck() }
    }

    // شبكات واي فاي محفوظة
    if (line.contains("شبكات محفوظه") || line.contains("شبكات محفوظة") || line.contains("الواي فاي المحفوظ") || line.contains("شبكات الواي فاي المحفوظه")) {
        return guarded("wifi_configured_networks", command) { configuredWifi() }
    }

    // عمليات الإشعارات
    if (line.contains("امسح الاشعارات") || line.contains("امسح الإشعارات") || line.contains("مسح الاشعارات") || line.contains("امسح سجل الاشعارات")) {
        return guarded("sysinfo_delete", command) { clearNotifications() }
    }
    if (line.contains("علم الاشعارات") || line.contains("علّم الإشعارات") || line.contains("الاشعارات كمُراجعه") || line.contains("راجع الاشعارات")) {
        return guarded("sysinfo_mark_reviewed", command) { Reply("اتعلمت "+NotificationLog.review()+" إشعارات كمراجعة",Mood.Wink) }
    }

    // تعديل/حذف موعد — تسليم للتقويم
    if (line.contains("عدل الموعد") || line.contains("عدلي الموعد") || line.contains("امسح الموعد") || line.contains("احذف الموعد") || line.contains("عدل الحدث") || line.contains("امسح الحدث")) {
        return guarded(if(line.contains("احذف") || line.contains("امسح")) "calendar_delete_event" else "calendar_update_event", command) { calendarEditHandoff() }
    }

    // البريد — تسليم للتطبيق
    if (line.contains("اقرا البريد") || line.contains("اقرأ البريد") || line.contains("قائمة البريد") || line.contains("رسايل البريد") || line.contains("احذف رسالة البريد") || line.contains("افتح البريد")) {
        return guarded(if(line.contains("احذف")) "mail_delete" else if(line.contains("اقرا")) "mail_read" else "mail_list", command) { mailHandoff() }
    }

    return null
}
