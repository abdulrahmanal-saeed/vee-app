package app.vee

import android.content.Context
import java.time.LocalDate

private const val memoryKey="veeMemory1"
// Hot path for accessibility events. The decoded book is immutable.
private val memoryCache=object{
    var raw:String?=null
    var value=MemoryBook()
}
fun Context.book():MemoryBook=synchronized(memoryCache){
    val raw=prefs.getString(memoryKey,null)
    if(raw!=memoryCache.raw){
        memoryCache.value=MemoryBook.decode(raw)
        memoryCache.raw=raw
    }
    memoryCache.value
}
fun Context.changeBook(transform:(MemoryBook)->MemoryBook):MemoryBook {
    val before=book()
    val next=transform(before)
    if(next==before)return before
    if(!next.enabled || next.items.isEmpty() || before.excluded!=next.excluded || next.items.size<before.items.size)
        IntentKnowledge.forgetVisit()
    prefs.edit().putString(memoryKey,next.encode()).apply()
    GuideStore.observe(this,next)
    return next
}

fun Context.openedFromVee(pkg:String){
    DeviceIndex.session.opened(pkg,android.os.SystemClock.elapsedRealtime())
    if(book().canLearn(pkg))changeBook {it.opened(pkg,currentStyle().name,LocalDate.now().toEpochDay())}
}

fun Context.rememberChoice(before:ActionSpec,after:ActionSpec){
    val pkg=after.app
    if(after.op==Operation.APP || after.op==Operation.CHAT) DeviceIndex.session.opened(pkg,android.os.SystemClock.elapsedRealtime())
    if(!book().canLearn(pkg) || after.op !in setOf(Operation.APP,Operation.CHAT,Operation.RIDE))return
    val scope=currentStyle().name
    val origin=if(before.app.isNotEmpty() && before.app!=pkg)Origin.CHANGE else Origin.PICK
    changeBook {old->
        val b=old.opened(pkg,scope,LocalDate.now().toEpochDay())
        when {
            after.op==Operation.APP && before.choices.isNotEmpty() && after.alias==before.target ->
                b.alias(after.alias,pkg,Origin.USER)
            before.alias.isNotEmpty() -> {
                val slot=if(b.items.any {it.type==MemoryType.ALIAS && it.key==before.alias && it.scope==scope})scope else "*"
                b.alias(before.alias,pkg,origin,slot)
            }
            after.op==Operation.APP -> b
            else -> b.prefer(after.op,scope,pkg,origin)
        }
    }
}

fun Context.withPreferences(s:ActionSpec)=book().prepare(s,currentStyle().name)

fun Context.memoryCommand(input:String):Decision.Say? {
    val n=Spoken.normalized(input)
    fun say(text:String)=Decision.Say(text)
    if(n in setOf("وقفي التعلم","وقفي التعلم التلقائي","وقف التعلم","pause learning")){
        changeBook{it.copy(enabled=false)}
        return say("وقفت التعلّم. تقدر تشغله من إعدادات الذاكرة")
    }
    val forget=Regex("""^(?:انسي|انس|forget) (.+)$""").matchEntire(n)
    if(forget!=null){
        val key=forget.groupValues[1]
        val rows=book().items.filter{it.type==MemoryType.ALIAS && it.key==key}
        if(rows.isEmpty())return say("مفيش اسم محفوظ كده. راجع الذاكرة من الإعدادات")
        if(rows.size>1)return say("الاسم محفوظ في أكتر من وضع. اختار اللي هتمسحه من الذاكرة")
        changeBook{it.forget(rows.single())}
        return say("نسيت الاسم البديل")
    }
    val instruction=MemoryWords.instruction(n)
    if(instruction==null){
        if(Regex("""^(افتكري|احفظي ان|اتعلمي ان|لما اقول|remember|امسحي الذاكرة)( |$)""").containsMatchIn(n))
            return say("لتعليم اسم تطبيق قول «افتكري واتس الشغل يعني واتساب بيزنس». إدارة الذاكرة في الإعدادات")
        return null
    }
    val name=instruction.groupValues[1].removePrefix("لا ").removePrefix("قصدي ").trim()
    if(!MemoryBook.validAlias(name) || !MemoryBook.safe(input))return say("اختار اسم تطبيق قصير من غير بيانات خاصة")
    if(!book().enabled)return say("التعلّم متوقف")
    val target=instruction.groupValues[2].removePrefix("ال")
    val pkg=when(target){
        "واتساب بيزنس","واتس بيزنس","whatsapp business" -> Messenger.BUSINESS.pkg
        "واتساب","واتس","واتساب عادي","واتساب العادي","whatsapp" -> Messenger.PERSONAL.pkg
        else -> (resolveApp(instruction.groupValues[2]) as? AppMatch.Exact)?.app?.pkg
    } ?: return say("اختار التطبيق بالاسم من إعدادات الذاكرة")
    if(directory().none{it.pkg==pkg})return say("التطبيق مش متثبت على الموبايل")
    if(!book().canLearn(pkg))return say("التطبيق مستبعد من التعلّم")
    if(name=="واتس الشغل" && Messenger.entries.none {it.pkg==pkg})return say("اختار نسخة واتساب من الذاكرة")
    val preferred=currentStyle().name
    val scope=if(book().items.any{it.type==MemoryType.ALIAS && it.key==name && it.scope==preferred})preferred else "*"
    val previous=book().resolve(name,scope)
    changeBook{it.alias(name,pkg,if(previous==null)Origin.USER else Origin.CHANGE,scope)}
    return say(if(previous==null)"حفظت الاسم في ذاكرة Vee" else "عدّلت الاسم في ذاكرة Vee")
}

// A generic WhatsApp request keeps the existing personal default when both editions exist.
// Explicit nicknames and Business requests still take priority.
fun Context.deviceMatch(name:String):AppMatch {
    val result=resolveApp(name)
    if(result is AppMatch.Ambiguous && result.candidates.map { it.pkg }.toSet()==Messenger.entries.map { it.pkg }.toSet()
        && Spoken.normalized(name) in setOf("واتساب","الواتساب","واتس","الواتس","واتس اب","الواتس اب","whatsapp","whats app"))
        return AppMatch.Exact(result.candidates.first { it.pkg==Messenger.PERSONAL.pkg })
    return result
}

fun Context.decideLocal(engine:Understanding,input:String,time:Long):Decision {
    val command=DeviceLanguage.clean(input)
    ClockContext.live.interpret(command,time)?.let {
        engine.clear()
        return it
    }
    if(MemoryWords.handles(command,book())){
        engine.clear()
        return memoryCommand(command) ?: Decision.Say("راجع إعدادات الذاكرة")
    }
    val session=DeviceIndex.session
    val recent=session.recent(time)?.takeIf { pkg ->
        pkg !in book().excluded && directory().any { it.pkg==pkg }
    }
    val role=AppKnowledge.purpose(command)
    val local=if(role!=null) AppKnowledge.choose(role,directory(),book(),currentStyle().name)
        else DeviceLanguage.parse(command,recent) { deviceMatch(it) }
    if(local!=null) engine.clear()
    val decision=local ?: engine.interpret(command,time)
    if(decision !is Decision.Prepare || decision.spec.op!=Operation.CHAT) session.clear()
    return decision
}
