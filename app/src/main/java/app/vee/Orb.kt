package app.vee

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import kotlin.math.*

/**
 * The floating orb, now the 3D Vee. Bubble drives it with the same properties as the old 2D cutout
 * (closed, wink, gaze, tilt, compact, shift, tab, pulse, spark) and calls invalidate() each step.
 * Vee is drawn only when one of them changes, so a tucked or idle orb costs nothing.
 * The window must be hardware accelerated for the TextureView (Bubble sets the flag).
 */
class Orb(context:Context,val side:Int):FrameLayout(context),TextureView.SurfaceTextureListener {
    private val texture=TextureView(context).apply { isOpaque=false }
    private val glow=Paint(Paint.ANTI_ALIAS_FLAG)
    private val overlay=object:View(context){ override fun onDraw(canvas:Canvas){ drawOverlay(canvas) } }
    private var loop:VeeLoop?=null
    private var ready=false
    @Volatile private var lookChanged=true
    private val cam=VeeCamera().apply { distance=5.2f; targetY=0f; shadow=false }
    private val lookListener:()->Unit={ lookChanged=true; loop?.request() }
    private val director=VeeDirector()
    /** Play one of the rig's gestures on the orb (Bubble uses Dizzy after a long fling). */
    fun play(id:String){ director.play(id,SystemClock.uptimeMillis()); loop?.request() }

    /** True while Vee is called and fills the middle of the screen (no background, only her). */
    var summoned=false
        private set
    private var summonSide=0
    private var summonRes=0

    /**
     * Switch to the big, summoned Vee. The GL buffer is a bit smaller than the screen square and the
     * compositor scales it up, so growing and shrinking are only view transforms: no extra GL frames.
     * Until [summonFrame] is called she keeps the dot's size at the window's corner.
     */
    fun grow(big:Int){
        summonSide=big
        summonRes=Summon.render(big,side)
        summoned=true
        texture.layoutParams=LayoutParams(summonRes,summonRes)
        texture.pivotX=0f; texture.pivotY=0f
        texture.translationX=0f; texture.translationY=0f
        val k=side.toFloat()/summonRes
        texture.scaleX=k; texture.scaleY=k
        texture.alpha=1f
        loop?.minimumFrameMs=50L // 20 fps at most while big: cooler and lighter on the battery
        lookChanged=true
        overlay.invalidate()
        loop?.request()
    }

    /** [scale] 1 = the full summoned square. [tx] and [ty] place her top-left corner inside the window. */
    fun summonFrame(scale:Float,tx:Float,ty:Float){
        if(!summoned) return
        val k=summonSide.toFloat()/summonRes*scale
        texture.scaleX=k; texture.scaleY=k
        texture.translationX=tx; texture.translationY=ty
    }

    /** Back to the dot. Call after the window is the dot's size again. */
    fun shrinkBack(){
        if(!summoned) return
        summoned=false
        texture.layoutParams=LayoutParams(side,side)
        texture.pivotX=side/2f; texture.pivotY=side/2f
        texture.scaleX=1f; texture.scaleY=1f
        texture.translationX=shift; texture.translationY=shiftY
        loop?.minimumFrameMs=33L
        overlay.invalidate()
        invalidate()
    }

    var tint=context.accent
        set(value){ field=value; lookChanged=true; invalidate() }
    var shift=0f
        set(value){ field=value; if(!summoned) texture.translationX=value }
    var shiftY=0f
        set(value){field=value;if(!summoned) texture.translationY=value}
    var closed=0f
    var tilt=0f
    var tab=0f
    var pulse=0f
    var compact=1f
    var onRight=true
    var gazeX=0f
    var gazeY=0f
    var wink=0f
    var spark=0f
    private val bolt=Path().apply {
        moveTo(.82f*side,.61f*side); lineTo(.73f*side,.75f*side); lineTo(.80f*side,.75f*side)
        lineTo(.77f*side,.85f*side); lineTo(.88f*side,.70f*side); lineTo(.81f*side,.70f*side); close()
    }

