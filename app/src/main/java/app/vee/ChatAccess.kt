package app.vee

import android.accessibilityservice.AccessibilityService
import android.content.*
import android.net.Uri
import android.os.*
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** User-initiated WhatsApp handoff. Only inspect the header, composer and send control while armed. */
class ChatAccess:AccessibilityService(){
    companion object{
        var current:ChatAccess?=null
            private set
    }
    private val main=Handler(Looper.getMainLooper())
    private data class Request(val d:Dictation,val person:Person,val until:Long,val callback:(Boolean)->Unit)
    private var request:Request?=null
    override fun onServiceConnected(){current=this}
    override fun onInterrupt(){cancel()}
    override fun onDestroy(){if(current===this)current=null;cancel();super.onDestroy()}
    fun cancel(){request=null;main.removeCallbacksAndMessages(null)}
    fun arm(d:Dictation,p:Person,done:(Boolean)->Unit){
        cancel()
        val r=Request(d,p,SystemClock.elapsedRealtime()+7500,done)
        request=r
        main.postDelayed({if(request===r){cancel();done(false)}},7500)
    }
    override fun onAccessibilityEvent(event:AccessibilityEvent?){
        val r=request?:return
        if(event?.packageName?.toString()!=r.d.app)return
        if(!TaskClock.unlocked(this) || !prefs.getBoolean("directSend",false) || SystemClock.elapsedRealtime()>=r.until){
            cancel();r.callback(false);return
        }
        runCatching{
            val root=rootInActiveWindow?:return
            if(root.packageName?.toString()!=r.d.app)return
            fun one(id:String):AccessibilityNodeInfo?=root.findAccessibilityNodeInfosByViewId(r.d.app+":id/"+id)
                .singleOrNull{it.isVisibleToUser && it.packageName?.toString()==r.d.app}
            val entry=one("entry")?:return
            val title=one("conversation_contact_name")?:return
            val send=one("send")?:return
            if(!entry.isEditable || !send.isEnabled || !send.isClickable || entry.windowId!=send.windowId || title.windowId!=send.windowId)return
            if(!QuickChat.matches(r.d,r.person,title.text?.toString().orEmpty(),entry.text?.toString().orEmpty()))return
            cancel()
            r.callback(runCatching{send.performAction(AccessibilityNodeInfo.ACTION_CLICK)}.getOrDefault(false))
        }
    }
}

fun Context.openDictation(d:Dictation,p:Person,callback:(Boolean)->Unit):Boolean{
    val phone=Actions.international(p.number)?:return false
    if(!TaskClock.unlocked(this) || !QuickChat.allowed(d))return false
    val link=Uri.Builder().scheme("whatsapp").authority("send").appendQueryParameter("phone",phone)
        .appendQueryParameter("text",d.text).build()
    val access=ChatAccess.current?.takeIf{prefs.getBoolean("directSend",false)}
    return try{
        startActivity(Intent(Intent.ACTION_VIEW,link).setPackage(d.app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        if(access!=null)access.arm(d,p,callback) else callback(false)
        true
    }catch(_:Exception){false}
}

