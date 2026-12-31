package app.vee

enum class ChatMode(val label:String){ SMART("ذكي"), OPEN("مفتوح"), ONE("أمر واحد") }
enum class Turn { IDLE, LISTEN, DECODING, SPEAKING, FOLLOW, WAIT }

/** Single owner on the service main thread. Tokens discard late results after cancel/timeout. */
class Conversation {
    var turn=Turn.IDLE
        private set
    var mode=ChatMode.SMART
        private set
    var generation=0
        private set
    var deadline=Long.MAX_VALUE
        private set
    var clarification=false
        private set
    val active get()=turn!=Turn.IDLE
    private fun enter(state:Turn,until:Long=Long.MAX_VALUE):Int {
        turn=state
        deadline=until
        return ++generation
    }
    fun begin(choice:ChatMode,time:Long):Int {
        mode=choice
        clarification=false
        return enter(Turn.LISTEN,if(choice==ChatMode.OPEN) Long.MAX_VALUE else time+10000)
    }
    fun decode()=enter(Turn.DECODING)
    fun answer(needsMore:Boolean):Int {
        clarification=needsMore
        return enter(Turn.SPEAKING)
    }
    fun finishReply(time:Long,token:Int) {
        if(token!=generation || turn!=Turn.SPEAKING) return
        when {
            clarification -> enter(Turn.WAIT,time+30000)
            mode==ChatMode.ONE -> cancel()
            mode==ChatMode.OPEN -> enter(Turn.FOLLOW)
            else -> enter(Turn.FOLLOW,time+10000)
        }
    }
    fun interrupt(time:Long){
        if(turn==Turn.SPEAKING || turn==Turn.DECODING){
            if(clarification) enter(Turn.WAIT,time+30000)
            else enter(Turn.LISTEN,if(mode==ChatMode.OPEN) Long.MAX_VALUE else time+10000)
        }
    }
    fun expire(time:Long):Boolean {
        if(!active || time<deadline) return false
        cancel()
        return true
    }
    fun cancel(){ clarification=false; enter(Turn.IDLE) }
}

object Spoken {
    private val clean=Regex("[،؟!.,:؛…]+")
    private val marks=Regex("[ًٌٍَُِّْـ]+")
    fun normalized(text:String)=clean.replace(marks.replace(text,"")," ").replace(Regex("[إأآ]"),"ا").lowercase()
        .replace("ى","ي").trim().replace(Regex("\\s+")," ")
    private val prefix=Regex("^(?:(?:بقولك(?: ايه?)?|ايه?(?: الدنيا)?) )?(?:يا|ي|هاي|هي|hey) ?(?:ڤي+|في+|vee|v)(?: |$)",RegexOption.IGNORE_CASE)
    fun addressed(text:String)=prefix.containsMatchIn(normalized(text))
    fun commandText(text:String):String {
        val words=Regex("""[^،؟!.,:؛…\s]+""").findAll(text).toList()
        val match=prefix.find(normalized(text)) ?: return text.trim()
        val count=match.value.trim().split(" ").size
        return words.getOrNull(count)?.let{text.substring(it.range.first).trim()} ?: ""
    }
    fun afterCall(text:String):String {
        val line=clean.replace(marks.replace(text,"")," ").replace(Regex("\\s+")," ").trim()
        val m=prefix.find(normalized(line)) ?: return line
        return line.drop(m.value.length).trim()
    }
    fun stop(text:String)=normalized(text) in setOf("خلاص","خلاص يا في","خلاص يا ڤي","خلاص يا vee","انهي المحادثة","انهي المحادثه","الغاء","الغي","stop","cancel")
    fun pause(text:String)=normalized(text) in setOf("استني","استني يا في","استني يا ڤي","لحظة","لحظه","انتظري")
    fun mode(text:String)=when(normalized(text)){
        "محادثة مفتوحة","محادثه مفتوحه","افتحي محادثة مفتوحة","افتحي محادثه مفتوحه" -> ChatMode.OPEN
        "الوضع الذكي","وضع ذكي" -> ChatMode.SMART
        "امر واحد","وضع امر واحد" -> ChatMode.ONE
        else -> null
    }
    fun alarm(text:String):String? {
        val clean=normalized(text).removePrefix("الساعة ").removePrefix("الساعه ")
        val hourWords=listOf("صفر","واحدة","اتنين","تلاتة","اربعة","خمسة","ستة","سبعة","تمانية","تسعة","عشرة","حداشر","اتناشر")
        val parts=clean.split(" ")
        val am=parts.last() in setOf("الصبح","صباحا","صباح","ص")
        val pm=parts.last() in setOf("بليل","بالليل","مساء","مساءا","م")
        val numbers=if(am || pm) parts.dropLast(1) else parts
        if(numbers.size !in 1..2) return null
        val word=numbers[0].removeSuffix("ه")
        val h=numbers[0].toIntOrNull() ?: hourWords.indexOfFirst { it.removeSuffix("ة")==word.removeSuffix("ة") }
        val min=if(numbers.size==2)numbers[1].toIntOrNull() ?: return null else 0
        if(h !in 0..23 || min !in 0..59 || (am || pm) && h !in 1..12)return null
        val adjusted=if(pm) h%12+12 else if(am)h%12 else h
        return "منبه "+adjusted+":"+min.toString().padStart(2,'0')
    }
    fun safeLocked(text:String)=normalized(text) in setOf("الساعة كام","الساعه كام","الوقت","كام الساعة","كام الساعه","time")
}

/** Fixed-length rolling audio, never written to disk. */
class Samples(private val length:Int=16000*12){
    private val data=ShortArray(length)
    var size=0
        private set
    private var cursor=0
    fun add(samples:ShortArray,n:Int){
        for(i in 0 until n){
            data[cursor]=samples[i]
            cursor=(cursor+1)%length
        }
        size=minOf(size+n,length)
    }
    fun take(last:Int=size):ShortArray{
        val total=minOf(last,size)
        val start=(length+cursor-total)%length
        return ShortArray(total){data[(start+it)%length]}
    }
    fun clear(){ data.fill(0);size=0;cursor=0 }
}
