package app.vee

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Telephony
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * أدوات البيانات الشخصية — الموجة 6.
 * تقويم (قراءة) + رسائل (قراءة/مسودة) + سجل مكالمات + جهات اتصال.
 * قراءة فقط بأمان، بدون إرسال أو اتصال حقيقي.
 */

private fun Context.fail(msg: String) = Reply(msg, Mood.Confused)

private fun Context.hasPerm(name: String): Boolean =
    checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED

private fun Context.calendarEvents(): Reply {
    if (!hasPerm("android.permission.READ_CALENDAR")) {
        return fail(tr("محتاجة إذن التقويم. فعّله من الصلاحيات.", "I need Calendar permission. Enable it in permissions."))
    }
    return try {
        val projection = arrayOf(CalendarContract.Events.TITLE, CalendarContract.Events.DTSTART)
        val now = System.currentTimeMillis()
        val cursor = contentResolver.query(
            CalendarContract.Events.CONTENT_URI, projection,
            CalendarContract.Events.DTSTART + " >= ? AND " + CalendarContract.Events.DTSTART + " <= ?",
            arrayOf(now.toString(), (now + 7L * 24 * 3600 * 1000).toString()),
            CalendarContract.Events.DTSTART + " ASC LIMIT 8"
        ) ?: return fail(tr("مفيش تقويم متاح", "No calendar available"))
        cursor.use {
            val fmt = SimpleDateFormat("EEE d MMM HH:mm", Locale("ar"))
            val rows = mutableListOf<String>()
            while (it.moveToNext() && rows.size < 8) {
                val title = it.getString(0)?.take(60).orEmpty()
                val start = it.getLong(1)
                rows.add(title + " (" + fmt.format(Date(start)) + ")")
            }
            if (rows.isEmpty()) Reply(tr("مفيش مواعيد قريبة", "No upcoming events"), Mood.Speaking)
            else Reply(tr("المواعيد الجاية: ", "Upcoming events: ") + rows.joinToString(" • "), Mood.Speaking)
        }
    } catch (_: Exception) {
        fail(tr("مش قادرة أقرا التقويم", "I can't read the calendar"))
    }
}

private fun Context.smsList(): Reply {
    if (!hasPerm("android.permission.READ_SMS")) {
        return fail(tr("محتاجة إذن الرسائل. فعّله من الصلاحيات.", "I need SMS permission. Enable it in permissions."))
    }
    return try {
        val projection = arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE)
        val cursor = contentResolver.query(
            Telephony.Sms.CONTENT_URI, projection, null, null, Telephony.Sms.DATE + " DESC LIMIT 6"
        ) ?: return fail(tr("مفيش رسائل", "No messages"))
        cursor.use {
            val rows = mutableListOf<String>()
            while (it.moveToNext() && rows.size < 6) {
                val addr = it.getString(0)?.take(20).orEmpty()
                val body = it.getString(1)?.take(40).orEmpty()
                rows.add(addr + ": " + body)
            }
            if (rows.isEmpty()) Reply(tr("مفيش رسائل حديثة", "No recent messages"), Mood.Speaking)
            else Reply(tr("آخر الرسائل: ", "Recent messages: ") + rows.joinToString(" • "), Mood.Speaking)
        }
    } catch (_: Exception) {
        fail(tr("مش قادرة أقرا الرسائل", "I can't read messages"))
    }
}

private fun Context.callLogList(): Reply {
    if (!hasPerm("android.permission.READ_CALL_LOG")) {
        return fail(tr("محتاجة إذن سجل المكالمات. فعّله من الصلاحيات.", "I need Call log permission. Enable it in permissions."))
    }
    return try {
        val projection = arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE)
        val cursor = contentResolver.query(
            CallLog.Calls.CONTENT_URI, projection, null, null, CallLog.Calls.DATE + " DESC LIMIT 6"
        ) ?: return fail(tr("مفيش سجل مكالمات", "No call log"))
        cursor.use {
            val rows = mutableListOf<String>()
            while (it.moveToNext() && rows.size < 6) {
                val num = it.getString(0)?.take(20).orEmpty()
                val type = when (it.getInt(1)) {
                    CallLog.Calls.INCOMING_TYPE -> "وارد"
                    CallLog.Calls.OUTGOING_TYPE -> "صادر"
                    CallLog.Calls.MISSED_TYPE -> "فائت"
                    else -> "اتصال"
                }
                rows.add(num + " (" + type + ")")
            }
            if (rows.isEmpty()) Reply(tr("مفيش مكالمات حديثة", "No recent calls"), Mood.Speaking)
            else Reply(tr("آخر المكالمات: ", "Recent calls: ") + rows.joinToString(" • "), Mood.Speaking)
        }
    } catch (_: Exception) {
        fail(tr("مش قادرة أقرا سجل المكالمات", "I can't read the call log"))
    }
}

private fun Context.contactDraft(): Reply {
    return try {
        val intent = Intent(ContactsContract.Intents.Insert.ACTION)
            .setType(ContactsContract.RawContacts.CONTENT_TYPE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
        Reply(tr("فتحت شاشة جهة اتصال جديدة، اكتبها بنفسك", "Opened a new contact screen, fill it yourself"), Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مفيش تطبيق جهات اتصال", "No contacts app available"))
    }
}

fun Context.personalTool(command: String): Reply? {
    if (!TaskClock.unlocked(this) || PlanRunner.isActive() || Handoff.current != null) return null
    val line = Spoken.normalized(Spoken.commandText(command))
    if (line.isBlank()) return null

    // التقويم
    if (line.contains("المواعيد") || line.contains("احداث التقويم") || line.contains("أحداث التقويم") || line.contains("الاجتماعات") || line.contains("اقرا المواعيد")) {
        return guarded("calendar_list_events", command) { calendarEvents() }
    }

    // الرسائل
    if (line.contains("الرسايل") || line.contains("الرسائل") || line.contains("اخر الرسايل") || line.contains("آخر الرسائل") || line.contains("اقرا الرسايل")) {
        return guarded("sms_list", command) { smsList() }
    }

    // سجل المكالمات
    if (line.contains("سجل المكالمات") || line.contains("اخر المكالمات") || line.contains("آخر المكالمات") || line.contains("المكالمات الاخيره")) {
        return guarded("call_log_list", command) { callLogList() }
    }

    // جهة اتصال جديدة
    if (line.contains("جهة اتصال جديدة") || line.contains("جهه اتصال") || line.contains("ضيف جهة") || line.contains("احفظ رقم") || line.contains("ضيفي رقم")) {
        return guarded("contacts_create", command) { contactDraft() }
    }

    return null
}
