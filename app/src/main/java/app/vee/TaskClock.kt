package app.vee

import android.app.*
import android.content.*
import android.os.*
import androidx.compose.runtime.*
import java.time.ZoneId
import java.security.MessageDigest

class TaskReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        TaskClock.tick(context)
        SkillClock.tick(context)
    }
}

object TaskClock{
    private const val store="tasks1"
    private const val channel="vee-reminders"
    private const val action="app.vee.tasks"
    var version by mutableIntStateOf(0)
        private set
    var warning by mutableStateOf("")
        private set
    var request by mutableStateOf<TaskRequest?>(null)
        private set
    private var recent=mutableMapOf<String,Long>()
    private fun Context.manager()=getSystemService(NotificationManager::class.java)
    fun access(c:Context)=c.manager().isNotificationListenerAccessGranted(ComponentName(c,Alerts::class.java))
    fun unlocked(c:Context)=!c.getSystemService(KeyguardManager::class.java).isDeviceLocked
    fun allowed(c:Context):Boolean {
        val nm=c.manager()
        return nm.areNotificationsEnabled() && nm.getNotificationChannel(channel)?.importance!=NotificationManager.IMPORTANCE_NONE
    }
    fun load(c:Context):List<Reminder> =ReminderCodec.decode(c.prefs.getString(store,"[]")?:"[]")
    private fun alarm(c:Context,items:List<Reminder>){
        val service=c.getSystemService(AlarmManager::class.java)
        val target=PendingIntent.getBroadcast(c,701,Intent(c,TaskReceiver::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val poll=System.currentTimeMillis()+15*60000L
        val next=items.filter{it.active}.minOfOrNull{if(it.cycle.battery)minOf(it.due,poll) else it.next}
        try{
            if(next==null)service.cancel(target)
            else service.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,next,target)
            warning=""
        }catch(_:SecurityException){warning="النظام منع جدولة التنبيه. راجع إعدادات البطارية"}
    }
    private fun save(c:Context,items:List<Reminder>):Boolean {
        val kept=items.filter{it.state in setOf(Life.ACTIVE,Life.PAUSED)}+
            items.filter{it.state in setOf(Life.CANCELLED,Life.DONE)}.sortedByDescending{it.stamp}.take(60)
        if(!c.prefs.edit().putString(store,ReminderCodec.encode(kept)).commit()){
            warning="تعذّر حفظ المهام"
            return false
        }
        version++
        alarm(c,kept)
        return true
    }
    fun replace(c:Context,item:Reminder?,old:Reminder?=null):Boolean{
        val list=load(c)
        if(old!=null && old !in list){warning="حالة المهمة اتغيرت. افتحها تاني";return false}
        if(old==null && list.any{it.id==item?.id})return false
        val ok=save(c,listOfNotNull(item)+list.filterNot{it.id==old?.id})
        if(ok && old!=null)c.manager().cancel(old.id,702)
        if(ok)tick(c)
        return ok
    }
    private fun post(c:Context,item:Reminder):Boolean=try{
        val nm=c.manager()
        nm.createNotificationChannel(NotificationChannel(channel,"تذكيرات ومتابعات Vee",NotificationManager.IMPORTANCE_DEFAULT))
        val open=PendingIntent.getActivity(c,702,Intent(c,Main::class.java).setAction(action),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if(!allowed(c))false else {
            val shown=if(unlocked(c))item.title else "افتح Vee لمراجعة المهمة"
            val note=Notification.Builder(c,channel).setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(if(item.cycle.condition)"متابعة Vee" else "تذكير Vee").setContentText(shown)
                .setContentIntent(open).setAutoCancel(true).setVisibility(Notification.VISIBILITY_SECRET)
                .setOnlyAlertOnce(false).build()
            nm.notify(item.id,702,note)
            true
        }
    }catch(_:RuntimeException){false}
    // All entry points are on the Android main thread. Persist the next occurrence before notifying.
    private fun commit(c:Context,updates:List<Pair<Reminder,Outcome?>>,now:Long){
        if(updates.none{it.second!=null}){alarm(c,updates.map{it.first});return}
        val alerts=updates.filter{it.second?.alert==true}.map{it.first.id}.toSet()
        val planned=updates.map{(before,outcome)->
            val next=outcome?.item?:before
            if(next.id in alerts)next.change(now,"تم حجز التنبيه • حالة العرض غير مؤكدة") else next
        }
        if(!save(c,planned) || alerts.isEmpty())return
        val completed=planned.map {r->
            if(r.id !in alerts)r else {
                val info=when(r.cycle){
                    Cycle.ABSENT->"لم أرصد إشعارًا مطابقًا"
                    Cycle.LOW,Cycle.CHARGE->"تحقق شرط البطارية"
                    else->if(r.cycle.watch)updates.first{it.first.id==r.id}.second!!.item.result else "موعد التذكير"
                }
                val state=if(post(c,r))"طلبت عرض التنبيه" else "تعذّر التنبيه • راجع الإذن والقناة"
                r.change(now,info+" • "+state)
            }
        }
        save(c,completed)
    }
    fun tick(c:Context){
        val now=System.currentTimeMillis()
        val zone=ZoneId.systemDefault()
        val battery=c.getSystemService(BatteryManager::class.java)
        val level=battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val access=access(c)
        val list=load(c)
        val privacy=c.book().copy(enabled=true)
        val pairs=list.map {old->
            val row=old.inZone(zone)
            old to (row.check(now,zone,access && (!row.cycle.watch || privacy.canLearn(row.pkg)),level,battery.isCharging) ?: if(old!=row)Outcome(row) else null)
        }
        commit(c,pairs,now)
    }
    fun disconnected(c:Context){
        val list=load(c)
        if(list.any{it.active && it.cycle.watch})save(c,list.map {
            if(it.active && it.cycle.watch)it.change(System.currentTimeMillis(),"اتوقفت • اتصال الإشعارات انقطع",Life.PAUSED) else it
        })
    }
    fun notification(c:Context,pkg:String,key:String,posted:Long,priority:Boolean,read:()->String){
        if(!access(c) || !unlocked(c) || !c.book().copy(enabled=true).canLearn(pkg))return
        val now=System.currentTimeMillis()
        recent.entries.removeAll{it.value<now-3600000}
        val hash=MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).take(12).joinToString(""){"%02x".format(it)}
        if(priority && recent.put(hash,now)==null && c.manager().currentInterruptionFilter==NotificationManager.INTERRUPTION_FILTER_ALL)
            Bubble.running?.peek()
        val list=load(c)
        if(list.none{it.active && it.cycle.watch && it.pkg==pkg && it.due>now && posted>=it.started})return
        val text=read().take(2048)
        if(text.isBlank() || Signals.sensitive(text))return
        val signal=Signal(pkg,text,posted,hash)
        val updates=list.map{r->
            val hit=if(now<r.due)r.match(signal) else null
            val outcome=if(hit?.alert==true){
                val label=if(priority)"مهم" else "عادي"
                hit.copy(item=hit.item.copy(result=label+" • "+Signals.digest(text)))
            }else hit
            r to outcome
        }
        if(updates.any{it.second!=null})commit(c,updates,now)
    }
    fun quick(c:Context,draft:TaskDraft,raw:String):Boolean{
        if(!unlocked(c) || !allowed(c) || draft.cycle!=Cycle.ONCE || draft.minutes.isBlank() ||
            !Regex("""^(فكريني|فكرني|ذكرني|ذكريني|remind me) """).containsMatchIn(Spoken.normalized(raw)))return false
        val now=System.currentTimeMillis()
        val item=draft.build(now,ZoneId.systemDefault())?:return false
        if(load(c).any{it.active && it.title==item.title && kotlin.math.abs(it.due-item.due)<30000})return true
        return replace(c,item)
    }
    fun propose(draft:TaskDraft){
        val pending=TaskRequest(draft,SystemClock.elapsedRealtime()+30000)
        request=pending
        Handler(Looper.getMainLooper()).postDelayed({if(request===pending)request=null},30000)
    }
    fun clear(){request=null}
}
data class TaskRequest(val draft:TaskDraft,val expires:Long)

