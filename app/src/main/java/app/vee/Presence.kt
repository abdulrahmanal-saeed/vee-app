package app.vee

enum class Stage { ACTIVE, SLEEPY, TUCK, WAKE, PEEK, CHARGE, DRAG, SUMMON }

/** Charging is a one-shot arrival, never a permanent override of inactivity. */
class Presence {
    var docked=false
        private set
    var engaged=false
        private set
    var lastInteraction=0L
        private set
    fun interact(time:Long){
        lastInteraction=time
        docked=false
    }
    fun engage(value:Boolean,time:Long){
        if(engaged==value) return
        engaged=value
        interact(time)
    }
    fun power(plugged:Boolean,time:Long,busy:Boolean=false):Boolean{
        if(!plugged) docked=false
        if(engaged || busy) return false
        lastInteraction=time
        docked=plugged
        return true
    }
    fun resting(time:Long,hidden:Boolean=false):Stage {
        val age=time-lastInteraction
        return when {
            hidden -> Stage.TUCK
            engaged -> Stage.ACTIVE
            age>=45000L -> Stage.TUCK
            age>=15000L -> Stage.SLEEPY
            docked -> Stage.CHARGE
            else -> Stage.ACTIVE
        }
    }
}

enum class Style(val title:String,val motion:Float,val greeting:String,val ready:String){
    HOME("البيت",1f,"قول اللي عايزه وسيب الباقي عليّا","أنا هنا، قول اللي في بالك"),
    WORK("الشغل",.48f,"جاهزة لمهام الشغل","جاهزة، نبدأ بإيه؟"),
    NIGHT("بالليل",.27f,"معاك بهدوء","معاك، محتاج إيه؟"),
    FOCUS("تركيز",.12f,"ردود مكتوبة وحركة هادية","معاك")
}

fun resolveStyle(mode:String,hour:Int,weekday:Int,start:Int,end:Int,quiet:Boolean):Style {
    if(quiet) return Style.FOCUS
    Style.entries.find {it.name==mode}?.let {return it}
    if(hour>=22 || hour<7) return Style.NIGHT
    val workday=weekday in 1..5
    return if(workday && hour in start until end) Style.WORK else Style.HOME
}
