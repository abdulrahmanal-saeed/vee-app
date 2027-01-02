package app.vee

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/** Search visible labels, never type into a field or click an inferred target. */
data class ScreenFind(val app:String,val term:String,val navigate:Boolean=false,val direction:String="",val followUp:String="",val alternative:String="",val backup:String="") {
    companion object {
        private val command=Regex("""^افتحي? (.{1,44}?) و(?:دوري|دور|ابحثي|ابحث) (?:على|علي|عن) (.{2,60})$""")
        private val english=Regex("""^open (.{1,44}?) and find (.{2,60})$""",RegexOption.IGNORE_CASE)
        private val tab=Regex("""^(?:افتحي? (.{1,44}?) و(?:اختاري|اختار|افتحي|افتح) (?:تبويب|قسم) |open (.{1,44}?) and select )(.{2,40})$""",RegexOption.IGNORE_CASE)
        private val scroll=Regex("""^(?:افتحي? (.{1,44}?) و(?:انزلي|انزل|اطلعي|اطلع|مرري) (لتحت|لفوق)|open (.{1,44}?) and scroll (up|down))$""",RegexOption.IGNORE_CASE)
        private val tabScroll=Regex("""^(.{1,108}?) (?:وبعدين (انزلي لتحت|اطلعي لفوق)|then scroll (up|down))$""",RegexOption.IGNORE_CASE)
        private val follow=Regex("""^(.{1,108}?) (?:وبعدين دوري على|ودوري على|وابحثي عن|then find|and find) (.{2,60})$""",RegexOption.IGNORE_CASE)
        fun parse(input:String):ScreenFind? {
            val line=Spoken.commandText(input).trim()
            SearchPlan.parse(line)?.let { return it }
            tabScroll.matchEntire(line)?.let {
                val (base,ar,en)=it.destructured
                if(!tab.matches(base) || tabScroll.matches(base) || follow.matches(base))return null
                val request=parse(base)?.takeIf { r -> r.navigate && r.followUp.isBlank() } ?: return null
                return request.copy(direction=if(ar=="اطلعي لفوق" || en.equals("up",true))"up" else "down")
            }
            scroll.matchEntire(line)?.let {
                val (ar,d,en,eng)=it.destructured
                val name=ar.ifBlank { en }.trim()
                if(name.isBlank() || UiLookup.hasSensitiveOrBidi(name) || PlanSchema.hasBlockedContent(name))return null
                val up=d=="لفوق" || eng.equals("up",true)
                if((line.contains("وانزل") && up) || (line.contains("واطلع") && !up))return null
                return ScreenFind(name,"",direction=if(up)"up" else "down")
            }
            val chain=follow.matchEntire(line)
            val nav=tab.matchEntire(chain?.groupValues?.get(1) ?: line)
            val after=if(nav!=null)chain?.groupValues?.get(2)?.trim().orEmpty() else ""
            if(after.isNotEmpty() && (Spoken.normalized(after).length<2 || UiLookup.hasSensitiveOrBidi(after) ||
                PlanSchema.hasBlockedContent(after) || follow.matches(after)))return null
            val match=nav ?: command.matchEntire(line) ?: english.matchEntire(line) ?: return null
            val app=match.groupValues[1].ifBlank { match.groupValues[2] }
            val term=match.groupValues.last()
            if(nav!=null && !ScreenMap.canRequest(term))return null
            if(UiLookup.hasSensitiveOrBidi(app) || PlanSchema.hasBlockedContent(app))return null
            if(UiLookup.hasSensitiveOrBidi(term) || PlanSchema.hasBlockedContent(term) || Spoken.normalized(term).length<2)return null
            return ScreenFind(app.trim(),term,nav!=null,followUp=after)
        }
        fun confirmsScroll(direction:String,started:Long,eventTime:Long,deltaY:Int)=
            started>=0 && eventTime>=started && when(direction){
                "up" -> deltaY<0
                "down" -> deltaY>0
                else -> false
            }
        fun listFor(pkg:String,rows:List<RawUiNode>,direction:String):RawUiNode? {
            val all=rows.filter { it.pkg==pkg && it.visible && !it.password && it.nodeId.isNotEmpty() }
            val byId=all.associateBy { it.nodeId }
            val eligible=all.filter { it.scrollable && !it.horizontalOnly && !it.editable && it.enabled && !it.toggle &&
                when(direction){ "up" -> it.backward; "down" -> it.forward; else -> false } }
            val parents=mutableSetOf<String>()
            for(node in eligible){
                var id=node.parentId
                while(id.isNotEmpty() && parents.add(id))id=byId[id]?.parentId ?: break
            }
            return eligible.singleOrNull { it.nodeId !in parents }
        }
        fun find(pkg:String,term:String,nodes:List<RawUiNode>):Int {
            val key=Spoken.normalized(term)
            if(key.length<2)return 0
            val terms=listOf(setOf("بحث","search"),setOf("البطارية","بطارية","battery"),setOf("الإعدادات","إعدادات","settings"))
                .map { group-> group.map(Spoken::normalized) }.firstOrNull { key in it } ?: TabNavigation.equivalents(term).ifEmpty { listOf(key) }
            return nodes.count { n -> n.pkg==pkg && n.visible && !n.password && !n.editable &&
                listOf(n.text,n.desc).any { it.isNotBlank() && !UiLookup.hasSensitiveOrBidi(it) &&
                    terms.any { label -> (" "+Spoken.normalized(it)+" ").contains(" $label ") } } }
        }
    }
}