    init {
        contentDescription="فتح Vee"
        addView(texture,LayoutParams(side,side))
        addView(overlay,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT))
        texture.surfaceTextureListener=this
        VeeLook.load(context)
        ready=true
    }

    /** Bubble calls this after every change: redraw the 3D Vee and the glow layer. */
    fun translateOnly(){
        // TextureView moves its existing buffer. Refresh only the 2D overlay.
        overlay.invalidate()
    }
    override fun invalidate(){
        super.invalidate()
        if(!ready) return // called by View's own constructor, before these fields exist
        overlay.invalidate()
        val hidden=tab>=1f && !director.animating
        texture.alpha=if(summoned) 1f else if(tab>=1f) 0f else 1f-.32f*closed
        loop?.let {
            val shouldShow=windowVisibility==VISIBLE && !hidden
            if(it.visible!=shouldShow) it.visible=shouldShow
            if(!hidden) it.request()
        }
    }

    override fun onAttachedToWindow(){ super.onAttachedToWindow(); VeeLook.listen(lookListener) }
    override fun onDetachedFromWindow(){ VeeLook.unlisten(lookListener); super.onDetachedFromWindow() }
    override fun onWindowVisibilityChanged(v:Int){
        super.onWindowVisibilityChanged(v)
        loop?.visible=v==VISIBLE && (tab<1f || director.animating)
    }

    override fun onSurfaceTextureAvailable(s:SurfaceTexture,w:Int,h:Int){
        lookChanged=true
        loop=VeeLoop(context,s,w,h,frameMs=33,samples=0,onDemand=true){ scene,vw,vh,now ->
            if(lookChanged){ lookChanged=false; scene.look(tint,VeeLook.ear) }
            cam.w=vw; cam.h=vh
            val p=if(director.animating) director.pose(now).also { it.sx*=compact; it.sy*=compact } else pose(now)
            p.weatherAt(VeeLook.weather.ifEmpty { null },now/1000f,tint)
            scene.draw(p,tint,VeeLook.worn,cam,now/1000f)
            if(director.animating) loop?.request() // keep drawing while a gesture plays
        }.also { it.visible=windowVisibility==VISIBLE && (tab<1f || director.animating); it.start() }
    }
    override fun onSurfaceTextureSizeChanged(s:SurfaceTexture,w:Int,h:Int){ loop?.resize(w,h) }
    override fun onSurfaceTextureDestroyed(s:SurfaceTexture):Boolean {
        val renderer=loop ?: return true
        loop=null
        renderer.detach(s)
        return false
    }
    override fun onSurfaceTextureUpdated(s:SurfaceTexture){}

    /** The orb's properties as a rig pose. Bubble owns the blink, so there is no idle blink here. */
    private fun pose(now:Long)=VeePose().apply {
        val sec=(now%3_600_000L)/1000f
        val shut=max(closed,wink)
        openL=max(.08f,1f-shut); openR=max(.08f,1f-closed)
        if(closed>.7f) eye="closed"
        if(closed>.7f) mouth="small"
        screenDim=.4f*closed
        lookX=gazeX*.6f; lookY=gazeY*.45f
        this.tilt=this@Orb.tilt
        sx=compact; sy=compact
        ringPhase=sec/5; ringGlow=1f-.5f*closed
        if(tab<1f && closed<.7f)when(WakeService.phase){
            Turn.SPEAKING->{mouth="open";mouthOpen=.25f+.6f*abs(sin(sec*14));ringGlow=1.25f}
            Turn.DECODING->{lookY=-.45f;lookX=.35f;mouth="small";ringGlow=1f+.22f*sin(sec*6)}
            Turn.LISTEN,Turn.FOLLOW,Turn.WAIT->{this.tilt+=6f;mouth="small";ringGlow=1.2f}
            else->Unit
        }
        if(spark>0f){ ringColor=0xFF7CF5C8.toInt(); ringGlow=1f+.15f*spark }
    }

    /** The edge tab, the listening pulse and the charging badge, as before. */
    private fun drawOverlay(canvas:Canvas){
        if(summoned) return // the summoned Vee stays clean: no tab, pulse or badge around her
        val r=side*.5f
        val d=resources.displayMetrics.density
        if(tab>0){
            val x=if(onRight) width-3*d else 3*d
            val c=if(Color.luminance(tint)<.05f) Color.rgb(158,137,255) else tint
            glow.color=c
            for(i in 4 downTo 1){
                glow.alpha=(tab*(if(i==1) 226 else 21)).toInt()
                val radius=d*(1.8f*i)
                canvas.drawRoundRect(x-radius,r-18*d,x+radius,r+18*d,radius,radius,glow)
            }
            glow.color=Color.WHITE
            glow.alpha=(tab*170).toInt()
            canvas.drawRoundRect(x-.5f*d,r-14*d,x+.5f*d,r+14*d,d,d,glow)
        }
        if(tab>=1f) return
        canvas.save()
        canvas.translate(shift,shiftY)
        canvas.rotate(tilt,r,r)
        canvas.scale(compact,compact,r,r)
        if(spark>0f){
            glow.color=Color.rgb(22,109,85); glow.alpha=(spark*246).toInt()
            canvas.drawCircle(.80f*side,.73f*side,.137f*side,glow)
            glow.color=Color.WHITE; glow.alpha=(spark*255).toInt()
            canvas.drawPath(bolt,glow)
        }
        if(pulse>0f){
            val x=if(onRight) side*.095f else side*.905f
            glow.color=Color.WHITE; glow.alpha=(pulse*245).toInt()
            canvas.drawOval(x-d*1.7f,r-d*6,x+d*1.7f,r+d*6,glow)
            glow.alpha=(pulse*80).toInt()
            canvas.drawCircle(x,r,d*9,glow)
        }
        canvas.restore()
    }
}
