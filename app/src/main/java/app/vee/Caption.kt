package app.vee

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.*
import android.widget.*

class Caption(private val context:Context,private val interrupt:()->Unit,private val end:()->Unit){
    private val wm=context.getSystemService(WindowManager::class.java)
    private val d=context.resources.displayMetrics.density
    private fun px(v:Int)=(v*d).toInt()
    private val line=TextView(context).apply {
        textSize=16f
        gravity=Gravity.CENTER
        setTextColor(Color.WHITE)
        maxLines=3
        setPadding(px(12),px(12),px(12),px(12))
        setOnClickListener{interrupt()}
    }
    private val root=LinearLayout(context).apply {
        gravity=Gravity.CENTER_VERTICAL
        layoutDirection=View.LAYOUT_DIRECTION_RTL
        background=GradientDrawable().apply { cornerRadius=px(27).toFloat();setColor(0xf22c2745.toInt()) }
        addView(line,LinearLayout.LayoutParams(0,-2,1f))
        addView(TextView(context).apply {
            text="×";textSize=26f;gravity=Gravity.CENTER
            contentDescription="إنهاء المحادثة"
            setTextColor(Color.WHITE)
            setOnClickListener {end()}
        },LinearLayout.LayoutParams(px(50),px(52)))
    }
    private val params=WindowManager.LayoutParams(
        minOf(px(330),context.resources.displayMetrics.widthPixels-px(32)),-2,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_SECURE,
        PixelFormat.TRANSLUCENT).apply {
        gravity=Gravity.TOP or Gravity.CENTER_HORIZONTAL
        y=px(30)
        title="Vee session"
    }
    private var attached=false
    fun show(text:String){
        if(!Settings.canDrawOverlays(context) || !context.prefs.getBoolean("float",false)){
            clear();return
        }
        line.text=text
        if(!attached){
            try {wm.addView(root,params);attached=true}
            catch(_:WindowManager.BadTokenException){}
            catch(_:SecurityException){}
        }
    }
    fun clear(){
        if(attached){ wm.removeViewImmediate(root);attached=false }
        line.text=""
    }
}
