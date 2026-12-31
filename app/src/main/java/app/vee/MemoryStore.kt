package app.vee

import android.content.Context
import java.time.LocalDate

private const val memoryKey="veeMemory1"
fun Context.book()=MemoryBook.decode(prefs.getString(memoryKey,null))
fun Context.changeBook(transform:(MemoryBook)->MemoryBook):MemoryBook {
    val next=transform(book())
    prefs.edit().putString(memoryKey,next.encode()).apply()
    return next
}

fun Context.openedFromVee(pkg:String){
    if(book().canLearn(pkg))changeBook {it.opened(pkg,currentStyle().name,LocalDate.now().toEpochDay())}
}

fun Context.rememberChoice(before:ActionSpec,after:ActionSpec){
    val pkg=after.app
    if(!book().canLearn(pkg) || after.op !in setOf(Operation.APP,Operation.CHAT,Operation.RIDE))return
    val scope=currentStyle().name
    val origin=if(before.app.isNotEmpty() && before.app!=pkg)Origin.CHANGE else Origin.PICK
    changeBook {old->
        val b=old.opened(pkg,scope,LocalDate.now().toEpochDay())
        when {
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
        else -> directory().filter{Spoken.normalized(it.label)==instruction.groupValues[2]}.singleOrNull()?.pkg
    } ?: return say("اختار التطبيق بالاسم من إعدادات الذاكرة")
    if(!book().canLearn(pkg))return say("التطبيق مستبعد من التعلّم")
    if(name=="واتس الشغل" && Messenger.entries.none {it.pkg==pkg})return say("اختار نسخة واتساب من الذاكرة")
    val preferred=currentStyle().name
    val scope=if(book().items.any{it.type==MemoryType.ALIAS && it.key==name && it.scope==preferred})preferred else "*"
    val previous=book().resolve(name,scope)
    changeBook{it.alias(name,pkg,if(previous==null)Origin.USER else Origin.CHANGE,scope)}
    return say(if(previous==null)"حفظت الاسم في ذاكرة Vee" else "عدّلت الاسم في ذاكرة Vee")
}

fun Context.decideLocal(engine:Understanding,input:String,time:Long):Decision {
    if(MemoryWords.handles(input,book())){
        engine.clear()
        return memoryCommand(input) ?: Decision.Say("راجع إعدادات الذاكرة")
    }
    return engine.interpret(input,time)
}
