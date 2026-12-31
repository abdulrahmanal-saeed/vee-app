package app.vee

/** Monotonic timestamps only. No transcript, audio, package or contact data. */
class TurnTime(private val end:Long?,private val decode:Long){
    var recognized=0L
    var networkStart=0L
    var networkEnd=0L
    fun summary(now:Long,label:String):String=buildList{
        val base=end?.takeIf{it in 1..decode}
        if(base!=null)add("انتظار السكوت "+(decode-base))
        if(recognized>=decode)add("فهم الصوت "+(recognized-decode))
        if(networkEnd>=networkStart && networkStart>0)add("الخادم والشبكة "+(networkEnd-networkStart))
        add(label+" بعد "+(now-(base?:decode))+" ملّي ثانية "+if(base==null)"من بدء التعرّف" else "من آخر صوت")
    }.joinToString(" • ")
}
