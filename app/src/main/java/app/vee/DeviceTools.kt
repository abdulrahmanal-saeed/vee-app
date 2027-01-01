package app.vee

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.app.ActivityManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.AlarmClock

/**
 * أدوات الجهاز المباشرة — الموجة 1.
 * كل دالة بتاخد أمر مصري وبتنفذ الأداة أو بترجع null لو مش ليها.
 * بتتنادى من LocalControls.localControl أول حاجة.
 */

object DeviceTools {
    @Volatile
    var torchOn = false
}

private fun Context.fail(msg: String) = Reply(msg, Mood.Confused)

private fun Context.torch(on: Boolean?): Reply {
    val granted = checkSelfPermission(android.Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    if (!granted) return fail(tr("محتاجة إذن الكاميرا عشان الكشاف. فعّله من الصلاحيات.", "I need the Camera permission for the flashlight. Enable it in permissions."))
    return try {
        val cm = getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull { cid ->
            cm.getCameraCharacteristics(cid).get(CameraCharacteristics.LENS_FACING) ==
                CameraCharacteristics.LENS_FACING_BACK
        } ?: return fail(tr("مفيش كاميرا خلفية للكشاف", "No back camera for the flashlight"))
        val target = on ?: !DeviceTools.torchOn
        cm.setTorchMode(id, target)
        DeviceTools.torchOn = target
        Reply(if (target) tr("نوّرت الكشاف", "Flashlight on") else tr("طفيته الكشاف", "Flashlight off"), Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مش قادرة أتحكم في الكشاف", "I can't control the flashlight"))
    }
}

private fun Context.dnd(): Reply {
    val nm = getSystemService(android.app.NotificationManager::class.java)
    val filter = nm.currentInterruptionFilter
    val label = when (filter) {
        android.app.NotificationManager.INTERRUPTION_FILTER_NONE -> tr("صامت كليًا", "Total silence")
        android.app.NotificationManager.INTERRUPTION_FILTER_ALARMS -> tr("منبهات بس", "Alarms only")
        android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY -> tr("مهم بس", "Priority only")
        else -> tr("عادي", "Normal")
    }
    return Reply(tr("وضع عدم الإزعاج: ", "Do Not Disturb: ") + label, Mood.Speaking)
}

private fun Context.setDnd(on: Boolean): Reply {
    if (!getSystemService(android.app.NotificationManager::class.java).isNotificationPolicyAccessGranted) {
        return fail(tr("محتاجة إذن «عدم الإزعاج». فعّله من الصلاحيات.", "I need Do Not Disturb access. Enable it in permissions."))
    }
    return try {
        val nm = getSystemService(android.app.NotificationManager::class.java)
        nm.setInterruptionFilter(
            if (on) android.app.NotificationManager.INTERRUPTION_FILTER_NONE
            else android.app.NotificationManager.INTERRUPTION_FILTER_ALL
        )
        if(nm.currentInterruptionFilter!=(if(on) android.app.NotificationManager.INTERRUPTION_FILTER_NONE else android.app.NotificationManager.INTERRUPTION_FILTER_ALL))
            return fail("طلبت التغيير بس مقدرتش أتأكد من وضع عدم الإزعاج")
        Reply(if (on) tr("فعّلت عدم الإزعاج", "Do Not Disturb on") else tr("ألغيت عدم الإزعاج", "Do Not Disturb off"), Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مش قادرة أظبط عدم الإزعاج", "I can't set Do Not Disturb"))
    }
}

private fun Context.networkStatus(): Reply {
    return try {
        val cm = getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val label = when {
            caps == null -> tr("مفيش اتصال بالنت", "No internet connection")
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> tr("الشبكة موجودة بس من غير نت", "Network without internet")
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> tr("متصل بالواي فاي", "Connected to Wi-Fi")
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> tr("متصل ببيانات الموبايل", "Connected to mobile data")
            else -> tr("متصل بالنت", "Connected to the internet")
        }
        Reply(label, Mood.Speaking)
    } catch (_: Exception) {
        fail(tr("مش قادرة أقرا حالة الشبكة", "I can't read the network status"))
    }
}

private fun Context.memoryStatus(): Reply {
    return try {
        val am = getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val availGb = mi.availMem / (1024.0 * 1024 * 1024)
        val totalGb = mi.totalMem / (1024.0 * 1024 * 1024)
        Reply(tr("الذاكرة: فاضل ", "Memory: ") + String.format(java.util.Locale.ROOT, "%.1f", availGb) +
            tr(" من ", " of ") + String.format(java.util.Locale.ROOT, "%.1f", totalGb) + tr(" جيجابايت", " GB"), Mood.Speaking)
    } catch (_: Exception) {
        fail(tr("مش قادرة أقرا الذاكرة", "I can't read the memory"))
    }
}

private fun Context.ringer(mode: Int, label: String): Reply {
    return try {
        getSystemService(AudioManager::class.java).setRingerMode(mode)
        Reply(label, Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مش قادرة أظبط وضع الرنين", "I can't set the ringer mode"))
    }
}

private fun Context.muteAll(): Reply {
    return try {
        val audio = getSystemService(AudioManager::class.java)
        val streams = listOf(
            AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION,
            AudioManager.STREAM_ALARM, AudioManager.STREAM_SYSTEM
        )
        streams.forEach { audio.adjustStreamVolume(it,AudioManager.ADJUST_MUTE,0) }
        if(streams.any { !audio.isStreamMute(it) })return fail("مقدرتش أتأكد من كتم كل القنوات")
        Reply(tr("كتمت كل الأصوات", "Muted all sounds"), Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مش قادرة أكتم الصوت", "I can't mute the sound"))
    }
}

private fun Context.openAlarms(): Reply {
    return try {
        startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Reply(tr("طلبت فتح المنبهات، عدّلها بنفسك", "Opened the alarms, edit them yourself"), Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مفيش تطبيق منبهات متاح", "No alarm app available"))
    }
}

private fun Context.panel(action: Int, label: String): Reply {
    val svc = ChatAccess.current ?: return fail(tr("فعّل «تسهيل الاستخدام» عشان أقدر أفتحها", "Enable Accessibility so I can open it"))
    return try {
        svc.performGlobalAction(action)
        Reply(label, Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مش قادرة أفتح اللوحة", "I can't open the panel"))
    }
}

fun Context.deviceTool(command: String): Reply? {
    if (!TaskClock.unlocked(this) || PlanRunner.isActive() || Handoff.current != null) return null
    val line = Spoken.normalized(Spoken.commandText(command))
    if (line.isBlank()) return null

    // ── كشاف ──
    if (line.contains("كشاف") || line.contains("فلاش") || line == "نوري" || line == "نور") {
        val off = line.contains("طفي") || line.contains("اطفي") || line.contains("اقفل") || line.contains("اغلق") || line.contains("قفل")
        val on = line.contains("شغل") || line.contains("افتح") || line.contains("نور") || line.contains("ولع") || line.contains("فتح")
        if(!off && !on && !line.contains("بدل"))return guarded("flashlight_status",command){
            Reply(tr("آخر حالة طلبتها Vee للكشاف","Last torch state requested by Vee")+" • "+DeviceTools.torchOn,Mood.Speaking)
        }
        return when {
            off -> guarded("flashlight_set_enabled", command) { torch(false) }
            on -> guarded("flashlight_set_enabled", command) { torch(true) }
            else -> guarded("flashlight_toggle", command) { torch(null) }
        }
    }

    // ── عدم الإزعاج ──
    if (line.contains("عدم الازعاج") || line.contains("عدم الإزعاج")) {
        return when {
            line.contains("الغ") || line.contains("اقفل") || line.contains("طفي") || line.contains("شيل") -> guarded("dnd_set_mode", command) { setDnd(false) }
            line.contains("شغل") || line.contains("فعل") || line.contains("افتح") -> guarded("dnd_set_mode", command) { setDnd(true) }
            else -> guarded("dnd_status", command) { dnd() }
        }
    }

    // ── وضع صامت / رنين ──
    if (line.contains("وضع صامت") || line.contains("خليها صامت") || line.contains("اعملي صامت")) {
        return guarded("volume_set_ringer_mode", command) { ringer(AudioManager.RINGER_MODE_SILENT, tr("خليت الصوت صامت", "Set to silent")) }
    }
    if (line.contains("وضع رنين") || line.contains("شغلي الرنين") || line.contains("الغي الصامت") || line.contains("رجعي الصوت")) {
        return guarded("volume_set_ringer_mode", command) { ringer(AudioManager.RINGER_MODE_NORMAL, tr("رجّعت الرنين", "Set to normal")) }
    }
    if (line.contains("اكتمي") && (line.contains("صوت") || line.contains("اصوات") || line.contains("كل"))) {
        return guarded("volume_set_all_streams_muted", command) { muteAll() }
    }

    // ── الشبكة ──
    if (line.contains("حالة الشبكة") || line.contains("الشبكه شغاله") || line.contains("النت شغال") || line.contains("حالة النت") || line.contains("وصلتي بالنت")) {
        return guarded("device_network_status", command) { networkStatus() }
    }

    // ── الذاكرة ──
    if (line.contains("الذاكرة") || line.contains("الرام") || line.contains("ذاكرة الجهاز")) {
        return guarded("device_memory_status", command) { memoryStatus() }
    }

    // ── المنبهات ──
    if (line.contains("عدلي المنبه") || line.contains("افتحي المنبهات") || line.contains("المنبهات")) {
        return guarded("alarm_modify_alarm", command) { openAlarms() }
    }

    // ── لوحات النظام ──
    if (line.contains("افتحي الاشعارات") || line.contains("الاشعارات")) {
        return guarded("system_panel_open_notifications", command) { panel(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS, tr("فتحت الإشعارات", "Opened notifications")) }
    }
    if (line.contains("اعدادات سريعة") || line.contains("الاعدادات السريعة") || line.contains("لوحة سريعة")) {
        return guarded("system_panel_open_quick_settings", command) { panel(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS, tr("فتحت الإعدادات السريعة", "Opened quick settings")) }
    }

    return null
}
