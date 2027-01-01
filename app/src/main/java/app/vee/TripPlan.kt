package app.vee

data class TripPlan(val origin:String, val destination:String, val recipient:String, val walking:Boolean=false) {
    val needsStart get()=Spoken.normalized(origin) in setOf("هنا","موقعي","مكاني","الموقع الحالي","موقعي الحالي")
    fun withStart(place:String):TripPlan? {
        val value=place.trim()
        if(value.length !in 2..80 || UiLookup.hasSensitiveOrBidi(value) || PlanSchema.hasBlockedContent(value) ||
            Spoken.normalized(value)==Spoken.normalized(destination))return null
        return copy(origin=value).takeUnless { it.needsStart }
    }
    val mode get()=if(walking)"مشي" else "بالعربية"
    fun draft(route:TravelEstimate)=ActionSpec(Operation.CHAT,target=recipient,
        body="الطريق من $origin لـ $destination $mode حوالي "+route.label+".",authored=true)

    companion object {
        const val EXAMPLE="شوفي من محطة مصر لمكتبة إسكندرية بالعربية كام كيلو وهناخد وقت قد إيه، وجهّزي رسالة لأحمد بالتفاصيل"
        private val command=Regex("""^(?:(?:شوفي|شوف|احسبي|هاتي)(?:لي)? )?(?:الطريق )?من (.{1,80}?) (?:الى |إلى |لـ? ?)(.{1,80}?) (بالعربية|بالعربيه|بالسيارة|مشي|مشيا)(?: .{0,65}?)? ?و?جهز[ي]? (?:لي )?(?:رسالة|رساله|مسج)(?: واتساب)? ل[ـ ]?(.{1,45}?)(?: (?:على واتساب|علي واتساب|بالتفاصيل|بالوقت والمسافة)){0,2}$""")
        fun parse(raw:String):TripPlan? {
            if(raw.length>330)return null
            val line=Spoken.commandText(raw).replace(Regex("[ًٌٍَُِّْ]+"),"").replace(Regex("[،؟!.,]+")," ").trim().replace(Regex(" +")," ")
            val explicit=command.matchEntire(line)
            val short=if(explicit==null && line.startsWith("شوفي الطريق ل"))
                command.matchEntire(line.replaceFirst("شوفي الطريق ل","شوفي من هنا ل")) else null
            val (from,to,mode,who)=(explicit ?: short)?.destructured ?: return null
            if(listOf(from,to,who).any { it.isBlank() || UiLookup.hasSensitiveOrBidi(it) || PlanSchema.hasBlockedContent(it) }) return null
            return TripPlan(from,to,who,mode.startsWith("مش"))
        }
    }
}

data class TravelEstimate(val km:Double,val minutes:Int) {
    val label get()=(if(km%1.0==0.0) km.toInt().toString() else km.toString())+" كم • $minutes "+if(minutes%100 in 3..10)"دقايق" else "دقيقة"
    companion object {
        private val distance=Regex("""(?<![\d.])(\d{1,4}(?:\.\d{1,2})?)\s*(?:km|كم|كلم|كيلومتر)(?!\p{L})""")
        private val duration=Regex("""(?<![\d.])(\d{1,3})\s*(?:min(?:ute)?s?|دقيق[ةه]|دقائق|دقايق|د)(?!\p{L})""")
        private val hours=Regex("""(?<![\d.])(\d{1,2})\s*(?:h|hrs?|hours?|ساع[ةه]|ساعات|س)(?!\p{L})""")
        private val unsupported=Regex("""\d\s*[-–:]\s*\d|[-–]\s*\d|[+]\s*\d""")
        // Never join numbers across rows or use the first of several routes.
        fun parse(row:String):TravelEstimate? {
            if(row.length>240)return null
            val text=Normalizer.digits(row).lowercase().replace('\u00a0',' ').replace('\u202f',' ').replace('٫','.').replace(Regex("(?<=\\d),(?=\\d)"),".")
            if(unsupported.containsMatchIn(text))return null
            val d=distance.findAll(text).singleOrNull() ?: return null
            val h=hours.findAll(text).toList()
            val t=duration.findAll(text).toList()
            if(h.size>1 || t.size>1 || h.isEmpty() && t.isEmpty())return null
            val remaining=hours.replace(distance.replace(duration.replace(text,""),""),"")
            if(remaining.any(Char::isDigit) || Regex("""ساع[هة]|ساعات|hours?|دقيق|mins?""").containsMatchIn(remaining))return null
            val km=d.groupValues[1].toDoubleOrNull() ?: return null
            val part=t.singleOrNull()?.groupValues?.get(1)?.toIntOrNull() ?: 0
            if(h.isNotEmpty() && part>=60)return null
            val minutes=(h.singleOrNull()?.groupValues?.get(1)?.toIntOrNull() ?: 0)*60+part
            return if(km>0 && minutes>0) TravelEstimate(km,minutes) else null
        }
        fun candidates(nodes:List<RawUiNode>,pkg:String):List<TravelEstimate> =
            nodes.asSequence().filter { it.pkg==pkg && it.visible && !it.password && !it.editable }
                .mapNotNull { n ->
                    val combined=listOf(n.text,n.desc).mapNotNull(::parse).distinct()
                    if(combined.isNotEmpty())combined.singleOrNull()
                    else parse(n.text+" "+n.desc)
                }.distinct().take(5).toList()
    }
}
