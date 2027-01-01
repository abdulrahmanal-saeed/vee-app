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
    private var prompt:android.app.AlertDialog?=null
    private var pending:Request?=null
    private var status=""
    fun result():String=status.also { status="" }
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    fun cancel(){
        if(pending!=null)handler.removeCallbacksAndMessages(null)
        pending=null
        prompt?.dismiss()
        prompt=null
    }
    fun valid(name:String,body:String)=name.isNotBlank() && name.length<=45 && body.isNotBlank() &&
        body.length<=500 && !UiLookup.hasSensitiveOrBidi(name) && !UiLookup.hasSensitiveOrBidi(body) &&
        !PlanSchema.hasBlockedContent(name)
    fun canFill(name:String,headers:List<String>,entries:List<String>)=
        name.isNotBlank() && headers.singleOrNull()?.trim()==name.trim() && entries.singleOrNull()==""
    fun matches(name:String,actual:String):Boolean {
        val tail=Regex("""[\p{So}\p{Sk}\u200d\ufe0f\s]+$""")
        val target=name.trim()
        return target.isNotEmpty() && (actual.trim().equals(target,true) ||
            actual.trim().replace(tail,"").equals(target,true))
    }
    fun placeholder(value:String,start:Int,end:Int,mic:Boolean,send:Boolean):Boolean =
        value in setOf("Message","رسالة","اكتب رسالة") && start in -1..0 && end==start && mic && !send

    private fun allowed(c:ChatAccess)=TaskClock.unlocked(c) && !c.busy() && !PlanRunner.isActive() &&
        Handoff.current==null && pkg !in c.book().excluded &&
        SkillClock.off(c).none { it==Domain.CHAT || it==Domain.VISION }
    fun begin(a:Activity,name:String,body:String):Boolean {
        val c=ChatAccess.current ?: return false
        if(!valid(name,body) || !allowed(c))return false
        val intent=a.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        cancel()
        status="انتهت محاولة المسودة من غير تأكيد."
        pending=Request(name,body,SystemClock.elapsedRealtime()+60000)
        handler.postDelayed({cancel()},60000)
        return runCatching { a.startActivity(intent);true }.getOrElse {cancel();false}
    }
    fun observe(c:ChatAccess,app:String,changed:Boolean){
        val r=pending ?: return
        if(prompt!=null && app==c.packageName)return
        if(app!=pkg){
            if(changed && r.entered)cancel()
            return
        }
        r.entered=true
        if(!allowed(c) || SystemClock.elapsedRealtime()>=r.until)return cancel()
        if(prompt!=null)return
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
            val name=headers.singleOrNull()?.text?.toString().orEmpty()
            if(!matches(r.name,name) || UiLookup.hasSensitiveOrBidi(name)) {
                cancel()
                Toast.makeText(c,"اسم المحادثة مختلف. ما كتبتش حاجة.",Toast.LENGTH_SHORT).show()
                return@Runnable
            }
            val window=root.windowId
            status="مستني تأكيد المحادثة"
            val dialog=android.app.AlertDialog.Builder(c,android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("اتأكد من المحادثة المفتوحة")
                .setMessage("أحط المسودة في $name من غير إرسال؟ لو الاسم مكرر اتأكد من الشات.")
                .setNegativeButton("إلغاء"){_,_->cancel()}
                .setOnCancelListener { cancel() }
                .setPositiveButton("حطّي المسودة"){_,_->
                    status="توقفت قبل التحقق من نافذة واتساب"
                    handler.postDelayed({if(pending===r)fill(c,r,name,window)},750)
                }.create()
            dialog.window?.apply {
                setType(android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
                addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            }
            prompt=dialog
            dialog.show()
        }.onFailure {cancel()}
    }
    private fun fill(c:ChatAccess,r:Request,name:String,window:Int){
        cancel()
        runCatching {
            status="الصلاحية أو المهلة اتغيّرت"
            if(!allowed(c) || SystemClock.elapsedRealtime()>=r.until)return
            status="نافذة واتساب اتغيّرت"
            val root=c.rootInActiveWindow ?: return
            if(root.packageName!=pkg || root.windowId!=window)return
            status="مقدرتش أتأكد من خانة الكتابة"
            fun fields(id:String)=root.findAccessibilityNodeInfosByViewId("$pkg:id/$id")
                .filter { it.isVisibleToUser && it.packageName==pkg && !it.isPassword }
            val entries=fields("entry")
            val headers=fields("conversation_contact_name")
            val box=entries.singleOrNull()
            fun text(n:AccessibilityNodeInfo):String {
                val value=n.text?.toString().orEmpty()
                if(n.isShowingHintText)return ""
                // Some editors expose a hint as text without setting isShowingHintText.
                if(n.isFocused && n.className?.toString()=="android.widget.EditText" &&
                    placeholder(value,n.textSelectionStart,n.textSelectionEnd,
                        fields("voice_note_btn").size==1,fields("send").isNotEmpty()))return ""
                return value
            }
            val ready=box!=null && box.isEnabled && box.isEditable &&
                canFill(name,headers.map { it.text.toString() },entries.map(::text)) &&
                headers.single().refresh() && headers.single().text?.toString()?.trim()==name.trim() &&
                box.refresh() && text(box).isEmpty() && allowed(c) && SystemClock.elapsedRealtime()<r.until
            val result=if(!ready) when {
                box==null || !box.isEnabled || !box.isEditable -> "خانة الكتابة مش متاحة"
                text(box).isNotEmpty() -> "الخانة فيها نص أو تلميح مش مؤكد. ما غيّرتش حاجة."
                else -> "اتغيّر اسم المحادثة أو خانة الكتابة. ما غيّرتش حاجة."
            }
            else {
                val args=Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,r.body) }
                status="راجع واتساب قبل أي محاولة تانية"
                // A real nonempty editor can select its first character. A hint cannot.
                val selection=Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT,0)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT,1)
                }
                val ambiguous=!box.isShowingHintText && !box.text.isNullOrEmpty()
                val content=ambiguous && box.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION,selection)
                val ok=!content && box.refresh() && text(box).isEmpty() && headers.single().refresh() &&
                    headers.single().text?.toString()==name && allowed(c) && root.windowId==window &&
                    box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args)
                if(ok && box.refresh() && text(box)==r.body)"المسودة جاهزة من غير إرسال" else "راجع المسودة في واتساب"
            }
            status=result
            if(TaskClock.unlocked(c))Toast.makeText(c,result,Toast.LENGTH_LONG).show()
        }.onFailure {cancel()}
    }
}
