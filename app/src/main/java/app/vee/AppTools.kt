package app.vee

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore

/**
 * أدوات التطبيقات والكاميرا والمتجر — الموجة 5.
 * تدقيق التطبيقات + لقطة النشاط + كاميرا + صور + Google Play.
 */

private fun Context.fail(msg: String) = Reply(msg, Mood.Confused)

private val SENSITIVE_PERMS = setOf(
    "CAMERA", "RECORD_AUDIO", "READ_SMS", "SEND_SMS", "RECEIVE_SMS", "READ_CALL_LOG",
    "READ_CONTACTS", "WRITE_CONTACTS", "ACCESS_FINE_LOCATION", "ACCESS_BACKGROUND_LOCATION",
    "READ_CALENDAR", "WRITE_CALENDAR", "READ_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES"
)

private fun Context.appActivitySnapshot(): Reply {
    if (!allowedSource(Source.USAGE)) {
        return fail(tr("محتاجة إذن «استخدام التطبيقات». فعّله من الصلاحيات.", "I need Usage access. Enable it in permissions."))
    }
    val usm = getSystemService(UsageStatsManager::class.java) ?: return fail(tr("مش قادرة أقرا النشاط", "I can't read usage"))
    return try {
        val now = System.currentTimeMillis()
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 24 * 60 * 60 * 1000L, now)
            ?.filter { it.lastTimeUsed > 0 }
            ?.sortedByDescending { it.lastTimeUsed }
            ?.take(8)
            .orEmpty()
        if (stats.isEmpty()) return Reply(tr("مفيش نشاط مسجل آخر ٢٤ ساعة", "No activity in the last 24 hours"), Mood.Speaking)
        val names = stats.map { s ->
            runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(s.packageName, 0)) }.getOrNull()?.toString()
                ?: s.packageName.substringAfterLast('.')
        }
        Reply(tr("آخر التطبيقات المستخدمة: ", "Recently used apps: ") + names.joinToString(" • "), Mood.Speaking)
    } catch (_: Exception) {
        fail(tr("مش قادرة أقرا نشاط التطبيقات", "I can't read app activity"))
    }
}

private fun Context.appPermissionAudit(): Reply {
    val pm = packageManager
    val apps = directory().take(40)
    if (apps.isEmpty()) return fail(tr("مفيش تطبيقات متاحة", "No apps available"))
    return try {
        val flagged = apps.mapNotNull { app ->
            val perms = runCatching {
                pm.getPackageInfo(app.pkg, PackageManager.GET_PERMISSIONS).requestedPermissions ?: emptyArray()
            }.getOrDefault(emptyArray())
            val dangerous = perms.filter { it.substringAfterLast('.') in SENSITIVE_PERMS }.distinct()
            if (dangerous.isNotEmpty()) {
                app.label to dangerous.size
            } else null
        }
        if (flagged.isEmpty()) return Reply(tr("مفيش تطبيقات بصلاحيات حساسة واضحة", "No apps with obvious sensitive permissions"), Mood.Speaking)
        val summary = flagged.take(8).joinToString(" • ") { "${it.first} (${it.second})" }
        Reply(tr("تطبيقات بصلاحيات حساسة: ", "Apps with sensitive permissions: ") + summary, Mood.Speaking)
    } catch (_: Exception) {
        fail(tr("مش قادرة أدقّق الصلاحيات", "I can't audit permissions"))
    }
}

private fun Context.cameraTakePhoto(): Reply {
    return try {
        startActivity(Intent(MediaStore.ACTION_IMAGE_CAPTURE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Reply(tr("فتحت الكاميرا، خد الصورة بنفسك", "Opened the camera, take the photo yourself"), Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مفيش تطبيق كاميرا متاح", "No camera app available"))
    }
}

private fun Context.openLatestImage(): Reply {
    if (!allowedSource(Source.GALLERY)) return fail(tr("محتاجة إذن الصور", "I need gallery access"))
    return try {
        val projection = arrayOf(MediaStore.Images.Media._ID)
        val cursor = contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, null, null,
            MediaStore.Images.Media.DATE_ADDED + " DESC"
        ) ?: return fail(tr("مفيش صور", "No images"))
        cursor.use {
            if (!it.moveToFirst()) return fail(tr("مفيش صور", "No images"))
            val id = it.getLong(0)
            val uri = Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id.toString())
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/*").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Reply(tr("فتحت آخر صورة", "Opened the latest image"), Mood.Wink)
        }
    } catch (_: Exception) {
        fail(tr("مش قادرة أفتح الصورة", "I can't open the image"))
    }
}

private fun Context.playStoreOpen(query: String): Reply {
    return try {
        val intent = if (query.contains(".") && !query.contains(" ")) {
            Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + query.trim()))
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + Uri.encode(query.trim())))
        }
        intent.setPackage("com.android.vending")
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Reply(tr("فتحت متجر التطبيقات", "Opened the Play Store"), Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مفيش متجر تطبيقات متاح", "No app store available"))
    }
}

fun Context.appTool(command: String): Reply? {
    if (!TaskClock.unlocked(this) || PlanRunner.isActive() || Handoff.current != null) return null
    val line = Spoken.normalized(Spoken.commandText(command))
    if (line.isBlank()) return null

    // كاميرا وصور
    if (line.contains("صوريني") || line.contains("خد صورة") || line.contains("خدي صورة") || line.contains("افتحي الكاميرا") || line.contains("صورة بالسيلفي")) {
        return guarded("camera_take_photo", command) { cameraTakePhoto() }
    }
    if (line.contains("اخر صورة") || line.contains("آخر صورة") || line.contains("اخر صوره") || line.contains("اعرض اخر صورة")) {
        return guarded("camera_open_latest_photo", command) { openLatestImage() }
    }

    // تدقيق التطبيقات
    if (line.contains("تطبيقات بصلاحيات") || line.contains("التطبيقات الحساسه") || line.contains("التطبيقات الحساسة") || line.contains("صلاحيات التطبيقات") || line.contains("دقق الصلاحيات")) {
        return guarded("device_app_permission_audit", command) { appPermissionAudit() }
    }
    if (line.contains("اخر التطبيقات") || line.contains("آخر التطبيقات") || line.contains("التطبيقات المستخدمة") || line.contains("التطبيقات النشطه") || line.contains("التطبيقات النشطة") || line.contains("ايه التطبيقات اللي شغاله")) {
        return guarded("device_app_activity_snapshot", command) { appActivitySnapshot() }
    }

    // متجر التطبيقات
    val play = Regex("""^(?:افتحي|افتح|دوّر على|دور على|نزلي|نزل)(?: +في +المتجر| +المتجر|)(?: +|)(.+)$""").find(line)
    if (play != null && (line.contains("متجر") || line.contains("بلاي") || line.contains("play") || line.contains("جوجل بلاي") || line.contains("نزلي") || line.contains("نزل"))) {
        return guarded("play_store_open_app_page", command) { playStoreOpen(play.groupValues[1].trim()) }
    }
    if (line.contains("افتحي المتجر") || line.contains("افتح المتجر") || line.contains("متجر التطبيقات")) {
        return guarded("play_store_open_app_page", command) { playStoreOpen("") }
    }

    return null
}
