package app.vee

/** Only the app name is normalized. Recipient and message come from the original text. */
object DeviceLanguage {
    private val opening = Regex("""(?i)^(?:افتح(?:ي)?(?:لي)?|شغل(?:ي)?(?:لي)?|خش(?:ي)? +عل[ىي]|ادخل(?:ي)? +عل[ىي]|وديني +عل[ىي]|open|launch)(?: +(?:لي |ل[ىي] )?|$)""")
    private val address = Regex("""(?i)[\s،,]+(?:يا|ي|hey)\s*(?:vee|v|ڤي+|في+)[.!؟،,\s]*$""")
    private val lead = Regex("""(?i)^(?:ممكن|لو سمحت[يى]?|بعد اذنك|من فضلك|عايزك|عاوزك|please)[،, ]+""")
    private val join = Regex("""(?i)[،, ]+(?:(?:وبعدين|بعدين|وبعدها|بعدها|ثم|بعد كده|وبعد كده|and then|then|and)\s+|و\s*|(?=(?:[اإ]بعت[يى]?|[اأ]رسل[يى]?)\s+))(?=(?:افتح|إفتح|شغل|خش|وديني|ادخل|ابعت|إبعت|ابعتي|ارسل|أرسل|جهز|open|launch|send))""")
    private val findAndTell=Regex("""(?i)^(.+?)\s+(?:و?دور(?:ي)?(?:لي)?|و?ابحث(?:ي)?)\s+عل[ىي]\s+(.+?)\s+و(?:قول[يى]?\s+(?:ليها|ليه|لها|له)|قولها|قوله|قوليلها|قوليله)\s+(.+)$""")
    private val send = Regex("""(?i)^(?:[اإ]بعت[يى]?|[اأ]رسل[يى]?|جهز[يى]?|send)\s+(?:(?:رسال[هة]|مسج|مسيج|ميسج|message)\s+)?(?:لـ?\s*|[اإ]ل[ىي]\s+|to\s+)?(.+)$""")
    private val separator = Regex("""(?i)(?:\s*[:،,]\s*|\s+(?:${Actions.cue})[:،, ]+|\s+(?=[إا]ن[يا]?\s))""")
    private val implicitBody = Regex("""\s+(?=(?:[أا]نا|[إا]نت|سلام|صباح|مساء|هتأخر|وصلت|تمام|فينك|عامل|ازيك|إزيك|معلش|متنساش|كلمني|تعالى|تعالي)(?:\s|$))""")
    private val explicitWhatsapp = Regex("""(?i)(?:^|\s)(?:ال)?(?:واتس\s*[اآأ]?ب?|whatsapp)(?:\s|[:،]|$)""")

    // Recover a misheard imperative only for a single, unambiguous installed app.
    fun heardOpen(line:String, match:(String)->AppMatch):Installed? {
        val tail=Regex("""^(?:يفتح|يفتحلي|يفتح لي|فتحي|فتح|إفتحي|إفتح)[،,: ]+(.+)$""")
            .matchEntire(line)?.groupValues?.get(1) ?: return null
        if(Normalizer.isMultiStep(line) || join.containsMatchIn(line)) return null
        val hint=appName("افتح "+tail) ?: return null
        return (match(hint) as? AppMatch.Exact)?.app
    }

    enum class Exit { HOME, WRONG_APP }
    fun exitRequest(line:String, foreground:String?, match:(String)->AppMatch):Exit? {
        val text=Spoken.normalized(clean(line))
        if(text in setOf("ارجعي للرئيسية","ارجع للرئيسيه","روحي للشاشه الرئيسيه","ارجعي للشاشة الرئيسية",
            "ارجعي للهوم","روحي للهوم","اقفلي التطبيق","اقفل التطبيق","اخرجي من التطبيق","go home"))return Exit.HOME
        val name=Regex("""^(?:اقفلي?|قفلي?|اخرجي? من|اطلعي? من|close) +(?:تطبيق +)?(.+)$""")
            .matchEntire(text)?.groupValues?.get(1) ?: return null
        val selected=match(name) as? AppMatch.Exact ?: return null
        return if(selected.app.pkg==foreground) Exit.HOME else Exit.WRONG_APP
    }

    fun fromSpeech(raw:String):String {
        val words=Spoken.normalized(raw).split(" ")
        if(words.windowed(3).any { it.distinct().size==1 }) return ""
        val text=clean(raw).trimEnd('؟','?','!','.',',','،').trim()
        // Leave dictated text untouched. Only fix punctuation around the opening verb.
        if(send.containsMatchIn(text))return clean(raw)
        return text.replaceFirst(Regex("""^(افتح(?:ي)?(?:لي)?|شغل(?:ي)?(?:لي)?)[،,:]+ *"""),"$1 ")
    }

