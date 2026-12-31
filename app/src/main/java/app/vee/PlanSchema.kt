package app.vee

import org.json.JSONArray
import org.json.JSONObject

enum class PlanRisk { SAFE, SENSITIVE, BLOCKED }

enum class PlanOp(val risk: PlanRisk) {
    OPEN_APP(PlanRisk.SAFE),
    DEEP_LINK(PlanRisk.SAFE),
    SEARCH_IN_APP(PlanRisk.SAFE),
    PLAY_MEDIA(PlanRisk.SAFE),
    CREATE_NOTE(PlanRisk.SAFE),
    OPEN_MAP(PlanRisk.SAFE),
    ASK_USER(PlanRisk.SAFE),
    DRAFT_MESSAGE(PlanRisk.SENSITIVE),
    DRAFT_EMAIL(PlanRisk.SENSITIVE),
    DIAL_CONTACT(PlanRisk.SENSITIVE),
    CREATE_ALARM(PlanRisk.SENSITIVE),
    CREATE_EVENT(PlanRisk.SENSITIVE),
    OPEN_RIDE(PlanRisk.SENSITIVE);

    val requiresLocalContact: Boolean
        get() = this == DRAFT_MESSAGE || this == DRAFT_EMAIL || this == DIAL_CONTACT
}

data class AppHint(val label: String, val pkg: String, val aliases: List<String> = emptyList())

data class PlanStep(
    val id: String,
    val op: PlanOp,
    val app: String = "",
    val label: String = "",
    val target: String = "",
    val value: String = "",
    val risk: PlanRisk = op.risk
)

data class StructuredPlan(
    val schema: String,
    val intent: String,
    val risk: PlanRisk,
    val needsLocalContact: Boolean,
    val reply: String,
    val steps: List<PlanStep>
)

data class PlanContext(val text: String, val apps: List<AppHint>, val unlocked: Boolean)

sealed interface PlanValidation {
    data class Valid(val plan: StructuredPlan) : PlanValidation
    data class Invalid(val reason: String) : PlanValidation
}

object PlanSchema {
    const val VERSION = "vee.plan/v1"
    const val MAX_STEPS = 6
    const val MAX_APPS = 60

    private val packageRx = Regex("""^[a-zA-Z0-9._-]{3,120}$""")
    private val stepIdRx = Regex("""^[a-zA-Z0-9_-]{1,16}$""")
    private val allowedLinkRx = Regex("""^(?:https?://|geo:|market://|whatsapp://|netflix://|spotify://|youtube://)""", RegexOption.IGNORE_CASE)
    private val phoneRx = Regex("""(?:^|[^\p{Nd}])(?!\d{4}-\d{2}-\d{2}(?:[^\p{Nd}]|$))(?:\+?\p{Nd}[\p{Nd}\s\-()]{6,16}\p{Nd}|01[0125]\p{Nd}{8})(?=$|[^\p{Nd}])""")
    private val emailRx = Regex("""[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}""", RegexOption.IGNORE_CASE)

    fun hasSensitiveData(text: String): Boolean {
        val digits = Normalizer.digits(text)
        return CloudPlan.containsSecret(text) ||
            CloudPlan.hasBidi(text) ||
            VisionText.sensitive(text) ||
            phoneRx.containsMatchIn(digits) ||
            emailRx.containsMatchIn(text)
    }

    fun sanitizeApps(installed: List<Installed>, book: MemoryBook, scope: String = "*"): List<AppHint> {
        val seen = mutableSetOf<String>()
        val result = mutableListOf<AppHint>()
        for (app in installed) {
            if (result.size >= MAX_APPS) break
            val pkg = app.pkg.trim()
            if (pkg.isEmpty() || pkg in book.excluded || MemoryBook.isProtected(pkg) || !packageRx.matches(pkg) || !seen.add(pkg)) {
                continue
            }
            val label = app.label.trim().take(64)
            if (label.isEmpty() || hasSensitiveData(label)) continue
            val aliases = book.items
                .asSequence()
                .filter { it.type == MemoryType.ALIAS && it.value == pkg && (scope == "*" || it.scope == scope || it.scope == "*") }
                .map { it.key.trim().take(40) }
                .filter { it.isNotEmpty() && !hasSensitiveData(it) }
                .distinct()
                .take(5)
                .toList()
            result.add(AppHint(label, pkg, aliases))
        }
        return result
    }

