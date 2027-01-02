package app.vee

import android.graphics.*
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import kotlin.math.min
import kotlin.math.roundToInt

object WallpaperArt {
    /** Where Vee floats on the wallpaper, as fractions of the screen: centre x, centre y, square size by width. */
    const val VEE_X=.5f
    const val VEE_Y=.42f
    const val VEE_SIZE=.62f

    fun draw(canvas:Canvas,w:Float,h:Float,tone:Int,dark:Boolean){
        if(w<=0f || h<=0f) return
        fun mix(a:Int,b:Int,t:Float):Int {
            fun part(x:Int,y:Int)=(x+(y-x)*t).toInt()
            return Color.rgb(part(Color.red(a),Color.red(b)),part(Color.green(a),Color.green(b)),part(Color.blue(a),Color.blue(b)))
        }
        val base=if(dark) 0xff0c0c19.toInt() else 0xfffff9f2.toInt()
        val back=mix(base,tone,if(dark) .35f else .24f)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader=LinearGradient(0f,0f,.28f*w,h,base,back,Shader.TileMode.CLAMP)
        canvas.drawRect(0f,0f,w,h,paint)
        val high=mix(tone,Color.WHITE,if(dark) .4f else .82f)
        for(i in 0..3){
            val r=w*(.8f-i*.071f)
            val x=if(i%2==0) w*1.14f else -.21f*w
            val y=h*(.54f+i*.129f)
            paint.shader=RadialGradient(x,y,r,intArrayOf(mix(back,tone,.34f),mix(back,tone,.16f),high,back),
                floatArrayOf(0f,.85f,.986f,1f),Shader.TileMode.CLAMP)
            paint.alpha=if(dark) 130 else 196
            canvas.drawCircle(x,y,r,paint)
        }
    }
}

/**
 * Vee's live wallpaper: the colour gradient as before, with the 2D Vee floating on it.
 * She breathes and blinks, turns her head when you swipe between home pages, looks where you tap,
 * and wears what you chose in the studio. Drawn with Canvas about 15 times a second, only while the
 * wallpaper is visible; the gradient is drawn once into a bitmap and reused.
 */
class VeeWallpaper:WallpaperService(){
    override fun onCreateEngine()=VeeEngine()
    inner class VeeEngine:Engine(),SharedPreferences.OnSharedPreferenceChangeListener {
        private val handler=Handler(Looper.getMainLooper())
        private val director=VeeDirector()
        private val art=VeeArt()
        private var back:Bitmap?=null
        private var backChanged=true
        private var visible=false
        private var w=0
        private var h=0
        private var pageX=.5f
        private var tapX=0f
        private var tapY=0f
        private var tapAt=0L
        private val lookListener={ tiltFor(visible) }
        private val motion by lazy { VeeMotion(this@VeeWallpaper,null) }
        private fun tiltFor(shown:Boolean){ if(shown && VeeLook.tilt) motion.start(true) else motion.stop() }
        private val frame=Runnable { drawFrame() }

        override fun onCreate(holder:SurfaceHolder){
            super.onCreate(holder)
            setTouchEventsEnabled(true)
            VeeLook.load(this@VeeWallpaper)
            VeeLook.listen(lookListener)
            prefs.registerOnSharedPreferenceChangeListener(this)
        }
        override fun onVisibilityChanged(value:Boolean){
            visible=value; tiltFor(value)
            handler.removeCallbacks(frame)
            if(value) handler.post(frame)
        }
        override fun onSurfaceChanged(holder:SurfaceHolder,format:Int,width:Int,height:Int){
            w=width; h=height; backChanged=true
            handler.removeCallbacks(frame); handler.post(frame)
        }
        override fun onSurfaceDestroyed(holder:SurfaceHolder){
            visible=false; handler.removeCallbacks(frame)
            super.onSurfaceDestroyed(holder)
        }
        override fun onSharedPreferenceChanged(shared:SharedPreferences,key:String?){
            if(key=="accent" || key=="darkWall") backChanged=true
        }
        override fun onOffsetsChanged(xOffset:Float,yOffset:Float,xStep:Float,yStep:Float,xPixels:Int,yPixels:Int){ pageX=xOffset }
        override fun onTouchEvent(event:MotionEvent){
            if(event.actionMasked==MotionEvent.ACTION_UP && w>0 && h>0){
                tapX=(event.x/w-WallpaperArt.VEE_X)*2
                tapY=(event.y/h-WallpaperArt.VEE_Y)*2
                tapAt=SystemClock.uptimeMillis()
            }
        }

        private fun drawFrame(){
            handler.removeCallbacks(frame)
            if(!visible || w<=0 || h<=0) return
            val app=this@VeeWallpaper
            val tone=app.accent
            if(backChanged || back==null){
                backChanged=false
                back?.recycle()
                val bw=min(w,720); val bh=(h.toFloat()*bw/w).roundToInt().coerceAtLeast(1)
                back=Bitmap.createBitmap(bw,bh,Bitmap.Config.ARGB_8888).also {
                    WallpaperArt.draw(Canvas(it),bw.toFloat(),bh.toFloat(),tone,app.prefs.getBoolean("darkWall",false))
                }
            }
            val canvas=runCatching { surfaceHolder.lockHardwareCanvas() }.getOrNull() ?: runCatching { surfaceHolder.lockCanvas() }.getOrNull()
            if(canvas!=null){
                try {
                    back?.let { canvas.drawBitmap(it,null,Rect(0,0,w,h),paint) }
                    val now=SystemClock.uptimeMillis()
                    val p=director.pose(now)
                    // she looks toward a tap for a couple of seconds, and turns a little with the home pages
                    val tap=((2500-(now-tapAt))/2500f).coerceIn(0f,1f)
                    p.lookX+=tapX*.5f*tap+(pageX-.5f)*.5f; p.lookY+=tapY*.4f*tap
                    p.weatherAt(VeeLook.weather.ifEmpty { null },now/1000f,tone)
                    // gyro parallax, as in the behaviours lab
                    p.x+=motion.tx*24; p.y+=motion.ty*16; p.ringTilt-=motion.tx*8
                    val size=w*WallpaperArt.VEE_SIZE
                    canvas.save()
                    canvas.translate(w*WallpaperArt.VEE_X-size/2,h*WallpaperArt.VEE_Y-size/2)
                    VeeArt.frame(canvas,size,size,VeeArt.FULL)
                    art.draw(canvas,p,tone,VeeLook.worn,VeeLook.ear,now/1000f)
                    canvas.restore()
                } finally {
                    runCatching { surfaceHolder.unlockCanvasAndPost(canvas) }
                }
            }
            handler.postDelayed(frame,66L)
        }
        private val paint=Paint(Paint.FILTER_BITMAP_FLAG)

        override fun onDestroy(){
            visible=false
            handler.removeCallbacks(frame)
            motion.stop()
            back?.recycle(); back=null
            VeeLook.unlisten(lookListener)
            prefs.unregisterOnSharedPreferenceChangeListener(this)
            super.onDestroy()
        }
    }
}
