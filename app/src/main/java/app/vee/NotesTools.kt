package app.vee

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * أدوات المذكرات والإشعارات — الموجة 7.
 * مذكرات منظمة محلية (إنشاء/عرض/بحث/إتمام/حذف) + ملخص إشعارات حديثة.
 */

private fun Context.fail(msg: String) = Reply(msg, Mood.Confused)

/** سجل محدود للإشعارات الحديثة (بتكتبه Alerts). */
object NotificationLog {
    private val recent = ArrayDeque<Pair<String, String>>() // (title, text)
    private const val MAX = 12

    @Synchronized
    fun add(title: String, text: String) {
        val t = title.trim().take(60)
        val b = text.trim().take(80)
        if (t.isBlank() && b.isBlank()) return
        if (recent.size >= MAX) recent.removeFirst()
        recent.addLast(t to b)
        unread=(unread+1).coerceAtMost(MAX)
    }

    @Synchronized
    fun snapshot(): List<Pair<String, String>> = recent.toList()

    @Synchronized
    fun clear() { recent.clear(); unread=0 }
    private var unread=0
    @Synchronized fun review():Int=unread.also { unread=0 }
    @Synchronized fun pending()=recent.takeLast(unread)
}

object MemoStore {
    private const val KEY = "memos"

    data class Memo(val id: String, val text: String, val done: Boolean, val created: Long)

    private fun read(ctx: Context): List<Memo> = runCatching {
        val arr = JSONArray(ctx.prefs.getString(KEY, "[]"))
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            Memo(o.optString("id"), o.optString("text"), o.optBoolean("done"), o.optLong("created"))
        }
    }.getOrDefault(emptyList())

    private fun write(ctx: Context, memos: List<Memo>) {
        val arr = JSONArray()
        for (m in memos) arr.put(JSONObject().put("id", m.id).put("text", m.text).put("done", m.done).put("created", m.created))
        ctx.prefs.edit().putString(KEY, arr.toString()).apply()
    }

    fun list(ctx: Context): List<Memo> = read(ctx)
    fun active(ctx: Context): List<Memo> = read(ctx).filter { !it.done }

    fun add(ctx: Context, text: String): Memo {
        val m = Memo(java.util.UUID.randomUUID().toString(), text, false, System.currentTimeMillis())
        write(ctx, read(ctx) + m)
        return m
    }

    fun markDone(ctx: Context, query: String): Boolean {
        val memos = read(ctx)
        val target = memos.singleOrNull { it.text.contains(query, ignoreCase = true) && !it.done } ?: return false
        write(ctx, memos.map { if (it.id == target.id) it.copy(done = true) else it })
        return true
    }

    fun delete(ctx: Context, query: String): Boolean {
        val memos = read(ctx)
        val target = memos.singleOrNull { it.text.contains(query, ignoreCase = true) } ?: return false
        write(ctx, memos.filter { it.id != target.id })
        return true
    }

    fun search(ctx: Context, q: String): List<Memo> =
        read(ctx).filter { it.text.contains(q, ignoreCase = true) }
}

private fun Context.memoCreate(text: String): Reply {
    if (text.isBlank()) return fail(tr("قولي محتوى المذكرة", "Tell me the memo content"))
    MemoStore.add(this, text.trim().take(200))
    return Reply(tr("حفظت المذكرة", "Saved the memo"), Mood.Delight)
}

private fun Context.memoList(): Reply {
    val memos = MemoStore.active(this)
    if (memos.isEmpty()) return Reply(tr("مفيش مذكرات مفتوحة", "No open memos"), Mood.Speaking)
    val rows = memos.take(8).mapIndexed { i, m -> "${i + 1}. ${m.text.take(50)}" }
    return Reply(tr("المذكرات المفتوحة: ", "Open memos: ") + rows.joinToString(" • "), Mood.Speaking)
}

private fun Context.memoDone(query: String): Reply {
    return if (MemoStore.markDone(this, query)) Reply(tr("علّمت المذكرة كاملة", "Marked the memo done"), Mood.Wink)
    else fail(tr("مش لاقية مذكرة باسم «$query»", "I can't find a memo matching \"$query\""))
}

private fun Context.memoDelete(query: String): Reply {
    return if (MemoStore.delete(this, query)) Reply(tr("مسحت المذكرة", "Deleted the memo"), Mood.Wink)
    else fail(tr("مش لاقية مذكرة باسم «$query»", "I can't find a memo matching \"$query\""))
}

private fun Context.sysInfo(): Reply {
    if(!TaskClock.access(this))return fail("راجع إذن قراءة الإشعارات")
    val items = NotificationLog.pending()
    if (items.isEmpty()) return Reply(tr("مفيش إشعارات حديثة مسجلة", "No recent notifications logged"), Mood.Speaking)
    val rows = items.takeLast(8).reversed().mapIndexed { i, (t, b) ->
        val label = if (t.isNotBlank() && b.isNotBlank()) "$t: $b" else t.ifBlank { b }
        "${i + 1}. $label"
    }
    return Reply(tr("آخر الإشعارات: ", "Recent notifications: ") + rows.joinToString(" • "), Mood.Speaking)
}

fun Context.notesTool(command: String): Reply? {
    if (!TaskClock.unlocked(this) || PlanRunner.isActive() || Handoff.current != null) return null
    val line = Spoken.normalized(Spoken.commandText(command))
    if (line.isBlank()) return null

    // المذكرات
    val findMemo=Regex("""^(?:دوري في المذكرات عن|ابحثي في المذكرات عن) (.{2,80})$""").matchEntire(line)
    if(findMemo!=null)return guarded("memo_search",command){
        val hits=MemoStore.list(this).filter { Spoken.normalized(it.text).contains(findMemo.groupValues[1]) }
        Reply(hits.take(10).joinToString("\n"){ it.text.take(160) }.ifBlank { "مفيش مذكرات مطابقة" },Mood.Wink)
    }
    val memoAdd = Regex("""^(?:اكتب مذكره|اكتب مذكرة|احفظ مذكره|احفظ مذكرة|سجلي مذكره|سجلي مذكرة|مذكره جديده|مذكرة جديدة)(?: +|: +|)(.+)$""").find(line)
    if (memoAdd != null) return guarded("memo_create", command) { memoCreate(memoAdd.groupValues[1].trim()) }

    val memoDone = Regex("""^(?:خلص المذكره|خلص المذكرة|علم المذكره كامله|علم المذكرة كاملة|اكتملي المذكره)(?: +|)(.+)$""").find(line)
    if (memoDone != null) return guarded("memo_mark_done", command) { memoDone(memoDone.groupValues[1].trim()) }

    val memoDel = Regex("""^(?:امسح المذكره|امسح المذكرة|احذف المذكره|احذف المذكرة)(?: +|)(.+)$""").find(line)
    if (memoDel != null) return guarded("memo_delete", command) { memoDelete(memoDel.groupValues[1].trim()) }

    if (line in setOf("المذكرات", "المذكرات المفتوحه", "المذكرات المفتوحة", "عرض المذكرات", "اقرا المذكرات", "اعرض المذكرات")) {
        return guarded("memo_list", command) { memoList() }
    }

    // الإشعارات
    if (line.contains("اخر الاشعارات") || line.contains("آخر الإشعارات") || line.contains("ملخص الاشعارات") || line.contains("ملخص الإشعارات") || line.contains("الاشعارات المهمه") || line.contains("الاشعارات المهمة") || line.contains("ايه الاشعارات")) {
        return guarded("sysinfo_query", command) { sysInfo() }
    }

    return null
}
