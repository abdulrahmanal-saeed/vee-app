package app.vee

import java.time.*
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

enum class Domain(val label:String){
    CHAT("التواصل"),MAIL("البريد"),RIDE("المواصلات"),MAP("الخرائط"),DATE("التقويم"),
    WORK("الشغل"),FILES("الملفات"),LOOK("التخصيص"),PRIVACY("الخصوصية"),HOME("المنزل الذكي"),
    PRAYER("الصلاة"),AUTO("الأتمتة"),VISION("الرؤية")
}
enum class StartRule(val label:String){
    MANUAL("يدوي"),MORNING("كل يوم"),WORK("الشغل • الأحد للخميس"),HOME("البيت • يدوي"),
    DRIVE("القيادة • قبل التحرك"),POWER("عند الشحن"),LOW("بطارية ٢٠٪ أو أقل")
}
enum class Move(val label:String,val domain:Domain,val external:Boolean=false){
    REPORT("تقرير مهام النهارده",Domain.WORK),POWER("حالة الطاقة",Domain.AUTO),
    MEET("إضافة اجتماع",Domain.DATE,true),ROUTE("مسار للوجهة",Domain.MAP,true),
    REMIND("تذكير قبل الاجتماع",Domain.AUTO),ALARM("مراجعة منبّه",Domain.AUTO,true),
    READ("فتح فهم الشاشة",Domain.VISION,true),APP("فتح تطبيق محدد",Domain.WORK,true)
}
data class SkillStep(val move:Move,val scope:Domain=move.domain,val component:String=""){
    init{
        if(move==Move.APP)require(component.contains('/') && component.length<=512)
        else require(component.isEmpty() && scope==move.domain)
    }
    val title get()=if(move==Move.APP)scope.label+" • "+component.substringBefore('/') else move.label
}
data class Routine(
    val name:String,val steps:List<SkillStep>,val rule:StartRule=StartRule.MANUAL,val clock:String="08:00",
    val day:String="",val time:String="",val place:String="",val lead:Int=30,val enabled:Boolean=true,
    val id:String=UUID.randomUUID().toString(),val done:List<String> =emptyList(),val pending:Boolean=false,
    val fired:String="",val run:String=UUID.randomUUID().toString(),val zone:String=ZoneId.systemDefault().id
){
    val next get()=steps.getOrNull(done.size)
    val timed get()=rule==StartRule.MORNING || rule==StartRule.WORK
    val power get()=rule==StartRule.POWER || rule==StartRule.LOW
    val dated get()=steps.any{it.move in listOf(Move.MEET,Move.REMIND,Move.ALARM)}
    val reminderId get()="skill-$run-"+done.size
    fun error(now:Instant,local:ZoneId):String?{
        if(name.isBlank() || name.length>60 || place.length>150 || !Skills.safe(name+" "+place))return "راجع الاسم والوجهة واحذف أي بيانات حساسة"
        if(steps.size !in 1..12)return "اختار من خطوة لحد ١٢"
        if(timed && runCatching{LocalTime.parse(clock)}.isFailure)return "اكتب وقت الروتين زي 08:00"
        if(steps.any{it.move==Move.ROUTE} && place.isBlank())return "اكتب الوجهة"
        if(dated){
            if(timed || power)return "اختار تشغيل يدوي لموعد بتاريخ محدد"
            if(lead !in 1..1440)return "راجع الدقائق قبل الموعد"
            val start=Actions.event(day,time,local,now)?:return "اكتب تاريخ ووقت واضحين في المستقبل"
            if(steps.any{it.move==Move.ALARM || it.move==Move.REMIND} && !start.minusMinutes(lead.toLong()).toInstant().isAfter(now))
                return "وقت التنبيه فات. راجع المهلة"
        }
        return null
    }
    fun block(off:Set<Domain>,notify:Boolean,local:ZoneId):String?=when{
        !enabled || Domain.AUTO in off -> "الأتمتة أو المهارة متعطلة"
        next==null -> "اكتملت الخطوات"
        next!!.scope in off -> "النطاق متعطل • "+next!!.scope.label
        dated && zone!=local.id -> "المنطقة الزمنية اتغيرت. راجع الخطة"
        next!!.move==Move.REMIND && !notify -> "التنبيهات متوقفة. راجع الإذن والقناة"
        pending -> "راجع نتيجة الخطوة السابقة"
        else -> null
    }
    fun complete(result:String):Routine{
        require(next!=null && result.isNotBlank())
        return copy(done=done+result,pending=false)
    }
    fun restart()=copy(done=emptyList(),pending=false,run=UUID.randomUUID().toString())
    fun automatic(token:String,off:Set<Domain>,allowed:Boolean,read:(Move)->String):Routine{
        if(!enabled || !allowed || Domain.AUTO in off || !(power || timed))return this
        if(token.isEmpty())return if(power)copy(fired="") else this
        if(fired==token || pending || next!=null && done.isNotEmpty())return this
        if((next ?: steps.firstOrNull())?.scope in off)return this
        var live=if(next==null)restart() else this
        while(live.next?.move in listOf(Move.REPORT,Move.POWER) && live.next!!.scope !in off){
            live=live.complete(read(live.next!!.move))
        }
        return live.copy(fired=token)
    }
    fun trigger(now:LocalDateTime,charging:Boolean,level:Int):String{
        if(timed){
            val t=LocalTime.parse(clock)
            if(rule==StartRule.WORK && now.dayOfWeek in listOf(DayOfWeek.FRIDAY,DayOfWeek.SATURDAY))return ""
            if(now.toLocalTime()<t || Duration.between(t,now.toLocalTime()).toMinutes()>=60)return ""
            return now.toLocalDate().toString()
        }
        return if(rule==StartRule.POWER && charging || rule==StartRule.LOW && level in 0..20 && !charging)"on" else ""
    }
}
object Skills{
    fun safe(s:String)=!VisionText.sensitive(s) && !Regex("""(?i)pin\b|token|pass\s?word|secret|2fa|mfa|تحقق|باسورد|سر[ىي]|تأكيد الهوية|\d{4,}""").containsMatchIn(Signals.digits(s))
    fun meeting()=listOf(Move.MEET,Move.ROUTE,Move.REMIND,Move.ALARM).map{SkillStep(it)}
    fun morning()=Routine("تقرير الصبح",listOf(SkillStep(Move.REPORT),SkillStep(Move.POWER)),StartRule.MORNING)
    /** Preview uses the routine engine without reading the phone or scheduling an alarm. */
    fun morningPreview():List<String> {
        val demo=morning()
        val instant=LocalDateTime.of(2027,1,3,8,0)
        return demo.automatic(demo.trigger(instant,false,72),emptySet(),true) {
            when(it){
                Move.REPORT -> "عندك مهمتين النهارده"
                Move.POWER -> "البطارية ٧٢٪"
                else -> error("unexpected demo step")
            }
        }.done
    }
    fun requested(s:String)=Actions.key(s.trim()) in setOf("المهارات","افتحي المهارات","علميني","علمني","تقرير الصبح","روتين الصبح","مهاراتي","teach me") ||
        (s.contains("اجتماع") && listOf("مسار","طريق","منبه","منبّه","تذكير","فكريني").any{s.contains(it)})
    fun proposal(s:String):Routine?{
        if(s.contains("الصبح") && !s.contains("اجتماع"))return morning()
        if(!s.contains("اجتماع"))return null
        val explicitHour=Regex("""(?:الساعة|الساعه)\s+(\d{1,2})\s*(مساء|صباح|بالليل|الصبح|م\b|ص\b)""")
        val normalized=explicitHour.replace(Signals.digits(s)){it.groupValues[1]+":00 "+it.groupValues[2]}
        val f=VisionText.find(normalized)
        val lead=Regex("""قبل(?:ه|ها)?\s+ب?\s*(\d{1,4})\s*(?:دقيقة|دقيقه|دقايق)""")
            .find(normalized)?.groupValues?.get(1)?.toIntOrNull()?:30
        val destination=s.replace(Regex("""(مسار|الطريق|طريق)\s+لل""")){it.groupValues[1]+" لال"}
        val place=f.address.ifBlank{Regex("""(?:مسار|الطريق|طريق)\s+ل(?:ى|ـ|إلى)?\s*(.+?)(?:[،,\n]| و(?:فكريني|منبه|تذكير)|$)""").find(destination)?.groupValues?.get(1).orEmpty()}
        return Routine("اجتماع",meeting(),day=f.day,time=f.time,lead=lead,place=place.takeIf{safe(it)}.orEmpty())
    }
    fun encode(items:List<Routine>)=JSONArray(items.map{r->
        JSONObject().put("name",r.name).put("rule",r.rule.name).put("clock",r.clock)
            .put("day",r.day).put("time",r.time).put("place",r.place).put("lead",r.lead)
            .put("enabled",r.enabled).put("id",r.id).put("run",r.run).put("zone",r.zone)
            .put("fired",r.fired).put("done",JSONArray(r.done)).put("pending",r.pending)
            .put("steps",JSONArray(r.steps.map{JSONArray(listOf(it.move.name,it.scope.name,it.component))}))
    }).toString()
    fun decode(raw:String):List<Routine>{
        val a=JSONArray(raw)
        return List(a.length()){i->
            val o=a.getJSONObject(i)
            val d=o.getJSONArray("done")
            val steps=o.getJSONArray("steps")
            Routine(o.getString("name"),List(steps.length()){j->
                val x=steps.getJSONArray(j)
                SkillStep(Move.valueOf(x.getString(0)),Domain.valueOf(x.getString(1)),x.getString(2))
            },StartRule.valueOf(o.getString("rule")),o.getString("clock"),o.getString("day"),o.getString("time"),
                o.getString("place"),o.getInt("lead"),o.getBoolean("enabled"),o.getString("id"),
                List(d.length()){d.getString(it)},o.getBoolean("pending"),o.getString("fired"),o.getString("run"),o.getString("zone"))
        }
    }
}

