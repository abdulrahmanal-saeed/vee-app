package app.vee

/** Only a package, a navigation verb, a fixed vocabulary label and a direction survive. */
object RouteLearning {
    private val packagePattern=Regex("[A-Za-z][A-Za-z0-9_]*(?:[.][A-Za-z0-9_]+)+")
    private fun token(step:CrossStep):String?{
        val r=step.request
        if(!CrossPlan.permitted(step.pkg) || !packagePattern.matches(step.pkg) || step.pkg.length>180 ||
            r.followUp.isNotEmpty() || r.direction !in listOf("","up","down"))return null
        val label=if(r.term.isEmpty())"" else TabNavigation.key(r.term) ?: return null
        val op=when{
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
            CrossStep(ScreenFind(pkg,label,verb=="tab",dir),pkg,null)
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
        val first=token(CrossStep(request,pkg,null)) ?: return null
        return book.items.filter{it.type==MemoryType.ROUTE && it.key.substringBefore(';')==first &&
            replay(book,it,scope,day)!=null}.singleOrNull()
    }
    fun ideas(book:MemoryBook,scope:String,day:Long)=book.items.filter{replay(book,it,scope,day)!=null}.take(3)

    /** A fallback is optional, visible in review and never inferred for a dependent next step. */
    fun suggest(steps:List<CrossStep>,apps:List<Installed>,book:MemoryBook,scope:String,day:Long)=
        steps.mapIndexed{i,step->
            val r=step.request
            if(step.alternative!=null || r.navigate || r.direction.isNotBlank() || r.term.isBlank() ||
                steps.getOrNull(i+1)?.pkg==step.pkg)step
            else step.copy(alternative=SearchPlan.alternative(r.term,step.pkg,apps,book,scope,day)?.pkg)
        }
}