    fun buildContext(
        text: String,
        installed: List<Installed>,
        book: MemoryBook,
        unlocked: Boolean,
        scope: String = "*"
    ): PlanContext? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.toByteArray().size > 4000 || hasSensitiveData(trimmed)) return null
        return PlanContext(trimmed, sanitizeApps(installed, book, scope), unlocked)
    }

    fun toJson(context: PlanContext, id: String, tier: Tier, fast: Boolean = false): JSONObject {
        val appsJson = JSONArray()
        for (a in context.apps) {
            val row = JSONObject().put("label", a.label).put("pkg", a.pkg)
            if (a.aliases.isNotEmpty()) row.put("aliases", JSONArray(a.aliases))
            appsJson.put(row)
        }
        return JSONObject()
            .put("id", id)
            .put("consent", true)
            .put("tier", tier.name.lowercase())
            .put("fast", fast)
            .put("text", context.text)
            .put("unlocked", context.unlocked)
            .put("apps", appsJson)
    }

    fun parse(
        rawJson: String,
        allowedPackages: Set<String> = emptySet(),
        excludedPackages: Set<String> = emptySet()
    ): PlanValidation {
        if (rawJson.isBlank() || rawJson.toByteArray().size > 16000) return PlanValidation.Invalid("invalid_plan")
        val obj = runCatching { JSONObject(rawJson.trim()) }.getOrNull()
            ?: return PlanValidation.Invalid("malformed_json")
        if (obj.optString("schema") != VERSION) return PlanValidation.Invalid("invalid_schema")
        val rawSteps = obj.optJSONArray("steps") ?: return PlanValidation.Invalid("invalid_steps")
        if (rawSteps.length() !in 1..MAX_STEPS) return PlanValidation.Invalid("invalid_steps")

        val intent = obj.optString("intent").trim()
        val reply = obj.optString("reply").trim()
        if (intent.length > 120 || reply.length > 240 || hasSensitiveData(intent) || hasSensitiveData(reply)) {
            return PlanValidation.Invalid("unsafe_text")
        }

        val steps = mutableListOf<PlanStep>()
        var needsLocalContact = obj.optBoolean("needsLocalContact", false)
        var overallRisk = PlanRisk.SAFE

        for (i in 0 until rawSteps.length()) {
            val s = rawSteps.optJSONObject(i) ?: return PlanValidation.Invalid("invalid_step")
            val opName = s.optString("op").trim()
            val op = PlanOp.entries.firstOrNull { it.name == opName }
                ?: return PlanValidation.Invalid("disallowed_op")
            val rawRisk = s.optString("risk").trim().uppercase()
            if (rawRisk == "BLOCKED") return PlanValidation.Invalid("blocked_step")

            val rawId = s.optString("id").trim()
            val id = if (stepIdRx.matches(rawId)) rawId else "s${i + 1}"
            val app = s.optString("app").trim()
            val label = s.optString("label").trim()
            val target = s.optString("target").trim()
            val value = s.optString("value").trim()

            if (app.length > 120 || label.length > 64 || target.length > 200 || value.length > 400) {
                return PlanValidation.Invalid("invalid_field")
            }
            if (app.isNotEmpty()) {
                if (!packageRx.matches(app) || MemoryBook.isProtected(app) || app in excludedPackages) {
                    return PlanValidation.Invalid("protected_package")
                }
                if (allowedPackages.isNotEmpty() && app !in allowedPackages) {
                    return PlanValidation.Invalid("unknown_package")
                }
            }
            if (hasSensitiveData(label) || hasSensitiveData(target) || hasSensitiveData(value)) {
                return PlanValidation.Invalid("sensitive_field")
            }
            if (op == PlanOp.DEEP_LINK && (value.isEmpty() || !allowedLinkRx.containsMatchIn(value))) {
                return PlanValidation.Invalid("invalid_deep_link")
            }
            val risk = if (op.risk == PlanRisk.SENSITIVE || rawRisk == "SENSITIVE") PlanRisk.SENSITIVE else PlanRisk.SAFE
            if (risk == PlanRisk.SENSITIVE) overallRisk = PlanRisk.SENSITIVE
            if (op.requiresLocalContact) needsLocalContact = true
            steps.add(PlanStep(id, op, app, label, target, value, risk))
        }

        return PlanValidation.Valid(
            StructuredPlan(VERSION, intent, overallRisk, needsLocalContact, reply, steps)
        )
    }
}
