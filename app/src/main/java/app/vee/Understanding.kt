package app.vee

enum class Privacy { PUBLIC, PERSONAL, PROTECTED }
enum class Skill(val target:String,val slot:String="",val privacy:Privacy=Privacy.PERSONAL) {
    TIME("Vee",privacy=Privacy.PUBLIC), HELLO("Vee",privacy=Privacy.PUBLIC),
    NOTE("Vee","أحفظ إيه؟"), MAP("الخرائط","تحب تروح فين؟"),
    OPEN("التطبيقات","أفتح أنهي تطبيق؟"), ALARM("الساعة","الساعة كام؟")
}
data class Task(val skill:Skill,val value:String="",val packages:List<String> = emptyList(),val timeAnswer:String=""){
    val missing get()=skill.slot.takeIf { value.isBlank() && it.isNotEmpty() }
    val confirmation get()=skill==Skill.ALARM
}
sealed interface Decision {
    data class Prepare(val spec:ActionSpec):Decision
    data class Run(val task:Task):Decision
    data class Say(val message:String,val waiting:Boolean=false,val unknown:Boolean=false):Decision
}

/** Only one draft per input session. A confirmation consumes it before dispatch. */
class Understanding {
    private var draft:Task?=null
    private var until=0L
    private var dayPart=""
    fun clear(){draft=null;until=0;dayPart=""}
    fun expire(now:Long):Boolean {
        if(draft==null || now<until)return false
        clear()
        return true
    }
    private val correction=Regex("""(?:^|\s)(?:لا |no )?(?:خليها|خليه|قصدي|اقصد|make it|change it to|actually|i meant) +""")
    private val alarm=Regex("""^(?:(?:اعملي|اعمل|اضبطيلي|اضبطلي|اضبطي|اضبط|ضبطلي|ضبطي|ضبط|ظبطلي|ظبطي|ظبط|سجلي|سجل|set(?: an| a)?) )?(?:منبه|alarm|فكريني|فكرني|صحيني|remind me|wake me up)(?: |$)""")
    private val commands=listOf(
        Skill.NOTE to Regex("""^(?:(?:اكتبي|سجلي|احفظي|take a|save a) +)?(?:ملاحظ[هة]|note)(?:[:، ]+|$)"""),
        Skill.OPEN to Regex("""^(?:افتحيلي|افتحلي|افتحي|افتح|open|launch)(?: +|$)"""),
        Skill.MAP to Regex("""^(?:وديني|خريط[هة]|maps?|navigate to|directions to)(?: +|$)""")
    )
    private val period=Regex("""(?:^|\s|(?<=\d))(am|pm|الصبح|صباحا|صباح|ص|بليل|بالليل|مساء|مساءا|م)$""")
    internal fun hour(input:String):String? {
        val line=input.replace(Regex("^(?:(?:علي|for|at|الساع[هة]) +)+"),"")
            .replace(Regex("""(\d)(am|pm)$"""),"$1 $2")
            .replace(Regex("""(?: ونص| و نص| and a half)(?= |$)""")," 30")
            .replace(Regex(""" وربع(?= |$)""")," 15")
            .replace(Regex("""(?:احد|إحد) عشر"""),"11")
            .replace(Regex("""(?:اثنا|إثنا) عشر"""),"12")
        val words="zero one two three four five six seven eight nine ten eleven twelve".split(" ")
        return Spoken.alarm(line.split(" ").joinToString(" "){
            when(it){
                "am" -> "ص"
                "pm" -> "م"
                "واحد","واحدة","واحده" -> "1"
                "اتنين","اثنين","تنين" -> "2"
                "تلاتة","تلاته","ثلاثة","ثلاثه" -> "3"
                "اربعة","اربعه","أربعة","أربعه" -> "4"
                "خمسة","خمسه" -> "5"
                "ستة","سته" -> "6"
                "سبعة","سبعه" -> "7"
                "تمانية","تمانيه","ثمانية","ثمانيه" -> "8"
                "تسعة","تسعه" -> "9"
                "عشرة","عشره" -> "10"
                "حداشر","احداشر" -> "11"
                "اتناشر","اثناشر" -> "12"
                else -> words.indexOf(it).takeIf { n->n>=0 }?.toString() ?: it
            }
        })?.removePrefix("منبه ")
    }
    fun interpret(input:String,now:Long):Decision {
        val expired=expire(now)
        val raw=input.trim().trimEnd('؟','?','!','.')
        val n=Spoken.normalized(raw)
        val old=draft
        if(Spoken.stop(n) || n in setOf("لا","لا شكرا","بلاش","no","never mind")){
            clear()
            return Decision.Say("تمام، لغيت الطلب")
        }
        if(n in setOf("ايوه","ايوا","اه","تمام","اكد","اكدي","نعم","yes","confirm","ok")){
            clear()
            return if(old!=null && old.confirmation && old.missing==null) Decision.Run(old)
            else Decision.Say(if(expired)"انتهت المهلة واتلغى الطلب" else "مفيش طلب جاهز للتأكيد")
        }
        Actions.parse(input)?.let { clear();return Decision.Prepare(it) }
        var nextPart=""
        val task=when {
            Spoken.safeLocked(n) || n in setOf("what time is it","what's the time") -> Task(Skill.TIME)
            n in setOf("ازيك","ايه الدنيا","عامله ايه","عاملة ايه","اهلا","صباح الخير","مساء الخير","hello","hi") -> Task(Skill.HELLO)
            else -> {
                val line=raw.replace(Regex("[أإآ]"),"ا").replace("ى","ي").lowercase()
                val command=commands.firstNotNullOfOrNull { (skill,rx)->
                    rx.find(line)?.let { Task(skill,input.trim().drop(it.value.length).trim()) }
                }
                val prefix=alarm.find(n)
                val timeOnly=Regex("""^الساع[هة] .+""").matches(n) && old==null && (hour(n)!=null || correction.containsMatchIn(n))
                when {
                    command!=null -> command
                    prefix!=null || old?.skill==Skill.ALARM || timeOnly -> {
                        val body=n.drop(prefix?.value?.length ?: 0)
                        val last=correction.findAll(body).lastOrNull()
                        val replacement=body.drop(last?.range?.last?.plus(1) ?: 0)
                        val original=body.take(last?.range?.first ?: 0).trim()
                        val inherited=period.find(original)?.groupValues?.get(1)
                            ?: if(prefix==null)dayPart else ""
                        val explicit=period.find(replacement)?.groupValues?.get(1)
                        val previous=old?.value?.takeIf{old.skill==Skill.ALARM && it.isNotEmpty()}
                        val base=if(previous!=null && explicit==replacement && prefix==null){
                            val hr=previous.substringBefore(":").toInt()%12
                            hour((if(hr==0)12 else hr).toString()+" "+previous.substringAfter(":")+" "+explicit)
                        }else hour(replacement)
                        nextPart=explicit ?: if(base?.substringBefore(":")?.toIntOrNull() in 1..12)inherited else ""
                        val value=if(explicit==null && nextPart.isNotEmpty())hour("$replacement $nextPart") else base
                        Task(Skill.ALARM,value.orEmpty())
                    }
                    old!=null && old.missing!=null -> old.copy(value=input.trim())
                    else -> { clear();return Decision.Say("تقصد أعمل إيه على الموبايل؟ قول «افتح الكاميرا» أو «ابعت لأحمد على واتساب قوله أنا وصلت».",unknown=true) }
                }
            }
        }
        clear()
        if(task.missing==null && !task.confirmation)return Decision.Run(task)
        dayPart=nextPart
        draft=task
        until=now+30000
        val periodLabel=if(task.value.substringBefore(":").toIntOrNull() in 0..11)"صباحًا" else "مساءً"
        return Decision.Say(task.missing ?: "أفتح المنبّه على "+task.value+" "+periodLabel+"؟ قول أيوه، أو حدّد الصبح أو بالليل.",true)
    }
}
