package app.vee

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings

/**
 * أدوات سريعة مكملة — تعبئة الـ quick wins اللي كانت «قريبًا».
 * صوت/صور/متجر/رسالة/اتصال/جهات/تقويم/خرائط/مذكرة/بريد/حالة صلاحيات.
 */

private fun Context.fail(msg: String) = Reply(msg, Mood.Confused)

private fun Context.volumeStatus(): Reply {
    val audio = getSystemService(AudioManager::class.java)
    val cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
    val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    val ringer = when (audio.ringerMode) {
        AudioManager.RINGER_MODE_SILENT -> tr("صامت", "silent")
        AudioManager.RINGER_MODE_VIBRATE -> tr("اهتزاز", "vibrate")
        else -> tr("رنين", "ring")
    }
    return Reply(tr("صوت الميديا $cur من $max • الوضع $ringer", "Media volume $cur of $max • $ringer"), Mood.Speaking)
}

private fun Context.openPhotoGallery(): Reply {
    return try {
        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*"
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Reply(tr("فتحت المعرض", "Opened the gallery"), Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مفيش تطبيق صور", "No gallery app"))
    }
}

private fun Context.smsDraft(): Reply {
    return try {
        startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Reply(tr("فتحت الرسائل لمسودة جديدة، اكتبها بنفسك", "Opened messaging for a new draft"), Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مفيش تطبيق رسائل", "No messaging app"))
    }
}

private fun Context.dialNumber(number: String): Reply {
    val clean = Actions.number(number) ?: return fail(tr("راجع الرقم", "Check the number"))
    return try {
        startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + clean))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Reply(tr("جهزت الاتصال بـ $clean، اضغط اتصال بنفسك", "Prepared a call to $clean, tap call yourself"), Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مفيش تطبيق اتصال", "No dialer app"))
    }
}

private fun Context.contactsList(): Reply {
    if (checkSelfPermission("android.permission.READ_CONTACTS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        return fail(tr("محتاجة إذن جهات الاتصال", "I need Contacts permission"))
    }
    return try {
        val cursor = contentResolver.query(ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts.DISPLAY_NAME), null, null,
            ContactsContract.Contacts.DISPLAY_NAME + " ASC LIMIT 8")
            ?: return fail(tr("مفيش جهات اتصال", "No contacts"))
        cursor.use {
            val names = mutableListOf<String>()
            while (it.moveToNext() && names.size < 8) {
                it.getString(0)?.let { n -> if (n.isNotBlank()) names.add(n.take(30)) }
            }
            if (names.isEmpty()) Reply(tr("مفيش جهات اتصال", "No contacts"), Mood.Speaking)
            else Reply(tr("جهات الاتصال: ", "Contacts: ") + names.joinToString(" • "), Mood.Speaking)
        }
    } catch (_: Exception) {
        fail(tr("مش قادرة أقرا جهات الاتصال", "I can't read contacts"))
    }
}

private fun Context.calendarInsert(): Reply {
    return try {
        val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
        Reply(tr("فتحت التقويم لموعد جديد، اكتبه بنفسك", "Opened the calendar for a new event"), Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مفيش تطبيق تقويم", "No calendar app"))
    }
}

private fun Context.mapApps(): Reply {
    return try {
        val maps = listOf("com.google.android.apps.maps" to "خرائط Google")
        val installed = maps.filter { (pkg, _) ->
            runCatching { packageManager.getLaunchIntentForPackage(pkg) }.getOrNull() != null
        }
        if (installed.isEmpty()) Reply(tr("مفيش تطبيق خرائط مثبت", "No map app installed"), Mood.Speaking)
        else Reply(tr("تطبيقات الخرائط: ", "Map apps: ") + installed.joinToString(" • ") { it.second }, Mood.Speaking)
    } catch (_: Exception) {
        fail(tr("مش قادرة أفحص الخرائط", "I can't check maps"))
    }
}

private fun Context.nearbyPlaces(query: String): Reply {
    if (query.isBlank()) return fail(tr("قولي تدور على إيه قريب", "Tell me what to search nearby"))
    return try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(query)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Reply(tr("فتحت الخرائط للبحث عن «$query»", "Opened maps to search \"$query\""), Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مفيش تطبيق خرائط", "No map app"))
    }
}

private fun Context.memoUpdate(query: String, newText: String): Reply {
    val memos = MemoStore.list(this)
    val target = memos.singleOrNull { it.text.contains(query, ignoreCase = true) } ?: return fail(tr("مش لاقية مذكرة باسم «$query»", "I can't find a memo matching \"$query\""))
    val arr = org.json.JSONArray()
    for (m in memos) {
        val o = org.json.JSONObject().put("id", m.id).put("text", if (m.id == target.id) newText else m.text)
            .put("done", m.done).put("created", m.created)
        arr.put(o)
    }
    prefs.edit().putString("memos", arr.toString()).apply()
    return Reply(tr("عدلت المذكرة", "Updated the memo"), Mood.Wink)
}

private fun Context.permissionStatus(): Reply {
    val granted = listOf(
        "الميكروفون" to (checkSelfPermission("android.permission.RECORD_AUDIO") == android.content.pm.PackageManager.PERMISSION_GRANTED),
        "جهات الاتصال" to (checkSelfPermission("android.permission.READ_CONTACTS") == android.content.pm.PackageManager.PERMISSION_GRANTED),
        "الموقع" to (checkSelfPermission("android.permission.ACCESS_FINE_LOCATION") == android.content.pm.PackageManager.PERMISSION_GRANTED),
        "الكاميرا" to (checkSelfPermission("android.permission.CAMERA") == android.content.pm.PackageManager.PERMISSION_GRANTED),
        "الرسائل" to (checkSelfPermission("android.permission.READ_SMS") == android.content.pm.PackageManager.PERMISSION_GRANTED),
        "التقويم" to (checkSelfPermission("android.permission.READ_CALENDAR") == android.content.pm.PackageManager.PERMISSION_GRANTED)
    )
    val rows = granted.map { (name, ok) -> name + if (ok) " ✓" else " ✗" }
    return Reply(tr("الصلاحيات: ", "Permissions: ") + rows.joinToString(" • "), Mood.Speaking)
}

private fun Context.mailAccounts(): Reply {
    val user=prefs.getString("imapUser",null)
    return Reply(user ?: tr("مفيش حساب بريد محفوظ","No saved mail account"),Mood.Wink)
}

private fun Context.setFontScale(up: Boolean): Reply {
    if (!Settings.System.canWrite(this)) return fail(tr("محتاجة إذن تعديل إعدادات النظام", "I need Modify system settings"))
    return try {
        val current = Settings.System.getFloat(contentResolver, Settings.System.FONT_SCALE, 1.0f)
        val next = (current + if (up) 0.15f else -0.15f).coerceIn(0.85f, 1.5f)
        if (Settings.System.putFloat(contentResolver, Settings.System.FONT_SCALE, next) && Settings.System.getFloat(contentResolver,Settings.System.FONT_SCALE)==next) {
            Reply(if (up) tr("كبّرت الخط", "Made the text bigger") else tr("صغّرت الخط", "Made the text smaller"), Mood.Wink)
        } else fail(tr("مش قادرة أظبط الخط", "I can't set the font scale"))
    } catch (_: Exception) {
        fail(tr("مش قادرة أظبط الخط", "I can't set the font scale"))
    }
}

private fun Context.openRecents(): Reply {
    val svc = ChatAccess.current ?: return fail(tr("فعّل «إمكانية الوصول»", "Enable Accessibility"))
    return if (runCatching { svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS) }.getOrDefault(false)) {
        Reply(tr("فتحت التطبيقات الأخيرة", "Opened recent apps"), Mood.Wink)
    } else fail(tr("مش قادرة أفتح التطبيقات الأخيرة", "I can't open recent apps"))
}

private fun Context.dndPolicy(): Reply {
    return openSystemSetting(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS, tr("فتحت إعدادات إذن عدم الإزعاج", "Opened DND access settings"))
}

private fun Context.setRingVolume(level: Int): Reply {
    val audio = getSystemService(AudioManager::class.java)
    return try {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_RING)
        val value = (level * max / 100).coerceIn(0, max)
        audio.setStreamVolume(AudioManager.STREAM_RING, value, 0)
        Reply(tr("ظبطت صوت الرنين $level٪", "Set ring volume to $level%"), Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مش قادرة أظبط الرنين", "I can't set the ring volume"))
    }
}

private fun Context.muteRing(): Reply {
    val audio = getSystemService(AudioManager::class.java)
    return try {
        audio.adjustStreamVolume(AudioManager.STREAM_RING, AudioManager.ADJUST_MUTE, 0)
        Reply(tr("كتمت الرنين", "Muted the ringer"), Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مش قادرة أكتم الرنين", "I can't mute the ringer"))
    }
}

private fun Context.listCalendars(): Reply {
    if (checkSelfPermission("android.permission.READ_CALENDAR") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        return fail(tr("محتاجة إذن التقويم", "I need Calendar permission"))
    }
    return try {
        val cursor = contentResolver.query(CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME), null, null, null)
            ?: return fail(tr("مفيش تقويمات", "No calendars"))
        cursor.use {
            val names = mutableListOf<String>()
            while (it.moveToNext() && names.size < 6) it.getString(0)?.let { n -> if (n.isNotBlank()) names.add(n.take(30)) }
            if (names.isEmpty()) Reply(tr("مفيش تقويمات", "No calendars"), Mood.Speaking)
            else Reply(tr("التقويمات: ", "Calendars: ") + names.joinToString(" • "), Mood.Speaking)
        }
    } catch (_: Exception) {
        fail(tr("مش قادرة أقرا التقويمات", "I can't read calendars"))
    }
}

private fun Context.deviceHealth(): Reply {
    return try {
        val battery = getSystemService(android.os.BatteryManager::class.java).getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val statFs = android.os.StatFs(android.os.Environment.getDataDirectory().path)
        val freeGb = statFs.availableBytes / (1024.0 * 1024 * 1024)
        val am = getSystemService(android.app.ActivityManager::class.java)
        val mi = android.app.ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val memGb = mi.availMem / (1024.0 * 1024 * 1024)
        val parts = mutableListOf(
            tr("البطارية $battery٪", "battery $battery%"),
            tr("المساحة ", "storage ") + String.format(java.util.Locale.ROOT, "%.1f", freeGb) + tr(" جيجا", " GB"),
            tr("الذاكرة ", "memory ") + String.format(java.util.Locale.ROOT, "%.1f", memGb) + tr(" جيجا", " GB")
        )
        Reply(parts.joinToString(" • "), Mood.Speaking)
    } catch (_: Exception) {
        fail(tr("مش قادرة أفحص الجهاز", "I can't check the device"))
    }
}

private fun Context.searchEvents(query: String): Reply {
    if (query.isBlank()) return fail(tr("قولي تدور على إيه", "Tell me what to search"))
    if (checkSelfPermission("android.permission.READ_CALENDAR") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        return fail(tr("محتاجة إذن التقويم", "I need Calendar permission"))
    }
    return try {
        val cursor = contentResolver.query(CalendarContract.Events.CONTENT_URI,
            arrayOf(CalendarContract.Events.TITLE, CalendarContract.Events.DTSTART),
            CalendarContract.Events.TITLE + " LIKE ?",
            arrayOf("%" + query + "%"),
            CalendarContract.Events.DTSTART + " DESC LIMIT 6")
            ?: return fail(tr("مفيش نتائج", "No results"))
        cursor.use {
            val rows = mutableListOf<String>()
            while (it.moveToNext() && rows.size < 6) it.getString(0)?.let { t -> if (t.isNotBlank()) rows.add(t.take(50)) }
            if (rows.isEmpty()) Reply(tr("مفيش مواعيد باسم «$query»", "No events matching \"$query\""), Mood.Speaking)
            else Reply(tr("النتائج: ", "Results: ") + rows.joinToString(" • "), Mood.Speaking)
        }
    } catch (_: Exception) {
        fail(tr("مش قادرة أدور في التقويم", "I can't search the calendar"))
    }
}

fun Context.quickTool(command: String): Reply? {
    if (!TaskClock.unlocked(this) || PlanRunner.isActive() || Handoff.current != null) return null
    val line = Spoken.normalized(Spoken.commandText(command))
    if (line.isBlank()) return null

    // الصوت
    if (line in setOf("الصوت كام", "مستوي الصوت", "مستوى الصوت", "حالة الصوت")) return guarded("volume_status", command) { volumeStatus() }

    // المعرض/الصور
    if (line.contains("المعرض") || line.contains("افتح الصور") || line.contains("اعرض الصور") || line.contains("صور الموبايل")) return guarded("camera_open_photo", command) { openPhotoGallery() }

    // رسالة نصية
    if (line.contains("رسالة نصية") || line.contains("رساله نصيه") || line.contains("sms") || line.contains("ابعت رسالة قصيره")) return guarded("send_to_sms_message", command) { smsDraft() }

    // اتصال
    val dial = Regex("""^(?:اتصل ب|اتصلي ب|كلم|كلمي)(?: +|)(.+)$""").find(line)
    if (dial != null) return guarded("phone_dial", command) { dialNumber(dial.groupValues[1].trim()) }

    // جهات الاتصال
    if (line in setOf("جهات الاتصال", "جهات الاتصال عندي", "عرض جهات الاتصال", "اقرا جهات الاتصال")) return guarded("contacts_list", command) { contactsList() }

    // تقويم جديد
    if (line.contains("ضيف موعد") || line.contains("اضيفي موعد") || line.contains("موعد جديد") || line.contains("حدث جديد")) return guarded("calendar_create_event", command) { calendarInsert() }

    // خرائط
    if (line.contains("تطبيقات الخرائط") || line.contains("خرايط مثبته") || line.contains("خرائط مثبتة")) return guarded("get_installed_map_apps", command) { mapApps() }
    val nearby = Regex("""^(?:اماكن قريبه|أماكن قريبة|امكنه قريبه|قريبه مني|قريب مني)(?: +|)(.*)$""").find(line)
    if (nearby != null) return guarded("location_search_nearby_place", command) { nearbyPlaces(nearby.groupValues[1].trim().ifBlank { "مطاعم" }) }

    // تعديل مذكرة
    val memoEdit = Regex("""^(?:عدل المذكره|عدل المذكرة|عدلي المذكره|عدلي المذكرة)(?: +|)(.+?) +الي +(.+)$""").find(line)
    if (memoEdit != null) return guarded("memo_update", command) { memoUpdate(memoEdit.groupValues[1].trim(), memoEdit.groupValues[2].trim()) }

    // فحص الجهاز
    if (line in setOf("افحص الجهاز", "فحص الجهاز", "حالة الجهاز", "افحصي الجهاز", "صحة الجهاز") || line.contains("فحص صحة الجهاز")) return guarded("device_health_check", command) { deviceHealth() }

    // حالة الصلاحيات
    if (line in setOf("حالة الصلاحيات", "الصلاحيات كام", "ايه الصلاحيات المفعلة", "الاذونات كام") || line.contains("حالة الاذونات")) return guarded("device_permission_status", command) { permissionStatus() }

    // حسابات البريد
    if (line.contains("حسابات البريد") || line.contains("حساب البريد") || line.contains("ايميلاتي")) return guarded("mail_account_list", command) { mailAccounts() }

    // حجم الخط
    if (line.contains("كبر الخط") || line.contains("خط اكبر") || line.contains("زود الخط")) return guarded("system_settings_set_font_scale", command) { setFontScale(true) }
    if (line.contains("صغر الخط") || line.contains("خط اصغر") || line.contains("قلل الخط")) return guarded("system_settings_set_font_scale", command) { setFontScale(false) }

    // التطبيقات الأخيرة
    if (line.contains("التطبيقات الاخيرة") || line.contains("التطبيقات الأخيرة") || line.contains("الريسينتس") || line.contains("recent")) return guarded("system_panel_open", command) { openRecents() }

    // إذن عدم الإزعاج
    if (line.contains("اذن عدم الازعاج") || line.contains("إذن عدم الإزعاج")) return guarded("dnd_open_policy_access_settings", command) { dndPolicy() }

    // كتم الرنين
    if (line.contains("اكتم الرنين") || line.contains("كتم الرنين") || line.contains("اكتم صوت الرنين")) return guarded("volume_set_stream_muted", command) { muteRing() }

    // صوت الرنين
    val ring = Regex("""(?:صوت الرنين|الرنين)(?: +|)(\d{1,3})""").find(line)
    if (ring != null) return guarded("volume_set_stream", command) { setRingVolume(ring.groupValues[1].toIntOrNull() ?: return@guarded fail("راجع الرقم")) }

    // التقويمات
    if (line.contains("التقويمات") || line.contains("قايمة التقويمات") || line.contains("قائمة التقويمات")) return guarded("calendar_list_calendars", command) { listCalendars() }

    // بحث في التقويم
    val calSearch = Regex("""^(?:دور على|دوري على|ابحث عن)(?: +|)(.+) +في +التقويم$""").find(line)
    if (calSearch != null) return guarded("calendar_search_events", command) { searchEvents(calSearch.groupValues[1].trim()) }

    return null
}
