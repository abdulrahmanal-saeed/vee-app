package app.vee

import java.time.*
import java.time.temporal.TemporalAdjusters
import java.util.UUID
import org.json.JSONArray

enum class Cycle(val label:String){
    ONCE("مرة"),DAILY("يومي"),WEEKLY("أسبوعي"),MONTHLY("شهري"),WORK("الأحد للخميس"),
    LOW("بطارية منخفضة"),CHARGE("على الشاحن"),MATCH("وصول إشعار"),ABSENT("غياب إشعار"),PRICE("سعر أقل"),DOWNLOAD("اكتمال تحميل");
    val watch get()=this in setOf(MATCH,ABSENT,PRICE,DOWNLOAD)
    val battery get()=this==LOW || this==CHARGE
    val condition get()=watch || battery
    val periodic get()=this in setOf(DAILY,WEEKLY,MONTHLY,WORK)
}
enum class Life { ACTIVE,PAUSED,DONE,CANCELLED }
data class Reminder(
    val title:String,val cycle:Cycle,val due:Long,val local:String="",val anchor:Int=1,
    val pkg:String="",val word:String="",val threshold:Int=0,val cooldown:Int=0,
    val id:String=UUID.randomUUID().toString(),val state:Life=Life.ACTIVE,
    val deferred:Long=0,val lastHit:Long=0,val lastKey:String="",val result:String="",val stamp:Long=0,
    val started:Long=0
){
    val active get()=state==Life.ACTIVE
    val next get()=if(deferred!=0L)deferred else due
    fun inZone(zone:ZoneId):Reminder {
        if(local.isBlank() || !active)return this
        return copy(due=LocalDateTime.parse(local).atZone(zone).toInstant().toEpochMilli())
    }
    fun advance(now:Long,zone:ZoneId):Reminder{
        if(!cycle.periodic)return copy(state=Life.DONE,deferred=0)
        val old=LocalDateTime.parse(local)
        val today=Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        var day=maxOf(today,old.toLocalDate().plusDays(1))
        while(true){
            day=when(cycle){
                Cycle.WEEKLY -> day.with(TemporalAdjusters.nextOrSame(old.dayOfWeek))
                Cycle.MONTHLY -> {
                    val candidate=day.withDayOfMonth(minOf(day.lengthOfMonth(),anchor))
                    if(candidate<day)day.plusMonths(1).withDayOfMonth(1).let{it.withDayOfMonth(minOf(it.lengthOfMonth(),anchor))} else candidate
                }
                Cycle.WORK -> workDay(day)
                else -> day
            }
            val nextTime=day.atTime(old.toLocalTime())
            val epoch=nextTime.atZone(zone).toInstant().toEpochMilli()
            if(epoch>now)return copy(local=nextTime.toString(),due=epoch,deferred=0)
            day=day.plusDays(1)
        }
    }
    fun change(now:Long,label:String,life:Life=state)=copy(result=label,stamp=now,state=life)
    fun snooze(now:Long)=copy(deferred=(if(active)maxOf(now,next) else now)+600000,state=Life.ACTIVE).change(now,"اتأجل ١٠ دقايق")
    fun check(now:Long,zone:ZoneId,access:Boolean,level:Int,charging:Boolean):Outcome?{
        if(!active)return null
        if(cycle.watch && !access)return Outcome(change(now,"اتوقفت • إذن المتابعة اتسحب",Life.PAUSED))
        if(!cycle.condition){
            if(now<next)return null
            return Outcome(advance(now,zone),true)
        }
        if(now>=due){
            if(cycle==Cycle.ABSENT)return Outcome(change(now,"لم أرصد إشعارًا مطابقًا أثناء المتابعة",Life.DONE),true)
            return Outcome(change(now,"انتهت مدة المتابعة",Life.DONE))
        }
        if((cycle==Cycle.LOW && level in 0..threshold)||(cycle==Cycle.CHARGE && charging))
            return Outcome(change(now,"تحقق شرط البطارية",Life.DONE),true)
        return null
    }
    fun match(e:Signal):Outcome?{
        if(!active || !cycle.watch || e.pkg!=pkg || e.time<started || e.time>=due || e.key==lastKey || e.time<=lastHit)return null
        if(lastHit>0 && e.time-lastHit<cooldown*60000L)return null
        val text=Spoken.normalized(e.text)
        if(!text.contains(Spoken.normalized(word)))return null
        if(cycle==Cycle.PRICE && !Signals.below(e.text,threshold))return null
        if(cycle==Cycle.DOWNLOAD && !Regex("اكتمل التحميل|اكتمل التنزيل|تم التنزيل|تم التحميل|download complete|downloaded successfully").containsMatchIn(text))return null
        val stop=cycle==Cycle.ABSENT || cooldown==0
        return Outcome(copy(lastKey=e.key,lastHit=e.time).change(e.time,"رصدت إشعار مطابق",if(stop) Life.DONE else Life.ACTIVE),cycle!=Cycle.ABSENT)
    }
    companion object{
        fun workDay(start:LocalDate):LocalDate=when(start.dayOfWeek){
            DayOfWeek.FRIDAY->start.plusDays(2)
            DayOfWeek.SATURDAY->start.plusDays(1)
            else->start
        }
    }
}
data class Outcome(val item:Reminder,val alert:Boolean=false)
data class Signal(val pkg:String,val text:String,val time:Long,val key:String)
object Signals{
    fun digits(text:String)=text.map{it.digitToIntOrNull()?.digitToChar()?:it}.joinToString("")
    fun below(text:String,limit:Int):Boolean{
        val s=digits(text).replace('٫','.').replace('٬',',')
        val pattern=Regex("""(?i)(?:^|[^\d.,])(\d{1,3}(?:,\d{3})+|\d+)(?:\.(\d{1,2}))?\s*(?:جنيه|ج\.م|EGP)""")
        return pattern.findAll(s).any {
            val price=(it.groupValues[1].replace(",","")+"."+it.groupValues[2].ifBlank{"0"}).toDoubleOrNull()?:return@any false
            price>0 && price<limit
        }
    }
    fun sensitive(text:String)=Regex("""(?i)\botp\b|passcode|password|passcode|sk-|verification code|رمز|كود|كلم[هة] السر|تحقق|(?:\p{Nd}[- ]?){12}""").containsMatchIn(text)
    fun digest(text:String):String{
        val n=Spoken.normalized(text)
        val time=Regex("""(?:الساعة|الساعه|at) +[0-9٠-٩]{1,2}(?::[0-9٠-٩]{2})?""",RegexOption.IGNORE_CASE).find(text)?.value
        return when{
            time!=null -> "موعد محتمل • "+time+" • رد مقترح «هراجع الوقت وأأكد لك»"
            Regex("مطلوب|محتاج|please|ممكن|برجاء").containsMatchIn(n)->"طلب محتمل • رد مقترح «هراجع المطلوب وأرد عليك»"
            else -> "إشعار مطابق • رد مقترح «شكرًا، وصلت»"
        }
    }
}
object ReminderCodec{
    fun encode(items:List<Reminder>):String {
        val rows=JSONArray()
        items.forEach{r->rows.put(JSONArray(listOf(r.title,r.cycle.name,r.due,r.local,r.anchor,r.pkg,r.word,r.threshold,r.cooldown,
            r.id,r.state.name,r.deferred,r.lastHit,r.lastKey,r.result,r.stamp,r.started)))}
        return rows.toString()
    }
    fun decode(raw:String):List<Reminder>{
        val rows=JSONArray(raw)
        return List(rows.length()){i->
            val a=rows.getJSONArray(i)
            Reminder(a.getString(0),Cycle.valueOf(a.getString(1)),a.getLong(2),a.getString(3),a.getInt(4),a.getString(5),
                a.getString(6),a.getInt(7),a.getInt(8),a.getString(9),Life.valueOf(a.getString(10)),a.getLong(11),
                a.getLong(12),a.getString(13),a.getString(14),a.getLong(15),a.getLong(16))
        }
    }
}
