package app.vee

import android.content.Context
import android.graphics.*
import android.opengl.*
import android.os.SystemClock
import android.util.Log
import android.view.*
import android.widget.FrameLayout
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/**
 * Vee in 3D: assets/vee.glb drawn with OpenGL ES 2.0 on a TextureView (so Compose can clip, fade and layer it),
 * her face drawn live on the screen texture, and particles on a plain View above. No extra libraries.
 * Same calls as the old GIF Face: recolor() and show(mood). The studio page adds express(), play() and orbit.
 * The render thread runs at 30 fps only while the view is on screen, and stops when it leaves.
 */
class Vee3DView(context:Context,private val settleOnIdle:Boolean=false):FrameLayout(context),TextureView.SurfaceTextureListener {
    private val director=VeeDirector()
    @Volatile private var accent=VeeColor.ACCENT
    @Volatile internal var frame:FxFrame?=null
    private var loop:VeeLoop?=null
    private val texture=TextureView(context).apply { isOpaque=false }
    // Align the next render request to vsync. Avoid a second free-running clock for the home view.
    private var scheduled=false
    private var idleSince=0L
    private var tiltX=0f
    private var tiltY=0f
    @Volatile private var settledPose=false
    private fun wakeRenderer(){
        idleSince=0L
        settledPose=false
        resetFrame()
    }
    private var nextFrame=0L
    private val drawTick=object:Runnable {
        override fun run(){
            scheduled=false
            val renderer=loop ?: return
            if(!renderer.visible || !isAttachedToWindow)return
            val time=SystemClock.uptimeMillis()
            if(settleOnIdle && resting && !orbit && !director.animating && !lookChanged){
                if(idleSince==0L)idleSince=time
                val moving=abs(tiltX-motion.tx)+abs(tiltY-motion.ty)>.04f
                if(time-idleSince>1800L && settledPose && !moving){
                    // Keep the last open-eyed frame until a pose, tilt, or interaction changes.
                    scheduled=true
                    postDelayed(this,150L)
                    return
                }
                if(moving)idleSince=time
            }else idleSince=0L
            if(time+4>=nextFrame){
                tiltX=motion.tx; tiltY=motion.ty
                renderer.request()
                nextFrame=max(time, nextFrame.coerceAtMost(time+4))+renderer.minimumFrameMs
            }
            scheduleFrame()
        }
    }
    private fun scheduleFrame(){
        val renderer=loop ?: return
        if(scheduled || !renderer.visible || !isAttachedToWindow)return
        scheduled=true
        postOnAnimationDelayed(drawTick,(nextFrame-SystemClock.uptimeMillis()-14).coerceAtLeast(0))
    }
    private fun resetFrame(){
        removeCallbacks(drawTick)
        scheduled=false
        nextFrame=0L
        scheduleFrame()
    }
    private val fxLayer=object:View(context){
        override fun onDraw(canvas:Canvas){
            val f=frame ?: return
            if(!f.pose.fx.particles) return
            canvas.save(); canvas.translate(f.cx,f.cy); canvas.scale(f.k,f.k); canvas.translate(-500f,-500f)
            VeeFace.drawParticles(canvas,f.pose,accent)
            canvas.restore()
        }
    }
    /** Studio mode: drag to turn around her, pinch to zoom, double tap to face her again. */
    @Volatile var orbit=false
        set(value){ if(field && !value) front(); val was=field; field=value; if(was!=value) sensorsFor(windowVisibility==VISIBLE) }
    private val cam=VeeCamera()
    @Volatile private var lookX=0f
    @Volatile private var lookY=0f
    @Volatile private var lookChanged=true
    private var inViewport=true
    private val lookListener={ lookChanged=true; wakeRenderer(); sensorsFor(windowVisibility==VISIBLE && inViewport) }
    fun setInViewport(shown:Boolean){
        if(inViewport==shown)return
        inViewport=shown
        val active=shown && windowVisibility==VISIBLE
        loop?.visible=active
        resetFrame()
        sensorsFor(active)
    }
    /** Tilt to move her a little; shake to wake her (or make her dizzy if she is awake). */
    private val motion=VeeMotion(context){ play(if(director.sleepy) "WakeUp" else "Dizzy") }
    private fun sensorsFor(shown:Boolean){
        if(shown && loop!=null) motion.start(VeeLook.tilt && !orbit) else motion.stop()
    }

