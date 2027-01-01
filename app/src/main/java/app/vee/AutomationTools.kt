package app.vee

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * أدوات الأتمتة — الموجة 8.
 * حفظ/عرض/حذف تسلسلات أتمتة واختصارات محلية.
 */

private fun Context.fail(msg: String) = Reply(msg, Mood.Confused)

data class Automation(val id: String, val name: String, val body: String, val kind: String)

object AutomationStore {
    private const val KEY = "automations"

    data class Item(val id: String, val name: String, val body: String, val kind: String)

    private fun read(ctx: Context): List<Item> = runCatching {
        val arr = JSONArray(ctx.prefs.getString(KEY, "[]"))
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            Item(o.optString("id"), o.optString("name"), o.optString("body"), o.optString("kind"))
        }
    }.getOrDefault(emptyList())

    private fun write(ctx: Context, items: List<Item>) {
        val arr = JSONArray()
        for (it in items) arr.put(JSONObject().put("id", it.id).put("name", it.name).put("body", it.body).put("kind", it.kind))
        ctx.prefs.edit().putString(KEY, arr.toString()).apply()
    }

    fun list(ctx: Context): List<Item> = read(ctx)

    fun add(ctx: Context, name: String, body: String, kind: String): Item {
        val item = Item(java.util.UUID.randomUUID().toString(), name.take(60), body.take(300), kind)
        write(ctx, read(ctx) + item)
        return item
    }

    fun delete(ctx: Context, query: String): Boolean {
        val items = read(ctx)
        val target = items.singleOrNull { it.name.contains(query, ignoreCase = true) || it.body.contains(query, ignoreCase = true) } ?: return false
        write(ctx, items.filter { it.id != target.id })
        return true
    }
}

private fun Context.automationSave(name: String, body: String, kind: String): Reply {
    if (body.isBlank()) return fail(tr("قولي محتوى الأتمتة", "Tell me the automation content"))
    val label = name.ifBlank { body.take(20) }
    AutomationStore.add(this, label, body, kind)
    return Reply(tr("حفظت الأتمتة «$label»", "Saved automation \"$label\""), Mood.Delight)
}

private fun Context.automationList(kind: String?): Reply {
    val items = AutomationStore.list(this).let { if (kind == null) it else it.filter { a -> a.kind == kind } }
    if (items.isEmpty()) return Reply(tr("مفيش أتمتة محفوظة", "No saved automations"), Mood.Speaking)
    val rows = items.take(8).mapIndexed { i, a -> "${i + 1}. ${a.name.ifBlank { a.body.take(20) }}" }
    return Reply(tr("المحفوظ: ", "Saved: ") + rows.joinToString(" • "), Mood.Speaking)
}

private fun Context.automationDelete(query: String): Reply {
    return if (AutomationStore.delete(this, query)) Reply(tr("مسحت الأتمتة", "Deleted the automation"), Mood.Wink)
    else fail(tr("مش لاقية أتمتة باسم «$query»", "I can't find an automation matching \"$query\""))
}

fun Context.automationTool(command: String): Reply? {
    if (!TaskClock.unlocked(this) || PlanRunner.isActive() || Handoff.current != null) return null
    val line = Spoken.normalized(Spoken.commandText(command))
    if (line.isBlank()) return null

    // حفظ أتمتة/اختصار: "احفظ أتمتة: <body>" أو "اختصار <name>: <body>"
    val save = Regex("""^(?:احفظ اتمته|احفظ أتمتة|حفظ اتمته|حفظ أتمتة|احفظ اختصار|حفظ اختصار)(?: +|: +|)(.+)$""").find(line)
    if (save != null) return guarded("workflow_save", command) { automationSave("", save.groupValues[1].trim(), "workflow") }

    // عرض
    if (line in setOf("الاتمته", "الأتمتة", "عرض الاتمته", "عرض الأتمتة", "اعرض الاتمته", "الاختصارات", "عرض الاختصارات")) {
        return guarded("workflow_list", command) { automationList(null) }
    }

    // حذف
    val del = Regex("""^(?:امسح الاتمته|امسح الأتمتة|احذف الاتمته|احذف الأتمتة|امسح اختصار|احذف اختصار)(?: +|)(.+)$""").find(line)
    if (del != null) return guarded("workflow_delete", command) { automationDelete(del.groupValues[1].trim()) }

    return null
}
