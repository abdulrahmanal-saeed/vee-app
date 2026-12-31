package app.vee

import android.content.res.Resources
import android.graphics.*

/** Remap lavender chroma to the chosen hue, preserving neutral silver and highlights. */
fun shellFilter(accent:Int):ColorMatrixColorFilter? {
    if(accent==themes.first()) return null
    val rgb=floatArrayOf(Color.red(accent).toFloat(), Color.green(accent).toFloat(), Color.blue(accent).toFloat())
    val mean=.25f*rgb[0]+.60f*rgb[1]+.15f*rgb[2]
    val range=(rgb.max()-rgb.min()).coerceAtLeast(1f)
    val custom=accent !in themes
    val brightness=rgb.max()/255f
    val saturation=range/rgb.max().coerceAtLeast(1f)
    val power=if(custom) 2.35f*saturation*brightness else 1.85f
    val shade=if(custom) (brightness-.58f)*2.1f else 0f
    val matrix=ColorMatrix()
    for(i in 0..2){
        val strength=power*(rgb[i]-mean)/range + shade
        matrix.array[i*5]=.25f
        matrix.array[i*5+1]=.60f-strength
        matrix.array[i*5+2]=.15f+strength
    }
    return ColorMatrixColorFilter(matrix)
}

/** Alpha silhouette of the 1600px front pose, including both silver earpieces. */
fun floatingFace(resources:Resources,size:Int):Bitmap {
    val source=BitmapFactory.decodeResource(resources,R.drawable.vee,
        BitmapFactory.Options().apply { inSampleSize=if(size<=380) 2 else 1 })
    val out=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(out)
    canvas.scale(size/992f,size/992f)
    canvas.translate(-304f,-304f)
    val shape=Path().apply {
        addCircle(800f,800f,427f,Path.Direction.CW)
        addOval(338f,606f,492f,994f,Path.Direction.CW)
        addOval(1108f,606f,1262f,994f,Path.Direction.CW)
    }
    val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    canvas.drawPath(shape,paint)
    paint.xfermode=PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
    canvas.drawBitmap(source,null,RectF(0f,0f,1600f,1600f),paint)
    source.recycle()
    return out
}