    init {
        contentDescription="Vee"
        addView(texture,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT))
        addView(fxLayer,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT))
        texture.surfaceTextureListener=this
        VeeLook.load(context)
    }

    fun recolor(color:Int){ if(accent!=color){ accent=color; lookChanged=true; wakeRenderer() } }
    @Volatile private var resting=false
    fun show(mood:Mood){
        val next=mood==Mood.Idle
        if(resting!=next)wakeRenderer()
        resting=next
        director.act(mood,SystemClock.uptimeMillis())
        if(contentDescription!=mood.title)contentDescription=mood.title
    }
    fun express(id:String){ director.express(id,SystemClock.uptimeMillis()) }
    fun play(id:String){ director.play(id,SystemClock.uptimeMillis()) }
    fun hop(){ director.hop(SystemClock.uptimeMillis()) }
    fun front(){ cam.yaw=0f; cam.pitch=VeeCamera.PITCH; cam.distance=VeeCamera.DISTANCE }

    override fun onAttachedToWindow(){ super.onAttachedToWindow(); VeeLook.listen(lookListener) }
    override fun onDetachedFromWindow(){ VeeLook.unlisten(lookListener); super.onDetachedFromWindow() }
    override fun onWindowVisibilityChanged(v:Int){ super.onWindowVisibilityChanged(v); loop?.visible=v==VISIBLE && inViewport; resetFrame(); sensorsFor(v==VISIBLE && inViewport) }

    override fun onSurfaceTextureAvailable(s:SurfaceTexture,w:Int,h:Int){
        var sx=0f; var sy=0f; var hadFx=false
        lookChanged=true
        loop=VeeLoop(context,s,w,h,frameMs=33,samples=0,onDemand=true,displayDriven=true){ scene,vw,vh,now ->
            val p=director.pose(now)
            loop?.minimumFrameMs=if(resting && !orbit && !director.animating && !director.listening)100L else 33L
            // eyes follow the finger in the studio when no gesture is playing
            sx+=(lookX-sx)*.08f; sy+=(lookY-sy)*.08f
            if(!director.animating){ p.lookX+=sx*.6f; p.lookY+=sy*.4f }
            p.weatherAt(VeeLook.weather.ifEmpty { null },now/1000f,accent)
            if(director.listening) p.voice(VeeSignals.voice(now))
            // gyro parallax: she drifts with the tilt and the rings turn the other way
            p.x+=motion.tx*24; p.y+=motion.ty*16; p.ringTilt-=motion.tx*8
            if(lookChanged){ lookChanged=false; scene.look(accent,VeeLook.ear) }
            cam.w=vw; cam.h=vh
            val f=scene.draw(p,accent,VeeLook.worn,cam,now/1000f)
            settledPose=resting && p.openL>.8f && p.openR>.8f && !p.fx.particles
            val fx=p.fx.particles
            if(fx || hadFx){ frame=FxFrame(p,f[0],f[1],f[2]); fxLayer.postInvalidateOnAnimation() }
            hadFx=fx
        }.also { it.visible=windowVisibility==VISIBLE && inViewport; it.start() }
        resetFrame()
        sensorsFor(windowVisibility==VISIBLE && inViewport)
    }
    override fun onSurfaceTextureSizeChanged(s:SurfaceTexture,w:Int,h:Int){ loop?.resize(w,h) }
    override fun onSurfaceTextureDestroyed(s:SurfaceTexture):Boolean {
        motion.stop()
        settledPose=false
        val renderer=loop ?: return true
        loop=null
        resetFrame()
        // EGL still owns this surface. Release it once the render thread exits, off the UI thread.
        renderer.detach(s)
        return false
    }
    override fun onSurfaceTextureUpdated(s:SurfaceTexture){}
    /** Wear a ready look: the studio shows its face until another expression is picked. */
    fun lookFace(pose:VeePose.()->Unit){ director.express("Idle",SystemClock.uptimeMillis(),pose); hop() }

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
                    val s=span(e); if(pinch>0 && s>0) cam.distance=(cam.distance*pinch/s).coerceIn(3.5f,11f); pinch=s
                } else {
                    val d=resources.displayMetrics.density
                    cam.yaw-=(e.x-lastX)/(90*d); cam.pitch=(cam.pitch+(e.y-lastY)/(120*d)).coerceIn(-.5f,1.1f)
                    lastX=e.x; lastY=e.y
                }
                lookX=(e.x/width-.5f)*2; lookY=(e.y/height-.5f)*2
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> { lookX=0f; lookY=0f; pinch=0f }
        }
        return true
    }
    private fun span(e:MotionEvent)=hypot(e.getX(0)-e.getX(1),e.getY(0)-e.getY(1))

    internal class FxFrame(val pose:VeePose,val cx:Float,val cy:Float,val k:Float)
}

/** Where the camera looks from and which part of the surface Vee is drawn into. */
internal class VeeCamera {
    companion object { const val PITCH=.0624f; const val DISTANCE=7.2f }
    @Volatile var yaw=0f
    @Volatile var pitch=PITCH
    @Volatile var distance=DISTANCE
    @Volatile var targetY=-.05f
    var x=0; var y=0; var w=1; var h=1
    var clear=true
    var shadow=true
}

/**
 * The render thread shared by every 3D Vee (in the app, the floating orb and the wallpaper).
 * It owns the EGL context, runs [frame] at most every frameMs, sleeps while not [visible],
 * and in onDemand mode draws only after [request].
 */
internal class VeeLoop(private val context:Context,private val window:Any,@Volatile private var w:Int,@Volatile private var h:Int,
                       private val frameMs:Long,private val samples:Int,private val onDemand:Boolean,private val displayDriven:Boolean=false,
                       private val frame:(scene:VeeScene,w:Int,h:Int,now:Long)->Unit):Thread("Vee3D"){
    @Volatile var minimumFrameMs=frameMs
    @Volatile private var running=true
    @Volatile private var dirty=true
    @Volatile var visible=true
        set(value){ synchronized(lock){ field=value; lock.notifyAll() } }
    private val lock=Object()
    fun resize(nw:Int,nh:Int){ w=nw; h=nh; request() }
    fun request(){ synchronized(lock){ dirty=true; lock.notifyAll() } }
    private fun wake(){ synchronized(lock){ lock.notifyAll() } }
    /** Stops the thread and waits for it, so the surface can be released safely. */
    fun detach(surface:SurfaceTexture) {
        stopRendering()
        Thread({
            join()
            surface.release()
        },"VeeSurfaceRelease").start()
    }
    private fun stopRendering(){ synchronized(lock){ running=false; lock.notifyAll() } }
    fun finish(){ stopRendering(); runCatching { join(1500) } }

    override fun run(){
        val egl=VeeEgl(window,samples)
        var scene:VeeScene?=null
        try {
            if(!egl.ok) return
            scene=VeeScene(context,when { onDemand && !displayDriven -> 256; min(w,h)<=720 -> 384; else -> 640 })
            while(running){
                var draw=false
                synchronized(lock){
                    if(!visible || (onDemand && !dirty)){
                        if(running) lock.wait()
                    } else {
                        dirty=false
                        draw=running
                    }
                }
                if(!draw) continue
                val start=SystemClock.uptimeMillis()
                frame(scene,w,h,start)
                egl.swap()
                // A new pose can wake an idle loop, but must not bypass the frame budget.
                if(displayDriven)continue
                val deadline=start+minimumFrameMs
                synchronized(lock){
                    while(running && visible){
                        val remaining=deadline-SystemClock.uptimeMillis()
                        if(remaining<=0)break
                        lock.wait(remaining)
                    }
                }
            }
        } catch(e:InterruptedException){
        } catch(e:Throwable){
            Log.e("Vee3D","3D Vee stopped",e)
        } finally {
            runCatching { scene?.release() }
            egl.release()
        }
    }
}

