package app.vee

/** A transient map of navigation controls. Nothing from the tree goes to storage. */
object ScreenMap {
    private val nameShape=Regex("""[\p{L}\p{M}][\p{L}\p{M} -]{1,39}""")
    private val effect=Regex("""(?i)(?:delete|remove|submit|allow|approve|grant|accept|confirm|send|install|buy|pay|order|book now|cancel|subscribe|purchase|share|call|dial|transfer|reset|erase|logout|sign out|sign in|login|save changes|start |stop |enable|disable|update now|agree|continue|next|then|احذف|حذف|مسح|امسح|ازال|موافق|سماح|اسمح|تاكيد|اكد|ارسال|ابعت|ارسل|تثبيت|اشتري|شراء|دفع|ادفع|تحويل|احجز|الغاء|الغي|اشترك|شارك|اتصل|اتصال|تسجيل|حفظ التغييرات|ابدا|ايقاف|تفعيل|تعطيل|متابعه|التالي|وبعدين)""")
    private val navMarker=Regex("""(?i)(tablayout|tabwidget|tabbar|tabrow|bottomnavigation|navigationbar|navigationrail|navigationview|(?:^|[/_:.-])(?:tabs?|bottom_nav|bottom_navigation|nav_bar|tab_layout|tab_bar|navigation_rail)(?:$|[_-]))""")
    private val decoration=Regex("""(?i)(?:\s*[,،]\s*|\s+)(?:tab|تبويب)(?:\s+\p{Nd}+\s*(?:of|من|/)\s*\p{Nd}+)?$""")
    fun valid(text:String):Boolean {
        val label=text.trim()
        if(!nameShape.matches(label) || UiLookup.hasSensitiveOrBidi(text) || PlanSchema.hasBlockedContent(text))return false
        return !effect.containsMatchIn(Spoken.normalized(label))
    }
    fun canRequest(text:String)=TabNavigation.key(text)!=null || valid(text)
    private fun canonical(s:String)=TabNavigation.key(s) ?: Spoken.normalized(s)
    data class Choice(val label:String,val node:RawUiNode,val group:Int)
    data class Overview(val choices:List<Choice>,val lists:Int,val fields:Int){
        fun target(label:String)=choices.singleOrNull{canonical(it.label)==canonical(label)}?.node
    }
    private fun safe(n:RawUiNode)=n.enabled && !n.toggle && !n.editable && !n.password && !n.scrollable &&
        !effect.containsMatchIn(n.viewId.substringAfterLast('/').replace('_',' ')) &&
        !UiLookup.hasSensitiveOrBidi(n.hint)
    private fun marker(n:RawUiNode)=navMarker.containsMatchIn(n.viewId) || navMarker.containsMatchIn(n.className) ||
        n.role.equals("tab",true) || n.role.equals("تبويب",true)

    fun inspect(pkg:String,rows:List<RawUiNode>):Overview {
        val empty=Overview(emptyList(),0,0)
        if(!CrossPlan.permitted(pkg) || rows.any{it.visible && it.password})return empty
        val visible=rows.filter{it.pkg==pkg && it.visible}
        val identified=visible.filter{it.nodeId.isNotBlank()}
        val index=identified.associateBy{it.nodeId}
        if(index.size!=identified.size)return empty
        val children=visible.filter{it.parentId.isNotBlank()}.groupBy{it.parentId}
        fun label(root:RawUiNode):String? {
            val names=mutableListOf<String>()
            var visited=0
            fun walk(n:RawUiNode,depth:Int):Boolean{
                if(++visited>14 || depth>5 || !safe(n) || (depth>0 && n.clickable))return false
                for(text in listOf(n.text,n.desc,n.visualLabel))if(text.isNotBlank()){
                    val clean=text.trim().replace(decoration,"")
                    if(!canRequest(clean) || UiLookup.hasSensitiveOrBidi(text))return false
                    names.add(clean)
                }
                return children[n.nodeId].orEmpty().all{walk(it,depth+1)}
            }
            if(!walk(root,0) || names.isEmpty() || names.distinctBy(::canonical).size!=1)return null
            return names.first()
        }
        val result=mutableListOf<Choice>()
        for((key,group) in visible.filter{it.parentGroup>0}.groupBy{it.parentGroup}){
            if(group.size !in 2..10 || group.count{it.selected}!=1)continue
            val controls=group.filter{it.clickable || it.selected}
            if(controls.size<2 || controls.any{!safe(it)})continue
            val names=controls.map{label(it)}
            if(names.any{it==null})continue
            val labels=names.filterNotNull()
            if(labels.distinctBy(::canonical).size!=labels.size)continue
            val host=group.map{it.parentId}.distinct().singleOrNull()?.let(index::get)
            val structural=host!=null && !host.editable && !host.toggle && !host.clickable &&
                (marker(host) || controls.all(::marker))
            if(!structural && (controls.any{it.visualLabel.isNotEmpty()} || labels.any{TabNavigation.key(it)==null}))continue
            controls.forEachIndexed{i,node->result.add(Choice(labels[i],node,key))}
        }
        return Overview(result,visible.count{it.scrollable && it.enabled},visible.count{it.editable && it.enabled})
    }
}
