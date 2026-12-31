package app.vee

import android.content.Context
import kotlin.math.min

sealed interface AppMatch {
    data class Exact(val app: Installed) : AppMatch
    data class Ambiguous(val candidates: List<Installed>) : AppMatch
    data class Blocked(val pkg: String, val reason: String) : AppMatch
    data class NotFound(val query: String) : AppMatch
}

object AppResolver {
    private val packageRx = Regex("""^[a-zA-Z0-9._-]{3,120}$""")

    // Canonical lowercase normalized key -> candidate package prefixes/names & aliases
    private val synonymGroups: Map<String, Set<String>> = mapOf(
        "whatsapp" to setOf("whatsapp", "واتس", "واتساب", "الواتس", "الواتساب", "واتس اب", "wats", "watsab", "watss"),
        "whatsapp_business" to setOf("whatsapp business", "واتس الشغل", "واتساب بيزنس", "واتس بيزنس", "بيزنس"),
        "netflix" to setOf("netflix", "نتفلكس", "نت فلكس", "netfliks", "netflex"),
        "youtube" to setOf("youtube", "يوتيوب", "اليوتيوب", "yutub", "yotube"),
        "spotify" to setOf("spotify", "سبوتيفاي", "سبوتفاي", "spotfy"),
        "maps" to setOf("maps", "google maps", "خرائط", "خرايط", "الخرائط", "الماب", "مابس"),
        "chrome" to setOf("chrome", "google chrome", "كروم", "الكروم", "متصفح", "browser"),
        "gmail" to setOf("gmail", "جيميل", "الايميل", "البريد", "email", "mail", "gmel", "gmal"),
        "instagram" to setOf("instagram", "انستجرام", "انستا", "انستقرام", "instgram", "insta"),
        "facebook" to setOf("facebook", "فيسبوك", "الفيس", "فيس", "fecbook", "fecebook"),
        "telegram" to setOf("telegram", "تليجرام", "تليغرام", "تيلجرام"),
        "phone" to setOf("phone", "dialer", "الهاتف", "التليفون", "المكالمات"),
        "clock" to setOf("clock", "alarm", "الساعة", "المنبه", "ساعة"),
        "calendar" to setOf("calendar", "التقويم", "النتيجة", "المواعيد"),
        "camera" to setOf("camera", "الكاميرا", "كاميرا"),
        "settings" to setOf("settings", "الاعدادات", "الضبط"),
        "uber" to setOf("uber", "اوبر"),
        "careem" to setOf("careem", "كريم"),
    )

    private val groupPackages: Map<String, List<String>> = mapOf(
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "whatsapp_business" to listOf("com.whatsapp.w4b"),
        "netflix" to listOf("com.netflix.mediaclient"),
        "youtube" to listOf("com.google.android.youtube"),
        "spotify" to listOf("com.spotify.music"),
        "maps" to listOf("com.google.android.apps.maps"),
        "chrome" to listOf("com.android.chrome"),
        "gmail" to listOf("com.google.android.gm"),
        "instagram" to listOf("com.instagram.android"),
        "facebook" to listOf("com.facebook.katana"),
        "telegram" to listOf("org.telegram.messenger"),
        "phone" to listOf("com.google.android.dialer", "com.android.dialer", "com.samsung.android.dialer"),
        "clock" to listOf("com.google.android.deskclock", "com.android.deskclock", "com.sec.android.app.clockpackage"),
        "calendar" to listOf("com.google.android.calendar", "com.samsung.android.calendar"),
        "uber" to listOf("com.ubercab"),
        "careem" to listOf("com.careem.acma"),
    )

    private fun norm(raw: String): String =
        Normalizer.normalize(raw).lowercase().trim()

