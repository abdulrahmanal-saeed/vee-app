package app.vee

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

enum class PlanRisk { SAFE, SENSITIVE, BLOCKED }

enum class PlanOp(val wire: String, val risk: PlanRisk) {
    // SAFE (13)
    APP_OPEN("app_open", PlanRisk.SAFE),
    OPEN_DEEPLINK("open_deeplink", PlanRisk.SAFE),
    UI_SEARCH("ui_search", PlanRisk.SAFE),
    UI_FIND_AND_ACT("ui_find_and_act", PlanRisk.SAFE),
    UI_TAP_NAV("ui_tap_nav", PlanRisk.SAFE),
    UI_SCROLL("ui_scroll", PlanRisk.SAFE),
    UI_BACK("ui_back", PlanRisk.SAFE),
    UI_HOME("ui_home", PlanRisk.SAFE),
    MEDIA_CONTROL("media_control", PlanRisk.SAFE),
    WAIT_FOR("wait_for", PlanRisk.SAFE),
    NOTE_SAVE("note_save", PlanRisk.SAFE),
    TIME_READ("time_read", PlanRisk.SAFE),
    MAP_OPEN("map_open", PlanRisk.SAFE),

    // SENSITIVE (9)
    CHAT_PREPARE("chat_prepare", PlanRisk.SENSITIVE),
    CHAT_SEND("chat_send", PlanRisk.SENSITIVE),
    EMAIL_DRAFT("email_draft", PlanRisk.SENSITIVE),
    DIAL_PREPARE("dial_prepare", PlanRisk.SENSITIVE),
    CALENDAR_INSERT("calendar_insert", PlanRisk.SENSITIVE),
    ALARM_SET("alarm_set", PlanRisk.SENSITIVE),
    REMINDER_CREATE("reminder_create", PlanRisk.SENSITIVE),
    UI_TYPE_TEXT("ui_type_text", PlanRisk.SENSITIVE),
    UI_TAP_SUBMIT("ui_tap_submit", PlanRisk.SENSITIVE);

    val requiresLocalContact: Boolean
        get() = this == CHAT_PREPARE || this == CHAT_SEND || this == EMAIL_DRAFT || this == DIAL_PREPARE

    companion object {
        fun fromWire(value: String): PlanOp? = entries.firstOrNull { it.wire == value }
    }
}

enum class OnFailPolicy(val wire: String) {
    PAUSE_ASK("pause_ask"),
    FALLBACK_UI("fallback_ui"),
    STOP_HANDOVER("stop_handover");

    companion object {
        fun fromWire(value: String): OnFailPolicy? = entries.firstOrNull { it.wire == value }
    }
}

enum class ExpectType(val wire: String) {
    PACKAGE_ANY("package_any"),
    COMPOSER_CLEARED("composer_cleared"),
    SCREEN_CHANGED("screen_changed"),
    NONE("none");

    companion object {
        fun fromWire(value: String): ExpectType? = entries.firstOrNull { it.wire == value }
    }
}

data class PlanExpect(val type: ExpectType, val packages: List<String> = emptyList())

data class AppHint(val label: String, val pkg: String, val aliases: List<String> = emptyList())

data class PlanStep(
    val id: String,
    val op: PlanOp,
    val appHint: String = "",
    val risk: PlanRisk = op.risk,
    val dependsOn: List<String> = emptyList(),
    val params: Map<String, Any> = emptyMap(),
    val expect: PlanExpect = PlanExpect(ExpectType.NONE),
    val onFail: OnFailPolicy = OnFailPolicy.PAUSE_ASK,
    val timeoutMs: Int = 10_000
)

data class StructuredPlan(
    val version: String,
    val planId: String,
    val summaryAr: String,
    val risk: PlanRisk,
    val requiresUnlock: Boolean,
    val steps: List<PlanStep>
)

data class PlanContext(val text: String, val apps: List<AppHint>, val unlocked: Boolean)

data class UiNode(
    val nodeId: String,
    val role: String = "",
    val text: String = "",
    val desc: String = "",
    val hint: String = "",
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val password: Boolean = false
)

