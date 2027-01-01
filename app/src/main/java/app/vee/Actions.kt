package app.vee

import java.time.*

enum class Operation(val title:String,val next:String){
    CHAT("واتساب","راجع المحادثة واضغط إرسال في واتساب"),
    DIAL("مكالمة","راجع الرقم واضغط اتصال في تطبيق الهاتف"),
    EVENT("موعد","راجع الموعد واضغط حفظ في التقويم"),
    RIDE("توصيل","أدخل الوجهة وراجع السعر داخل التطبيق. مفيش حجز أو دفع من Vee"),
    EMAIL("بريد إلكتروني","راجع المسودة واضغط إرسال في تطبيق البريد"),
    PDF("ملف PDF","اختار الملف من تطبيق الملفات"),
    APP("فتح تطبيق","اختار التطبيق المطلوب")
}
enum class Messenger(val title:String,val pkg:String){
    PERSONAL("واتساب","com.whatsapp"), BUSINESS("واتس الشغل","com.whatsapp.w4b")
}
data class ActionSpec(val op:Operation,val target:String="",val body:String="",val app:String="",
                      val day:String="",val time:String="",val authored:Boolean=false,val alias:String="",val apology:Boolean=false,val choices:Set<String> = emptySet())
data class Person(val name:String,val number:String)
data class Installed(val label:String,val pkg:String,val otherLabels:Set<String> = emptySet(),val category:Int = -1){
    val keys by lazy { (otherLabels + label).map { Normalizer.normalize(it).lowercase() }.filter(String::isNotBlank) }
}

