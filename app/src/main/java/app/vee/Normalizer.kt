package app.vee

/** Normalizes Egyptian Arabic, Arabizi tokens, Hindi digits, and detects multi-step/mixed commands. */
object Normalizer {
    private val marks = Regex("""[\u064B-\u065F\u0670\u0640]+""")
    private val multiSpaces = Regex("""\s+""")

    private val arabiziTokens = listOf(
        Regex("""\bw\s*ba3de?in\b|\bwba3de?in\b|\bba3de?in\b""", RegexOption.IGNORE_CASE) to "وبعدين",
        Regex("""\bw\s+(?=(?:efta7|eftah|ifta7|iftah|afta7|eb3at|ebat|ib3at|shaghal|shaghl|sha8al|dawar|dawer|etasil|etasel|kallim|kalem|افتح|ابعت|شغل|دور|اتصل|كلم|open|send|play|search|call)\b)""", RegexOption.IGNORE_CASE) to "و",
        Regex("""\befta7\b|\beftah\b|\bifta7\b|\biftah\b|\bafta7\b""", RegexOption.IGNORE_CASE) to "افتح",
        Regex("""\beb3at\b|\bebat\b|\bib3at\b""", RegexOption.IGNORE_CASE) to "ابعت",
        Regex("""\bshaghal\b|\bshaghl\b|\bsha8al\b""", RegexOption.IGNORE_CASE) to "شغل",
        Regex("""\bdawar\b|\bdawer\b""", RegexOption.IGNORE_CASE) to "دور",
        Regex("""\betasil\b|\betasel\b|\bet3ala\b""", RegexOption.IGNORE_CASE) to "اتصل",
        Regex("""\bkallim\b|\bkalem\b""", RegexOption.IGNORE_CASE) to "كلم",
        Regex("""\bfakarny\b|\bfakarini\b|\bfakerny\b|\bfakrny\b""", RegexOption.IGNORE_CASE) to "فكرني",
        Regex("""\bmonabeh\b|\bmnabeh\b""", RegexOption.IGNORE_CASE) to "منبه",
        Regex("""\bresala\b|\brisala\b""", RegexOption.IGNORE_CASE) to "رسالة",
        Regex("""\bel\s*sa3a\b|\belsa3a\b""", RegexOption.IGNORE_CASE) to "الساعة",
        Regex("""\bsa3a\b""", RegexOption.IGNORE_CASE) to "ساعة",
        Regex("""\b3la\b|\b3ala\b""", RegexOption.IGNORE_CASE) to "على",
    )

    private val appSynonyms = listOf(
        Regex("""\b(?:el\s*whats(?:app)?|watsab|watss|wats)\b""", RegexOption.IGNORE_CASE) to "whatsapp",
        Regex("""\b(?:netfliks|netflex)\b""", RegexOption.IGNORE_CASE) to "netflix",
        Regex("""\b(?:yutub|yotube)\b""", RegexOption.IGNORE_CASE) to "youtube",
        Regex("""\b(?:spotfy)\b""", RegexOption.IGNORE_CASE) to "spotify",
        Regex("""\b(?:instgram|insta)\b""", RegexOption.IGNORE_CASE) to "instagram",
        Regex("""\b(?:fecbook|fecebook)\b""", RegexOption.IGNORE_CASE) to "facebook",
        Regex("""\b(?:gmel|gmal)\b""", RegexOption.IGNORE_CASE) to "gmail",
    )

    private val notePrefix = Regex("""^(?:(?:اكتبي|سجلي|احفظي|take a|save a) +)?(?:ملاحظ[هة]|note)(?:[:، ]+|$)""", RegexOption.IGNORE_CASE)
    private val multiStepConnector = Regex(
        """(?i)(?:وبعدين|بعدين|بعدها|بعد كد[هة]|ثم|ولما تفتح|لما تفتح|اول ما تفتح|وبعد ما|وكمان|\bthen\b|\bafter that\b|\bwhen it opens\b|\band (?:open|launch|send|play|search|call|dial|set|book|message|draft|write|email|text)\b|(?:^|\s)و(?:افتح|ابعت|ارسل|شغل|دور|اتصل|كلم|اضبط|ظبط|اعمل|سجل|احجز|اطلب|اكتب|وديني)(?:لي|يلي|ي)?(?:\s|$))"""
    )
    private val arabiziHint = Regex(
        """(?i)\b(?:efta7|eftah|ifta7|iftah|afta7|eb3at|ebat|ib3at|shaghal|shaghl|sha8al|dawar|dawer|ba3de?in|wba3de?in|etasil|etasel|et3ala|kallim|kalem|fakarny|fakarini|fakerny|fakrny|monabeh|mnabeh|resala|risala|sa3a|3la|3ala|7aga|2ol|wats|watsab|watss|elwhats|netfliks|yutub|yotube|spotfy|instgram|fecbook)\b|\b[a-z]+[23578][a-z]+\b"""
    )
    private val arabicScript = Regex("""[\u0600-\u06FF]""")
    private val latinWord = Regex("""[a-zA-Z]{2,}""")
    private val actionIntent = Regex("""(?i)(?:^|\s)(?:شغل|دور|ابحث|احجز|اطلب|افتح|ابعت|اتصل|كلم|search|play|watch|stream|open|launch|send|book|order)(?:\s|$)""")

    fun digits(text: String): String =
        text.map { c -> c.digitToIntOrNull()?.digitToChar() ?: c }.joinToString("")

    fun normalize(text: String): String {
        var s = marks.replace(digits(text), "")
            .replace(Regex("[إأآٱ]"), "ا")
            .replace("ى", "ي")
        for ((rx, replacement) in arabiziTokens) s = rx.replace(s, replacement)
        for ((rx, replacement) in appSynonyms) s = rx.replace(s, replacement)
        return multiSpaces.replace(s, " ").trim()
    }

    fun isMultiStep(raw: String): Boolean {
        val n = normalize(raw).lowercase()
        if (notePrefix.containsMatchIn(n)) return false
        return multiStepConnector.containsMatchIn(n)
    }

    fun isArabizi(raw: String): Boolean = arabiziHint.containsMatchIn(raw)

    fun isMixedArEn(raw: String): Boolean =
        arabicScript.containsMatchIn(raw) && latinWord.containsMatchIn(raw)

    /**
     * Two-tier routing check:
     * - Simple single commands already handled locally (Decision.Run / Decision.Prepare) stay 0ms on-device.
     * - Multi-step commands always escalate to /plan even if local matched the first clause.
     * - Unknown Arabizi, mixed AR-EN, or clear action commands escalate to /plan instead of plain chat.
     */
    fun needsCloudPlan(raw: String, localDecision: Decision): Boolean {
        if (localDecision is Decision.Prepare && (localDecision.spec.op == Operation.CHAT || localDecision.spec.op == Operation.EMAIL)) {
            return false
        }
        if (isMultiStep(raw)) return true
        if (localDecision is Decision.Run || localDecision is Decision.Prepare) return false
        if (localDecision !is Decision.Say || !localDecision.unknown) return false
        return isArabizi(raw) || isMixedArEn(raw) || actionIntent.containsMatchIn(normalize(raw))
    }
}
