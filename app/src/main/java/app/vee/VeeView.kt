package app.vee

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

/**
 * Vee in 2D: drawn with Android's Canvas by [VeeArt] from the rig's poses, in a plain View.
 * Same calls as before: recolor() and show(mood); the studio adds express(), play(), hop(), front() and orbit.
 * It draws at most 30 frames a second, 10 while she only rests, and none when she is off screen.
 * With [settleOnIdle] a resting Vee stops drawing once she has settled, until something changes.
 */
class VeeView(context:Context,private val settleOnIdle:Boolean=false):View(context) {
    private val director=VeeDirector()
    private val art=VeeArt()
    private var accent=VeeColor.ACCENT
    private var resting=false
    private var inViewport=true
    private var settled=false
    private var idleSince=0L
    private var tiltX=0f
    private var tiltY=0f
    private var sx=0f
    private var sy=0f

    /** Studio mode: drag to turn her around, pinch to zoom, double tap to face her again. */
    var orbit=false
        set(value){ if(field && !value) front(); val was=field; field=value; if(was!=value){ sensorsFor(shown()); wake() } }
    private var yaw=0f
    private var pitch=0f
    private var zoom=1f
    private var lookX=0f
    private var lookY=0f

    private val lookListener={ wake(); sensorsFor(shown()) }
    /** Tilt to move her a little; shake to wake her (or make her dizzy if she is awake). */
    private val motion=VeeMotion(context){ play(if(director.sleepy) "WakeUp" else "Dizzy") }

    init {
        contentDescription="Vee"
        VeeLook.load(context)
    }

    private fun shown()=isAttachedToWindow && windowVisibility==VISIBLE && inViewport
    private fun sensorsFor(on:Boolean){ if(on) motion.start(VeeLook.tilt && !orbit) else motion.stop() }
    private fun wake(){ settled=false; idleSince=0L; if(shown()) schedule(0L) }
    // One chain of frames at a time: every new request replaces the pending one.
    private val tick=Runnable { invalidate() }
    private fun schedule(delay:Long){
        removeCallbacks(tick); removeCallbacks(check)
        if(delay<=0L) postOnAnimation(tick) else postDelayed(tick,delay)
    }

    fun setInViewport(visible:Boolean){
        if(inViewport==visible) return
        inViewport=visible
        sensorsFor(shown())
        wake()
    }
    fun recolor(color:Int){ if(accent!=color){ accent=color; wake() } }
    fun show(mood:Mood){
        val next=mood==Mood.Idle
        if(resting!=next) wake()
        resting=next
        director.act(mood,SystemClock.uptimeMillis())
        if(contentDescription!=mood.title) contentDescription=mood.title
        wake()
    }
    fun express(id:String){ director.express(id,SystemClock.uptimeMillis()); wake() }
    fun play(id:String){ director.play(id,SystemClock.uptimeMillis()); wake() }
    fun hop(){ director.hop(SystemClock.uptimeMillis()); wake() }
    fun front(){ yaw=0f; pitch=0f; zoom=1f; wake() }
    /** Wear a ready look: the studio shows its face until another expression is picked. */
    fun lookFace(pose:VeePose.()->Unit){ director.express("Idle",SystemClock.uptimeMillis(),pose); hop() }

    override fun onAttachedToWindow(){ super.onAttachedToWindow(); VeeLook.listen(lookListener); sensorsFor(shown()); wake() }
    override fun onDetachedFromWindow(){ VeeLook.unlisten(lookListener); motion.stop(); removeCallbacks(tick); removeCallbacks(check); super.onDetachedFromWindow() }
    override fun onWindowVisibilityChanged(v:Int){ super.onWindowVisibilityChanged(v); sensorsFor(shown()); wake() }

    override fun onDraw(canvas:Canvas){
        val now=SystemClock.uptimeMillis()
        val p=director.pose(now)
        // eyes follow the finger in the studio when no gesture is playing
        sx+=(lookX-sx)*.08f; sy+=(lookY-sy)*.08f
        if(!director.animating){ p.lookX+=sx*.6f; p.lookY+=sy*.4f }
        // studio: drag turns her around (the rig's spin), up and down tips her look
        if(orbit && abs(yaw)>.01f){ val t=(yaw/(2*PI.toFloat()))%1f; p.spin=if(t<0) t+1 else t }
        if(orbit) p.lookY=clamp(p.lookY+pitch,-1f,1f)
        p.weatherAt(VeeLook.weather.ifEmpty { null },now/1000f,accent)
        if(director.listening) p.voice(VeeSignals.voice(now))
        // gyro parallax: she drifts with the tilt and the rings turn the other way
        tiltX=motion.tx; tiltY=motion.ty
        p.x+=tiltX*24; p.y+=tiltY*16; p.ringTilt-=tiltX*8

        canvas.save()
        VeeArt.frame(canvas,width.toFloat(),height.toFloat(),VeeArt.FULL,zoom)
        art.draw(canvas,p,accent,VeeLook.worn,VeeLook.ear,now/1000f)
        canvas.restore()
        settled=resting && p.openL>.8f && p.openR>.8f && !p.fx.particles
        next(now)
    }

    /** Ask for the next frame: 30 fps while she moves, 10 while she rests, none once a resting Vee has settled. */
    private fun next(now:Long){
        if(!shown()){ removeCallbacks(tick); removeCallbacks(check); return }
        val busy=orbit || director.animating || director.listening || !resting
        if(settleOnIdle && !busy && VeeLook.weather.isEmpty()){
            if(idleSince==0L) idleSince=now
            if(now-idleSince>1800L && settled){
                // keep the last open-eyed frame; look for a tilt or a new gesture a few times a second
                removeCallbacks(tick); removeCallbacks(check); postDelayed(check,150L); return
            }
        } else idleSince=0L
        schedule(if(busy) 33L else 100L)
    }
    private val check:Runnable=object:Runnable {
        override fun run(){
            if(!shown()) return
            if(abs(motion.tx-tiltX)+abs(motion.ty-tiltY)>.04f || director.animating) wake() else postDelayed(this,150L)
        }
    }

    // ------------------------------------------------------------------ touch (studio only)
    private var lastX=0f; private var lastY=0f; private var lastTap=0L; private var pinch=0f
    override fun onTouchEvent(e:MotionEvent):Boolean {
        if(!orbit) return false
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN -> {
                lastX=e.x; lastY=e.y
                if(e.eventTime-lastTap<300) front()
                lastTap=e.eventTime
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_POINTER_DOWN -> if(e.pointerCount==2) pinch=span(e)
            MotionEvent.ACTION_MOVE -> {
                if(e.pointerCount>=2){
                    val s=span(e); if(pinch>0 && s>0) zoom=(zoom*s/pinch).coerceIn(.6f,1.6f); pinch=s
                } else {
                    val d=resources.displayMetrics.density
                    yaw-=(e.x-lastX)/(90*d); pitch=(pitch+(e.y-lastY)/(240*d)).coerceIn(-.6f,.6f)
                    lastX=e.x; lastY=e.y
                }
                lookX=(e.x/width-.5f)*2; lookY=(e.y/height-.5f)*2
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> { lookX=0f; lookY=0f; pinch=0f }
        }
        wake()
        return true
    }
    private fun span(e:MotionEvent)=hypot(e.getX(0)-e.getX(1),e.getY(0)-e.getY(1))
}