/** EGL on a SurfaceTexture or Surface: RGBA with alpha, depth, MSAA when the phone has it. */
private class VeeEgl(window:Any,samples:Int){
    private var display=EGL14.EGL_NO_DISPLAY
    private var context=EGL14.EGL_NO_CONTEXT
    private var target=EGL14.EGL_NO_SURFACE
    var ok=false; private set
    init {
        try {
            display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val v=IntArray(2)
            check(EGL14.eglInitialize(display,v,0,v,1))
            fun choose(n:Int):EGLConfig? {
                val a=mutableListOf(EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,EGL14.EGL_ALPHA_SIZE,8,
                    EGL14.EGL_DEPTH_SIZE,16,EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT)
                if(n>0){ a+=EGL14.EGL_SAMPLE_BUFFERS; a+=1; a+=EGL14.EGL_SAMPLES; a+=n }
                a+=EGL14.EGL_NONE
                val cfg=arrayOfNulls<EGLConfig>(1); val count=IntArray(1)
                return if(EGL14.eglChooseConfig(display,a.toIntArray(),0,cfg,0,1,count,0) && count[0]>0) cfg[0] else null
            }
            val config=(if(samples>0) choose(samples) else null) ?: choose(0) ?: error("no EGL config")
            context=EGL14.eglCreateContext(display,config,EGL14.EGL_NO_CONTEXT,intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE),0)
            check(context!=EGL14.EGL_NO_CONTEXT)
            target=EGL14.eglCreateWindowSurface(display,config,window,intArrayOf(EGL14.EGL_NONE),0)
            check(target!=EGL14.EGL_NO_SURFACE)
            check(EGL14.eglMakeCurrent(display,target,target,context))
            ok=true
        } catch(e:Throwable){ Log.e("Vee3D","EGL setup failed",e) }
    }
    fun swap(){ EGL14.eglSwapBuffers(display,target) }
    fun release(){
        if(display==EGL14.EGL_NO_DISPLAY) return
        EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT)
        if(target!=EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display,target)
        if(context!=EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display,context)
        EGL14.eglTerminate(display)
        display=EGL14.EGL_NO_DISPLAY
    }
}

// ====================================================================== scene
private class GpuMesh(shape:Shape){
    val buffers=IntArray(4)
    val count=shape.indices.size
    init {
        GLES20.glGenBuffers(4,buffers,0)
        fun upload(i:Int,data:FloatArray){
            val b=ByteBuffer.allocateDirect(data.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(data); b.position(0)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER,buffers[i]); GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER,data.size*4,b,GLES20.GL_STATIC_DRAW)
        }
        upload(0,shape.positions); upload(1,shape.normals); upload(2,shape.uvs)
        val ib=ByteBuffer.allocateDirect(count*2).order(ByteOrder.nativeOrder()).asShortBuffer().put(shape.indices); ib.position(0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER,buffers[3]); GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER,count*2,ib,GLES20.GL_STATIC_DRAW)
    }
    fun release(){ GLES20.glDeleteBuffers(4,buffers,0) }
}

/** Material in the shader's terms. Lit colours are linear; unlit colours are display colours (like toneMapped=false). */
private class Mat(var color:FloatArray,var metal:Float=0f,var rough:Float=1f,var coat:Float=0f,var unlit:Boolean=false,
                  var blend:Boolean=false,var cutoff:Float=0f,var tex:Int=0,var uvScale:FloatArray=floatArrayOf(1f,1f),var opacity:Float=1f)

private class Draw(val mesh:GpuMesh,var mat:Mat)

private class Node(val name:String){
    val t=floatArrayOf(0f,0f,0f); var r=Quat.ID; val s=floatArrayOf(1f,1f,1f)
    val draws=ArrayList<Draw>(); val kids=ArrayList<Node>(); var visible=true
    val world=FloatArray(16)
    fun add(n:Node):Node { kids+=n; return n }
    fun update(parent:FloatArray){
        M4.mul(parent,M4.trs(t,r,s),world)
        for(k in kids) k.update(world)
    }
}

private fun srgb(c:Int,a:Float=1f)=floatArrayOf(((c shr 16) and 255)/255f,((c shr 8) and 255)/255f,(c and 255)/255f,a)
private fun linear(c:Int,a:Float=1f)=srgb(c,a).let { v -> floatArrayOf(lin(v[0]),lin(v[1]),lin(v[2]),a) }
private fun lin(v:Float)=if(v<=.04045f) v/12.92f else ((v+.055f)/1.055f).pow(2.4f)

internal class VeeScene(val context:Context,private val faceW:Int=640){
    private val program=Shader()
    private val meshes=ArrayList<GpuMesh>()
    private val textures=ArrayList<Int>()
    private val root=Node("Vee")
    private lateinit var body:Node; private lateinit var head:Node; private var shadowNode:Node?=null
    private val rings=ArrayList<Node>(); private val ringBase=ArrayList<FloatArray>()
    private val spins=ArrayList<Node>(); private val spinBase=ArrayList<Float>()
    private val tubes=ArrayList<Draw>()
    private lateinit var shellMat:Mat; private lateinit var slotMat:Mat
    private val earDraws=ArrayList<Draw>()
    private val earMats=HashMap<String,Mat>()
    private val wardrobe=HashMap<String,Node>()
    private var headphoneCups:List<Node> = emptyList()
    private val accentMats=ArrayList<Pair<Mat,(Int)->Int>>()
    private var balloon:Node?=null
    // live face
    private val faceH=faceW*472/640
    private val faceBitmap=Bitmap.createBitmap(faceW,faceH,Bitmap.Config.ARGB_8888)
    private val faceCanvas=Canvas(faceBitmap)
    private var faceTex=0
    private var faceKey:FaceKey?=null
    private var faceAt=0L

    init {
        val glb=model(context)
        val gpu=glb.meshes.map { prims -> prims.map { pr -> GpuMesh(Shape(pr.positions,pr.normals,pr.uvs,pr.indices)).also { meshes+=it } } }
        val texIds=glb.images.map { bytes ->
            val bmp=BitmapFactory.decodeByteArray(bytes,0,bytes.size)
            texture(bmp,repeat=false).also { bmp.recycle() }
        }
        fun glbTex(i:Int?)=i?.let { texIds[glb.textureImage[it]] } ?: 0
        fun mat(i:Int):Mat {
            val m=glb.materials[i]
            return if(m.unlit) Mat(srgbOf(m.base),unlit=true,blend=m.blend,cutoff=m.alphaCutoff,tex=glbTex(m.texture))
            else Mat(m.base.copyOf(),m.metallic,m.roughness,m.clearcoat,blend=m.blend || m.transmission>0f,
                cutoff=m.alphaCutoff,tex=glbTex(m.texture),opacity=if(m.transmission>0f) 1-.6f*m.transmission else 1f)
        }
        val mats=glb.materials.indices.map { mat(it) }
        for((id,_) in VeeLook.EARS){ val v=glb.variant("ears_$id"); val mi=glb.meshes.firstNotNullOfOrNull { it.firstOrNull()?.variants?.get(v) }; if(mi!=null) earMats[id]=mats[mi] }
        fun build(i:Int):Node {
            val g=glb.nodes[i]
            val n=Node(g.name)
            g.translation.copyInto(n.t); n.r=g.rotation.copyOf(); g.scale.copyInto(n.s)
            g.mesh?.let { mi -> glb.meshes[mi].forEachIndexed { k,pr ->
                val d=Draw(gpu[mi][k],if(pr.material>=0) mats[pr.material] else Mat(floatArrayOf(1f,1f,1f,1f)))
                n.draws+=d
                if(pr.variants.isNotEmpty()) earDraws+=d
            } }
            for(c in g.children) n.add(build(c))
            return n
        }
        val top=build(glb.roots.first())
        root.kids+=top.kids
        fun find(n:Node,name:String):Node? { if(n.name==name) return n; for(k in n.kids) find(k,name)?.let { return it }; return null }
        body=find(root,"body")!!; head=find(root,"head")!!; shadowNode=find(root,"shadow")
        for(i in 1..2){
            val r=find(root,"ring_$i")!!; rings+=r; ringBase+=r.r.copyOf()
            val s=find(root,"ring_${i}_spin")!!; spins+=s; spinBase+=2*atan2(s.r[1],s.r[3])
            tubes+=find(root,"ring_${i}_tube")!!.draws
        }
        // both rings share one glow material, like the page
        val glow=tubes[0].mat
        tubes.forEach { it.mat=glow }
        shellMat=find(root,"shell")!!.draws[0].mat
        slotMat=find(root,"shell_slot")!!.draws[0].mat
        faceTex=texture(faceBitmap,repeat=false)
        find(root,"screen")!!.draws.forEach { it.mat.tex=faceTex; it.mat.coat=1f }
        buildWardrobe()
    }

