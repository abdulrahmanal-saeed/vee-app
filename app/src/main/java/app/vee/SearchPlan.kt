package app.vee

/** A local goal with a fixed, reviewed set of apps. Decide again after every observation. */
object SearchPlan {
    private val goal=Regex("""^(?:دوري على|دوري علي|ابحثي عن|فين|find|look for) (.{2,60}?) (?:في|جوه|in) (.{1,44}?)(?: (?:ولو ملقتيهاش جربي|ولو ملقتيهوش جربي|ولو مش موجود جربي|otherwise try|or try) (.{1,44}?)(?: (?:أو جربي|او جربي|or try) (.{1,44}))?)?$""",RegexOption.IGNORE_CASE)
    private val extra=Regex("""(?:^| )(?:ولو|وبعدين|جربي|then|otherwise|or try|and select|and find)(?: |$)""",RegexOption.IGNORE_CASE)

    fun parse(line:String):ScreenFind? {
        val text=line.removePrefix("خططي ").trimEnd('؟','?','.').replace('،',' ').replace(Regex("""\s+""")," ")
        val (term,app,other,backup)=goal.matchEntire(text)?.destructured ?: return null
        val names=listOf(app,other,backup).filter{it.isNotBlank()}.map(Spoken::normalized)
        if(names.any{it.isBlank()} || names.distinct().size!=names.size)return null
        if(listOf(term,app,other,backup).any {
            extra.containsMatchIn(it) || UiLookup.hasSensitiveOrBidi(it) || PlanSchema.hasBlockedContent(it)
        })return null
        if(Spoken.normalized(term).length<2 || Spoken.normalized(app).isEmpty() ||
            Spoken.normalized(app)==Spoken.normalized(other))return null
        return ScreenFind(app,term,alternative=other,backup=backup)
    }

    private val pickApp=Regex("""^(?:دوري على|ابحثي عن|find) (.{2,60}) (?:في تطبيق من عندي|in an app)$""",RegexOption.IGNORE_CASE)
    private val shortGoal=Regex("""^(?:فين|دوري على|ابحثي عن|find) (.{2,40})$""",RegexOption.IGNORE_CASE)
    fun shortLabel(input:String):String? {
        val text=Spoken.commandText(input).trimEnd('؟','?','.')
        pickApp.matchEntire(text)?.let {
            val value=it.groupValues[1].trim()
            if(Spoken.normalized(value).length<2 || extra.containsMatchIn(value) ||
                UiLookup.hasSensitiveOrBidi(value) || PlanSchema.hasBlockedContent(value))return null
            return TabNavigation.key(value) ?: value
        }
        val term=shortGoal.matchEntire(text)?.groupValues?.get(1) ?: return null
        return TabNavigation.key(term)
    }

    /** A role affects ordering only. Any permitted launcher app remains selectable. */
    private fun roles(label:String)=when(label){
        "Timer","Stopwatch","World clock","Alarm" -> listOf("منبهات ومؤقت")
        "Downloads","Documents","Files","Folders" -> listOf("ادارة الملفات","تصفح الانترنت")
        "Music","Audio","Playlists","Artists","Podcasts" -> listOf("تشغيل موسيقى","صوت")
        "Photos","Albums" -> listOf("عرض الصور","صور")
        "Videos","Shorts","Subscriptions" -> listOf("مشاهدة فيديو","فيديو")
        "Settings" -> listOf("ضبط الموبايل")
        "History" -> listOf("تصفح الانترنت")
        "News" -> listOf("اخبار")
        "Games" -> listOf("العاب")
        "Calendar","Today","Week","Month","Tasks" -> listOf("انتاجية")
        else -> emptyList()
    }

    fun options(label:String,apps:List<Installed>,book:MemoryBook):List<Installed> {
        val priorities=roles(label)
        return apps.filter { it.pkg!="app.vee" && it.pkg !in book.excluded &&
            !PlanSchema.isBlockedPackage(it.pkg) && it.label.isNotBlank() && !UiLookup.hasSensitiveOrBidi(it.label)
        }.distinctBy { it.pkg }.sortedWith(compareBy<Installed> {
            priorities.indexOf(AppKnowledge.description(it)).takeIf { n -> n>=0 } ?: Int.MAX_VALUE
        }.thenBy { it.label.lowercase() })
    }

    fun preferred(label:String,options:List<Installed>):Installed? {
        val first=roles(label).firstOrNull() ?: return null
        return options.singleOrNull { AppKnowledge.description(it)==first }
    }

    /** Prefer a unique verified history, then a unique app with a matching role. Never guess a tie. */
    fun alternative(term:String,primary:String,apps:List<Installed>,book:MemoryBook,scope:String,today:Long):Installed?{
        val label=TabNavigation.key(term) ?: return null
        val available=options(label,apps,book).filter{it.pkg!=primary && CrossPlan.permitted(it.pkg)}
        val known=book.searchHistory(scope,today).filter{it.key.substringAfter('|')==label}.map{it.value}.toSet()
        val verified=available.filter{it.pkg in known}
        if(verified.isNotEmpty())return verified.singleOrNull()
        for(role in roles(label)){
            val matches=available.filter{AppKnowledge.description(it)==role}
            if(matches.isNotEmpty())return matches.singleOrNull()
        }
        return null
    }

    fun alternatives(term:String,primary:String,apps:List<Installed>,book:MemoryBook,scope:String,today:Long):List<Installed>{
        val first=alternative(term,primary,apps,book,scope,today) ?: return emptyList()
        val second=alternative(term,primary,apps.filterNot{it.pkg==first.pkg},book,scope,today)
        return listOfNotNull(first,second)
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
            val directions=when(direction){
                ""->listOf("down","up")
                "up","down"->listOf(direction)
                "left","right"->emptyList()
                else->return Next.Unclear
            }
            for(d in directions){
                val list=ScreenFind.listFor(pkg,visible,d)
                if(list!=null)return Next.Scroll(list,d)
                if(visible.any { it.scrollable && !it.horizontalOnly && (if(d=="up")it.backward else it.forward) })return Next.Unclear
            }
            val strips=visible.filter{it.horizontalOnly && it.scrollable && (it.canLeft || it.canRight)}
            if(strips.isNotEmpty()){
                val row=strips.singleOrNull() ?: return Next.Unclear
                if(row.nodeId.isBlank() || !row.enabled || row.toggle || row.editable ||
                    visible.any{it.editable} || row.className.substringAfterLast('.') !in
                    setOf("RecyclerView","HorizontalScrollView","ListView","LazyRow"))return Next.Unclear
                if(direction!="left" && row.canRight)return Next.Scroll(row,"right")
                if(direction!="right" && row.canLeft)return Next.Scroll(row,"left")
            }
        }
        return if(hasAlternative)Next.Alternative else Next.Miss
    }

    fun signature(rows:List<RawUiNode>)=rows.map { it.text to it.desc }.hashCode()
}