object Actions {
    private const val whats="""(?:ال)?واتس(?: *اب)?(?: الشغل| بيزنس)?|whats *app(?: business)?"""
    internal const val cue="""(?:بالنص|قول[يى]? *(?:ليها|ليه|لها|له)|قولها|قوله|saying|text)"""
    private val chat=Regex("""^(?:(?:ابعت[ي]?|ارسل[ي]?|اكتب[ي]?|جهز[ي]?|send)(?: (?:رساله|رسالة|مسج|ميسج|message))? +)?(?:الى +|الي +|ل *|to +)?(.+?) +(?:علي |on |ع |في )?($whats)(?=$|[:،, ])""")
    private val direct=Regex("""^(?:(?:ابعتي|ابعت|ارسل|ارسلي|send) +)?($whats)(?=$|[:،, ])(?: +(?:الي |ل *|to )?)?""")
    private val split=Regex("""(?: +(?:$cue|ان)(?=[:،, ]|$)|[:،,])[:،, ]*""")
    private val afterApp=Regex("""^[:،, ]*(?:$cue(?:[:،, ]+|$))?""")
    private val calendar=Regex("""^(?:(?:ضيفي|اضيفي|سجلي|اعملي|حددي|add|schedule) )?(?:ميعاد|موعد|حدث|اجتماع|calendar|event|meeting)(?: +|$)""")
    private val ride=Regex("""^(?:(?:احجزيلي|احجزلي|اطلبيلي|اطلبلي|احجزي|اطلبي|احجز|book|طلب) +)?(كريم|careem|اوبر|uber|اندرايف|ان درايف|indrive|ديدي|didi|توصيل|مشوار|ride)(?: +|$)""")
    private val mail=Regex("""^(?:(?:ابعت|ابعتي|اكتب|اكتبي|send) +)?(?:ايميل|بريد الكتروني|email|mail)(?: +(?:ل|to )?|$)""")
    fun key(s:String)=s.lowercase().replace(Regex("[أإآ]"),"ا").replace('ى','ي')
    private fun messenger(s:String)=if(s.contains("شغل")||s.contains("بيزنس")||s.contains("business"))Messenger.BUSINESS else Messenger.PERSONAL
    fun parse(input:String):ActionSpec? {
        val raw=input.trim()
        val s=key(raw)
        val apology=Regex("""^اعتذري? ل(.+?) (?:اني |ان |عشان )?مش (?:هقدر|هاقدر) (?:احضر|اجي) (?:النهارده|النهاردة|اليوم)[.؟!]*$""").matchEntire(s)
        if(apology!=null)return ActionSpec(Operation.CHAT,raw.substring(apology.groups[1]!!.range),apology=true)
        if(s.startsWith("ملاحظة ")||s.startsWith("ملاحظه ")||s.startsWith("note "))return null
        if(s in setOf("pdf","افتحي pdf","افتح pdf","افتحي ملف pdf","افتح ملف pdf","open pdf"))return ActionSpec(Operation.PDF)
        if(Regex("^(افتح|افتحي|افتحيلي|open|launch) ").containsMatchIn(s))return null
        Regex("""^(?:اتصلي|اتصل|كلمي|كلم|رني|رن|call|dial)(?: +(?:علي |بـ |to )?|$)""").find(s)?.let {
            val name=raw.drop(it.value.length).trim().trimEnd('؟','?','.')
            return ActionSpec(Operation.DIAL,if(s.startsWith("اتصل")&&name.startsWith("ب")&&name.length>1 && name!="باسم")name.drop(1).trim() else name)
        }
        mail.find(s)?.let {
            val tail=raw.drop(it.value.length)
            val address=tail.takeWhile { c->!c.isWhitespace() && c!=':' }
            return ActionSpec(Operation.EMAIL,address,tail.drop(address.length).trimStart(' ',':'))
        }
        ride.find(s)?.let {
            val service=it.groupValues[1]
            return ActionSpec(Operation.RIDE,raw.drop(it.value.length).replace(Regex("^(من هنا |from here )?(الي |إلى |ل|to )?"),""),
                app=if(service in setOf("مشوار","توصيل","ride"))"" else service)
        }
        calendar.find(s)?.let {
            val tail=raw.drop(it.value.length)
            val date=Regex("""(?:^| )(بكره|بكرة|النهارده|النهاردة|غدا|tomorrow|today|\d{4}-\d{2}-\d{2})(?= |$)""").find(key(tail))
            val hour=Regex("""(?:^| )(?:الساع[هة]|at) +(.+)$""").find(key(tail))
            val title=tail.take(minOf(date?.range?.first?:tail.length,hour?.range?.first?:tail.length)).trim()
            val day=date?.groupValues?.get(1).orEmpty()
            val clock=hour?.groupValues?.get(1)?.let { Understanding().hour(Spoken.normalized(it)) }.orEmpty()
            return ActionSpec(Operation.EVENT,title.ifBlank{"اجتماع"},day=day,time=clock)
        }
        val first=direct.find(s)
        val match=if(first==null)chat.find(s) else null
        if(match!=null && Regex("^(ابعت|ارسل|اكتب|جهز|send)").containsMatchIn(s)){
            val tail=raw.drop(match.value.length)
            val skip=afterApp.find(key(tail))!!.value.length
            val name=match.groups[1]!!.range
            return ActionSpec(Operation.CHAT,raw.substring(name),tail.drop(skip),messenger(match.groupValues[2]).pkg,alias=match.groupValues[2].takeIf{it=="واتس الشغل"}.orEmpty())
        }
        if(first!=null){
            val tail=raw.drop(first.value.length)
            val cut=split.find(key(tail))
            return ActionSpec(Operation.CHAT,tail.take(cut?.range?.first?:tail.length).trim(),
                cut?.let{tail.drop(it.range.last+1)}.orEmpty(),messenger(first.groupValues[1]).pkg,alias=first.groupValues[1].takeIf{it=="واتس الشغل"}.orEmpty())
        }
        if(Regex("^(ابعتي|ابعت|ارسلي|ارسل|send message)( |$)").containsMatchIn(s))
            return ActionSpec(Operation.CHAT,body=raw.substringAfter(':',"").trim())
        return null
    }
    fun number(raw:String):String? {
        val clean=raw.map {it.digitToIntOrNull()?.digitToChar() ?: it}.joinToString("").replace(Regex("""[() \-]"""),"")
        return clean.takeIf {Regex("""\+?[0-9]{6,15}""").matches(it)}
    }
    @Volatile var defaultCountryCode:String="20"
    private fun normalizeCountryCode(raw:String):String {
        val digits=raw.filter{it.isDigit()}.removePrefix("00")
        return digits.takeIf{Regex("[1-9][0-9]{0,2}").matches(it)} ?: "20"
    }
    fun configureCountryCode(raw:String){
        defaultCountryCode=normalizeCountryCode(raw)
    }
    fun international(raw:String,countryCode:String=defaultCountryCode):String? {
        val n=number(raw)?:return null
        val cc=normalizeCountryCode(countryCode)
        return when{
            n.startsWith("+") -> n.drop(1)
            n.startsWith("00") -> n.drop(2)
            cc=="20" && n.matches(Regex("01[0125][0-9]{8}")) -> "2$n"
            cc=="20" && n.matches(Regex("201[0125][0-9]{8}")) -> n
            cc=="971" && n.matches(Regex("05[024568][0-9]{7}")) -> "971"+n.drop(1)
            cc=="971" && n.matches(Regex("5[024568][0-9]{7}")) -> "971$n"
            cc=="971" && n.matches(Regex("9715[024568][0-9]{7}")) -> n
            cc!="20" && cc!="971" && n.matches(Regex("0[1-9][0-9]{6,12}")) -> cc+n.drop(1)
            cc!="20" && cc!="971" && n.startsWith(cc) && n.length in (cc.length+7)..(cc.length+12) -> n
            else -> null
        }?.takeIf{it.matches(Regex("[1-9][0-9]{7,14}"))}
    }
    fun people(name:String,list:List<Person>):List<Person>{
        val n=Spoken.normalized(name)
        if(n.isBlank())return emptyList()
        return list.filter{Spoken.normalized(it.name).let{label->label==n || label.startsWith("$n ")}}
            .filter{number(it.number)!=null}.distinctBy{international(it.number)?:number(it.number)}
    }
    fun date(day:String,today:LocalDate):LocalDate?=when(day){
        "بكره","بكرة","غدا","tomorrow" -> today.plusDays(1)
        "النهارده","النهاردة","today" -> today
        else -> runCatching{LocalDate.parse(day)}.getOrNull()
    }
    fun event(day:String,time:String,zone:ZoneId,now:Instant):ZonedDateTime?=runCatching{
        val local=LocalDateTime.of(LocalDate.parse(day),LocalTime.parse(time.padStart(5,'0')))
        val offset=zone.rules.getValidOffsets(local).single()
        ZonedDateTime.ofStrict(local,offset,zone).takeIf{it.toInstant()>now}
    }.getOrNull()
}

class Ticket(val spec:ActionSpec,now:Long,editing:Boolean=false){
    var expires=if(editing && spec.op==Operation.CHAT) Long.MAX_VALUE else now+30000
        private set
    fun review(now:Long){if(expires==Long.MAX_VALUE)expires=now+30000}
    private var consumed=false
    @Synchronized fun take(now:Long):Boolean {
        if(consumed || now>=expires)return false
        consumed=true
        return true
    }
}