    private fun srgbOf(linearBase:FloatArray)=floatArrayOf(enc(linearBase[0]),enc(linearBase[1]),enc(linearBase[2]),linearBase[3])
    private fun enc(v:Float)=if(v<=.0031308f) v*12.92f else 1.055f*v.pow(1/2.4f)-.055f

    fun look(accent:Int,ear:String){
        shellMat.color=linear(VeeColor.mix(accent,VeeColor.WHITE,.55f))
        slotMat.color=linear(VeeColor.mix(accent,VeeColor.WHITE,.75f))
        earMats[ear]?.let { m -> earDraws.forEach { it.mat=m } }
        for((m,f) in accentMats) m.color=linear(f(accent))
        faceKey=null
    }

    private fun texture(bmp:Bitmap,repeat:Boolean):Int {
        val id=IntArray(1); GLES20.glGenTextures(1,id,0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,id[0])
        val wrap=if(repeat) GLES20.GL_REPEAT else GLES20.GL_CLAMP_TO_EDGE
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_S,wrap)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_T,wrap)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D,0,bmp,0)
        if(repeat){ GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR_MIPMAP_LINEAR) }
        else GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR)
        textures+=id[0]
        return id[0]
    }

    // ------------------------------------------------------------------ wardrobe (same pieces and sizes as the 3D page)
    private fun canvasTexture(size:Int,paint:(Canvas)->Unit):Int {
        val b=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888); paint(Canvas(b))
        return texture(b,repeat=true).also { b.recycle() }
    }
    private fun knit(base:Int,lineColor:Int)=canvasTexture(128){ c ->
        c.drawColor(base)
        val p=Paint(Paint.ANTI_ALIAS_FLAG).apply { style=Paint.Style.STROKE; color=lineColor; strokeWidth=5f; strokeCap=Paint.Cap.ROUND; strokeJoin=Paint.Join.ROUND }
        val path=Path()
        for(y in 0 until 128 step 16) for(x in 0 until 128 step 16){ path.moveTo(x+2f,y+2f); path.lineTo(x+8f,y+13f); path.lineTo(x+14f,y+2f) }
        c.drawPath(path,p)
    }
    private fun stripes(a:Int,b:Int,n:Int,vertical:Boolean)=canvasTexture(256){ c ->
        val p=Paint()
        for(i in 0 until n){ p.color=if(i%2==1) b else a; val s=256f/n
            if(vertical) c.drawRect(i*s,0f,i*s+s+1,256f,p) else c.drawRect(0f,i*s,256f,i*s+s+1,p) }
    }
    private fun part(shape:Shape,mat:Mat):Node = Node("part").also { it.draws+=Draw(GpuMesh(shape).also { m -> meshes+=m },mat) }
    private fun std(color:Int,rough:Float=1f,metal:Float=0f)=Mat(linear(color),metal,rough)
    private fun Node.at(x:Float,y:Float,z:Float):Node { t[0]=x;t[1]=y;t[2]=z; return this }
    private fun Node.rot(x:Float,y:Float,z:Float):Node { r=Quat.euler(x,y,z); return this }
    private fun Node.scaled(x:Float,y:Float,z:Float):Node { s[0]=x;s[1]=y;s[2]=z; return this }

    private fun cotton(base:Int,lineColor:Int)=canvasTexture(64){ c ->
        c.drawColor(base)
        val p=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=lineColor; strokeWidth=1.5f; alpha=128 }
        for(k in 0 until 4){ val o=k*16f; c.drawLine(0f,o+8,64f,o+8,p); c.drawLine(o+8,0f,o+8,64f,p) }
        val dot=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.WHITE; alpha=90 }
        for(y in 0 until 4) for(x in 0 until 4) c.drawCircle(x*16+4f,y*16+4f,1.5f,dot)
    }
    /** A thin rod from a to b (head or body space). */
    private fun rod(a:FloatArray,b:FloatArray,r:Float,mat:Mat):Node {
        val d=V3.sub(b,a); val len=sqrt(V3.dot(d,d))
        return part(Shapes.cylinder(r,r,len,10),mat).also { n ->
            n.r=Quat.between(floatArrayOf(0f,1f,0f),V3.norm(d))
            n.at((a[0]+b[0])/2,(a[1]+b[1])/2,(a[2]+b[2])/2)
        }
    }
    private fun accentMat(rough:Float,colour:(Int)->Int)=Mat(floatArrayOf(1f,1f,1f,1f),rough=rough).also { accentMats+=it to colour }

    private fun buildWardrobe(){
        val pi=PI.toFloat()
        val white=floatArrayOf(1f,1f,1f,1f)
        fun item(id:String,g:Node){
            g.visible=false
            (if(VeeLook.item(id)?.slot in listOf("body","charm")) body else head).add(g)
            wardrobe[id]=g
        }
        // ---- head (same sizes as the 3D page for the pieces it had)
        Node("beanie").also { g ->
            g.add(part(Shapes.sphere(1.045f,48,24,0f,2*pi,0f,.93f),Mat(white.copyOf(),rough=.95f,tex=knit(0xFFE9A23B.toInt(),0xFFC9822A.toInt()),uvScale=floatArrayOf(10f,4f))))
            g.add(part(Shapes.torus(1.045f*sin(.93f),.085f,16,64),Mat(white.copyOf(),tex=knit(0xFFC9822A.toInt(),0xFFA86A1E.toInt()),uvScale=floatArrayOf(10f,4f)))
                .rot(pi/2,0f,0f).at(0f,1.045f*cos(.93f),0f))
            g.add(part(Shapes.sphere(.17f,24,16),std(0xFFFFF7EA.toInt())).at(0f,1.1f,0f))
            item("beanie",g)
        }
        Node("partyhat").also { g ->
            g.add(part(Shapes.cone(.3f,.75f,40),Mat(white.copyOf(),rough=.6f,tex=stripes(0xFFFFB84D.toInt(),0xFF8C7BD6.toInt(),8,false))).at(0f,.375f,0f))
            g.add(part(Shapes.sphere(.08f,16,12),std(0xFFFF6FA8.toInt(),.8f)).at(0f,.78f,0f))
            item("partyhat",g.at(.12f,.92f,.05f).rot(0f,0f,-.22f))
        }
        Node("crown").also { g ->
            val gold=std(0xFFF2C14E.toInt(),.3f,1f)
            g.add(part(Shapes.cylinder(.43f,.47f,.2f,48,open=true),gold))
            for(i in 0 until 6){
                val a=i/6f*pi*2
                g.add(part(Shapes.cone(.07f,.22f,12),gold).at(.43f*cos(a),.2f,.43f*sin(a)))
                g.add(part(Shapes.sphere(.035f,12,8),std(if(i%2==1) 0xFFFF6FA8.toInt() else 0xFF7CC6FE.toInt(),.1f)).at(.455f*cos(a),0f,.455f*sin(a)))
            }
            item("crown",g.at(0f,.92f,0f).rot(0f,0f,-.1f))
        }
        Node("nightcap").also { g ->
            g.add(part(with(Shapes){ cone(.62f,1.05f,48).moved(0f,.525f,0f) },std(0xFF4C3F8F.toInt(),.9f)).rot(0f,0f,-.75f))
            g.add(part(Shapes.torus(.64f,.09f,16,64),std(0xFFE7E1FA.toInt())).rot(pi/2,0f,0f))
            g.add(part(Shapes.sphere(.14f,20,14),std(0xFFE7E1FA.toInt())).at(1.05f*sin(.75f),1.05f*cos(.75f),0f))
            item("nightcap",g.at(0f,.77f,0f))
        }
        Node("grad").also { g -> // graduation cap: skull cap, square board, gold button and tassel
            g.add(part(Shapes.cylinder(.56f,.62f,.26f,40),std(0xFF23203A.toInt(),.8f)).at(0f,.86f,0f))
            g.add(part(Shapes.box(1.02f,.05f,1.02f),std(0xFF2D2A48.toInt(),.7f)).at(0f,1.01f,0f).rot(0f,pi/4,0f))
            val gold=std(0xFFF2C14E.toInt(),.35f,1f)
            g.add(part(Shapes.sphere(.045f,12,8),gold).at(0f,1.045f,0f))
            g.add(rod(floatArrayOf(0f,1.045f,0f),floatArrayOf(.7f,1.03f,0f),.012f,gold))
            g.add(rod(floatArrayOf(.7f,1.03f,0f),floatArrayOf(.72f,.8f,.02f),.012f,gold))
            g.add(part(Shapes.cone(.055f,.16f,12),gold).at(.72f,.72f,.02f))
            item("grad",g.rot(.08f,0f,0f))
        }
        Node("cap").also { g -> // sun cap in the shell's colour, darker brim
            g.add(part(Shapes.sphere(1.04f,48,20,0f,2*pi,0f,.95f),accentMat(.7f){ VeeColor.mix(it,VeeColor.WHITE,.15f) }))
            g.add(part(Shapes.cylinder(.62f,.62f,.035f,40),accentMat(.7f){ VeeColor.mix(it,VeeColor.BLACK,.25f) })
                .scaled(1f,1f,.72f).at(0f,.6f,.78f).rot(-.18f,0f,0f))
            g.add(part(Shapes.sphere(.06f,12,8),accentMat(.7f){ VeeColor.mix(it,VeeColor.BLACK,.25f) }).at(0f,1.04f,0f))
            item("cap",g)
        }
        Node("headset").also { g -> // call headset: thin band, small cups, mic boom with a green light
            val dark=std(0xFF2B2840.toInt(),.4f,.3f)
            g.add(part(Shapes.torus(1.1f,.045f,12,64,pi),dark))
            for(sd in listOf(-1f,1f)) g.add(part(Shapes.cylinder(.2f,.2f,.12f,32),dark).rot(0f,0f,pi/2).at(sd*1.06f,0f,0f))
            val a=floatArrayOf(1.08f,-.12f,.08f); val m=floatArrayOf(.95f,-.55f,.55f); val e=floatArrayOf(.38f,-.66f,.86f)
            g.add(rod(a,m,.022f,dark)); g.add(rod(m,e,.022f,dark))
            g.add(part(Shapes.sphere(.07f,16,10),dark).scaled(1.4f,.9f,.9f).at(e[0],e[1],e[2]))
            g.add(part(Shapes.sphere(.022f,8,6),Mat(srgb(0xFF7CF5C8.toInt()),unlit=true)).at(e[0]-.06f,e[1]+.02f,e[2]+.05f))
            item("headset",g)
        }
        Node("hoodie").also { g -> // soft cotton hood around her head, open at the face, with drawstrings
            val cloth=Mat(white.copyOf(),rough=1f,tex=cotton(0xFFE6DAC6.toInt(),0xFFC9B89C.toInt()),uvScale=floatArrayOf(12f,6f))
            g.add(part(Shapes.sphere(1.17f,48,28,pi/2+.95f,2*pi-1.9f,0f,2.25f),cloth))
            val cord=std(0xFFC9B89C.toInt())
            for(sd in listOf(-1f,1f)){
                g.add(rod(floatArrayOf(sd*.5f,-.62f,.86f),floatArrayOf(sd*.47f,-1.12f,.8f),.022f,cord))
                g.add(part(Shapes.sphere(.04f,10,8),std(0xFFE2B652.toInt(),.4f,1f)).at(sd*.47f,-1.14f,.8f))
            }
            item("hoodie",g)
        }
        Node("flowercrown").also { g -> // little flowers on a green band around the top
            g.add(part(Shapes.torus(.66f,.025f,8,48),std(0xFF6BBF8A.toInt(),.8f)).rot(pi/2,0f,0f))
            val cols=listOf(0xFFFF8FB8,0xFFFFD166,0xFFFFFFFF,0xFFC3A6FF).map { it.toInt() }
            for(i in 0 until 9){
                val a=i/9f*pi*2+pi/2
                val f=Node("flower").at(.66f*cos(a),.03f,.66f*sin(a))
                f.r=Quat.between(floatArrayOf(0f,0f,1f),V3.norm(floatArrayOf(cos(a),.9f,sin(a))))
                val petal=std(cols[i%cols.size],.7f)
                for(k in 0 until 5){ val b=k*2*pi/5; f.add(part(Shapes.sphere(.055f,10,8),petal).scaled(1f,1f,.5f).at(.06f*cos(b),.06f*sin(b),0f)) }
                f.add(part(Shapes.sphere(.04f,10,8),std(0xFFF4A259.toInt(),.6f)).at(0f,0f,.02f))
                g.add(f)
            }
            item("flowercrown",g.at(0f,.78f,0f))
        }
        // ---- ears
        Node("headphones").also { g ->
            val dark=std(0xFF2B2840.toInt(),.35f,.3f)
            g.add(part(Shapes.torus(1.1f,.06f,16,64,pi),dark))
            headphoneCups=listOf(-1f,1f).map { s ->
                Node("cup").also { cup ->
                    cup.add(part(Shapes.cylinder(.32f,.32f,.2f,40),dark).rot(0f,0f,pi/2))
                    cup.add(part(Shapes.torus(.24f,.025f,10,48),Mat(srgb(0xFFB9AEE8.toInt()),unlit=true)).rot(0f,pi/2,0f).at(s*.105f,0f,0f))
                    g.add(cup.at(s*1.07f,0f,0f))
                }
            }
            item("headphones",g)
        }
        Node("earmuffs").also { g ->
            g.add(part(Shapes.torus(1.08f,.05f,12,64,pi),std(0xFFF28AB2.toInt(),.7f)))
            for(s in listOf(-1f,1f)) g.add(part(Shapes.sphere(.33f,32,20),std(0xFFFFF4F8.toInt())).scaled(.6f,1f,.95f).at(s*1.06f,0f,0f))
            item("earmuffs",g)
        }
        // ---- body (rides the body, so it stays put when she turns her head)
        Node("scarf").also { g ->
            g.add(part(Shapes.torus(.86f,.12f,20,72),Mat(white.copyOf(),rough=.9f,tex=stripes(0xFFD9534F.toInt(),0xFFF7E3C4.toInt(),14,true))).rot(pi/2,0f,0f))
            g.add(part(Shapes.box(.22f,.58f,.06f),std(0xFFC64541.toInt(),.9f)).at(.38f,-.32f,.8f).rot(-.35f,0f,.18f))
            item("scarf",g.at(0f,-.55f,0f))
        }
        Node("bowtie").also { g -> // at the neck, facing front-down
            val pink=std(0xFFD94F70.toInt(),.5f)
            g.add(part(Shapes.cone(.12f,.26f,24),pink).rot(0f,0f,pi/2).at(.15f,0f,0f).scaled(1f,1f,.45f))
            g.add(part(Shapes.cone(.12f,.26f,24),pink).rot(0f,0f,-pi/2).at(-.15f,0f,0f).scaled(1f,1f,.45f))
            g.add(part(Shapes.sphere(.065f,14,10),std(0xFFB83B5C.toInt(),.5f)).scaled(1f,1.2f,.8f))
            item("bowtie",g.at(0f,-.76f,.68f).rot(.84f,0f,0f))
        }
        Node("suit").also { g -> // navy jacket over the lower shell, white shirt, red tie, gold button
            g.add(part(Shapes.sphere(1.022f,48,14,0f,2*pi,2.25f,pi-2.25f),std(0xFF2E3555.toInt(),.6f)))
            g.add(part(Shapes.sphere(1.03f,16,8,pi/2-.26f,.52f,2.25f,.5f),std(0xFFF7F6FB.toInt(),.8f)))
            g.add(part(Shapes.box(.07f,.28f,.02f),std(0xFFC64541.toInt(),.6f)).at(0f,-.78f,.65f).rot(.9f,0f,0f))
            g.add(part(Shapes.sphere(.035f,10,8),std(0xFFE9C46A.toInt(),.3f,1f)).at(.3f,-.86f,.46f))
            item("suit",g)
        }
        Node("cape").also { g -> // cloak behind her in the shell's colour, gold hem and clasp
            g.add(part(Shapes.cylinder(.88f,1.45f,1.25f,40,open=true,thetaStart=pi/2,thetaLen=pi),accentMat(.8f){ VeeColor.mix(it,0xFF140F2E.toInt(),.55f) }).at(0f,-.78f,-.05f))
            val gold=std(0xFFF2C14E.toInt(),.3f,1f)
            g.add(part(Shapes.torus(1.45f,.03f,8,48,pi),gold).rot(-pi/2,0f,0f).at(0f,-1.4f,-.05f))
            g.add(part(Shapes.torus(.9f,.03f,8,64),gold).rot(pi/2,0f,0f).at(0f,-.43f,0f))
            g.add(part(Shapes.sphere(.075f,14,10),gold).at(0f,-.5f,.8f))
            item("cape",g)
        }
        // ---- charms (hang beside her, on the body)
        Node("lantern").also { g -> // Ramadan lantern hanging from the right side of the ring
            val gold=std(0xFFF2C14E.toInt(),.35f,1f); val dark=std(0xFFC9962B.toInt(),.4f,1f)
            g.add(rod(floatArrayOf(0f,.2f,0f),floatArrayOf(0f,0f,0f),.01f,gold))
            g.add(part(Shapes.cone(.13f,.1f,6),dark).at(0f,-.05f,0f))
            g.add(part(Shapes.cylinder(.13f,.1f,.26f,6,open=true),gold).at(0f,-.23f,0f))
            g.add(part(Shapes.sphere(.075f,12,8),Mat(srgb(0xFFFFF1B8.toInt()),unlit=true)).at(0f,-.23f,0f))
            g.add(part(Shapes.cone(.1f,.08f,6),dark).rot(pi,0f,0f).at(0f,-.4f,0f))
            item("lantern",g.at(1.32f,-.3f,.1f))
        }
        Node("umbrella").also { g -> // blue umbrella held up on the right
            g.add(part(Shapes.sphere(.58f,32,12,0f,2*pi,0f,1.05f),std(0xFF5BC0EB.toInt(),.5f)).scaled(1f,.62f,1f))
            val dark=std(0xFF2B2840.toInt(),.4f)
            g.add(rod(floatArrayOf(0f,.4f,0f),floatArrayOf(0f,-1.05f,0f),.018f,dark))
            g.add(part(Shapes.torus(.07f,.018f,8,24,pi),dark).rot(0f,0f,pi).at(-.07f,-1.05f,0f))
            item("umbrella",g.at(1.25f,1.05f,0f).rot(0f,0f,-.2f))
        }
        Node("balloon").also { g -> // pink balloon on a string, swaying a little
            g.add(rod(floatArrayOf(0f,-.75f,0f),floatArrayOf(0f,0f,0f),.006f,std(0xFF8A84A8.toInt())))
            g.add(part(Shapes.sphere(.24f,24,18),std(0xFFFF6FA8.toInt(),.25f)).scaled(1f,1.2f,1f).at(0f,.29f,0f))
            g.add(part(Shapes.cone(.03f,.05f,8),std(0xFFE0558F.toInt(),.3f)).at(0f,.02f,0f))
            balloon=g
            item("balloon",g.at(1.3f,.45f,0f))
        }
    }

    // ------------------------------------------------------------------ one frame
    private val proj=FloatArray(16); private var view=FloatArray(16); private val vp=FloatArray(16)
    private val eye=FloatArray(3)
    private val opaque=ArrayList<Pair<Node,Draw>>(); private val clear=ArrayList<Triple<Node,Draw,Float>>()

    /** Draws the pose and returns the screen centre (x,y) and pixels per rig unit, for the particle layer. */
    fun draw(p:VeePose,accent:Int,worn:Map<String,String>,cam:VeeCamera,sec:Float):FloatArray {
        val w=cam.w; val h=cam.h; val yaw=cam.yaw; val pitch=cam.pitch; val distance=cam.distance
        val pi=PI.toFloat()
        // body: bob, tilt, squash
        body.t[0]=p.x/300; body.t[1]=-p.y/300; body.t[2]=0f
        body.r=Quat.axis(0f,0f,1f,-p.tilt*pi/180)
        body.s[0]=p.sx; body.s[1]=p.sy; body.s[2]=p.sx
        // head: look and spin
        head.r=Quat.euler(p.lookY*.35f,p.spin?.let { it*2*pi } ?: (p.lookX*.5f),0f)
        // rings: tilt, size, the light dot
        rings.forEachIndexed { i,r -> r.r=Quat.mul(Quat.axis(0f,0f,1f,-p.ringTilt*pi/180),ringBase[i]); r.s.fill(p.ringScale) }
        spins.forEachIndexed { i,s -> s.r=Quat.axis(0f,1f,0f,spinBase[i]-p.ringPhase*2*pi) }
        tubes[0].mat.color=srgb(p.ringColor ?: VeeColor.mix(accent,VeeColor.WHITE,.78f))
        tubes[0].mat.opacity=min(1f,.45f+.45f*p.ringGlow)
        // wardrobe: what she wears, plus what a gesture or expression asks for (glasses while searching, nightcap when sleepy)
        val want=p.acc.toSet()
        for((id,n) in wardrobe){ val it=VeeLook.item(id); n.visible=(it!=null && worn[it.slot]==id) || id in want }
        balloon?.let { if(it.visible) it.r=Quat.axis(0f,0f,1f,.12f*sin(sec*1.3f)) }
        if(wardrobe["headphones"]?.visible==true){
            val b=1+.08f*(if(p.beat>0) p.beat else abs(cos(sec*pi*1.7f)).pow(8))
            headphoneCups.forEach { it.s.fill(b) }
        }
        // face texture, at most 20 times a second
        val faceAcc=(worn.values.filter { VeeLook.item(it)?.slot=="face" }+p.acc.filter { VeeLook.item(it)?.slot=="face" }).distinct()
        val key=FaceKey.of(p,faceAcc,accent)
        val now=SystemClock.uptimeMillis()
        if(key!=faceKey && now-faceAt>=50){
            faceKey=key; faceAt=now
            VeeFace.drawScreen(faceCanvas,p,accent,faceAcc)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,faceTex)
            GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D,0,0,0,faceBitmap)
        }

        // camera
        val aspect=w/max(1f,h.toFloat())
        val fov=30f
        val target=floatArrayOf(0f,cam.targetY,0f)
        eye[0]=target[0]+distance*sin(yaw)*cos(pitch); eye[1]=target[1]+distance*sin(pitch); eye[2]=target[2]+distance*cos(yaw)*cos(pitch)
        // keep her whole in a narrow view: widen the vertical angle when the view is taller than wide
        val fy=if(aspect<1f) (2*atan(tan(fov*pi/360)/aspect))*180/pi else fov
        M4.perspective(fy,aspect,1.5f,40f).copyInto(proj)
        view=M4.lookAt(eye,target)
        M4.mul(proj,view,vp)
        root.update(M4.identity())

        shadowNode?.visible=cam.shadow
        GLES20.glViewport(cam.x,cam.y,w,h)
        if(cam.clear){ GLES20.glClearColor(0f,0f,0f,0f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT) }
        else GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        program.use(vp,eye)
        opaque.clear(); clear.clear()
        collect(root)
        GLES20.glDisable(GLES20.GL_BLEND); GLES20.glDepthMask(true)
        for((n,d) in opaque) program.draw(n.world,d)
        clear.sortByDescending { it.third }
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE,GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glDepthMask(false)
        for((n,d,_) in clear) program.draw(n.world,d)
        GLES20.glDepthMask(true)

        // particle layer mapping, as the 3D page's overlay: rig radius 300 = world 1 at the target distance
        val c=M4.apply(vp,0f,0f,0f)
        val cx=(c[0]/c[3]+1)/2*w; val cy=(1-c[1]/c[3])/2*h
        val ppu=h/2f/(distance*tan(fy*pi/360))
        return floatArrayOf(cx,cy,ppu/300f)
    }

    // ------------------------------------------------------------------ full-screen picture behind Vee (the wallpaper)
    private var bgTex=0
    private var bgProgram=0
    private var bgBuffer=0
    /** Replace the background picture; it is drawn under Vee by [drawBackground]. */
    fun background(bmp:Bitmap){
        if(bgTex!=0){ GLES20.glDeleteTextures(1,intArrayOf(bgTex),0); textures-=bgTex }
        bgTex=texture(bmp,repeat=false)
    }
    fun drawBackground(w:Int,h:Int){
        if(bgTex==0) return
        if(bgProgram==0){
            bgProgram=Shader.link("attribute vec2 aPos; varying vec2 vUv; void main(){ vUv=vec2(aPos.x*0.5+0.5,0.5-aPos.y*0.5); gl_Position=vec4(aPos,0.0,1.0); }",
                "precision mediump float; varying vec2 vUv; uniform sampler2D uTex; void main(){ gl_FragColor=texture2D(uTex,vUv); }")
            val ids=IntArray(1); GLES20.glGenBuffers(1,ids,0); bgBuffer=ids[0]
            val quad=floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f)
            val b=ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().put(quad); b.position(0)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER,bgBuffer); GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER,32,b,GLES20.GL_STATIC_DRAW)
        }
        GLES20.glViewport(0,0,w,h)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUseProgram(bgProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,bgTex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(bgProgram,"uTex"),0)
        val a=GLES20.glGetAttribLocation(bgProgram,"aPos")
        for(i in 0 until 8) if(i!=a) GLES20.glDisableVertexAttribArray(i)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER,bgBuffer); GLES20.glEnableVertexAttribArray(a); GLES20.glVertexAttribPointer(a,2,GLES20.GL_FLOAT,false,0,0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4)
        GLES20.glDisableVertexAttribArray(a)
    }

    private fun collect(n:Node){
        if(!n.visible) return
        for(d in n.draws){
            if(d.mat.blend){
                val pz=M4.apply(view,n.world[12],n.world[13],n.world[14])[2]
                clear+=Triple(n,d,-pz)
            } else opaque+=n to d
        }
        for(k in n.kids) collect(k)
    }

    fun release(){
        meshes.forEach { it.release() }
        if(textures.isNotEmpty()) GLES20.glDeleteTextures(textures.size,textures.toIntArray(),0)
        program.release()
        if(bgProgram!=0) GLES20.glDeleteProgram(bgProgram)
        if(bgBuffer!=0) GLES20.glDeleteBuffers(1,intArrayOf(bgBuffer),0)
        faceBitmap.recycle()
    }

    companion object {
        @Volatile private var cached:Glb?=null
        fun model(c:Context):Glb = cached ?: synchronized(this){
            cached ?: Glb.parse(c.assets.open("vee.glb").use { it.readBytes() }).also { cached=it }
        }
    }

    // ------------------------------------------------------------------ shader
    private class Shader {
        val id:Int
        private val aPos:Int; private val aNor:Int; private val aUv:Int
        private val uVP:Int; private val uModel:Int; private val uNormal:Int; private val uCam:Int
        private val uColor:Int; private val uPbr:Int; private val uFlags:Int; private val uUv:Int; private val uTex:Int
        init {
            id=link(VS,FS)
            aPos=GLES20.glGetAttribLocation(id,"aPos"); aNor=GLES20.glGetAttribLocation(id,"aNor"); aUv=GLES20.glGetAttribLocation(id,"aUv")
            uVP=loc("uVP"); uModel=loc("uModel"); uNormal=loc("uNormal"); uCam=loc("uCam")
            uColor=loc("uColor"); uPbr=loc("uPbr"); uFlags=loc("uFlags"); uUv=loc("uUv"); uTex=loc("uTex")
        }
        private fun loc(n:String)=GLES20.glGetUniformLocation(id,n)
        fun use(vp:FloatArray,cam:FloatArray){
            GLES20.glUseProgram(id)
            GLES20.glUniformMatrix4fv(uVP,1,false,vp,0)
            GLES20.glUniform3f(uCam,cam[0],cam[1],cam[2])
            GLES20.glUniform1i(uTex,0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        }
        fun draw(model:FloatArray,d:Draw){
            val m=d.mat
            GLES20.glUniformMatrix4fv(uModel,1,false,model,0)
            GLES20.glUniformMatrix3fv(uNormal,1,false,M4.normal(model),0)
            GLES20.glUniform4f(uColor,m.color[0],m.color[1],m.color[2],m.color[3]*m.opacity)
            GLES20.glUniform3f(uPbr,m.metal,m.rough,m.coat)
            GLES20.glUniform3f(uFlags,if(m.unlit) 1f else 0f,if(m.tex!=0) 1f else 0f,m.cutoff)
            GLES20.glUniform2f(uUv,m.uvScale[0],m.uvScale[1])
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,m.tex)
            val b=d.mesh.buffers
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER,b[0]); GLES20.glEnableVertexAttribArray(aPos); GLES20.glVertexAttribPointer(aPos,3,GLES20.GL_FLOAT,false,0,0)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER,b[1]); GLES20.glEnableVertexAttribArray(aNor); GLES20.glVertexAttribPointer(aNor,3,GLES20.GL_FLOAT,false,0,0)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER,b[2]); GLES20.glEnableVertexAttribArray(aUv); GLES20.glVertexAttribPointer(aUv,2,GLES20.GL_FLOAT,false,0,0)
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER,b[3])
            GLES20.glDrawElements(GLES20.GL_TRIANGLES,d.mesh.count,GLES20.GL_UNSIGNED_SHORT,0)
        }
        fun release(){ GLES20.glDeleteProgram(id) }

        companion object {
        private fun compile(type:Int,src:String):Int {
            val s=GLES20.glCreateShader(type)
            GLES20.glShaderSource(s,src); GLES20.glCompileShader(s)
            val ok=IntArray(1); GLES20.glGetShaderiv(s,GLES20.GL_COMPILE_STATUS,ok,0)
            if(ok[0]==0){ val log=GLES20.glGetShaderInfoLog(s); GLES20.glDeleteShader(s); error("shader: $log") }
            return s
        }
        fun link(vs:String,fs:String):Int {
            val p=GLES20.glCreateProgram()
            GLES20.glAttachShader(p,compile(GLES20.GL_VERTEX_SHADER,vs)); GLES20.glAttachShader(p,compile(GLES20.GL_FRAGMENT_SHADER,fs))
            GLES20.glLinkProgram(p)
            val ok=IntArray(1); GLES20.glGetProgramiv(p,GLES20.GL_LINK_STATUS,ok,0)
            if(ok[0]==0) error("link: "+GLES20.glGetProgramInfoLog(p))
            return p
        }
        }
    }
}
