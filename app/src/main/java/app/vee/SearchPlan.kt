package app.vee

/** A local goal with a fixed, reviewed set of apps. Decide again after every observation. */
object SearchPlan {
    private val goal=Regex("""^(?:دوري على|دوري علي|ابحثي عن|فين|find|look for) (.{2,60}?) (?:في|جوه|in) (.{1,44}?)(?: (?:ولو ملقتيهاش جربي|ولو ملقتيهوش جربي|ولو مش موجود جربي|otherwise try|or try) (.{1,44}))?$""",RegexOption.IGNORE_CASE)
    private val extra=Regex("""(?:^| )(?:ولو|وبعدين|جربي|then|otherwise|or try|and select|and find)(?: |$)""",RegexOption.IGNORE_CASE)

    fun parse(line:String):ScreenFind? {
        val text=line.removePrefix("خططي ").trimEnd('؟','?','.').replace('،',' ').replace(Regex("""\s+""")," ")
        val (term,app,other)=goal.matchEntire(text)?.destructured ?: return null
        if(listOf(term,app,other).any {
            extra.containsMatchIn(it) || UiLookup.hasSensitiveOrBidi(it) || PlanSchema.hasBlockedContent(it)
        })return null
        if(Spoken.normalized(term).length<2 || Spoken.normalized(app).isEmpty() ||
            Spoken.normalized(app)==Spoken.normalized(other))return null
        return ScreenFind(app,term,alternative=other)
    }

    private val shortGoal=Regex("""^(?:فين|دوري على|ابحثي عن|find) (.{2,40})$""",RegexOption.IGNORE_CASE)
    fun shortLabel(input:String):String? {
        val text=Spoken.commandText(input).trimEnd('؟','?','.')
        val term=shortGoal.matchEntire(text)?.groupValues?.get(1) ?: return null
        return TabNavigation.key(term)
    }

    sealed interface Next {
        data class Found(val count:Int):Next
        data class Scroll(val list:RawUiNode,val direction:String):Next
        object Alternative:Next
        object Miss:Next
        object Unclear:Next
    }

    fun decide(pkg:String,term:String,rows:List<RawUiNode>,pages:Int,previous:Int?,
               direction:String,hasAlternative:Boolean):Next {
        val visible=rows.filter { it.visible && it.pkg==pkg }
        if(visible.any { it.password } || visible.none { !it.editable &&
                (it.text.isNotBlank() || it.desc.isNotBlank()) })return Next.Unclear
        val count=ScreenFind.find(pkg,term,visible)
        if(count>0)return Next.Found(count)
        if(previous!=null && signature(visible)==previous)return Next.Unclear
        if(pages<2){
            val directions=if(direction.isEmpty())listOf("down","up") else listOf(direction)
            for(d in directions){
                val list=ScreenFind.listFor(pkg,visible,d)
                if(list!=null)return Next.Scroll(list,d)
                if(visible.any { it.scrollable && (if(d=="up")it.backward else it.forward) })return Next.Unclear
            }
        }
        return if(hasAlternative)Next.Alternative else Next.Miss
    }

    fun signature(rows:List<RawUiNode>)=rows.map { it.text to it.desc }.hashCode()
}
