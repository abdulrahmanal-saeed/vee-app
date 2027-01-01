package app.vee

import android.app.KeyguardManager
import android.content.*
import android.net.Uri
import android.os.*
import android.provider.CalendarContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.compose.runtime.*
import org.json.JSONArray
import java.time.*
import java.time.format.DateTimeFormatter

object Handoff {
    var expired by mutableStateOf<Ticket?>(null)
        private set
    var current by mutableStateOf<Ticket?>(null)
        private set
    private val main=Handler(Looper.getMainLooper())
    private fun now()=SystemClock.elapsedRealtime()
    fun begin(c:Context,spec:ActionSpec){
        current?.let {cancel(c,it)}
        val ticket=Ticket(c.withPreferences(spec),now(),editing=spec.op==Operation.CHAT)
        current=ticket
        c.recordAction(spec.op.title,if(spec.op==Operation.CHAT)"تجهيز مسودة" else "بانتظار الاختيار")
        if(spec.op==Operation.CHAT)return
        val app=c.applicationContext
        main.postDelayed({
            if(current===ticket){
                cancel(app,ticket,"اتلغى لانتهاء المهلة")
                expired=ticket
                main.postDelayed({if(expired===ticket)expired=null},1000)
            }
        },30000)
    }
    fun cancel(c:Context,t:Ticket,reason:String="اتلغى قبل الفتح"){
        if(current!==t)return
        current=null
        t.take(now())
        c.recordAction(t.spec.op.title,reason)
    }
    fun dispatch(c:Main,t:Ticket,s:ActionSpec,zone:ZoneId):String {
        if(current!==t || t.spec.op!=s.op || !Main.foreground || c.getSystemService(KeyguardManager::class.java).isDeviceLocked ||
            !t.take(now())){
            cancel(c,t)
            return "اتلغى الطلب"
        }
        current=null
        val result=try{
            if(s.op in setOf(Operation.APP,Operation.CHAT)) {
                require(s.app !in c.book().excluded && !PlanSchema.isBlockedPackage(s.app))
                require(t.spec.choices.isEmpty() || s.app in t.spec.choices)
            }
            val intent=when(s.op){
                Operation.DIAL -> Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",requireNotNull(Actions.number(s.target)),null))
                Operation.CHAT -> {
                    val phone=requireNotNull(Actions.international(s.target))
                    val app=Messenger.entries.single{it.pkg==s.app}
                    require(s.body.isNotBlank())
                    val url=Uri.Builder().scheme("https").authority("wa.me").appendPath(phone).appendQueryParameter("text",s.body).build()
                    Intent(Intent.ACTION_VIEW,url).setPackage(app.pkg)
                }
                Operation.EMAIL -> {
                    require(android.util.Patterns.EMAIL_ADDRESS.matcher(s.target).matches())
                    Intent(Intent.ACTION_SENDTO,Uri.parse("mailto:"+Uri.encode(s.target,"@")+"?body="+Uri.encode(s.body)))
                        .putExtra(Intent.EXTRA_TEXT,s.body)
                }
                Operation.EVENT -> {
                    require(zone==ZoneId.systemDefault())
                    val start=requireNotNull(Actions.event(s.day,s.time,zone,Instant.now()))
                    Intent(Intent.ACTION_INSERT,CalendarContract.Events.CONTENT_URI)
                        .putExtra(CalendarContract.Events.TITLE,s.target)
                        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME,start.toInstant().toEpochMilli())
                        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME,start.plusHours(1).toInstant().toEpochMilli())
                        .putExtra(CalendarContract.Events.EVENT_TIMEZONE,zone.id)
                }
                Operation.RIDE,Operation.APP -> requireNotNull(c.packageManager.getLaunchIntentForPackage(s.app))
                Operation.PDF -> Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf")
            }
            if(s.op==Operation.PDF)c.pickDocument.launch(intent) else c.startActivity(intent)
            c.rememberChoice(t.spec,s)
            "طلبت فتح التطبيق • "+s.op.next
        }catch(_:ActivityNotFoundException){"مفيش تطبيق مناسب أو النسخة مش مثبتة"}
         catch(_:SecurityException){"النظام رفض فتح التطبيق"}
         catch(_:IllegalArgumentException){"البيانات أو التطبيق اتغيروا. راجع الطلب"}
        c.recordAction(s.op.title,result)
        return result
    }
}
fun Context.recordAction(kind:String,status:String){
    val line=AuditLog.formatLegacy(kind,status)
    prefs.edit().putString("activityLog",JSONArray(listOf(line)+activityLog().take(29)).toString()).apply()
}
fun Context.recordAction(op:String,pkg:String,result:String,durationMs:Long){
    val line=AuditLog.formatEntry(op,pkg,result,durationMs)
    prefs.edit().putString("activityLog",JSONArray(listOf(line)+activityLog().take(29)).toString()).apply()
}
fun Context.activityLog():List<String>{
    val items=JSONArray(prefs.getString("activityLog","[]"))
    return List(items.length()){items.getString(it)}
}
fun Context.directory():List<Installed> = DeviceIndex.list(this)
fun Context.searchPeople(query:String):List<Person>{
    if(query.isBlank())return emptyList()
    val uri=Uri.withAppendedPath(Phone.CONTENT_FILTER_URI,Uri.encode(query.trim()))
    return contentResolver.query(uri,arrayOf(Phone.DISPLAY_NAME,Phone.NUMBER),null,null,null)?.use { rows->
        val matches=mutableListOf<Person>()
        while(rows.moveToNext())matches.add(Person(rows.getString(0).orEmpty(),rows.getString(1).orEmpty()))
        Actions.people(query,matches)
    }.orEmpty()
}
fun Context.handle(decision:Decision):Reply {
    if(decision is Decision.Prepare){
        if(decision.spec.op==Operation.CHAT && Messenger.entries.none { m -> m.pkg !in book().excluded && directory().any { it.pkg==m.pkg } })
            return Reply("مفيش نسخة واتساب متاحة. راجع تطبيقاتك والاستثناءات.",Mood.Confused)
        Handoff.begin(this,decision.spec)
        return Reply(when(decision.spec.op){
            Operation.APP -> "أنهي تطبيق تقصد؟"
            Operation.CHAT -> "جهزت مسودة واتساب"
            else -> "كمّل التفاصيل"
        },Mood.Listening)
    }
    val result=respond(decision)
    if(decision is Decision.Run && Handoff.current==null){
        val kind=when(decision.task.skill){
            Skill.NOTE -> "ملاحظة"
            Skill.MAP -> "خريطة"
            Skill.OPEN -> "فتح تطبيق"
            Skill.ALARM -> "منبّه"
            else -> null
        }
        val status=when {
            result.mood==Mood.Confused -> "تعذّر الفتح"
            decision.task.skill==Skill.NOTE -> "اتحفظت على الجهاز • ممكن تحذفها من ملاحظاتي"
            decision.task.skill==Skill.ALARM -> "طلبت ضبط المنبّه • راجعه أو ألغيه من الساعة"
            else -> "طلبت فتح التطبيق • ارجع للإلغاء"
        }
        if(kind!=null)recordAction(kind,status)
    }
    return result
}
