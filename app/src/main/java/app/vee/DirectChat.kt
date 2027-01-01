package app.vee

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.SystemClock
import android.widget.Toast
import kotlinx.coroutines.*

object DirectChat {
    private val imperative=Regex("""(?i)^(?:(?:افتح(?:ي)?(?:لي)?|شغل(?:ي)?|خش(?:ي)? عل[ىي]|وديني عل[ىي]|open)\s+[^،:]{1,45}?\s+(?:وبعدين |بعدين |ثم |و\s*)?)?(?:[اإ]بعت[يى]?|[اأ]رسل[يى]?|send|دور(?:ي)?(?:لي)? عل[ىي]|ابحث(?:ي)? عل[ىي])\s+""")
    private val negative=Regex("""(?i)(?:من غير (?:ما )?(?:ت?بعت|ارسال|إرسال)|ماتبعتي?ش|ما تبعتي?ش|مسود[هة]|draft|don.t send|do not send|راجع قبل)""")
    private val decoration=Regex("""[\p{So}\p{Sk}\u200d\ufe0f\s]+$""")
    private fun key(s:String)=s.trim().replace(decoration,"").trim().lowercase()
    fun recipient(target:String,people:List<Person>):Person? {
        val one=people.singleOrNull() ?: return null
        if(key(one.name)!=key(target) || key(target).isBlank() || Actions.international(one.number)==null)return null
        return one
    }
    fun requested(line:String,spec:ActionSpec):Boolean {
        if(spec.op!=Operation.CHAT || spec.authored || spec.apology || spec.alias.isNotBlank() ||
            spec.app !in Messenger.entries.map { it.pkg } || spec.target.isBlank() || spec.body.isBlank()) return false
        if(!imperative.containsMatchIn(line) || negative.containsMatchIn(line))return false
        return line.endsWith(spec.body) && QuickChat.allowed(Dictation(spec.target,spec.body,spec.app))
    }
}

suspend fun Activity.sendIfExplicit(line:String,decision:Decision,visible:()->Boolean):Boolean {
    val s=(decision as? Decision.Prepare)?.spec ?: return false
    if(!DirectChat.requested(line,s) || !prefs.getBoolean("directSend",false) ||
        ChatAccess.current==null || s.app in book().excluded || PlanRunner.isActive() ||
        checkSelfPermission(Manifest.permission.READ_CONTACTS)!=PackageManager.PERMISSION_GRANTED)return false
    val start=SystemClock.elapsedRealtime()
    val hits=withContext(Dispatchers.IO){runCatching { searchPeople(s.target) }.getOrDefault(emptyList())}
    val target=DirectChat.recipient(s.target,hits) ?: return false
    if(!visible() || isFinishing || isDestroyed || SystemClock.elapsedRealtime()-start>8000 ||
        !TaskClock.unlocked(this) || Handoff.current!=null || PlanRunner.isActive() || s.app in book().excluded)return false
    val app=applicationContext
    return openDictation(Dictation(s.target,s.body,s.app),target){ clicked ->
        val status=if(clicked)"ضغطت إرسال في واتساب" else "ما اتأكدتش من الإرسال، راجع واتساب"
        app.recordAction("واتساب",status)
        if(TaskClock.unlocked(app)) Toast.makeText(app,status,Toast.LENGTH_SHORT).show()
    }
}
