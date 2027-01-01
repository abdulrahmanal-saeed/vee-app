package app.vee

/** Only compare explicit endpoint labels. Unrelated pins and alternative routes aren't evidence. */
object MapRoute {
    private fun key(s:String) = s.lowercase().trim().replace(Regex("[أإآ]"),"ا")
        .replace(Regex("[ًٌٍَُِّْـ]"),"").replace(Regex("\\s+")," ")
        .replace("الاسكندرية","اسكندرية")
        .let { when(it) {
            "library of alexandria","bibliotheca alexandrina" -> "مكتبة اسكندرية"
            else -> it
        } }
    fun needsCity(s:String) = key(s)=="محطة مصر"
    private val start=Regex("^(?:start location|starting point|نقطة البداية|موقع البدء|نقطة الانطلاق)[,:،] +(.+)$")
    private val end=Regex("^(?:destination|الوجهة|وجهة الوصول)[,:،] +(.+)$")
    private val mode=Regex("^(driving mode|walking mode|وضع القيادة|وضع المشي|بالسيارة|المشي)[:،,] *(.+)$")
    private val metric=Regex("""^\(?\s*\d+(?:[.,٫]\d+)?\s*(?:كم|km|كلم|كيلومتر)\s*\)?$""")
    private val time=Regex("""^[\d\s]+(?:h|hrs?|hours?|س|ساعة|ساعات|min(?:ute)?s?|د|دقيقة|دقائق)(?:\s*و?\s*\d+\s*(?:min(?:ute)?s?|د|دقيقة|دقائق))?$""")
    fun verified(trip:TripPlan, nodes:List<RawUiNode>, pkg:String):TravelEstimate? {
        if(needsCity(trip.origin) || needsCity(trip.destination)) return null
        val safe=nodes.filter { it.visible && !it.password && it.pkg==pkg }
        fun endpoint(pattern:Regex)=safe.mapNotNull { pattern.matchEntire(key(it.desc))?.groupValues?.get(1)?.let(::key) }.distinct().singleOrNull()
        if(endpoint(start)!=key(trip.origin) || endpoint(end)!=key(trip.destination)) return null
        val selection=safe.filter { it.selected }.mapNotNull { mode.matchEntire(key(it.desc)) }.singleOrNull() ?: return null
        val (kind,eta)=selection.destructured
        if(trip.walking!=(kind in setOf("walking mode","وضع المشي","المشي")))return null
        val minutes=TravelEstimate.parse("$eta 1 km")?.minutes ?: return null
        val rows=safe.filter { !it.editable && !it.selected }
        val options=rows.mapNotNull { node ->
            val parts=listOf(node.text,node.desc).filter(String::isNotBlank).distinct()
            parts.mapNotNull(TravelEstimate::parse).distinct().singleOrNull()
                ?.takeIf { parts.size==1 || parts.all { p -> TravelEstimate.parse(p)==it } }
        }.toMutableSet()
        // Fallback for Maps layouts with exactly two children in the summary row.
        for(pair in rows.filter { it.pairId>0 }.groupBy { it.pairId }.values){
            if(pair.size>2)continue
            if(pair.size!=2)continue
            val (left,right)=pair.sortedBy { it.leftEdge }
            if(left.rightEdge!=right.leftEdge || left.rightEdge<=left.leftEdge || right.rightEdge<=right.leftEdge)continue
            val parts=pair.mapNotNull { n ->
                listOf(n.text,n.desc).filter(String::isNotBlank).map {
                    Normalizer.digits(it).lowercase().replace('\u00a0',' ').replace('\u202f',' ').trim()
                }.distinct().singleOrNull()
            }
            val distance=parts.singleOrNull(metric::matches) ?: continue
            val duration=parts.singleOrNull(time::matches) ?: continue
            TravelEstimate.parse("$duration $distance")?.let(options::add)
        }
        return options.singleOrNull()?.takeIf { it.minutes==minutes }
    }
}
