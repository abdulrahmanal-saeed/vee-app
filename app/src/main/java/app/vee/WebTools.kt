package app.vee

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * أدوات الويب والبريد — الموجة 8.
 * بحث/جلب ويب بتسليم للمتصفح (ببلاش وآمن)، وبريد بمسودة عبر Intent.
 */

private fun Context.fail(msg: String) = Reply(msg, Mood.Confused)

private fun Context.webSearch(query: String): Reply {
    if (query.isBlank()) return fail(tr("قولي تدوّر على إيه", "Tell me what to search for"))
    return try {
        val uri = Uri.parse("https://duckduckgo.com/?q=" + Uri.encode(query.trim()))
        startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Reply(tr("فتحت البحث عن «$query»", "Opened search for \"$query\""), Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مفيش متصفح متاح", "No browser available"))
    }
}

private fun Context.webFetch(url: String): Reply {
    if (url.isBlank()) return fail(tr("قولي الرابط", "Tell me the link"))
    return try {
        val normalized = if (url.startsWith("http")) url else "https://" + url
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Reply(tr("فتحت الصفحة", "Opened the page"), Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مفيش متصفح متاح", "No browser available"))
    }
}

private fun Context.shoppingCompare(query: String): Reply {
    return webSearch(query + tr(" سعر", " price"))
}

private fun Context.emailDraft(): Reply {
    return try {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
        Reply(tr("فتحت البريد لمسودة جديدة، اكتبها بنفسك", "Opened email for a new draft, write it yourself"), Mood.Wink)
    } catch (_: Exception) {
        fail(tr("مفيش تطبيق بريد متاح", "No email app available"))
    }
}

fun Context.webTool(command: String): Reply? {
    if (!TaskClock.unlocked(this) || PlanRunner.isActive() || Handoff.current != null) return null
    val line = Spoken.normalized(Spoken.commandText(command))
    if (line.isBlank()) return null

    // بريد
    if (line.contains("ابعت ايميل") || line.contains("ابعت بريد") || line.contains("اكتب ايميل") || line.contains("ايميل جديد") || line.contains("بريد جديد")) {
        return guarded("mail_send", command) { emailDraft() }
    }

    // مقارنة أسعار
    val compare = Regex("""^(?:قارن اسعار|قارن أسعار|قارني اسعار)(?: +|)(.+)$""").find(line)
    if (compare != null) return guarded("shopping_compare", command) { shoppingCompare(compare.groupValues[1].trim()) }

    // بحث ويب
    val search = Regex("""^(?:دوّر على|دور على|ابحث عن|ابحثي عن|دورلي على|دوّرلي على)(?: +|)(.+)$""").find(line)
    if (search != null) return guarded("web_search", command) { webSearch(search.groupValues[1].trim()) }

    // جلب صفحة
    val fetch = Regex("""^(?:افتح صفحة|افتح الصفحة|افتح الموقع|افتحي الموقع|افتح لينك)(?: +|)(.+)$""").find(line)
    if (fetch != null) return guarded("web_fetch", command) { webFetch(fetch.groupValues[1].trim()) }

    return null
}