    fun clean(raw:String):String {
        val line = Spoken.commandText(raw).trim()
        val polite = lead.replaceFirst(line,"").replaceFirst(
            Regex("""^ت(?=فتحي|فتحلي|فتحيلي)"""),"ا").replaceFirst(Regex("""^ت(?=شغلي|شغللي)"""),"")
        // Never strip an address that belongs to dictated content.
        return if ((opening.containsMatchIn(Normalizer.normalize(polite)) || Regex("""^(?:الساعة كام|الساعه كام|ازيك|أهلا|اهلا|عايز |عاوز )""").containsMatchIn(polite)) && !join.containsMatchIn(polite) && !findAndTell.matches(polite))
            address.replace(polite,"").trimEnd('،',',',' ','!','؟','?','.')
        else polite
    }

    fun appName(line:String):String? {
        val n = Normalizer.normalize(line)
        val verb=opening.find(n) ?: return null
        return n.drop(verb.value.length).replace(Regex("""^(?:تطبيق|برنامج|ابلكيشن|ابليكيشن) +"""),"")
            .replace(Regex("""(?: +(?:لو سمحتي?|من فضلك|بعد اذنك|please))?[.،!؟?\s]*$"""),"").trim()
    }

    fun parse(raw:String, recent:String?, match:(String)->AppMatch):Decision? {
        val line=clean(raw)
        findAndTell.matchEntire(line)?.let { result ->
            val hint=appName(result.groupValues[1]) ?: return clarify()
            val pkg=(match(hint) as? AppMatch.Exact)?.app?.pkg ?: return clarify()
            if(Messenger.entries.none { it.pkg==pkg })return clarify()
            return Decision.Prepare(ActionSpec(Operation.CHAT,result.groupValues[2].trim(),result.groupValues[3],pkg))
        }
        val parts=join.split(line,limit=2)
        val name=appName(parts.first())
        if (name == null) {
            val explicit = Actions.parse(line)
            if (explicit!=null && explicit.op!=Operation.CHAT) return null
            if (explicit?.app?.isNotBlank()==true || explicitWhatsapp.containsMatchIn(line) || explicit?.apology==true) return null
            return draft(line,recent.orEmpty())
        }
        if (name.isBlank() || name.equals("pdf",true) || name.equals("ملف pdf",true)) return null
        if (parts.size==1) {
            if (Normalizer.isMultiStep(line)) return clarify()
            return Decision.Run(Task(Skill.OPEN,name))
        }
        val tail=parts.last()
        if (send.matches(tail)) {
            val target=match(name)
            val pkg=(target as? AppMatch.Exact)?.app?.pkg
            if (Messenger.entries.none { it.pkg==pkg }) return Decision.Say("حدّد واتساب العادي ولا واتساب بيزنس عشان أجهز الرسالة.")
            val spec=draft(tail,pkg!!) ?: return clarify()
            return spec
        }
        val steps=join.split(line)
        if(steps.size>PlanSchema.MAX_STEPS) return clarify()
        val apps=steps.map { clause ->
            val hint=appName(clause)?.takeIf { it.isNotBlank() } ?: return clarify()
            val result=match(hint)
            if(result !is AppMatch.Exact) return Decision.Say("محتاجة اسم تطبيق محدد بدل «$hint». ما فتحتش حاجة.")
            result.app
        }
        return Decision.Run(Task(Skill.OPEN,apps.first().label,apps.map { it.pkg }))
    }

    private fun clarify()=Decision.Say("محتاجة توضيح الخطوات. جرّب «افتح واتساب وابعت لأحمد قوله أنا وصلت».")
    private fun draft(line:String,pkg:String):Decision.Prepare? {
        val rest=send.matchEntire(line)?.groupValues?.get(1)?.trim() ?: return null
        if (Regex("""(?i)^(?:ايميل|إيميل|بريد|email|sms|واتس|whatsapp)(?:\s|$)""").containsMatchIn(rest)) return null
        val split=separator.find(rest) ?: implicitBody.find(rest)
        val who=rest.take(split?.range?.first ?: rest.length).trim()
        if(who.length>80 || (split==null && who.split(" ").size>4)) return Decision.Prepare(ActionSpec(Operation.CHAT,body=rest,app=pkg))
        if(who.isBlank()) return null
        val body=split?.let { rest.drop(it.range.last+1) }.orEmpty()
        return Decision.Prepare(ActionSpec(Operation.CHAT,who,body,pkg))
    }
}

/** In-memory package only, bounded to the current unlocked interaction. */
class AppSession {
    private var chat:String?=null
    private var until=0L
    fun opened(pkg:String,now:Long) {
        chat=Messenger.entries.firstOrNull { it.pkg==pkg }?.pkg
        until=now+30_000
    }
    fun recent(now:Long):String? = chat.takeIf { now < until }
    fun clear(){ chat=null; until=0 }
}