data class UiSnapshot(
    val pkg: String,
    val screenHint: String = "",
    val nodes: List<UiNode>
)

data class PlanStepContext(
    val stepId: String,
    val op: PlanOp,
    val appHint: String,
    val goal: String,
    val snapshot: UiSnapshot
)

enum class StepActionType(val wire: String) {
    TAP("tap"),
    TYPE("type"),
    SCROLL("scroll"),
    BACK("back"),
    DONE("done"),
    ASK_USER("ask_user");

    companion object {
        fun fromWire(value: String): StepActionType? = entries.firstOrNull { it.wire == value }
    }
}

data class StepAction(
    val version: String,
    val action: StepActionType,
    val nodeId: String = "",
    val text: String = "",
    val direction: String = "",
    val reasonAr: String = ""
)

sealed interface PlanValidation {
    data class Valid(val plan: StructuredPlan) : PlanValidation
    data class Invalid(val reason: String) : PlanValidation
}

sealed interface StepActionValidation {
    data class Valid(val action: StepAction) : StepActionValidation
    data class Invalid(val reason: String) : StepActionValidation
}

object PlanSchema {
    const val VERSION = "vee.plan/v1"
    const val STEP_VERSION = "vee.step/v1"
    const val MAX_STEPS = 6
    const val MAX_APPS = 60
    const val MAX_UI_NODES = 40
    const val MIN_TIMEOUT_MS = 1000
    const val MAX_TIMEOUT_MS = 60_000

    private val scrollDirections = setOf("up", "down", "left", "right")
    private val forbiddenCoordKeys = setOf(
        "x", "y", "cx", "cy", "coord", "coords", "coordinates", "bounds",
        "left", "top", "right", "bottom", "width", "height", "point", "offset"
    )

    private val packageRx = Regex("""^[a-zA-Z0-9._-]{3,120}$""")
    private val planIdRx = Regex("""^[a-zA-Z0-9_-]{1,64}$""")
    private val stepIdRx = Regex("""^[a-zA-Z0-9_-]{1,16}$""")
    private val nodeIdRx = Regex("""^[a-zA-Z0-9_-]{1,32}$""")
    private val paramKeyRx = Regex("""^[a-zA-Z0-9_]{1,32}$""")
    private val allowedLinkRx = Regex("""^(?:https?://|geo:|market://|whatsapp://|netflix://|spotify://|youtube://)""", RegexOption.IGNORE_CASE)

