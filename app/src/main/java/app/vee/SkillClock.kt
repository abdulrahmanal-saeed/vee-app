package app.vee

import android.app.*
import android.content.*
import android.os.BatteryManager
import androidx.compose.runtime.*
import java.time.*

object SkillClock{
    private const val key="routines1"
    private const val channel="vee-skills"
    var revision by mutableIntStateOf(0)
        private set
    var warning by mutableStateOf("")
        private set
    fun load(c:Context)=Skills.decode(c.prefs.getString(key,"[]")?:"[]")
    fun off(c:Context)=Domain.entries.filter{c.prefs.getBoolean("off."+it.name,false)}.toSet()
    fun toggle(c:Context,d:Domain,on:Boolean){
        if(c.prefs.edit().putBoolean("off."+d.name,!on).commit()){revision++;tick(c)}
    }
    private fun save(c:Context,rows:List<Routine>):Boolean{
        if(!c.prefs.edit().putString(key,Skills.encode(rows)).commit())return false
        revision++
        return true
    }
    private fun historyKey(id:String)="routine.previous."+id
    fun previous(c:Context,r:Routine):Routine?=runCatching {
        Skills.decode(c.prefs.getString(historyKey(r.id),"[]")!!).singleOrNull()?.takeIf { it.id==r.id }
    }.getOrNull()
    fun revise(c:Context,old:Routine,next:Routine):Boolean {
        val rows=load(c)
        if(old !in rows || old.id!=next.id || old.pending || old.done.isNotEmpty() && old.next!=null)return false
        if(next.pending || next.done.isNotEmpty() || next.error(Instant.now(),ZoneId.systemDefault())!=null)return false
        val saved=c.prefs.edit()
            .putString(historyKey(old.id),Skills.encode(listOf(old.restart().copy(enabled=false))))
            .putString(key,Skills.encode(rows.map { if(it==old)next.copy(fired=old.fired) else it })).commit()
        if(saved){revision++;tick(c)}
        return saved
    }
    fun update(c:Context,old:Routine?,item:Routine?):Boolean{
        val rows=load(c)
        if(old!=null && old !in rows || old==null && rows.any{it.id==item?.id})return false
        val result=save(c,if(old==null)rows+requireNotNull(item) else rows.mapNotNull{if(it==old)item else it})
        if(result){
            if(item==null && old!=null)c.prefs.edit().remove(historyKey(old.id)).apply()
            if(old!=null && item?.enabled!=true)c.getSystemService(NotificationManager::class.java).cancel(old.id,813)
            tick(c)
        }
        return result
    }
    fun local(c:Context,move:Move):String{
        if(move==Move.REPORT){
            val today=LocalDate.now()
            val count=TaskClock.load(c).count{it.active && Instant.ofEpochMilli(it.next).atZone(ZoneId.systemDefault()).toLocalDate()==today}
            return "مهام Vee المتبقية النهارده • "+count
        }
        require(move==Move.POWER)
        val b=c.getSystemService(BatteryManager::class.java)
        val level=b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return (if(level in 0..100)"البطارية $level٪" else "النسبة مش متاحة")+(if(b.isCharging)" • بتشحن" else "")
    }
    fun allowed(c:Context):Boolean{
        val nm=c.getSystemService(NotificationManager::class.java)
        return nm.areNotificationsEnabled() && nm.getNotificationChannel(channel)?.importance!=NotificationManager.IMPORTANCE_NONE
    }
    private fun post(c:Context,r:Routine){
        val nm=c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(channel,"روتينات Vee",NotificationManager.IMPORTANCE_DEFAULT))
        val open=PendingIntent.getActivity(c,813,Intent(c,SkillActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        val notification=Notification.Builder(c,channel).setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("روتين Vee").setVisibility(Notification.VISIBILITY_SECRET)
            .setContentText(if(r.next==null)"التقرير جاهز" else "افتح المهارات لمراجعة الخطوة التالية")
            .setContentIntent(open).setAutoCancel(true).build()
        nm.notify(r.id,813,notification)
    }
    fun tick(c:Context){
        val rows=load(c)
        val manager=c.getSystemService(AlarmManager::class.java)
        val alarm=PendingIntent.getBroadcast(c,813,Intent(c,TaskReceiver::class.java),PendingIntent.FLAG_IMMUTABLE)
        val off=off(c)
        val now=LocalDateTime.now()
        val battery=c.getSystemService(BatteryManager::class.java)
        var wake:LocalDateTime?=null
        warning=""
        val notify=mutableListOf<Routine>()
        val updated=rows.map{r->
            if(!r.enabled || Domain.AUTO in off || !(r.power || r.timed))return@map r
            val at=if(r.power)now.plusMinutes(15) else {
                val t=now.toLocalDate().atTime(LocalTime.parse(r.clock))
                if(t>now)t else t.plusDays(1)
            }
            wake=minOf(at,wake?:at)
            if(!allowed(c)){warning="روتينات الوقت والطاقة محتاجة إذن التنبيهات والقناة";return@map r}
            val token=r.trigger(now,battery.isCharging,battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
            if(!ToolCatalog.available(c,"scheduled_task_run_now") || !PlanAccess.moveAllowed(c,r.next?.move))return@map r
            val result=r.automatic(token,off,true){local(c,it)}
            if(token.isNotEmpty() && result!=r)notify.add(result)
            result
        }
        if(updated==rows || save(c,updated)){
            notify.forEach{try{post(c,it)}catch(_:SecurityException){warning="اتمنع إشعار الروتين"}}
        }else warning="تعذّر حفظ تقدم الروتين"
        try{
            val at=wake
            if(at==null)manager.cancel(alarm)
            else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),alarm)
        }catch(_:SecurityException){warning="أندرويد منع جدولة الروتين"}
    }
}

