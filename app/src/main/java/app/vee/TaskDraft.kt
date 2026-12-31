package app.vee

import java.time.*

data class TaskDraft(
    val title:String="",val cycle:Cycle=Cycle.ONCE,val date:String="",val time:String="",
    val minutes:String="",val duration:String="24",val pkg:String="",val word:String="",
    val threshold:String="",val cooldown:Int=0
){
    fun build(now:Long,zone:ZoneId,old:Reminder?=null):Reminder? {
        if(title.isBlank()||title.length>120||Signals.sensitive(title)||Signals.sensitive(word))return null
        val source=if(cycle.watch)pkg else ""
        val filter=if(cycle.watch)word.trim() else ""
        if(cycle.watch && (source.isBlank() || filter.length>80 || (filter.isBlank() && cycle!=Cycle.DOWNLOAD)))return null
        val amount=threshold.toIntOrNull()?:0
        if(cycle==Cycle.LOW && amount !in 1..99 || cycle==Cycle.PRICE && amount<=0)return null
        var anchor=1
        var local=""
        val due=when{
            cycle.condition->{
                val h=duration.toIntOrNull()?.takeIf{it in 1..720} ?:return null
                now+h*3600000L
            }
            cycle==Cycle.ONCE && minutes.isNotBlank()->{
                val delay=minutes.toIntOrNull()?.takeIf{it in 1..525600}?:return null
                now+delay*60000L
            }
            else->{
                val day=runCatching{LocalDate.parse(Signals.digits(date))}.getOrNull()?:return null
                if(day.year !in 1970..2200)return null
                val first=if(cycle==Cycle.WORK)Reminder.workDay(day) else day
                val clock=runCatching{LocalTime.parse(Signals.digits(time).padStart(5,'0'))}.getOrNull()?:return null
                val start=first.atTime(clock)
                if(zone.rules.getValidOffsets(start).size!=1)return null
                anchor=if(old!=null && old.cycle==Cycle.MONTHLY && cycle==Cycle.MONTHLY && old.local.substringBefore("T")==day.toString())old.anchor else day.dayOfMonth
                local=start.toString()
                start.atZone(zone).toInstant().toEpochMilli()
            }
        }
        val draft=Reminder(title.trim(),cycle,due,local,anchor,source,filter,amount,if(cycle==Cycle.ABSENT)0 else cooldown,
            id=old?.id?:java.util.UUID.randomUUID().toString(),started=now,result="اتحفظت",stamp=now)
        return if(due>now)draft else if(cycle.periodic)draft.advance(now,zone) else null
    }
    companion object{
        fun edit(r:Reminder,zone:ZoneId,now:Long):TaskDraft{
            val at=Instant.ofEpochMilli(r.due).atZone(zone)
            return TaskDraft(r.title,r.cycle,at.toLocalDate().toString(),at.toLocalTime().toString().take(5),
                duration=((r.due-now+3599999)/3600000).coerceIn(1,720).toString(),pkg=r.pkg,word=r.word,
                threshold=r.threshold.takeIf{it>0}?.toString().orEmpty(),cooldown=r.cooldown)
        }
        private val intro=Regex("""(?:^| )(?:فكريني|فكرني|ذكريني|ذكرني|تذكير|remind me)(?: |$)""")
        private val relative=Regex("""(?:^| )(?:بعد|in) +(نص ساع[هة]|ربع ساع[هة]|ساعتين|ساع[هة]|دقيق[هة]|دقيقتين|[0-9]+ +(?:دقايق|دقائق|دقيق[هة]|ساعات|ساع[هة]|minutes?|hours?))(?= |$)""")
        fun parse(raw:String,today:LocalDate):TaskDraft? {
            var n=Signals.digits(Actions.key(raw.trim())).replace(Regex("[،؟!?]")," ").replace(Regex("\\s+")," ").trim()
            if(Regex("^(send|message|whatsapp|mail|اكتبي|اكتب|ملاحظة|ملاحظه|note|ابعتي|ابعت|واتس|واتساب|ايميل|email|افتحي|افتح|علمي|افتكري) ").containsMatchIn(n))return null
            if(n.startsWith("لو ") && (n.contains("مردش") || n.contains("ما ردش"))){
                val hours=when{
                    n.contains("يومين")->"48"
                    n.contains("يوم")->"24"
                    else->""
                }
                return TaskDraft("متابعة الرد",Cycle.ABSENT,duration=hours)
            }
            if(n.startsWith("لما التحميل يخلص"))return TaskDraft("انتهاء التحميل",Cycle.DOWNLOAD)
            if(n.startsWith("راقبي ")||n.startsWith("تابعي ")||n.startsWith("watch ")){
                val text=n.substringAfter(" ")
                val kind=when{
                    text.contains("تحميل")->Cycle.DOWNLOAD
                    text.contains("سعر")->Cycle.PRICE
                    text.contains("مردش")->Cycle.ABSENT
                    else->Cycle.MATCH
                }
                return TaskDraft(title=text,cycle=kind)
            }
            val introMatch=intro.find(n)?:return null
            if(introMatch.range.first==0 && Regex("""^(الساعة|الساعه|at) .*(خليها|خليه|قصدي|make it|actually) """).containsMatchIn(n.substring(introMatch.range.last+1)))return null
            n=n.replaceRange(introMatch.range," ").trim()
            val relativeMatch=relative.find(n)
            if(relativeMatch!=null){
                val v=relativeMatch.groupValues[1]
                val delay=when(v){
                    "نص ساعة","نص ساعه"->30
                    "ربع ساعة","ربع ساعه"->15
                    "ساعتين"->120
                    "ساعة","ساعه"->60
                    "دقيقة","دقيقه"->1
                    "دقيقتين"->2
                    else->(v.substringBefore(" ").toIntOrNull()?:0).coerceAtMost(525601)*if(v.contains("ساع")||v.contains("hour"))60 else 1
                }
                return TaskDraft(n.replaceRange(relativeMatch.range," ").trim(),minutes=delay.toString())
            }
            val battery=Regex("""لما البطاري[هة] (?:توصل|تنزل) +([0-9]+)\s*[%٪]?""").find(n)
            if(battery!=null)return TaskDraft(n.removeRange(battery.range).trim(),Cycle.LOW,threshold=battery.groupValues[1])
            val charge=Regex("""لما (?:اوصل|احط) الشاحن""").find(n)
            if(charge!=null)return TaskDraft(n.removeRange(charge.range).trim(),Cycle.CHARGE)
            val pattern=Regex("""اول كل شهر|كل شهر|كل اسبوع|ايام (?:العمل|الشغل)|من الاحد للخميس|كل (?:يوم )?(?:الاحد|احد|الاتنين|الثلاثاء|الاربعاء|الخميس|الجمعة|السبت)|كل يوم|daily|weekly|monthly""")
            val recurrence=pattern.find(n)?.value
            var date=today
            val cycle=when(recurrence){
                null ->Cycle.ONCE
                "كل يوم","daily"->Cycle.DAILY
                "كل شهر","اول كل شهر","monthly"->Cycle.MONTHLY
                "ايام العمل","ايام الشغل","من الاحد للخميس"->Cycle.WORK
                else->Cycle.WEEKLY
            }
            if(recurrence!=null){
                n=n.replace(recurrence," ").trim()
                if(recurrence=="اول كل شهر")date=today.withDayOfMonth(1)
                val wd=listOf("الاتنين","الثلاثاء","الاربعاء","الخميس","الجمعة","السبت","الاحد").indexOf(recurrence.substringAfterLast(" ").let{if(it=="احد")"الاحد" else it})
                if(wd>=0)date=today.with(java.time.temporal.TemporalAdjusters.nextOrSame(DayOfWeek.of(wd+1)))
            }
            val day=Regex("""(?:^| )(بكره|بكرة|غدا|tomorrow|النهارده|النهاردة|today)(?= |$)""").find(n)
            if(day!=null){
                date=Actions.date(day.groupValues[1],today)?:date
                n=n.replaceRange(day.range," ").trim()
            }
            n=n.replace(Regex(" +")," ").trim()
            val clock=Regex("""(?:^| )(?:الساع[هة]|at) +(.+)""").find(n)
            var time=""
            if(clock!=null){
                val words=clock.groupValues[1].trim().split(" ")
                val engine=Understanding()
                for(k in minOf(4,words.size) downTo 1){
                    val value=engine.hour(Spoken.normalized(words.take(k).joinToString(" ")))?:continue
                    time=value.padStart(5,'0')
                    n=(n.take(clock.range.first)+" "+words.drop(k).joinToString(" ")).trim()
                    break
                }
            }
            if(cycle==Cycle.ONCE && day==null && (n.isBlank() || n.startsWith("الساعة ") || n.startsWith("الساعه ") || Regex("^(?:[0-9]+:?)+$").matches(n)))return null
            return TaskDraft(n.removePrefix("to "),cycle,date.toString(),time)
        }
    }
}
