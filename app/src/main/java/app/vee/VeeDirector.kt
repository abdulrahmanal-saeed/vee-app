package app.vee

import kotlin.math.*

/**
 * Decides Vee's pose for a moment in time: the held expression, a gesture playing over it (once or looped),
 * talking, the question mark, extra accessories and the little hop when she puts something on.
 * Pure Kotlin so the timing rules have unit tests. All times are SystemClock-style milliseconds.
 */
class VeeDirector {
    var expression="Idle"; private set
    var gesture:String?=null; private set
    private var gestureStart=0L
    private var loop=false
    private var talking=false
    private var question=false
    private var actStart=0L
    private var extra:List<String> = emptyList()
    private var hopStart=Long.MIN_VALUE
    private var mood:Mood?=null

    /** Follow one of the app's moods. Calling it again with the same mood changes nothing. */
    @Synchronized fun act(m:Mood,now:Long){
        if(mood==m) return
        mood=m; face=null
        val a=m.act
        expression=a.expression; talking=a.talking; question=a.question; extra=a.extra; actStart=now
        if(a.gesture!=null){ gesture=a.gesture; gestureStart=now; loop=a.loop }
        else if(loop || gesture==null){ gesture=null; loop=false }
    }
    /** Hold an expression (the studio's picker). Stops any gesture. */
    @Synchronized fun express(id:String,now:Long,face:(VeePose.()->Unit)?=null){
        mood=null; expression=id; gesture=null; loop=false; talking=false; question=false; extra=emptyList(); actStart=now; this.face=face
    }
    private var face:(VeePose.()->Unit)?=null
    /** Play a gesture once over the current expression. */
    @Synchronized fun play(id:String,now:Long){ gesture=id; gestureStart=now; loop=false }
    @Synchronized fun hop(now:Long){ hopStart=now }

    @Synchronized fun pose(now:Long):VeePose {
        val sec=(now%3_600_000L)/1000f
        var g=gesture
        var t=0f
        if(g!=null){
            t=(now-gestureStart).toFloat()/VeeRig.GESTURE_MS
            if(t>=1f){
                if(loop){ gestureStart+=((now-gestureStart)/VeeRig.GESTURE_MS)*VeeRig.GESTURE_MS; t=(now-gestureStart).toFloat()/VeeRig.GESTURE_MS }
                else { gesture=null; g=null }
            }
        }
        val p=if(g!=null) VeeRig.gestureAt(g,t) else VeeRig.held(expression,sec).also { if(expression=="Idle" && face==null) it.glance(sec); face?.invoke(it) }
        if(talking && g==null) p.talk(sec)
        if(question){ p.fx.question=(now-actStart)/1000f }
        if(extra.isNotEmpty()) p.acc=p.acc+extra
        val h=(now-hopStart)/600f
        if(hopStart!=Long.MIN_VALUE && h in 0f..1f){
            val hop=1-h
            p.y-=sin(hop*PI.toFloat())*35
            if(g==null && expression=="Idle"){ p.eye="happy"; p.mouth="grin" }
        }
        return p
    }
    val animating @Synchronized get()=gesture!=null
    val listening @Synchronized get()=mood==Mood.Listening
    val sleepy @Synchronized get()=mood==Mood.Sleepy || expression=="Sleepy"
}

/** The face-relevant part of a pose; the screen texture is redrawn only when this changes. */
internal data class FaceKey(val eye:String,val eyeR:String?,val openL:Int,val openR:Int,val eyeScale:Int,val eyeGap:Int,
    val lid:Int,val lidR:Int?,val eyeX:Int,val eyeY:Int,val mouth:String,val mouthOpen:Int,val mouthW:Int,val glow:Int,
    val dim:Int,val spin:Int,val battery:Int?,val batteryColor:Int?,val pulse:Int,val dots:Int?,val scan:Int?,val blush:Int?,
    val acc:List<String>,val accent:Int){
    companion object {
        private fun q(v:Float)=(v*50).roundToInt()
        fun of(p:VeePose,acc:List<String>,accent:Int)=FaceKey(p.eye,p.eyeR,q(p.openL),q(p.openR),q(p.eyeScale),q(p.eyeGap),
            q(p.lid),p.lidR?.let(::q),p.eyeX.roundToInt(),p.eyeY.roundToInt(),p.mouth,q(p.mouthOpen),q(p.mouthW),q(p.glow),
            q(p.screenDim),if(p.eye=="spiral") (p.eyeSpin/6).roundToInt() else 0,p.fx.battery?.let(::q),p.fx.batteryColor,
            if(p.fx.battery!=null) q(p.fx.batteryPulse%1f) else 0,p.fx.dots?.let(::q),p.fx.scan?.let(::q),p.fx.blush?.let(::q),acc,accent)
    }
}
