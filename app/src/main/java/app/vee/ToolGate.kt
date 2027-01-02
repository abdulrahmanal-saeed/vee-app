package app.vee

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.SystemClock
import android.view.WindowManager
import java.util.WeakHashMap

enum class Gate { STOP, ASK, RUN }

object ToolGate {
    private val grants=WeakHashMap<Activity,MutableMap<String,Long>>()
    private val pending=WeakHashMap<Activity,AlertDialog>()
    fun end(a:Activity){ grants.remove(a); pending.remove(a)?.dismiss() }
    fun reset(){ grants.clear() }
    fun decide(tool:Tool?,enabled:Boolean,policy:ToolPolicy,until:Long,now:Long):Gate {
        if(tool==null || tool.status !in setOf(ToolStatus.LIVE,ToolStatus.HANDOFF) || !enabled || policy==ToolPolicy.DENY)return Gate.STOP
        if(tool.risk==ToolRisk.DESTRUCTIVE)return Gate.ASK
        if(policy==ToolPolicy.AUTO || (policy==ToolPolicy.ASK_ONCE && until>now))return Gate.RUN
        return Gate.ASK
    }
    fun run(c:Context,id:String,command:String,action:()->Reply):Reply {
        val a=c as? Activity
        val tool=ToolCatalog.byId(id)
        fun stopped()=Reply(tr("الأداة متوقفة أو الطلب انتهى","Tool unavailable or request expired"),Mood.Confused)
        if(a==null || tool==null)return stopped()
        fun live()=!a.isFinishing && !a.isDestroyed && TaskClock.unlocked(a) &&
            !PlanRunner.isActive() && Handoff.current==null && ToolCatalog.isEnabled(a,id)
        if(!live() || pending[a]!=null)return stopped()
        val policy=ToolCatalog.policyFor(a,tool)
        val now=SystemClock.elapsedRealtime()
        val scope=a.currentStyle().name
        val slot=scope+"|"+id
        fun invokeAction():Reply {
            val before=Evidence.snapshot(a,id)
            val result=runCatching(action).getOrElse { stopped() }
            if(live() && Evidence.classify(id,result.mood,tool.status==ToolStatus.HANDOFF,
                before!=Evidence.snapshot(a,id))==ToolOutcome.VERIFIED)a.observeSuccess(id)
            return result
        }
        val decision=decide(tool,true,policy,grants[a]?.get(slot) ?: 0,now)
        if(decision==Gate.STOP)return stopped()
        if(decision==Gate.RUN){
            val result=invokeAction()
            return if(tool.risk==ToolRisk.SENSITIVE && result.mood==Mood.Speaking)
                Reply(result.text,Mood.Idle) else result
        }
        val until=now+30_000
        val name=tr(tool.nameAr,tool.nameEn)
        fun show(d:AlertDialog){
            pending[a]=d
            d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            d.setOnDismissListener { if(pending[a]===d)pending.remove(a) }
            d.show()
            d.window?.decorView?.postDelayed({ if(pending[a]===d)d.dismiss() },
                (until-SystemClock.elapsedRealtime()).coerceAtLeast(1))
        }
        fun ask(final:Boolean){
            val dialog=AlertDialog.Builder(a)
                .setTitle(if(final)tr("تأكيد نهائي • ","Final confirmation • ")+name else name)
                .setMessage(command)
                .setNegativeButton(tr("إلغاء","Cancel"),null)
                .setPositiveButton(tr("متابعة","Continue")){ current,_ ->
                    if(pending[a]!==current || !live() || SystemClock.elapsedRealtime()>=until ||
                        scope!=a.currentStyle().name || ToolCatalog.policyFor(a,tool)!=policy)return@setPositiveButton
                    pending.remove(a)
                    if(!final && tool.risk==ToolRisk.DESTRUCTIVE){ask(true);return@setPositiveButton}
                    if(policy==ToolPolicy.ASK_ONCE && tool.risk!=ToolRisk.DESTRUCTIVE)
                        grants.getOrPut(a){mutableMapOf()}[slot]=SystemClock.elapsedRealtime()+60_000
                    current.dismiss()
                    val result=invokeAction()
                    if(live() && pending[a]==null)show(AlertDialog.Builder(a).setTitle(name)
                        .setMessage(result.text).setPositiveButton(tr("تمام","Done"),null).create())
                }.create()
            show(dialog)
        }
        ask(false)
        return Reply(tr("راجع طلب الأداة","Review the tool request"),Mood.Thinking)
    }
}
fun Context.guarded(id:String,command:String,action:()->Reply)=if(this is ToolProbe)capture(id,command,action) else ToolGate.run(this,id,command,action)
