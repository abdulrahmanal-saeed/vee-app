package app.vee

import android.graphics.*
import android.os.Build
import android.view.*

/** Short-lived non-touchable ring. Only the owner touches the underlying app. */
object CanvasGuide {
    private var remove:(()->Unit)?=null
    fun clear(){remove?.invoke();remove=null}
    fun show(c:ChatAccess,frame:WindowRead,name:String):Boolean{
        clear()
        if(Build.VERSION.SDK_INT<34 || !WindowReader.available(c))return false
        val target=IconMap.guide(frame,name)?.box ?: return false
        val wm=c.getSystemService(WindowManager::class.java)
        val bounds=wm.maximumWindowMetrics.bounds
        if(bounds!=Rect(0,0,frame.width,frame.height))return false
        val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE}
        val size=maxOf(target.right-target.x,target.bottom-target.y)+36
        val ring=object:View(c){
            override fun onDraw(canvas:Canvas){
                val r=width/2f
                pen.color=Color.BLACK
                pen.strokeWidth=10f
                canvas.drawCircle(r,r,r-6,pen)
                pen.color=Color.CYAN
                pen.strokeWidth=6f
                canvas.drawCircle(r,r,r-6,pen)
            }
        }
        ring.importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        val lp=WindowManager.LayoutParams(size,size,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_SECURE,PixelFormat.TRANSLUCENT)
        lp.gravity=Gravity.TOP or Gravity.LEFT
        lp.setFitInsetsTypes(0)
        lp.x=(target.x+target.right-size)/2
        lp.y=(target.y+target.bottom-size)/2
        if(lp.x<0 || lp.y<0 || lp.x+size>frame.width || lp.y+size>frame.height)return false
        return runCatching{
            wm.addView(ring,lp)
            val close:()->Unit={runCatching{wm.removeViewImmediate(ring)};Unit}
            remove=close
            ring.postDelayed({if(remove===close)clear()},4000)
            true
        }.getOrDefault(false)
    }
}
