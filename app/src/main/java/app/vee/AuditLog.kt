package app.vee

import org.json.JSONObject

/**
 * Strict structured audit log formatter for Stage 4 privacy guarantees.
 * Every persisted entry contains ONLY { op, pkg, result, duration_ms }.
 * Message bodies, contact names, phone numbers, emails, screen text, and step params are never recorded.
 */
object AuditLog {
    private val safeTokenRx = Regex("""^[a-zA-Z0-9_.:-]{1,40}$""")
    private val safePkgRx = Regex("""^[a-zA-Z0-9._-]{3,120}$""")
    private val phoneRx = Regex("""(?:\+?\d[\d\s\-()]{6,16}\d|01[0125]\d{8})""")
    private val emailRx = Regex("""[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}""", RegexOption.IGNORE_CASE)

    private val legacyOpMap = mapOf(
        "فتح تطبيق" to "app_open",
        "ملاحظة" to "note_save",
        "خريطة" to "map_open",
        "منبّه" to "alarm_set",
        "PDF" to "pdf_open",
        "واتساب" to "chat_prepare",
        "رسالة" to "chat_prepare",
        "إرسال رسالة" to "chat_send",
        "اتصال" to "dial_prepare",
        "مكالمة" to "dial_prepare",
        "بريد" to "email_draft",
        "إيميل" to "email_draft",
        "موعد" to "calendar_insert",
        "توصيلة" to "ride_open",
        "تطبيق" to "app_open"
    )

    private fun sanitizeToken(raw: String, fallback: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return fallback
        if (phoneRx.containsMatchIn(t) || emailRx.containsMatchIn(t)) return fallback
        if (safeTokenRx.matches(t)) return t
        return fallback
    }

    fun sanitizePkg(raw: String): String {
        val p = raw.trim()
        return if (safePkgRx.matches(p) && !phoneRx.containsMatchIn(p) && !emailRx.containsMatchIn(p)) p else ""
    }

    fun sanitizeOp(raw: String): String {
        val mapped = legacyOpMap[raw.trim()]
        if (mapped != null) return mapped
        return sanitizeToken(raw.lowercase(), "action")
    }

    fun sanitizeResult(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return "unknown"
        if (phoneRx.containsMatchIn(t) || emailRx.containsMatchIn(t)) return "redacted"
        val lower = t.lowercase()
        if (safeTokenRx.matches(lower)) return lower
        return when {
            "بانتظار" in t || "مراجعة" in t || "await" in lower -> "awaiting_approval"
            "مهلة" in t || "timeout" in lower -> "timeout"
            "اتلغ" in t || "لغيت" in t || "إلغاء" in t || "cancel" in lower || "وقف" in t -> "cancelled"
            "تعذ" in t || "رفض" in t || "فشل" in t || "مفيش" in t || "error" in lower || "fail" in lower -> "failed"
            "محظور" in t || "block" in lower -> "blocked"
            "اتحفظت" in t || "طلبت" in t || "تم" in t || "ok" == lower || "success" in lower -> "ok"
            else -> "event"
        }
    }

    fun formatEntry(op: String, pkg: String, result: String, durationMs: Long): String {
        val obj = JSONObject()
            .put("op", sanitizeOp(op))
            .put("pkg", sanitizePkg(pkg))
            .put("result", sanitizeResult(result))
            .put("duration_ms", durationMs.coerceAtLeast(0L))
        return obj.toString()
    }

    fun formatLegacy(kind: String, status: String): String =
        formatEntry(op = kind, pkg = "", result = status, durationMs = 0L)
}
