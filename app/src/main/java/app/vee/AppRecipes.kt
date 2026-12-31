package app.vee

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.view.KeyEvent
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

sealed interface RecipeSpec {
    data class DeepLink(
        val uri: String,
        val pkg: String? = null,
        val fallbackToUi: Boolean = true
    ) : RecipeSpec
    data class LaunchPackage(val pkg: String) : RecipeSpec
    data class Alarm(val hour: Int, val minute: Int, val label: String = "") : RecipeSpec
    data class CalendarInsert(val title: String, val beginMs: Long? = null, val endMs: Long? = null, val zoneId: String = "") : RecipeSpec
    data class EmailDraft(val address: String, val subject: String = "", val body: String = "") : RecipeSpec
    data class DialPrepare(val phone: String) : RecipeSpec
    data class NoteSave(val text: String) : RecipeSpec
    data class MediaControl(val command: String) : RecipeSpec
    data object TimeRead : RecipeSpec
    data class FallbackUi(val reason: String) : RecipeSpec
}

sealed interface RecipeOutcome {
    data class Launched(val pkg: String = "", val needsUiFollowup: Boolean = false) : RecipeOutcome
    data class Completed(val message: String) : RecipeOutcome
    data class FallbackToUi(val reason: String) : RecipeOutcome
    data class Failed(val reason: String) : RecipeOutcome
}

object AppRecipes {
    const val WHATSAPP = "com.whatsapp"
    const val WHATSAPP_BUSINESS = "com.whatsapp.w4b"
    const val NETFLIX = "com.netflix.mediaclient"
    const val YOUTUBE = "com.google.android.youtube"
    const val SPOTIFY = "com.spotify.music"
    const val MAPS = "com.google.android.apps.maps"
    const val CHROME = "com.android.chrome"

    private val allowedSchemes = Regex("""^(?:https?://|geo:|market://|whatsapp://|netflix://|spotify://|youtube://)""", RegexOption.IGNORE_CASE)

    fun encode(value: String): String =
        URLEncoder.encode(value.trim(), "UTF-8").replace("+", "%20")