object ScreenVisit {
    private var session:Visit?=null
    private var outcome:String?=null
    fun takeResult():String?=outcome.also { outcome=null }
    private val handler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private class Visit(var pkg:String,val term:String,val until:Long,val navigate:Boolean,val scope:String,val direction:String,val followUp:String,alternative:String?,backup:String?=null){
        val trail=SearchTrail(pkg,listOfNotNull(alternative,backup))
        var route:Route?=null
        var visual=false
        var guide=""
        var canvasTap=false
        var canvasVerify=false
        var firstFrame:WindowRead?=null
        var inferred=false
        var shots=0
        var reading=false
        var changed=false
        var frame:WindowRead?=null
        var unreadable=false
        var explore:java.lang.ref.WeakReference<ExploreActivity>?=null
        var probes=0
        var emptyChecks=0
        var switched=false
        var searchDirection=""
        var lastPage:Int?=null
        var tabConfirmed=false
        var window:Int?=null
        var scrollStarted=-1L
        var scrollAttempted=false
        var scrolled=false
        var scrollTarget:android.view.accessibility.AccessibilityNodeInfo?=null
        var attempted=false
        var rescanned=false
        var scheduled=false
        var pages=0

    }
    private class Route(val steps:List<CrossStep>,val scope:String,val expires:Long,val visual:Boolean,val canvasIndex:Int,var index:Int=0,var shots:Int=0){
        val confirmed=mutableListOf<CrossStep>()
        val started=SystemClock.elapsedRealtime()
        var alternatives=0
        var scrolls=0
        var learn=true
    }
    fun chain(c:Activity,steps:List<CrossStep>,visual:Boolean=false,canvasIndex:Int=-1):Boolean{
        if(canvasIndex != -1 && (!visual || !WindowReader.available(c) ||
            steps.getOrNull(canvasIndex)?.request?.let(CanvasAction::eligible)!=true))return false
        if(session!=null || !CrossPlan.allowed(c,steps))return false
        outcome=null
        return nextApp(c,Route(steps,c.currentStyle().name,SystemClock.elapsedRealtime()+72000,visual,canvasIndex))
    }
    private fun nextApp(c:android.content.Context,route:Route):Boolean{
        val now=SystemClock.elapsedRealtime()
        if(now>=route.expires || route.scope!=c.currentStyle().name || !CrossPlan.allowed(c,route.steps.drop(route.index)))return false
        val step=route.steps[route.index]
        val r=step.request
        val intent=c.packageManager.getLaunchIntentForPackage(step.pkg) ?: return false
        if(intent.component?.packageName!=step.pkg)return false
        val v=Visit(step.pkg,r.term,minOf(now+12000,route.expires),r.navigate,route.scope,r.direction,r.followUp,step.alternative,step.backup)
        v.route=route
        v.visual=route.visual && (route.canvasIndex<0 || route.index==route.canvasIndex)
        v.canvasTap=route.index==route.canvasIndex
        if(v.canvasTap)v.guide=TabNavigation.key(r.term) ?: return false
        v.shots=route.shots
        session=v
        handler.postDelayed({if(session===v)cancel()},v.until-now)
        return runCatching{
            val same=route.steps.getOrNull(route.index-1)?.pkg==step.pkg &&
                ChatAccess.current?.rootInActiveWindow?.packageName?.toString()==step.pkg
            if(!same)c.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            probe(v)
            true
        }.getOrElse {cancel();false}
    }
    private fun probe(v:Visit){
        val pkg=v.pkg
        handler.postDelayed({
            if(session!==v || v.pkg!=pkg || v.window!=null || v.scheduled)return@postDelayed
            val c=ChatAccess.current ?: return@postDelayed cancel()
            if(!TaskClock.unlocked(c) || SystemClock.elapsedRealtime()>=v.until)return@postDelayed cancel()
            val root=runCatching{c.rootInActiveWindow}.getOrNull()
            if(root?.packageName?.toString()==pkg){
                v.window=root.windowId
                v.scheduled=true
                handler.postDelayed(scan,180)
            }else if(++v.probes<4)probe(v)
        },if(v.probes==0)500L else 900L)
    }
    private fun complete(c:ChatAccess,v:Visit,ok:Boolean):Boolean{
        val route=v.route ?: return false
        cancel()
        if(!TaskClock.unlocked(c) || route.scope!=c.currentStyle().name)return true
        if(ok){
            if(v.pkg !in c.book().excluded && c.book().canLearn(v.pkg)){
                c.observeSuccess("launch_app")
                if(v.attempted && !v.inferred)c.observeSuccess("tap_node")
                if(v.scrolled)c.observeSuccess("scroll")
            }
            if(v.inferred || !c.book().canLearn(v.pkg))route.learn=false
            route.confirmed.add(route.steps[route.index].copy(pkg=v.pkg,alternative=null,backup=null))
            route.index++
            if(route.index==route.steps.size && route.learn && Domain.AUTO !in SkillClock.off(c) &&
                Domain.VISION !in SkillClock.off(c)){
                val stamp=java.time.LocalDateTime.now()
                c.changeBook{it.verifiedRoute(route.confirmed,route.scope,stamp.toLocalDate().toEpochDay(),stamp.hour)}
            }
            if(route.index<route.steps.size && nextApp(c,route))return true
        }
        outcome="اتأكدت من "+route.index+" من "+route.steps.size+" خطوات."+
            if(route.index==route.steps.size)" خلصت الخطة." else " وقفت عند الخطوة "+(route.index+1)+" من غير تكرار."
        outcome=outcome.orEmpty()+"\nالوقت من بداية التنفيذ "+(SystemClock.elapsedRealtime()-route.started)+
            " مللي ثانية • تمريرات "+route.scrolls+" • بدائل "+route.alternatives+" • محاولات قراءة بصرية "+route.shots
        val review=c.getSystemService(android.app.ActivityManager::class.java).appTasks.singleOrNull{
            it.taskInfo.topActivity?.className==CrossReview::class.java.name
        }
        if(review!=null)review.moveToFront() else Toast.makeText(c,outcome,Toast.LENGTH_LONG).show()
        return true
    }
    fun cancel(){session=null;handler.removeCallbacksAndMessages(null)}
    private fun enabled(c:android.content.Context,navigate:Boolean,direction:String,followUp:String):Boolean {
        val ids=mutableListOf("launch_app","get_screen_info")
        if(navigate)ids.add("tap_node")
        if(!navigate || direction.isNotBlank() || followUp.isNotBlank())ids.add("scroll")
        if(navigate && (direction.isNotBlank() || followUp.isNotBlank()))ids.add("screen_run_segment")
        return ids.all { ToolCatalog.available(c,it) }
    }
    fun explore(c:ExploreActivity,pkg:String,visual:Boolean=false,guide:String="",tap:Boolean=false):Boolean{
        if(tap && (!visual || guide !in CanvasAction.names || !WindowReader.available(c) || !ToolCatalog.available(c,"tap_node")))return false
        if(session!=null || !CrossPlan.permitted(pkg) || !TaskClock.unlocked(c) || ChatAccess.current?.busy()!=false ||
            PlanRunner.isActive() || Handoff.current!=null || pkg in c.book().excluded || Domain.VISION in SkillClock.off(c) ||
            !ToolCatalog.available(c,"launch_app") || !ToolCatalog.available(c,"get_screen_info"))return false
        val intent=c.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        if(intent.component?.packageName!=pkg)return false
        val v=Visit(pkg,"",SystemClock.elapsedRealtime()+12000,false,c.currentStyle().name,"","",null)
        v.visual=visual
        v.guide=guide
        v.canvasTap=tap
        v.explore=java.lang.ref.WeakReference(c)
        outcome=null
        session=v
        handler.postDelayed({if(session===v)cancel()},12000)
        return runCatching{c.startActivity(intent);probe(v);true}.getOrElse{cancel();false}
    }
    fun begin(c:Activity,pkg:String,term:String,navigate:Boolean=false,direction:String="",followUp:String="",alternative:String?=null,visual:Boolean=false,backup:String?=null):Boolean {
        if(!enabled(c,navigate,direction,followUp))return false
        val review=CrossStep(ScreenFind(pkg,term,navigate,direction,followUp),pkg,alternative,backup)
        if(!review.validTargets() || review.candidates.any{it in c.book().excluded ||
            c.packageManager.getLaunchIntentForPackage(it)?.component?.packageName!=it})return false
        if(!TaskClock.unlocked(c) || ChatAccess.current==null || PlanRunner.isActive() ||
            Domain.VISION in SkillClock.off(c) || pkg in c.book().excluded || PlanSchema.isBlockedPackage(pkg))return false
        val intent=c.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        if(intent.component?.packageName!=pkg)return false
        cancel()
        outcome=null
        val visit=Visit(pkg,term,SystemClock.elapsedRealtime()+12_000,navigate,c.currentStyle().name,direction,followUp,alternative,backup)
        visit.visual=visual
        session=visit
        handler.postDelayed({if(session===visit)cancel()},12_000)
        return runCatching {c.startActivity(intent);probe(visit);true}.getOrElse {cancel();false}
    }
    fun observe(c:ChatAccess,pkg:String,event:AccessibilityEvent){
        if(pkg!=c.packageName)CanvasGuide.clear()
        val type=event.eventType
        val v=session ?: return
        if(v.canvasTap && v.attempted)return
        if(pkg!=v.pkg){
            if(v.window!=null && type==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)cancel()
            return
        }
        if(v.reading){
            if(type==AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED || type==AccessibilityEvent.TYPE_VIEW_SCROLLED ||
                event.windowId!=v.window)v.changed=true
            return
        }
        if(v.scheduled && !v.scrollAttempted && type==AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)return
        if(!TaskClock.unlocked(c) || SystemClock.elapsedRealtime()>=v.until || v.pkg in c.book().excluded)return cancel()
        if(v.window==null)v.window=c.rootInActiveWindow?.takeIf { it.packageName?.toString()==pkg }?.windowId ?: return
        if(v.scrollAttempted && v.direction.isNotEmpty() && type==AccessibilityEvent.TYPE_VIEW_SCROLLED &&
            event.windowId==v.window && v.scrollTarget!=null && event.source==v.scrollTarget){
            if(ScreenFind.confirmsScroll(v.direction,v.scrollStarted,event.eventTime,event.scrollDeltaY))v.scrolled=true
        }
        if(!v.scheduled){v.scheduled=true;handler.postDelayed(scan,650)}
    }
    private fun scheduleRescan(){session?.scheduled=true;handler.removeCallbacks(scan);handler.postDelayed(scan,800)}
    private fun visualRead(c:ChatAccess,v:Visit,rows:List<RawUiNode>){
        val window=v.window ?: return cancel()
        val pkg=v.pkg
        v.reading=true
        v.changed=false
        v.shots++
        v.route?.shots=v.shots
        fun valid():Boolean{
            if(session!==v || !v.reading || v.pkg!=pkg || v.scope!=c.currentStyle().name || SystemClock.elapsedRealtime()>=v.until ||
                !TaskClock.unlocked(c) || pkg in c.book().excluded || c.busy() || PlanRunner.isActive())return false
            val root=c.rootInActiveWindow ?: return false
            return root.windowId==window && root.packageName?.toString()==pkg
        }
        WindowReader.read(c,pkg,window,::valid,v.canvasTap,v.firstFrame!=null){result->
            if(session!==v)return@read
            if(!valid()){cancel();return@read}
            v.reading=false
            if(v.changed){
                if(!v.canvasTap && v.shots<VisualPlan.LIMIT)scheduleRescan() else {
                    cancel()
                    if(v.canvasTap && TaskClock.unlocked(c))
                        Toast.makeText(c,"الشاشة اتغيّرت. ما ضغطتش.",Toast.LENGTH_SHORT).show()
                }
                return@read
            }
            v.frame=result.copy(nodes=rows)
            handler.post(scan)
        }
    }
    private val scan:Runnable=Runnable {
        val v=session ?: return@Runnable
        if(v.reading || (v.canvasTap && v.attempted && !v.canvasVerify))return@Runnable
        v.scheduled=false
        val c=ChatAccess.current ?: return@Runnable cancel()
        runCatching {
            val now=SystemClock.elapsedRealtime()
            val current=v.route?.let{it.steps[it.index]}
            if(current!=null){
                if(Domain.AUTO in SkillClock.off(c) || !current.tools.all{ToolCatalog.available(c,it)})return@Runnable cancel()
            }else if(v.explore!=null){
                if(!ToolCatalog.available(c,"launch_app") || !ToolCatalog.available(c,"get_screen_info"))return@Runnable cancel()
            }else if(!enabled(c,v.navigate,v.direction,v.followUp))return@Runnable cancel()
            if(now>=v.until || v.scope!=c.currentStyle().name || !TaskClock.unlocked(c) || c.busy() || PlanRunner.isActive() ||
                v.pkg in c.book().excluded || Domain.VISION in SkillClock.off(c))return@Runnable cancel()
            val root=c.rootInActiveWindow
            if(root==null){
                if(v.emptyChecks++<2)scheduleRescan() else cancel()
                return@Runnable
            }
            if(root.packageName?.toString()!=v.pkg || root.windowId!=v.window)return@Runnable cancel()
            if(current!=null && v.term.isBlank() && v.direction.isEmpty()){
                complete(c,v,true)
                return@Runnable
            }
            val tree=UiDriver.collectTree(root,v.pkg,visual=v.visual)
            val original=tree.rawNodes.filter { it.pkg==v.pkg && it.visible && !it.password }
            val frame=v.frame
            v.frame=null
            if(frame!=null && (frame.nodes!=original || !WindowReader.available(c)))return@Runnable cancel()
            val rows=if(frame!=null)VisualPlan.enrich(v.pkg,frame) else original
            if(tree.hasPassword || tree.incomplete && (v.navigate || v.explore!=null))return@Runnable cancel()
            if(rows.isEmpty() && !v.attempted && !v.scrollAttempted && v.emptyChecks++<2){
                scheduleRescan()
                return@Runnable
            }
            val searchTerm=v.followUp.ifBlank{v.term}
            if(v.visual && !v.canvasVerify && frame==null && !v.unreadable && v.shots<VisualPlan.LIMIT){
                val needs=when{
                    v.explore!=null->true
                    v.navigate && !v.tabConfirmed->TabNavigation.target(v.pkg,v.term,rows)==null
                    v.direction.isNotEmpty()->false
                    else->ScreenFind.find(v.pkg,searchTerm,rows)==0
                }
                val privateWindow=tree.incomplete || rows.any{it.editable || it.password || UiLookup.hasSensitiveOrBidi(it.text) ||
                    UiLookup.hasSensitiveOrBidi(it.desc)} || !CrossPlan.permitted(v.pkg)
                if(VisualPlan.choose(true,v.shots,needs,privateWindow,false)==VisualPlan.Action.READ_WINDOW){
                    visualRead(c,v,original)
                    return@Runnable
                }
            }
            if(frame!=null && frame.width==0)v.unreadable=true
            val explorer=v.explore?.get()
            if(v.explore!=null && (explorer==null || explorer.isFinishing || explorer.isDestroyed))return@Runnable cancel()
            if(v.canvasVerify){
                val ok=CanvasAction.verified(v.pkg,v.guide,original)
                if(!ok && !v.rescanned){v.rescanned=true;scheduleRescan();return@Runnable}
                if(!complete(c,v,ok)){
                    cancel()
                    Toast.makeText(c,if(ok)"اتأكدت من فتح القسم" else "حصلت ضغطة واحدة ومقدرتش أأكد النتيجة",Toast.LENGTH_LONG).show()
                }
                return@Runnable
            }
            if(v.canvasTap && !v.attempted && (v.explore!=null || v.firstFrame!=null ||
                (frame!=null && TabNavigation.target(v.pkg,v.term,rows)==null && CanvasAction.target(frame,v.guide)!=null))){
                val first=v.firstFrame
                if(first==null && frame!=null && CanvasAction.target(frame,v.guide)!=null &&
                    v.shots==1 && android.os.Build.VERSION.SDK_INT>=34){
                    v.firstFrame=frame
                    scheduleRescan()
                    return@Runnable
                }
                val win=v.window
                if(first!=null && frame!=null && win!=null && !v.attempted && android.os.Build.VERSION.SDK_INT>=34){
                    v.attempted=true
                    v.inferred=true
                    val submitted=CanvasAction.tap(c,v.pkg,win,first,frame,v.guide,{
                        session===v && !v.changed && TaskClock.unlocked(c) && !c.busy() && Handoff.current==null &&
                            !PlanRunner.isActive() && SystemClock.elapsedRealtime()<v.until && v.scope==c.currentStyle().name
                    }){sent->
                        if(session===v){
                            v.firstFrame=null
                            if(sent){
                                v.canvasVerify=true
                                scheduleRescan()
                            }else if(!complete(c,v,false)){
                                cancel()
                                Toast.makeText(c,"الضغطة اتلغت",Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    if(submitted)return@Runnable
                }
                if(complete(c,v,false))return@Runnable
                cancel()
                explorer?.receive(v.pkg,ScreenMap.inspect(v.pkg,rows),"مقدرتش أأكد ثبات الرمز والنافذة. ما ضغطتش.",emptyList())
                return@Runnable
            }
            if(v.explore!=null){
                if(explorer==null || explorer.isFinishing || explorer.isDestroyed)return@Runnable cancel()
                val map=ScreenMap.inspect(v.pkg,rows)
                if(frame==null && map.choices.isEmpty() && !v.rescanned){v.rescanned=true;scheduleRescan();return@Runnable}
                cancel()
                if(v.guide.isNotBlank()){
                    if(frame!=null && CanvasGuide.show(c,frame,v.guide))return@Runnable
                    explorer.receive(v.pkg,map,"مقدرتش أحدد الأيقونة بثقة على الشاشة الحالية.",emptyList())
                }else{
                    val guides=frame?.let{f->IconMap.usable(f).mapNotNull{IconMap.guide(f,it.name)}}.orEmpty()
                    explorer.receive(v.pkg,map,frame?.let{LocalFrame.describe(it)},guides.map{it.name to it.title})
                }
                return@Runnable
            }
            if(v.tabConfirmed && TabNavigation.target(v.pkg,v.term,rows)?.selected!=true){
                cancel()
                outcome=tr("التبويب اتغيّر، وقفت باقي الخطوات","The tab changed. Remaining steps stopped.")
                Toast.makeText(c,outcome,Toast.LENGTH_LONG).show()
                return@Runnable
            }
            if(v.navigate && !v.tabConfirmed){
                val target=TabNavigation.target(v.pkg,v.term,rows)
                if(target==null && !v.rescanned){
                    v.rescanned=true
                    scheduleRescan()
                    return@Runnable
                }
                if(target!=null && !target.selected && !v.attempted){
                    val fresh=UiDriver.collectTree(c.rootInActiveWindow,v.pkg,visual=v.visual)
                    if(fresh.hasPassword || fresh.incomplete)return@Runnable cancel()
                    if(frame!=null && fresh.rawNodes!=frame.nodes)return@Runnable cancel()
                    val checked=TabNavigation.target(v.pkg,v.term,if(frame==null)fresh.rawNodes else rows)
                    val node=checked?.takeIf { it==target }?.let { fresh.nodeMap[it.nodeId] }
                    if(node!=null && node.refresh() && node.windowId==v.window && node.packageName==v.pkg &&
                        node.isClickable && !node.isSelected && !node.isCheckable && !node.isEditable &&
                        !node.isPassword && node.isVisibleToUser && node.isEnabled &&
                        node.text?.toString().orEmpty()==target.text && node.contentDescription?.toString().orEmpty()==target.desc &&
                        SystemClock.elapsedRealtime()<v.until && TaskClock.unlocked(c)){
                        v.canvasTap=false
                        v.attempted=true
                        v.inferred=target.visualLabel.isNotEmpty()
                        node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                        scheduleRescan()
                        return@Runnable
                    }
                }
                val verified=target?.selected==true
                if(verified && v.attempted && !v.inferred && TabNavigation.key(v.term)!=null && v.direction.isEmpty() && v.scope==c.currentStyle().name && TaskClock.unlocked(c)){
                    val day=java.time.LocalDate.now().toEpochDay()
                    c.changeBook { it.verifiedTab(v.pkg,v.term,v.scope,day) }
                }
                if(verified && (v.followUp.isNotBlank() || v.direction.isNotEmpty())){
                    v.tabConfirmed=true
                    scheduleRescan()
                    return@Runnable
                }
                if(complete(c,v,verified))return@Runnable
                if(verified && v.attempted)c.observeSuccess("tap_node")
                cancel()
                outcome=when {
                    verified && v.attempted -> tr("اتأكدت إن التبويب المطلوب اتفتح","Tab selection confirmed")
                    verified -> tr("التبويب ده مفتوح بالفعل","Tab already open")
                    v.attempted -> tr("مقدرتش أتأكد من الاختيار، مش هكرره","Unconfirmed selection. I won’t repeat it.")
                    else -> tr("ملقتش تبويب واحد مطابق. ما ضغطتش على حاجة","No unique matching tab. Nothing tapped.")
                }
                Toast.makeText(c,outcome,Toast.LENGTH_LONG).show()
                return@Runnable
            }
            if(v.direction.isNotEmpty()){
                val list=ScreenFind.listFor(v.pkg,rows,v.direction)
                val node=list?.let { tree.nodeMap[it.nodeId] }
                if(!v.scrollAttempted && node!=null && node.refresh() && node.isVisibleToUser && node.isScrollable &&
                    node.packageName==v.pkg && node.windowId==v.window && !node.isPassword && !node.isEditable &&
                    node.isEnabled && SystemClock.elapsedRealtime()<v.until && TaskClock.unlocked(c)){
                    v.scrollAttempted=true
                    val started=SystemClock.uptimeMillis()
                    if(UiDriver.scroll(node,v.direction)){
                        v.scrollTarget=node
                        v.route?.let{it.scrolls++}
                        v.scrollStarted=started
                    }
                    scheduleRescan()
                    return@Runnable
                }
                if(v.scrolled && v.tabConfirmed && !v.inferred && TabNavigation.key(v.term)!=null && v.scope==c.currentStyle().name && TaskClock.unlocked(c)){
                    val day=java.time.LocalDate.now().toEpochDay()
                    c.changeBook { it.verifiedTab(v.pkg,v.term,v.scope,day,v.direction) }
                }
                if(complete(c,v,v.scrolled))return@Runnable
                cancel()
                outcome=(if(v.tabConfirmed)tr("اتأكدت من التبويب • ","Tab confirmed • ") else "")+when {
                    !v.scrollAttempted -> tr("ملقتش قائمة واحدة واضحة للتمرير", "No single scrollable list found")
                    v.scrolled -> tr("اتأكدت إن القائمة اتحركت", "List movement confirmed")
                    else -> tr("مقدرتش أتأكد من الحركة، مش هكررها", "Movement unconfirmed. I won't repeat it.")
                }
                Toast.makeText(c,outcome,Toast.LENGTH_LONG).show()
                return@Runnable
            }
            val semantic=SearchPlan.decide(v.pkg,searchTerm,rows,v.pages,v.lastPage,v.searchDirection,v.trail.available)
            if(frame!=null && semantic !is SearchPlan.Next.Found && v.route==null && !v.navigate &&
                VisualPlan.match(searchTerm,frame.lines)==0){
                val clue=IconMap.usable(frame).singleOrNull{it.name==TabNavigation.key(searchTerm)}
                if(clue!=null){
                    cancel()
                    outcome=IconMap.summary(frame.copy(icons=listOf(clue)))+" • مقدرتش أأكد وظيفتها"
                    Toast.makeText(c,outcome,Toast.LENGTH_LONG).show()
                    return@Runnable
                }
            }
            val recovered=if(tree.incomplete)SearchPlan.Next.Unclear else
                VisualPlan.recoverScroll(semantic,v.pages,v.lastPage,rows,v.trail.available)
            val next=if(frame==null)recovered else VisualPlan.replan(recovered,frame.lines,searchTerm,
                rows.none{it.text.isNotBlank() || it.desc.isNotBlank()} && v.pages==0,v.trail.available)
            val visualHits=if(next is SearchPlan.Next.Found && semantic !is SearchPlan.Next.Found)next.count else 0
            if(visualHits>0)v.inferred=true
            if(!v.navigate && !tree.incomplete && !v.unreadable && Domain.AUTO !in SkillClock.off(c) &&
                (semantic==SearchPlan.Next.Miss || semantic==SearchPlan.Next.Alternative) && next==semantic &&
                rows.none{it.editable || it.password} && rows.none{it.scrollable} &&
                rows.count{it.text.isNotBlank() || it.desc.isNotBlank()}>=2 &&
                (frame==null || VisualPlan.readable(frame.lines).isNotEmpty())){
                c.changeBook{it.missedSearch(v.pkg,searchTerm,v.scope,java.time.LocalDate.now().toEpochDay())}
            }
            val prefix=when {
                visualHits>0 -> "قراءة بصرية محلية • "
                v.trail.attempts==2 -> tr("جرّبت البديل التاني • ","Tried the second fallback • ")
                v.switched -> tr("جرّبت التطبيق التاني • ","Tried the second app • ")
                v.tabConfirmed -> tr("اتأكدت من التبويب • ","Tab confirmed • ")
                else -> ""
            }
            val result=when(next){
                is SearchPlan.Next.Scroll -> {
                    val node=tree.nodeMap[next.list.nodeId]
                    if(node!=null && node.refresh() && node.isVisibleToUser && node.isScrollable &&
                        node.packageName==v.pkg && node.windowId==v.window && !node.isPassword && !node.isEditable &&
                        node.isEnabled && SystemClock.elapsedRealtime()<v.until && TaskClock.unlocked(c) &&
                        UiDriver.searchScroll(node,next.direction)){
                        v.route?.let{it.scrolls++}
                        v.pages++
                        v.lastPage=SearchPlan.signature(rows)
                        v.searchDirection=next.direction
                        scheduleRescan()
                        return@Runnable
                    }
                    tr("مقدرتش أتأكد من التمرير، وقفت","Could not verify scrolling. Stopped.")
                }
                SearchPlan.Next.Alternative -> {
                    while(v.trail.available){
                        val pkg=v.trail.take{CrossPlan.permitted(it) && it !in c.book().excluded} ?: break
                        val intent=c.packageManager.getLaunchIntentForPackage(pkg) ?: continue
                        if(intent.component?.packageName!=pkg)continue
                        val active=c.rootInActiveWindow
                        if(!TaskClock.unlocked(c) || SystemClock.elapsedRealtime()>=v.until ||
                            active?.windowId!=v.window || active?.packageName?.toString()!=v.pkg ||
                            Handoff.current!=null || !ToolCatalog.available(c,"launch_app"))return@Runnable cancel()
                        if(runCatching{c.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}.isFailure)continue
                        v.pkg=pkg
                        v.switched=true
                        v.route?.let{it.alternatives++}
                        v.unreadable=false
                        v.window=null
                        v.pages=0
                        v.lastPage=null
                        v.searchDirection=""
                        v.emptyChecks=0
                        v.probes=0
                        probe(v)
                        return@Runnable
                    }
                    tr("مقدرتش أفتح التطبيق التاني","Could not open the second app")
                }
                SearchPlan.Next.Miss -> tr("ملقتش المطلوب في الجزء اللي قدرت أقراه","No match in the area I could read")
                SearchPlan.Next.Unclear -> tr("الشاشة أو حركة القائمة مش واضحة، وقفت","Screen or movement unclear. Stopped.")
                is SearchPlan.Next.Found -> if(next.count==1)tr("لقيت المطلوب على الشاشة","Found a match on screen")
                    else tr("فيه أكتر من نتيجة على الشاشة","Multiple matches on screen")
            }
            cancel()
            if(visualHits==0 && !tree.incomplete && next is SearchPlan.Next.Found && next.count==1 && !v.navigate && TaskClock.unlocked(c) &&
                v.scope==c.currentStyle().name && Domain.VISION !in SkillClock.off(c) && TabNavigation.key(v.term)!=null){
                val day=java.time.LocalDate.now().toEpochDay()
                c.changeBook { it.verifiedSearch(v.pkg,v.term,v.scope,day,next.count) }
            }
            if(complete(c,v,next is SearchPlan.Next.Found && next.count==1))return@Runnable
            outcome=prefix+result
            val review=c.getSystemService(android.app.ActivityManager::class.java).appTasks.singleOrNull {
                it.taskInfo.topActivity?.className==AssistantReview::class.java.name
            }
            if(review!=null)review.moveToFront() else Toast.makeText(c,outcome,Toast.LENGTH_LONG).show()
        }.onFailure {cancel()}
    }
}
