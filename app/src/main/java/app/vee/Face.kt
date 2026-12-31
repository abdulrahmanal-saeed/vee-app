package app.vee

import android.content.Context
import android.graphics.*
import android.graphics.drawable.AnimatedImageDrawable
import android.widget.ImageView

enum class Mood(val title:String){
    Idle("هادية"), Listening("الإنصات"), Thinking("التفكير"), Speaking("الكلام"),
    Wink("التأكيد"), Delight("الاحتفال"), Confused("عدم الفهم"), Shield("الحماية"),
    Alert("التنبيه"), Surprised("المفاجأة"), Sleepy("النعاس")
}

class Face(context:Context):ImageView(context){
    private val mask=Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode=PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private var current:Mood?=null
    private val shell=Paint()
    private var selected=0
    fun recolor(color:Int){
        if(selected==color) return
        selected=color
        shell.colorFilter=shellFilter(color)
        invalidate()
    }
    // Source pixels: neutral first-frame centre and median shell diameter.
    // One transform per clip keeps the original translation, tilt and squash.
    private data class Pose(val x:Float,val y:Float,val diameter:Float)
    private val Mood.pose get()=when(this){
        Mood.Idle -> Pose(800f,800f,856f)
        Mood.Alert -> Pose(319.5f,170f,198f)
        Mood.Confused -> Pose(313f,178f,208f)
        Mood.Delight -> Pose(320f,184f,180f)
        Mood.Listening -> Pose(315.5f,175f,192.5f)
        Mood.Shield -> Pose(321.5f,179.5f,210f)
        Mood.Sleepy -> Pose(319.5f,181.5f,199f)
        Mood.Speaking -> Pose(318.5f,182.5f,237f)
        Mood.Surprised -> Pose(318.5f,175f,194f)
        Mood.Thinking -> Pose(320.5f,182f,269f)
        Mood.Wink -> Pose(320f,172f,193f)
    }
    init { scaleType=ScaleType.MATRIX }
    private fun frameFace(){
        val mood=current ?: return
        val image=drawable ?: return
        if(width==0 || height==0) return
        val pose=mood.pose
        val sourceHeight=if(mood==Mood.Idle) 1600f else 360f
        val zoom=minOf(width,height)*.535f/pose.diameter
        val scale=zoom*sourceHeight/image.intrinsicHeight
        imageMatrix=Matrix().apply {
            setScale(scale,scale)
            postTranslate(width*.5f-pose.x*zoom,height*.5f-pose.y*zoom)
        }
        // Fade inside the source bounds when a close-up is scaled down.
        val radius=minOf(width*.5f,height*.5f,zoom*minOf(pose.y,sourceHeight-pose.y))
        mask.shader=RadialGradient(width*.5f,height*.5f,radius,
            intArrayOf(Color.WHITE,Color.WHITE,Color.TRANSPARENT),
            floatArrayOf(0f,if(mood==Mood.Thinking) .84f else .76f,1f),Shader.TileMode.CLAMP)
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        super.onSizeChanged(w,h,oldw,oldh)
        frameFace()
    }
    override fun onDraw(canvas: Canvas){
        val layer=canvas.saveLayer(0f,0f,width.toFloat(),height.toFloat(),shell)
        super.onDraw(canvas)
        canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),mask)
        canvas.restoreToCount(layer)
    }
    fun show(mood:Mood){
        if(current==mood) return
        current=mood
        contentDescription=mood.title
        (drawable as? AnimatedImageDrawable)?.stop()
        if(mood==Mood.Idle) setImageResource(R.drawable.vee)
        else {
            val anim=ImageDecoder.decodeDrawable(ImageDecoder.createSource(context.assets,mood.name+".gif"))
            setImageDrawable(anim)
            (anim as? AnimatedImageDrawable)?.apply { repeatCount=AnimatedImageDrawable.REPEAT_INFINITE; start() }
        }
        frameFace()
    }
    override fun onDetachedFromWindow(){
        (drawable as? AnimatedImageDrawable)?.stop()
        super.onDetachedFromWindow()
    }
    override fun onAttachedToWindow(){
        super.onAttachedToWindow()
        (drawable as? AnimatedImageDrawable)?.start()
    }
}


