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
    val target = memos.firstOrNull { it.text.contains(query, ignoreCase = true) } ?: return fail(tr("مش لاقية مذكرة باسم «$query»", "I can't find a memo matching \"$query\""))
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
    return Reply(tr("البريد بيشتغل بمسودة عبر تطبيق البريد على الجهاز، من غير حساب منفصل.", "Mail works as a draft through the device email app, no separate account."), Mood.Speaking)
}

fun Context.quickTool(command: String): Reply? {
    if (!TaskClock.unlocked(this) || PlanRunner.isActive() || Handoff.current != null) return null
    val line = Spoken.normalized(Spoken.commandText(command))
    if (line.isBlank()) return null

    // الصوت
    if (line in setOf("الصوت كام", "مستوي الصوت", "مستوى الصوت", "حالة الصوت")) return volumeStatus()

    // المعرض/الصور
    if (line.contains("المعرض") || line.contains("افتح الصور") || line.contains("اعرض الصور") || line.contains("صور الموبايل")) return openPhotoGallery()

    // رسالة نصية
    if (line.contains("رسالة نصية") || line.contains("رساله نصيه") || line.contains("sms") || line.contains("ابعت رسالة قصيره")) return smsDraft()

    // اتصال
    val dial = Regex("""^(?:اتصل ب|اتصلي ب|كلم|كلمي)(?: +|)(.+)$""").find(line)
    if (dial != null) return dialNumber(dial.groupValues[1].trim())

    // جهات الاتصال
    if (line in setOf("جهات الاتصال", "جهات الاتصال عندي", "عرض جهات الاتصال", "اقرا جهات الاتصال")) return contactsList()

    // تقويم جديد
    if (line.contains("ضيف موعد") || line.contains("اضيفي موعد") || line.contains("موعد جديد") || line.contains("حدث جديد")) return calendarInsert()

    // خرائط
    if (line.contains("تطبيقات الخرائط") || line.contains("خرايط مثبته") || line.contains("خرائط مثبتة")) return mapApps()
    val nearby = Regex("""^(?:اماكن قريبه|أماكن قريبة|امكنه قريبه|قريبه مني|قريب مني)(?: +|)(.*)$""").find(line)
    if (nearby != null) return nearbyPlaces(nearby.groupValues[1].trim().ifBlank { "مطاعم" })

    // تعديل مذكرة
    val memoEdit = Regex("""^(?:عدل المذكره|عدل المذكرة|عدلي المذكره|عدلي المذكرة)(?: +|)(.+?) +الي +(.+)$""").find(line)
    if (memoEdit != null) return memoUpdate(memoEdit.groupValues[1].trim(), memoEdit.groupValues[2].trim())

    // حالة الصلاحيات
    if (line in setOf("حالة الصلاحيات", "الصلاحيات كام", "ايه الصلاحيات المفعلة", "الاذونات كام") || line.contains("حالة الاذونات")) return permissionStatus()

    // حسابات البريد
    if (line.contains("حسابات البريد") || line.contains("حساب البريد") || line.contains("ايميلاتي")) return mailAccounts()

    return null
}