    fun resolve(
        hint: String,
        installed: List<Installed>,
        book: MemoryBook,
        scope: String = "*"
    ): AppMatch {
        val raw = hint.trim()
        if (raw.isEmpty()) return AppMatch.NotFound("")

        // 1. Direct package check (reject blocked/excluded immediately)
        if (packageRx.matches(raw) && raw.contains('.')) {
            if (PlanSchema.isBlockedPackage(raw)) {
                return AppMatch.Blocked(raw, "protected_or_financial_package")
            }
            if (raw in book.excluded) {
                return AppMatch.Blocked(raw, "user_excluded_package")
            }
            val found = installed.firstOrNull { it.pkg == raw }
            return if (found != null) AppMatch.Exact(found) else AppMatch.NotFound(raw)
        }

        val allowed = installed.filter {
            it.pkg.isNotBlank() &&
                !PlanSchema.isBlockedPackage(it.pkg) &&
                it.pkg !in book.excluded
        }

        // Check if query matches a blocked/excluded installed app by label directly
        val blockedByLabel = installed.firstOrNull {
            (PlanSchema.isBlockedPackage(it.pkg) || it.pkg in book.excluded) &&
                norm(it.label) == norm(raw)
        }
        if (blockedByLabel != null) {
            val reason = if (PlanSchema.isBlockedPackage(blockedByLabel.pkg)) "protected_or_financial_package" else "user_excluded_package"
            return AppMatch.Blocked(blockedByLabel.pkg, reason)
        }

        // 2. MemoryBook alias lookup
        val aliased = book.resolve(raw, scope)
        if (aliased != null) {
            if (PlanSchema.isBlockedPackage(aliased)) return AppMatch.Blocked(aliased, "protected_or_financial_package")
            if (aliased in book.excluded) return AppMatch.Blocked(aliased, "user_excluded_package")
            allowed.firstOrNull { it.pkg == aliased }?.let { return AppMatch.Exact(it) }
        }

        val q = norm(raw)

        // 3. Synonym group matching (business checked before generic whatsapp)
        val matchedGroup = when {
            synonymGroups["whatsapp_business"]!!.any { norm(it) == q || q.contains(norm(it)) } -> "whatsapp_business"
            else -> synonymGroups.entries.firstOrNull { (group, words) ->
                group != "whatsapp_business" && words.any { norm(it) == q }
            }?.key
        }
        if (matchedGroup != null) {
            val pkgs = groupPackages[matchedGroup].orEmpty()
            val hits = allowed.filter { it.pkg in pkgs }
            if (hits.size == 1) return AppMatch.Exact(hits[0])
            if (hits.size > 1) return AppMatch.Ambiguous(hits)
            // Fall through to label search if package ID differs on OEM devices
        }

        // 4. Exact / prefix normalized label match
        val exactLabels = allowed.filter { norm(it.label) == q }
        if (exactLabels.size == 1) return AppMatch.Exact(exactLabels[0])
        if (exactLabels.size > 1) return AppMatch.Ambiguous(exactLabels)

        val prefixLabels = allowed.filter {
            val l = norm(it.label)
            q.length >= 3 && (l.startsWith(q) || q.startsWith(l))
        }
        if (prefixLabels.size == 1) return AppMatch.Exact(prefixLabels[0])
        if (prefixLabels.size > 1) return AppMatch.Ambiguous(prefixLabels)

        // 5. Fuzzy matching (bounded Levenshtein)
        if (q.length >= 3) {
            val scored = allowed.mapNotNull { app ->
                val label = norm(app.label)
                val dist = levenshtein(q, label)
                val maxLen = maxOf(q.length, label.length).coerceAtLeast(1)
                val sim = 1.0 - dist.toDouble() / maxLen.toDouble()
                if (sim >= 0.72 || (q.length >= 4 && dist <= 2)) app to sim else null
            }.sortedByDescending { it.second }
            if (scored.isNotEmpty()) {
                val topScore = scored[0].second
                val nearTop = scored.filter { topScore - it.second <= 0.08 }.map { it.first }
                return if (nearTop.size == 1) AppMatch.Exact(nearTop[0]) else AppMatch.Ambiguous(nearTop)
            }
        }

        return AppMatch.NotFound(raw)
    }

    internal fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}

fun Context.resolveApp(hint: String, scope: String = currentStyle().name): AppMatch =
    AppResolver.resolve(hint, directory(), book(), scope)
