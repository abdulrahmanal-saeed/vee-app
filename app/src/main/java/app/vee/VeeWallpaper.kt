package app.vee

import android.graphics.*
import android.content.SharedPreferences
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder

object WallpaperArt {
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

class VeeWallpaper:WallpaperService(){
    override fun onCreateEngine()=VeeEngine()
    inner class VeeEngine:Engine(),SharedPreferences.OnSharedPreferenceChangeListener {
        private var visible=false
        private var ready=false
        override fun onCreate(holder:SurfaceHolder){
            super.onCreate(holder)
            prefs.registerOnSharedPreferenceChangeListener(this)
        }
        override fun onVisibilityChanged(value:Boolean){visible=value; render()}
        override fun onSurfaceChanged(holder:SurfaceHolder,format:Int,width:Int,height:Int){ready=true;render()}
        override fun onSurfaceDestroyed(holder:SurfaceHolder){ready=false;super.onSurfaceDestroyed(holder)}
        override fun onSharedPreferenceChanged(shared:SharedPreferences,key:String?){
            if(key=="accent" || key=="darkWall") render()
        }
        private fun render(){
            if(!ready || !visible || !surfaceHolder.surface.isValid) return
            val canvas=surfaceHolder.lockCanvas() ?: return
            try { WallpaperArt.draw(canvas,canvas.width.toFloat(),canvas.height.toFloat(),accent,prefs.getBoolean("darkWall",false)) }
            finally { surfaceHolder.unlockCanvasAndPost(canvas) }
        }
        override fun onDestroy(){
            prefs.unregisterOnSharedPreferenceChangeListener(this)
            super.onDestroy()
        }
    }
}
