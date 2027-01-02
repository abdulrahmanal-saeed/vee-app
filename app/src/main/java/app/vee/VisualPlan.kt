package app.vee

/** Pixel locations are short-lived evidence, never gesture coordinates. */
data class PixelBox(val x:Int,val y:Int,val right:Int,val bottom:Int){
    val valid get()=x>=0 && y>=0 && right>x && bottom>y
    fun encloses(b:PixelBox)=valid && b.valid && b.x>=x && b.y>=y && b.right<=right && b.bottom<=bottom
    fun overlaps(b:PixelBox)=valid && b.valid && x<b.right && y<b.bottom && right>b.x && bottom>b.y
}
data class VisualLine(val text:String,val box:PixelBox,val confidence:Float)
data class WindowRead(val nodes:List<RawUiNode>,val lines:List<VisualLine>,val width:Int,val height:Int,val icons:List<Glyph> = emptyList(),val pixels:List<Byte>?=null,val taken:Long=0)
object VisualPlan {
    const val LIMIT=2
    enum class Action { USE_TREE, READ_WINDOW, STOP }
    fun choose(approved:Boolean,shots:Int,needsHelp:Boolean,privateWindow:Boolean,changed:Boolean):Action=when{
        privateWindow || changed->Action.STOP
        !approved || !needsHelp || shots>=LIMIT -> Action.USE_TREE
        else->Action.READ_WINDOW
    }
    fun readable(lines:List<VisualLine>):List<VisualLine>{
        if(lines.any{UiLookup.hasSensitiveOrBidi(it.text) || PlanSchema.hasBlockedContent(it.text)})return emptyList()
        return lines.filter{it.confidence in 70f..100f && it.box.valid && it.text.length in 2..100}
    }
    fun recoverScroll(next:SearchPlan.Next,pages:Int,previous:Int?,rows:List<RawUiNode>,approved:Boolean):SearchPlan.Next{
        if(next!=SearchPlan.Next.Unclear || !approved || pages !in 1..2 || previous==null ||
            rows.any{it.password || it.editable || UiLookup.hasSensitiveOrBidi(it.text) || UiLookup.hasSensitiveOrBidi(it.desc)} ||
            rows.none{it.text.isNotBlank() || it.desc.isNotBlank()})return next
        return if(previous==SearchPlan.signature(rows))SearchPlan.Next.Alternative else next
    }
    fun replan(semantic:SearchPlan.Next,lines:List<VisualLine>,term:String,blankTree:Boolean,
               hasAlternative:Boolean):SearchPlan.Next {
        if(semantic is SearchPlan.Next.Found || lines.isEmpty())return semantic
        val usable=readable(lines)
        if(usable.isEmpty())return SearchPlan.Next.Unclear
        val count=match(term,usable)
        if(count>0)return SearchPlan.Next.Found(count)
        // No semantic tree: only switch after a readable, stable page with a clear miss.
        if(semantic==SearchPlan.Next.Unclear && blankTree && hasAlternative &&
            usable.size>=2 && usable.size==lines.size)return SearchPlan.Next.Alternative
        return semantic
    }
    fun match(term:String,lines:List<VisualLine>):Int{
        val key=Spoken.normalized(term)
        if(key.length<2 || UiLookup.hasSensitiveOrBidi(term))return 0
        val labels=TabNavigation.equivalents(term).ifEmpty{listOf(key)}
        return readable(lines).count{line->labels.any{" $it " in " "+Spoken.normalized(line.text)+" "}}
    }
    fun enrich(pkg:String,frame:WindowRead):List<RawUiNode>{
        val nodes=frame.nodes
        if(!CrossPlan.permitted(pkg) || nodes.any{it.password || it.editable || it.pkg!=pkg})return nodes
        val window=PixelBox(0,0,frame.width,frame.height)
        // Reject crops, multi-window offsets and scaling. No inference of an offset.
        if(nodes.firstOrNull()?.box!=window || !window.valid)return nodes
        val valid=readable(frame.lines).toSet()
        val glyphs=IconMap.usable(frame)
        val controls=nodes.filter{it.visible && (it.clickable || it.selected) && it.box!=null}
        return nodes.map{n->
            val area=n.box ?: return@map n
            if(n !in controls || !window.encloses(area) || n.parentGroup==0 || n.toggle || !n.enabled || n.scrollable ||
                n.text.isNotBlank() || n.desc.isNotBlank() || n.hint.isNotBlank())return@map n
            val inside=frame.lines.filter{area.overlaps(it.box)}
            if(inside.isEmpty()){
                val icon=glyphs.singleOrNull{area.overlaps(it.box)} ?: return@map n
                if(icon.score<86 || !area.encloses(icon.box) || controls.count{it.box!!.overlaps(icon.box)}!=1 ||
                    glyphs.count{it.name==icon.name}!=1)return@map n
                return@map n.copy(visualLabel=icon.name)
            }
            val line=inside.singleOrNull() ?: return@map n
            if(line !in valid || line.confidence<88f || !area.encloses(line.box) || !ScreenMap.canRequest(line.text) ||
                controls.count{it.box!!.overlaps(line.box)}!=1)return@map n
            n.copy(visualLabel=line.text)
        }
    }
    fun summary(lines:List<VisualLine>,height:Int):String{
        if(height<=0)return ""
        val regions=listOf("فوق","الوسط","تحت")
        return readable(lines).filter{ScreenMap.canRequest(it.text)}.sortedBy{it.box.y}
            .groupBy{(it.box.y*3/height).coerceIn(0,2)}.entries.joinToString("\n"){(i,group)->
                regions[i]+" • "+group.map{it.text}.distinct().take(5).joinToString("، ")
            }
    }
}