    fun build(
        step: PlanStep,
        resolvedPkg: String,
        localPhone: String? = null,
        localEmail: String? = null,
        zone: ZoneId = ZoneId.systemDefault(),
        now: Instant = Instant.now()
    ): RecipeSpec {
        val pkg = resolvedPkg.ifBlank { step.appHint }
        if (pkg.isNotEmpty() && PlanSchema.isBlockedPackage(pkg)) {
            return RecipeSpec.FallbackUi("blocked_package")
        }
        val params = step.params
        fun str(vararg keys: String): String =
            keys.firstNotNullOfOrNull { (params[it] as? String)?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()

        return when (step.op) {
            PlanOp.APP_OPEN -> {
                if (pkg.isNotEmpty()) RecipeSpec.LaunchPackage(pkg)
                else RecipeSpec.FallbackUi("missing_package")
            }
            PlanOp.OPEN_DEEPLINK -> {
                val url = str("url", "uri")
                if (url.isNotEmpty() && allowedSchemes.containsMatchIn(url)) {
                    RecipeSpec.DeepLink(url, pkg.takeIf(String::isNotEmpty), fallbackToUi = true)
                } else {
                    RecipeSpec.FallbackUi("invalid_deeplink")
                }
            }
            PlanOp.UI_SEARCH, PlanOp.UI_FIND_AND_ACT -> {
                val query = str("query", "q", "text", "target")
                if (query.isEmpty()) return RecipeSpec.FallbackUi("missing_query")
                val link = searchUrlFor(pkg, query)
                if (link != null) {
                    val needsUi = step.op == PlanOp.UI_FIND_AND_ACT
                    RecipeSpec.DeepLink(link, pkg.takeIf(String::isNotEmpty), fallbackToUi = needsUi)
                } else {
                    RecipeSpec.FallbackUi("no_search_recipe")
                }
            }
            PlanOp.CHAT_PREPARE -> {
                val targetPkg = pkg.takeIf { it == WHATSAPP || it == WHATSAPP_BUSINESS } ?: WHATSAPP
                val intl = localPhone?.let { Actions.international(it) }
                val message = str("message", "text", "body")
                if (intl == null) return RecipeSpec.FallbackUi("missing_local_phone")
                val uri = if (message.isNotEmpty()) {
                    "whatsapp://send?phone=$intl&text=${encode(message)}"
                } else {
                    "whatsapp://send?phone=$intl"
                }
                RecipeSpec.DeepLink(uri, targetPkg, fallbackToUi = true)
            }
            PlanOp.CHAT_SEND -> RecipeSpec.FallbackUi("requires_ui_send_verification")
            PlanOp.EMAIL_DRAFT -> {
                val address = localEmail?.trim().takeUnless { it.isNullOrEmpty() } ?: str("to", "email")
                val subject = str("subject", "title")
                val body = str("body", "message", "text")
                if (address.isEmpty()) RecipeSpec.FallbackUi("missing_email")
                else RecipeSpec.EmailDraft(address, subject, body)
            }
            PlanOp.DIAL_PREPARE -> {
                val phone = localPhone?.let { Actions.number(it) } ?: Actions.number(str("phone", "number"))
                if (phone == null) RecipeSpec.FallbackUi("missing_local_phone")
                else RecipeSpec.DialPrepare(phone)
            }
            PlanOp.ALARM_SET -> {
                val rawHour = (params["hour"] as? Number)?.toInt()
                val rawMin = (params["minute"] as? Number)?.toInt() ?: 0
                val timeStr = str("time")
                val parsedTime = if (rawHour == null && timeStr.isNotEmpty()) {
                    runCatching { LocalTime.parse(timeStr.padStart(5, '0')) }.getOrNull()
                } else null
                val hour = rawHour ?: parsedTime?.hour
                val minute = if (rawHour != null) rawMin else (parsedTime?.minute ?: 0)
                if (hour == null || hour !in 0..23 || minute !in 0..59) {
                    RecipeSpec.FallbackUi("invalid_alarm_time")
                } else {
                    RecipeSpec.Alarm(hour, minute, str("label", "title"))
                }
            }
            PlanOp.REMINDER_CREATE -> {
                val title = str("title", "text", "label", "message")
                if (title.isEmpty()) RecipeSpec.FallbackUi("missing_title")
                else RecipeSpec.NoteSave(title)
            }
            PlanOp.CALENDAR_INSERT -> {
                val title = str("title", "label").ifBlank { "موعد" }
                val day = str("date", "day")
                val time = str("time")
                val start = if (day.isNotEmpty() && time.isNotEmpty()) {
                    Actions.event(day, time, zone, now)
                } else null
                RecipeSpec.CalendarInsert(
                    title = title,
                    beginMs = start?.toInstant()?.toEpochMilli(),
                    endMs = start?.plusHours(1)?.toInstant()?.toEpochMilli(),
                    zoneId = zone.id
                )
            }
            PlanOp.NOTE_SAVE -> {
                val text = str("text", "body", "content", "note", "title")
                if (text.isEmpty()) RecipeSpec.FallbackUi("missing_note")
                else RecipeSpec.NoteSave(text)
            }
            PlanOp.TIME_READ -> RecipeSpec.TimeRead
            PlanOp.MAP_OPEN -> {
                val query = str("query", "place", "address", "destination", "target")
                if (query.isEmpty()) RecipeSpec.LaunchPackage(MAPS)
                else RecipeSpec.DeepLink("geo:0,0?q=${encode(query)}", MAPS, fallbackToUi = true)
            }
            PlanOp.MEDIA_CONTROL -> {
                val cmd = str("action", "command").lowercase().ifBlank { "toggle" }
                RecipeSpec.MediaControl(cmd)
            }
            PlanOp.UI_TAP_NAV,
            PlanOp.UI_SCROLL,
            PlanOp.UI_BACK,
            PlanOp.UI_HOME,
            PlanOp.WAIT_FOR,
            PlanOp.UI_TYPE_TEXT,
            PlanOp.UI_TAP_SUBMIT -> RecipeSpec.FallbackUi("ui_native_op")
        }
    }

    fun searchUrlFor(pkg: String, query: String): String? {
        val enc = encode(query)
        return when (pkg) {
            NETFLIX -> "https://www.netflix.com/search?q=$enc"
            YOUTUBE -> "https://www.youtube.com/results?search_query=$enc"
            SPOTIFY -> "spotify://search/$enc"
            MAPS -> "geo:0,0?q=$enc"
            CHROME -> "https://www.google.com/search?q=$enc"
            else -> null
        }
    }

    fun execute(context: Context, spec: RecipeSpec): RecipeOutcome {
        return try {
            when (spec) {
                is RecipeSpec.FallbackUi -> RecipeOutcome.FallbackToUi(spec.reason)
                is RecipeSpec.LaunchPackage -> {
                    if (PlanSchema.isBlockedPackage(spec.pkg)) return RecipeOutcome.Failed("blocked_package")
                    val intent = context.packageManager.getLaunchIntentForPackage(spec.pkg)
                        ?: return RecipeOutcome.FallbackToUi("launch_intent_missing")
                    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    RecipeOutcome.Launched(spec.pkg, needsUiFollowup = false)
                }
                is RecipeSpec.DeepLink -> {
                    if (spec.pkg != null && PlanSchema.isBlockedPackage(spec.pkg)) {
                        return RecipeOutcome.Failed("blocked_package")
                    }
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(spec.uri))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (!spec.pkg.isNullOrBlank()) intent.setPackage(spec.pkg)
                    try {
                        context.startActivity(intent)
                        RecipeOutcome.Launched(spec.pkg.orEmpty(), needsUiFollowup = spec.fallbackToUi)
                    } catch (_: ActivityNotFoundException) {
                        if (!spec.pkg.isNullOrBlank()) {
                            // Try generic deep link without strict package constraint once
                            val generic = Intent(Intent.ACTION_VIEW, Uri.parse(spec.uri))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            try {
                                context.startActivity(generic)
                                RecipeOutcome.Launched(spec.pkg, needsUiFollowup = spec.fallbackToUi)
                            } catch (_: ActivityNotFoundException) {
                                RecipeOutcome.FallbackToUi("deeplink_unavailable")
                            }
                        } else {
                            RecipeOutcome.FallbackToUi("deeplink_unavailable")
                        }
                    }
                }
                is RecipeSpec.Alarm -> {
                    val intent = Intent(AlarmClock.ACTION_SET_ALARM)
                        .putExtra(AlarmClock.EXTRA_HOUR, spec.hour)
                        .putExtra(AlarmClock.EXTRA_MINUTES, spec.minute)
                        .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (spec.label.isNotEmpty()) intent.putExtra(AlarmClock.EXTRA_MESSAGE, spec.label)
                    context.startActivity(intent)
                    RecipeOutcome.Completed("طلبت ضبط المنبه ${spec.hour}:${spec.minute.toString().padStart(2, '0')}")
                }
                is RecipeSpec.CalendarInsert -> {
                    val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                        .putExtra(CalendarContract.Events.TITLE, spec.title)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (spec.beginMs != null) intent.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, spec.beginMs)
                    if (spec.endMs != null) intent.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, spec.endMs)
                    if (spec.zoneId.isNotEmpty()) intent.putExtra(CalendarContract.Events.EVENT_TIMEZONE, spec.zoneId)
                    context.startActivity(intent)
                    RecipeOutcome.Completed("فتحت التقويم لإضافة الموعد")
                }
                is RecipeSpec.EmailDraft -> {
                    val uri = Uri.parse(
                        "mailto:${Uri.encode(spec.address, "@")}?subject=${Uri.encode(spec.subject)}&body=${Uri.encode(spec.body)}"
                    )
                    val intent = Intent(Intent.ACTION_SENDTO, uri)
                        .putExtra(Intent.EXTRA_TEXT, spec.body)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    RecipeOutcome.Completed("جهزت مسودة الإيميل")
                }
                is RecipeSpec.DialPrepare -> {
                    val intent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", spec.phone, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    RecipeOutcome.Completed("فتحت الاتصال بالرقم المطلوب")
                }
                is RecipeSpec.NoteSave -> {
                    val existing = context.prefs.getString("notes", "").orEmpty()
                    val entry = "${LocalDate.now()} • ${spec.text}"
                    val updated = if (existing.isBlank()) entry else "$entry\n$existing"
                    context.prefs.edit().putString("notes", updated.take(20_000)).apply()
                    RecipeOutcome.Completed("حفظت الملاحظة على الجهاز")
                }
                is RecipeSpec.TimeRead -> {
                    val now = LocalTime.now()
                    RecipeOutcome.Completed("الساعة دلوقتي ${now.hour}:${now.minute.toString().padStart(2, '0')}")
                }
                is RecipeSpec.MediaControl -> {
                    val code = when (spec.command) {
                        "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
                        "pause", "stop" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                        "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                        "previous", "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                        else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                    }
                    val am = context.getSystemService(android.media.AudioManager::class.java)
                    am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                    am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
                    RecipeOutcome.Completed("نفذت أمر الميديا")
                }
            }
        } catch (_: ActivityNotFoundException) {
            RecipeOutcome.FallbackToUi("activity_not_found")
        } catch (_: SecurityException) {
            RecipeOutcome.Failed("security_exception")
        } catch (_: Exception) {
            RecipeOutcome.FallbackToUi("recipe_error")
        }
    }
}
