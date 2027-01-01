package app.vee

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/** Search visible labels, never type into a field or click an inferred target. */
data class ScreenFind(val app:String,val term:String) {
    companion object {
        private val command=Regex("""^افتحي? (.{1,44}?) و(?:دوري|دور|ابحثي|ابحث) (?:على|علي|عن) (.{2,60})$""")
        fun parse(input:String):ScreenFind? {
            val (app,term)=command.matchEntire(Spoken.commandText(input).trim())?.destructured ?: return null
            if(UiLookup.hasSensitiveOrBidi(term) || PlanSchema.hasBlockedContent(term) || Spoken.normalized(term).length<2)return null
            return ScreenFind(app.trim(),term)
        }
        fun find(pkg:String,term:String,nodes:List<RawUiNode>):Int {
            val key=Spoken.normalized(term)
            if(key.length<2)return 0
            return nodes.count { n -> n.pkg==pkg && n.visible && !n.password && !n.editable &&
                listOf(n.text,n.desc).any { it.isNotBlank() && !UiLookup.hasSensitiveOrBidi(it) &&
                    (" "+Spoken.normalized(it)+" ").contains(" $key ") } }
        }
    }
}

object ScreenVisit {
    private var session:Visit?=null
    private val handler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private class Visit(val pkg:String,val term:String,val until:Long){
        var window:Int?=null
        var pages=0
        var lastPage=""
        var lastScroll=0L
    }
    fun cancel(){session=null;handler.removeCallbacksAndMessages(null)}
    fun begin(c:Activity,pkg:String,term:String):Boolean {
        if(!TaskClock.unlocked(c) || ChatAccess.current==null || PlanRunner.isActive() ||
            Domain.VISION in SkillClock.off(c) || pkg in c.book().excluded || PlanSchema.isBlockedPackage(pkg))return false
        val intent=c.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        cancel()
        val visit=Visit(pkg,term,SystemClock.elapsedRealtime()+12_000)
        session=visit
        handler.postDelayed({if(session===visit)cancel()},12_000)
        return runCatching {c.startActivity(intent);true}.getOrElse {cancel();false}
    }
    fun observe(c:ChatAccess,pkg:String,type:Int){
        val v=session ?: return
        if(pkg!=v.pkg){
            if(v.window!=null && type==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)cancel()
            return
        }
        if(!TaskClock.unlocked(c) || SystemClock.elapsedRealtime()>=v.until || v.pkg in c.book().excluded)return cancel()
        if(v.window==null)v.window=c.rootInActiveWindow?.takeIf { it.packageName?.toString()==pkg }?.windowId ?: return
        handler.removeCallbacks(scan)
        handler.postDelayed(scan,420)
    }
    private fun scheduleRescan(){handler.removeCallbacks(scan);handler.postDelayed(scan,800)}
    private val scan:Runnable=Runnable {
        val v=session ?: return@Runnable
        val c=ChatAccess.current ?: return@Runnable cancel()
        runCatching {
            val now=SystemClock.elapsedRealtime()
            if(now>=v.until || !TaskClock.unlocked(c) || c.busy() || PlanRunner.isActive() ||
                v.pkg in c.book().excluded || Domain.VISION in SkillClock.off(c))return@Runnable cancel()
            val root=c.rootInActiveWindow ?: return@Runnable cancel()
            if(root.packageName?.toString()!=v.pkg || root.windowId!=v.window)return@Runnable cancel()
            val tree=UiDriver.collectTree(root,v.pkg)
            val rows=tree.rawNodes.filter { it.pkg==v.pkg && it.visible && !it.password }
            val count=ScreenFind.find(v.pkg,v.term,rows)
            val page=rows.map { it.text to it.desc }.hashCode().toString()
            if(count==0 && v.pages<2 && page!=v.lastPage && now-v.lastScroll>=400){
                val list=rows.singleOrNull { it.scrollable && it.enabled && !it.editable }
                if(list!=null && UiDriver.scroll(tree.nodeMap[list.nodeId],"down")){
                    v.pages++
                    v.lastPage=page
                    v.lastScroll=now
                    scheduleRescan()
                    return@Runnable
                }
            }
            cancel()
            Toast.makeText(c,when(count){
                0 -> "ملقتش المطلوب في الجزء اللي قدرت أقراه"
                1 -> "لقيت المطلوب على الشاشة"
                else -> "فيه أكتر من نتيجة على الشاشة"
            }, Toast.LENGTH_LONG).show()
        }.onFailure {cancel()}
    }
}