    private val blockedPackageRx = Regex(
        """(?:vault|securefolder|password|authenticator|bitwarden|keepass|lastpass|dashlane|banking|wallet|paypal|instapay|fawry|vodafonecash|vodafone\.cash|etisalatcash|orangecash|telda|meeza|banque|hsbc|stripe|venmo|cashapp|gpay|googlepay|samsungpay|applepay|packageinstaller|knox|deviceadmin|(?:^|[._-])(?:bank|pay|payments|cib|nbe|qnb|valu|bm)(?:$|[._-]))""",
        RegexOption.IGNORE_CASE
    )
    private val blockedParamKeyRx = Regex(
        """^(?:password|passcode|passwd|pwd|otp|cvv|cvc|card|card_?number|pan|pin|pin_?code|secret|token|api_?key|access_?token|auth_?token|credit_?card)$""",
        RegexOption.IGNORE_CASE
    )
    private val blockedContentRx = Regex(
        """(?:delete[_ ]?account|remove[_ ]?account|delete[_ ]?files?|wipe[_ ]?device|factory[_ ]?reset|rm\s+-rf|uninstall[_ ]?app|install[_ ]?app|pm\s+(?:un)?install|\.apk\b|grant[_ ]?permission|revoke[_ ]?permission|system[_ ]?permission|change[_ ]?lock|disable[_ ]?lock|remove[_ ]?lock|screen[_ ]?lock|device[_ ]?admin|transfer[_ ]?money|send[_ ]?money|wire[_ ]?transfer|bank[_ ]?transfer|pay[_ ]?bill|\b(?:password|passcode|passwd|otp|cvv|cvc|card[_ ]?number|pin[_ ]?code|2fa|mfa)\b|حذف\s+(?:ال)?حساب|امسح\s+(?:ال)?حساب|مسح\s+(?:ال)?حساب|حذف\s+(?:ال)?ملف(?:ات)?|مسح\s+(?:ال)?ملف(?:ات)?|امسح\s+(?:ال)?ملف(?:ات)?|[إا]عاد[هة]\s+ضبط\s+المصنع|فرمت|تثبيت\s+(?:ال)?تطبيق|ثبت\s+(?:ال)?تطبيق|[إا]زال[هة]\s+(?:ال)?تطبيق|امسح\s+(?:ال)?تطبيق|[أا]ذونات\s+(?:ال)?نظام|تعديل\s+(?:ال)?قفل|تغيير\s+(?:ال)?قفل|تعطيل\s+(?:ال)?قفل|[إا]لغاء\s+(?:ال)?قفل|تحويل\s+(?:فلوس|بنكي|[أا]موال)|دفع\s+فاتور|ادفع|محفظ[هة]\s+(?:[إا]لكتروني[هة]|فلوس)|بطاق[هة]\s+ائتمان|رقم\s+(?:ال)?(?:بطاق[هة]|كارت)|كلم[هة]\s+(?:ال)?(?:مرور|سر)|باسورد|رمز\s+(?:ال)?(?:تحقق|مرور|دخول)|كود\s+(?:ال)?تحقق)""",
        RegexOption.IGNORE_CASE
    )
    private val secretNodeRx = Regex(
        """(?:password|passcode|passwd|otp|cvv|cvc|card[_ ]?number|credit[_ ]?card|pin[_ ]?code|2fa|mfa|كلمة\s+(?:ال)?(?:مرور|سر)|كلمه\s+(?:ال)?(?:مرور|سر)|باسورد|رمز\s+(?:ال)?(?:تحقق|مرور|دخول)|كود\s+(?:ال)?تحقق|رقم\s+(?:ال)?(?:بطاق[هة]|كارت))""",
        RegexOption.IGNORE_CASE
    )

    private val phoneRx = Regex("""(?:^|[^\p{Nd}])(?!\d{4}-\d{2}-\d{2}(?:[^\p{Nd}]|$))(?:\+?\p{Nd}[\p{Nd}\s\-()]{6,16}\p{Nd}|01[0125]\p{Nd}{8})(?=$|[^\p{Nd}])""")
    private val emailRx = Regex("""[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}""", RegexOption.IGNORE_CASE)
    private val jsonFenceRx = Regex("""^```(?:json)?\s*([\s\S]*?)\s*```$""", RegexOption.IGNORE_CASE)

    fun isBlockedPackage(pkg: String): Boolean =
        MemoryBook.isProtected(pkg) || blockedPackageRx.containsMatchIn(pkg)

    fun hasBlockedContent(text: String): Boolean =
        blockedContentRx.containsMatchIn(text)

    fun hasSensitiveData(text: String): Boolean {
        val digits = Normalizer.digits(text)
        return CloudPlan.containsSecret(text) ||
            CloudPlan.hasBidi(text) ||
            VisionText.sensitive(text) ||
            phoneRx.containsMatchIn(digits) ||
            emailRx.containsMatchIn(text)
    }

    private fun stripJsonFence(raw: String): String {
        val trimmed = raw.trim()
        return jsonFenceRx.matchEntire(trimmed)?.groupValues?.get(1)?.trim() ?: trimmed
    }

    private fun optCleanString(obj: JSONObject, key: String, maxLen: Int): String? {
        if (!obj.has(key) || obj.isNull(key)) return ""
        val raw = obj.opt(key) as? String ?: return null
        val trimmed = raw.trim()
        if (trimmed.length > maxLen || CloudPlan.hasBidi(trimmed)) return null
        return trimmed
    }

