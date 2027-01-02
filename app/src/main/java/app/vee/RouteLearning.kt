package app.vee

/** Only a package, a navigation verb, a fixed vocabulary label and a direction survive. */
object RouteLearning {
    const val SLOT="__query__"
    fun safeTerm(input:String)=input.length in 2..60 && input!=SLOT && Spoken.normalized(input).length>=2 &&
        input.none{it.isISOControl()} && !UiLookup.hasSensitiveOrBidi(input) && !PlanSchema.hasBlockedContent(input) &&
        !OpenTools.separator.containsMatchIn(input)

    fun template(steps:List<CrossStep>):List<CrossStep>?=steps.map { step->
        val r=step.request
        val clean=when{
            r.followUp.isNotBlank() -> {
                if(!r.navigate || r.direction.isNotEmpty() || !safeTerm(r.followUp))return null
                r.copy(followUp=SLOT)
            }
            !r.navigate && r.term.isNotBlank() && TabNavigation.key(r.term)==null -> {
                if(!safeTerm(r.term))return null
                r.copy(term=SLOT)
            }
            else -> r
        }
        step.copy(request=clean)
    }
    fun needsInput(r:ScreenFind)=r.term==SLOT || r.followUp==SLOT
    fun bind(steps:List<CrossStep>,values:Map<Int,String>):List<CrossStep>?{
        return steps.mapIndexed{i,step->
            val r=step.request
            if(!needsInput(r))step else {
                val value=values[i]?.trim()?.takeIf(::safeTerm) ?: return null
                step.copy(request=if(r.term==SLOT)r.copy(term=value) else r.copy(followUp=value))
            }
        }
    }
    private val packagePattern=Regex("[A-Za-z][A-Za-z0-9_]*(?:[.][A-Za-z0-9_]+)+")
    private fun token(step:CrossStep):String?{
        val r=step.request
        if(!CrossPlan.permitted(step.pkg) || !packagePattern.matches(step.pkg) || step.pkg.length>180 ||
            (r.followUp.isNotEmpty() && (r.followUp!=SLOT || !r.navigate || r.direction.isNotEmpty())) || r.direction !in listOf("","up","down"))return null
        val label=when{
            r.term.isEmpty()->""
            r.term==SLOT && !r.navigate->SLOT
            else->TabNavigation.key(r.term) ?: return null
        }
        val op=when{
            r.navigate && label.isNotEmpty() && r.followUp==SLOT->"tabFind"
            r.navigate && label.isNotEmpty()->"tab"
            r.navigate->return null
            label.isNotEmpty() && r.direction.isEmpty()->"find"
            label.isNotEmpty()->return null
            r.direction.isNotEmpty()->"scroll"
            else->"open"
        }
        return listOf(step.pkg,op,label,r.direction).joinToString("|")
    }
    fun key(steps:List<CrossStep>):String?{
        if(steps.size !in 2..6 || steps.map{it.pkg}.distinct().size<2)return null
        val parts=steps.map{token(it) ?: return null}
        if(parts.distinct().size!=parts.size || parts.all{it.contains("|open|")})return null
        return parts.joinToString(";")
    }
    fun decode(key:String):List<CrossStep>?{
        if(key.length !in 1..1450)return null
        val steps=key.split(';').map{raw->
            val parts=raw.split('|')
            if(parts.size!=4)return null
            val (pkg,verb,label,dir)=parts
            CrossStep(ScreenFind(pkg,label,verb=="tab" || verb=="tabFind",dir,if(verb=="tabFind")SLOT else ""),pkg,null)
        }
        return steps.takeIf{key(it)==key}
    }
    fun replay(book:MemoryBook,item:MemoryItem,scope:String,day:Long):List<CrossStep>?{
        if(!book.enabled || item !in book.items || item.type!=MemoryType.ROUTE || item.scope!=scope ||
            item.count<3 || item.origin!=Origin.VERIFIED || item.lastDay !in (day-14)..day)return null
        val steps=decode(item.key) ?: return null
        return steps.takeIf{it.first().pkg==item.value && it.all{step->book.canLearn(step.pkg)}}
    }
    fun continuation(book:MemoryBook,scope:String,day:Long,pkg:String,request:ScreenFind):MemoryItem?{
        if(request.alternative.isNotBlank() || request.followUp.isNotBlank())return null
        val first=token(template(listOf(CrossStep(request,pkg,null)))?.singleOrNull() ?: return null) ?: return null
        return book.items.filter{it.type==MemoryType.ROUTE && it.key.substringBefore(';')==first &&
            replay(book,it,scope,day)!=null}.singleOrNull()
    }
    fun timely(book:MemoryBook,scope:String,day:Long,hour:Int):MemoryItem?{
        if(hour !in 0..23)return null
        return book.items.singleOrNull{it.type==MemoryType.ROUTE && it.lastDay in (day-7) until day &&
            it.missedDay<it.lastDay && it.timeHits>=3 && it.timeBand==hour/4 && replay(book,it,scope,day)!=null}
    }
    fun ideas(book:MemoryBook,scope:String,day:Long)=book.items.filter{replay(book,it,scope,day)!=null}.take(3)

    /** A fallback is optional, visible in review and never inferred for a dependent next step. */
    fun suggest(steps:List<CrossStep>,apps:List<Installed>,book:MemoryBook,scope:String,day:Long)=
        steps.mapIndexed{i,step->
            val r=step.request
            if(step.alternative!=null || r.navigate || r.direction.isNotBlank() || r.term.isBlank() ||
                steps.getOrNull(i+1)?.pkg==step.pkg)step
            else {
                val choices=SearchPlan.alternatives(r.term,step.pkg,apps,book,scope,day)
                step.copy(alternative=choices.firstOrNull()?.pkg,backup=choices.getOrNull(1)?.pkg)
            }
        }
}
