package app.vee

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

/** One explicit draft request. Never inspect conversation rows or invoke a send action. */
object TripDraft {
    private const val pkg="com.whatsapp"
    private data class Request(val name:String,val body:String,val until:Long,var entered:Boolean=false)
    private var pending:Request?=null
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    fun cancel(){
        if(pending!=null)handler.removeCallbacksAndMessages(null)
        pending=null
    }
    fun valid(name:String,body:String)=name.isNotBlank() && name.length<=45 && body.isNotBlank() &&
        body.length<=500 && !UiLookup.hasSensitiveOrBidi(name) && !UiLookup.hasSensitiveOrBidi(body) &&
        !PlanSchema.hasBlockedContent(name)
    fun canFill(name:String,headers:List<String>,entries:List<String>)=
        name.isNotBlank() && headers.singleOrNull()?.trim()==name.trim() && entries.singleOrNull()==""
    private fun allowed(c:ChatAccess)=TaskClock.unlocked(c) && !c.busy() && !PlanRunner.isActive() &&
        Handoff.current==null && pkg !in c.book().excluded &&
        SkillClock.off(c).none { it==Domain.CHAT || it==Domain.VISION }
    fun begin(a:Activity,name:String,body:String):Boolean {
        val c=ChatAccess.current ?: return false
        if(!valid(name,body) || !allowed(c))return false
        val intent=a.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        cancel()
        pending=Request(name,body,SystemClock.elapsedRealtime()+30000)
        handler.postDelayed({cancel()},30000)
        return runCatching { a.startActivity(intent);true }.getOrElse {cancel();false}
    }
    fun observe(c:ChatAccess,app:String,changed:Boolean){
        val r=pending ?: return
        if(app!=pkg){
            if(changed && r.entered)cancel()
            return
        }
        r.entered=true
        if(!allowed(c) || SystemClock.elapsedRealtime()>=r.until)return cancel()
        handler.removeCallbacks(checkChat)
        handler.postDelayed(checkChat,450)
    }
    private val checkChat=Runnable {
        val r=pending ?: return@Runnable
        val c=ChatAccess.current ?: return@Runnable cancel()
        runCatching {
            if(!allowed(c) || SystemClock.elapsedRealtime()>=r.until)return@Runnable cancel()
            val root=c.rootInActiveWindow ?: return@Runnable
            if(root.packageName!=pkg)return@Runnable cancel()
            fun fields(id:String)=root.findAccessibilityNodeInfosByViewId("$pkg:id/$id")
                .filter { it.isVisibleToUser && it.packageName==pkg && !it.isPassword }
            val entries=fields("entry")
            if(entries.isEmpty())return@Runnable
            val headers=fields("conversation_contact_name")
            cancel()
            val box=entries.singleOrNull()
            fun text(n:AccessibilityNodeInfo)=if(n.isShowingHintText) "" else n.text?.toString().orEmpty()
            val ready=box!=null && box.isEnabled && box.isEditable &&
                canFill(r.name,headers.map { it.text.toString() },entries.map(::text)) &&
                headers.single().refresh() && headers.single().text?.toString()?.trim()==r.name.trim() &&
                box.refresh() && text(box).isEmpty() && allowed(c) && SystemClock.elapsedRealtime()<r.until
            val result=if(!ready) "راجِع اسم المحادثة وخانة الكتابة. ما غيّرتش حاجة."
            else {
                val args=Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,r.body) }
                val ok=box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args)
                if(ok && box.refresh() && text(box)==r.body)"المسودة جاهزة من غير إرسال" else "راجع المسودة في واتساب"
            }
            if(TaskClock.unlocked(c))Toast.makeText(c,result,Toast.LENGTH_LONG).show()
        }.onFailure {cancel()}
    }
}