    fun sanitizeApps(installed: List<Installed>, book: MemoryBook, scope: String = "*"): List<AppHint> {
        val seen = mutableSetOf<String>()
        val result = mutableListOf<AppHint>()
        for (app in installed) {
            if (result.size >= MAX_APPS) break
            val pkg = app.pkg.trim()
            if (pkg.isEmpty() || pkg in book.excluded || isBlockedPackage(pkg) || !packageRx.matches(pkg) || !seen.add(pkg)) {
                continue
            }
            val label = app.label.trim().take(64)
            if (label.isEmpty() || hasSensitiveData(label) || hasBlockedContent(label)) continue
            val aliases = book.items
                .asSequence()
                .filter { it.type == MemoryType.ALIAS && it.value == pkg && (scope == "*" || it.scope == scope || it.scope == "*") }
                .map { it.key.trim().take(40) }
                .filter { it.isNotEmpty() && !hasSensitiveData(it) && !hasBlockedContent(it) }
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
        if (trimmed.isEmpty() || trimmed.toByteArray().size > 4000 || hasSensitiveData(trimmed) || hasBlockedContent(trimmed)) {
            return null
        }
        return PlanContext(trimmed, sanitizeApps(installed, book, scope), unlocked)
    }

    fun toJson(context: PlanContext, id: String, tier: Tier, fast: Boolean = false): JSONObject {
        return toJson(context, id, tier, fast, commandId = id)
    }

    fun toJson(context: PlanContext, id: String, tier: Tier, fast: Boolean, commandId: String): JSONObject {
        val appsJson = JSONArray()
        for (a in context.apps) {
            val row = JSONObject().put("label", a.label).put("pkg", a.pkg)
            if (a.aliases.isNotEmpty()) row.put("aliases", JSONArray(a.aliases))
            appsJson.put(row)
        }
        return JSONObject()
            .put("id", id)
            .put("command_id", commandId)
            .put("consent", true)
            .put("tier", tier.name.lowercase())
            .put("fast", fast)
            .put("text", context.text)
            .put("unlocked", context.unlocked)
            .put("apps", appsJson)
    }

    /**
     * Deterministic SHA-256 digest binding a PlanTicket to the exact plan contents.
     * Any mutation to planId, risk, requiresUnlock, or any step invalidates the ticket.
     */
    fun planHash(plan: StructuredPlan): String {
        val canonical = buildString {
            append(plan.version).append('|')
            append(plan.planId).append('|')
            append(plan.risk.name).append('|')
            append(plan.requiresUnlock).append('|')
            for (s in plan.steps) {
                append('#').append(s.id).append(':').append(s.op.wire)
                    .append(':').append(s.appHint)
                    .append(':').append(s.risk.name)
                    .append(':').append(s.dependsOn.joinToString(","))
                    .append(':').append(s.onFail.wire)
                    .append(':').append(s.timeoutMs)
                    .append(':').append(s.expect.type.wire)
                    .append(':').append(s.expect.packages.joinToString(","))
                    .append(':').append(s.params.entries.sortedBy { it.key }.joinToString("&") { "${it.key}=${it.value}" })
            }
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun validateParams(rawObj: JSONObject, op: PlanOp): Pair<Map<String, Any>?, String?> {
        if (!rawObj.has("params") || rawObj.isNull("params")) return emptyMap<String, Any>() to null
        val obj = rawObj.opt("params") as? JSONObject ?: return null to "invalid_params"
        val keys = obj.keys().asSequence().toList()
        if (keys.size > 8) return null to "invalid_params"
        val out = linkedMapOf<String, Any>()
        for (k in keys) {
            if (!paramKeyRx.matches(k)) return null to "invalid_param_key"
            if (blockedParamKeyRx.matches(k)) return null to "blocked_param"
            when (val v = obj.opt(k)) {
                is String -> {
                    val clean = v.trim()
                    if (clean.length > 400 || CloudPlan.hasBidi(clean)) return null to "invalid_field"
                    if (hasSensitiveData(clean)) return null to "sensitive_field"
                    if (hasBlockedContent(clean)) return null to "blocked_content"
                    out[k] = clean
                }
                is Boolean -> out[k] = v
                is Int -> out[k] = v
                is Long -> out[k] = v
                is Double -> if (v.isFinite()) out[k] = v else return null to "invalid_params"
                is JSONArray -> {
                    if (v.length() > 5) return null to "invalid_params"
                    val list = mutableListOf<String>()
                    for (idx in 0 until v.length()) {
                        val item = v.opt(idx) as? String ?: return null to "invalid_params"
                        val clean = item.trim()
                        if (clean.length > 120 || CloudPlan.hasBidi(clean)) return null to "invalid_field"
                        if (hasSensitiveData(clean)) return null to "sensitive_field"
                        if (hasBlockedContent(clean)) return null to "blocked_content"
                        list.add(clean)
                    }
                    out[k] = list
                }
                else -> return null to "invalid_params"
            }
        }
        if (op == PlanOp.OPEN_DEEPLINK) {
            val link = (out["url"] as? String)?.takeIf { it.isNotEmpty() }
                ?: (out["uri"] as? String).orEmpty()
            if (link.isEmpty() || !allowedLinkRx.containsMatchIn(link)) return null to "invalid_deep_link"
        }
        if (op == PlanOp.UI_SCROLL && out.containsKey("direction")) {
            val dir = out["direction"] as? String
            if (dir == null || dir !in scrollDirections) return null to "invalid_direction"
        }
        return out to null
    }

    private fun validateExpect(
        rawObj: JSONObject,
        allowedPackages: Set<String>,
        excludedPackages: Set<String>
    ): Pair<PlanExpect?, String?> {
        if (!rawObj.has("expect") || rawObj.isNull("expect")) return PlanExpect(ExpectType.NONE) to null
        val obj = rawObj.opt("expect") as? JSONObject ?: return null to "invalid_expect"
        val rawType = (obj.opt("type") as? String)?.trim() ?: return null to "invalid_expect"
        val type = ExpectType.fromWire(rawType) ?: return null to "invalid_expect"
        if (type == ExpectType.PACKAGE_ANY) {
            val arr = obj.opt("packages") as? JSONArray ?: return null to "invalid_expect"
            if (arr.length() !in 1..5) return null to "invalid_expect"
            val pkgs = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val p = (arr.opt(i) as? String)?.trim() ?: return null to "invalid_expect"
                if (!packageRx.matches(p) || isBlockedPackage(p) || p in excludedPackages) {
                    return null to "blocked_package"
                }
                if (allowedPackages.isNotEmpty() && p !in allowedPackages) {
                    return null to "unknown_package"
                }
                if (p !in pkgs) pkgs.add(p)
            }
            return PlanExpect(type, pkgs) to null
        }
        return PlanExpect(type) to null
    }

    fun parse(
        rawJson: String,
        allowedPackages: Set<String> = emptySet(),
        excludedPackages: Set<String> = emptySet()
    ): PlanValidation {
        if (rawJson.isBlank() || rawJson.toByteArray().size > 16000) return PlanValidation.Invalid("invalid_plan")
        val obj = runCatching { JSONObject(stripJsonFence(rawJson)) }.getOrNull()
            ?: return PlanValidation.Invalid("malformed_json")
        if (obj.opt("version") != VERSION) return PlanValidation.Invalid("invalid_version")

        val planId = (obj.opt("plan_id") as? String)?.trim()
            ?: return PlanValidation.Invalid("invalid_plan_id")
        if (!planIdRx.matches(planId)) return PlanValidation.Invalid("invalid_plan_id")

        val summaryAr = optCleanString(obj, "summary_ar", 200)
            ?: return PlanValidation.Invalid("unsafe_text")
        if (summaryAr.isEmpty() || hasSensitiveData(summaryAr) || hasBlockedContent(summaryAr)) {
            return PlanValidation.Invalid("unsafe_text")
        }

        val rawPlanRisk = (obj.opt("risk") as? String)?.trim()?.uppercase()
            ?: return PlanValidation.Invalid("invalid_risk")
        if (rawPlanRisk == "BLOCKED") return PlanValidation.Invalid("blocked_plan")
        val declaredRisk = when (rawPlanRisk) {
            "SAFE" -> PlanRisk.SAFE
            "SENSITIVE" -> PlanRisk.SENSITIVE
            else -> return PlanValidation.Invalid("invalid_risk")
        }

        val rawUnlock = if (obj.has("requires_unlock")) obj.opt("requires_unlock") else null
        if (rawUnlock !is Boolean) return PlanValidation.Invalid("invalid_requires_unlock")

        val rawSteps = obj.opt("steps") as? JSONArray ?: return PlanValidation.Invalid("invalid_steps")
        if (rawSteps.length() !in 1..MAX_STEPS) return PlanValidation.Invalid("invalid_steps")

        val seenIds = mutableSetOf<String>()
        val steps = mutableListOf<PlanStep>()
        var overallRisk = declaredRisk

        for (i in 0 until rawSteps.length()) {
            val s = rawSteps.opt(i) as? JSONObject ?: return PlanValidation.Invalid("invalid_step")
            val id = (s.opt("id") as? String)?.trim() ?: return PlanValidation.Invalid("invalid_step_id")
            if (!stepIdRx.matches(id) || id in seenIds) return PlanValidation.Invalid("invalid_step_id")

            val opWire = (s.opt("op") as? String)?.trim() ?: return PlanValidation.Invalid("disallowed_op")
            val op = PlanOp.fromWire(opWire) ?: return PlanValidation.Invalid("disallowed_op")

            val rawStepRisk = (s.opt("risk") as? String)?.trim()?.uppercase()
                ?: return PlanValidation.Invalid("invalid_risk")
            if (rawStepRisk == "BLOCKED") return PlanValidation.Invalid("blocked_step")
            if (rawStepRisk != "SAFE" && rawStepRisk != "SENSITIVE") {
                return PlanValidation.Invalid("invalid_risk")
            }

            val appHint = optCleanString(s, "app_hint", 120) ?: return PlanValidation.Invalid("invalid_field")
            if (appHint.isNotEmpty()) {
                if (!packageRx.matches(appHint) || isBlockedPackage(appHint) || appHint in excludedPackages) {
                    return PlanValidation.Invalid("blocked_package")
                }
                if (allowedPackages.isNotEmpty() && appHint !in allowedPackages) {
                    return PlanValidation.Invalid("unknown_package")
                }
            }

            val rawDeps = s.opt("depends_on") as? JSONArray ?: return PlanValidation.Invalid("invalid_depends_on")
            if (rawDeps.length() > MAX_STEPS - 1) return PlanValidation.Invalid("invalid_depends_on")
            val dependsOn = mutableListOf<String>()
            for (d in 0 until rawDeps.length()) {
                val depId = (rawDeps.opt(d) as? String)?.trim() ?: return PlanValidation.Invalid("invalid_depends_on")
                if (!stepIdRx.matches(depId) || depId !in seenIds || depId in dependsOn) {
                    return PlanValidation.Invalid("invalid_depends_on")
                }
                dependsOn.add(depId)
            }

            val (params, paramsErr) = validateParams(s, op)
            if (paramsErr != null || params == null) return PlanValidation.Invalid(paramsErr ?: "invalid_params")

            val (expect, expectErr) = validateExpect(s, allowedPackages, excludedPackages)
            if (expectErr != null || expect == null) return PlanValidation.Invalid(expectErr ?: "invalid_expect")

            val rawOnFail = (s.opt("on_fail") as? String)?.trim() ?: return PlanValidation.Invalid("invalid_on_fail")
            val onFail = OnFailPolicy.fromWire(rawOnFail) ?: return PlanValidation.Invalid("invalid_on_fail")

            val rawTimeout = s.opt("timeout_ms")
            val timeoutMs = when (rawTimeout) {
                is Int -> rawTimeout
                is Long -> if (rawTimeout in Int.MIN_VALUE..Int.MAX_VALUE) rawTimeout.toInt() else -1
                else -> -1
            }
            if (timeoutMs !in MIN_TIMEOUT_MS..MAX_TIMEOUT_MS) return PlanValidation.Invalid("invalid_timeout")

            val risk = if (op.risk == PlanRisk.SENSITIVE || rawStepRisk == "SENSITIVE") PlanRisk.SENSITIVE else PlanRisk.SAFE
            if (risk == PlanRisk.SENSITIVE) overallRisk = PlanRisk.SENSITIVE

            seenIds.add(id)
            steps.add(PlanStep(id, op, appHint, risk, dependsOn, params, expect, onFail, timeoutMs))
        }

        return PlanValidation.Valid(
            StructuredPlan(
                version = VERSION,
                planId = planId,
                summaryAr = summaryAr,
                risk = overallRisk,
                requiresUnlock = rawUnlock || overallRisk == PlanRisk.SENSITIVE,
                steps = steps
            )
        )
    }

    fun sanitizeUiSnapshot(raw: UiSnapshot, excludedPackages: Set<String> = emptySet()): UiSnapshot? {
        val pkg = raw.pkg.trim()
        if (!packageRx.matches(pkg) || isBlockedPackage(pkg) || pkg in excludedPackages) return null
        val screenHintRaw = raw.screenHint.trim().take(80)
        val screenHint = if (CloudPlan.hasBidi(screenHintRaw) || hasSensitiveData(screenHintRaw) || hasBlockedContent(screenHintRaw)) {
            ""
        } else {
            screenHintRaw
        }
        val seen = mutableSetOf<String>()
        val cleanNodes = mutableListOf<UiNode>()
        for (n in raw.nodes) {
            if (cleanNodes.size >= MAX_UI_NODES) break
            val nodeId = n.nodeId.trim()
            if (!nodeIdRx.matches(nodeId) || nodeId in seen) continue
            if (n.password) continue
            val role = n.role.trim().take(32)
            val text = n.text.trim().take(80)
            val desc = n.desc.trim().take(80)
            val hint = n.hint.trim().take(64)
            if (CloudPlan.hasBidi(role) || CloudPlan.hasBidi(text) || CloudPlan.hasBidi(desc) || CloudPlan.hasBidi(hint)) {
                continue
            }
            val combined = "$nodeId $role $text $desc $hint"
            if (secretNodeRx.containsMatchIn(combined) || hasSensitiveData(text) || hasSensitiveData(desc) || hasSensitiveData(hint)) {
                continue
            }
            seen.add(nodeId)
            cleanNodes.add(
                UiNode(
                    nodeId = nodeId,
                    role = role,
                    text = text,
                    desc = desc,
                    hint = hint,
                    clickable = n.clickable,
                    editable = n.editable,
                    scrollable = n.scrollable,
                    password = false
                )
            )
        }
        return UiSnapshot(pkg = pkg, screenHint = screenHint, nodes = cleanNodes)
    }

    fun buildStepContext(
        step: PlanStep,
        goal: String,
        snapshot: UiSnapshot,
        excludedPackages: Set<String> = emptySet()
    ): PlanStepContext? {
        val cleanGoal = goal.trim().take(200)
        if (CloudPlan.hasBidi(cleanGoal) || hasSensitiveData(cleanGoal) || hasBlockedContent(cleanGoal)) return null
        if (step.appHint.isNotEmpty() && (!packageRx.matches(step.appHint) || isBlockedPackage(step.appHint) || step.appHint in excludedPackages)) {
            return null
        }
        val cleanSnapshot = sanitizeUiSnapshot(snapshot, excludedPackages) ?: return null
        return PlanStepContext(
            stepId = step.id,
            op = step.op,
            appHint = step.appHint,
            goal = cleanGoal,
            snapshot = cleanSnapshot
        )
    }

    fun stepToJson(context: PlanStepContext, id: String, tier: Tier, fast: Boolean = false): JSONObject {
        return stepToJson(context, id, tier, fast, commandId = id)
    }

    fun stepToJson(context: PlanStepContext, id: String, tier: Tier, fast: Boolean, commandId: String): JSONObject {
        val nodesArr = JSONArray()
        for (n in context.snapshot.nodes) {
            nodesArr.put(
                JSONObject()
                    .put("node_id", n.nodeId)
                    .put("role", n.role)
                    .put("text", n.text)
                    .put("desc", n.desc)
                    .put("hint", n.hint)
                    .put("clickable", n.clickable)
                    .put("editable", n.editable)
                    .put("scrollable", n.scrollable)
                    .put("password", false)
            )
        }
        val stepObj = JSONObject()
            .put("id", context.stepId)
            .put("op", context.op.wire)
            .put("app_hint", context.appHint)
            .put("goal", context.goal)
        val snapObj = JSONObject()
            .put("pkg", context.snapshot.pkg)
            .put("screen_hint", context.snapshot.screenHint)
            .put("nodes", nodesArr)
        return JSONObject()
            .put("id", id)
            .put("command_id", commandId)
            .put("consent", true)
            .put("tier", tier.name.lowercase())
            .put("fast", fast)
            .put("step", stepObj)
            .put("snapshot", snapObj)
    }

    fun parseStepAction(rawJson: String, snapshot: UiSnapshot): StepActionValidation {
        if (rawJson.isBlank() || rawJson.toByteArray().size > 4000) {
            return StepActionValidation.Invalid("invalid_step_action")
        }
        val obj = runCatching { JSONObject(stripJsonFence(rawJson)) }.getOrNull()
            ?: return StepActionValidation.Invalid("malformed_json")
        for (key in obj.keys()) {
            if (key.lowercase() in forbiddenCoordKeys) {
                return StepActionValidation.Invalid("coordinates_forbidden")
            }
        }
        if (obj.opt("version") != STEP_VERSION) return StepActionValidation.Invalid("invalid_version")
        val rawAction = (obj.opt("action") as? String)?.trim() ?: return StepActionValidation.Invalid("disallowed_action")
        val action = StepActionType.fromWire(rawAction) ?: return StepActionValidation.Invalid("disallowed_action")

        val nodeId = optCleanString(obj, "node_id", 32) ?: return StepActionValidation.Invalid("invalid_field")
        val text = optCleanString(obj, "text", 200) ?: return StepActionValidation.Invalid("invalid_field")
        val direction = optCleanString(obj, "direction", 16) ?: return StepActionValidation.Invalid("invalid_field")
        val reasonAr = optCleanString(obj, "reason_ar", 160) ?: return StepActionValidation.Invalid("invalid_field")

        if (hasSensitiveData(text) || hasBlockedContent(text) || hasSensitiveData(reasonAr) || hasBlockedContent(reasonAr)) {
            return StepActionValidation.Invalid("sensitive_field")
        }

        val validNodeIds = snapshot.nodes.map { it.nodeId }.toSet()
        when (action) {
            StepActionType.TAP, StepActionType.TYPE -> {
                if (nodeId.isEmpty() || !nodeIdRx.matches(nodeId) || nodeId !in validNodeIds) {
                    return StepActionValidation.Invalid("invalid_node_id")
                }
            }
            StepActionType.SCROLL -> {
                if (nodeId.isNotEmpty() && (!nodeIdRx.matches(nodeId) || nodeId !in validNodeIds)) {
                    return StepActionValidation.Invalid("invalid_node_id")
                }
            }
            StepActionType.BACK, StepActionType.DONE, StepActionType.ASK_USER -> {
                if (nodeId.isNotEmpty()) return StepActionValidation.Invalid("invalid_node_id")
            }
        }
        if (action == StepActionType.TYPE && text.isEmpty()) {
            return StepActionValidation.Invalid("missing_text")
        }
        if (action == StepActionType.SCROLL && direction !in scrollDirections) {
            return StepActionValidation.Invalid("invalid_direction")
        }

        return StepActionValidation.Valid(
            StepAction(
                version = STEP_VERSION,
                action = action,
                nodeId = nodeId,
                text = if (action == StepActionType.TYPE) text else "",
                direction = if (action == StepActionType.SCROLL) direction else "",
                reasonAr = reasonAr
            )
        )
    }
}
