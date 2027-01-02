package app.vee

import android.content.Context
import android.graphics.Bitmap
import kotlin.math.roundToInt

object LocalFrame {
    fun fingerprint(bitmap:Bitmap):List<Byte>{
        val digest=java.security.MessageDigest.getInstance("SHA-256")
        val strip=IntArray(bitmap.width*32)
        val bytes=java.nio.ByteBuffer.allocate(strip.size*4)
        val view=bytes.asIntBuffer()
        for(y in 0 until bitmap.height step 32){
            val lines=minOf(32,bitmap.height-y)
            val n=lines*bitmap.width
            bitmap.getPixels(strip,0,bitmap.width,0,y,bitmap.width,lines)
            view.position(0)
            view.put(strip,0,n)
            digest.update(bytes.array(),0,n*4)
        }
        return digest.digest().toList()
    }
    private fun scaled(src:Bitmap,w:Int,h:Int):Bitmap{
        val scale=minOf(1f,w.toFloat()/src.width,h.toFloat()/src.height)
        return if(scale==1f)src else Bitmap.createScaledBitmap(src,(src.width*scale).roundToInt().coerceAtLeast(1),
            (src.height*scale).roundToInt().coerceAtLeast(1),true)
    }
    fun analyze(c:Context,src:Bitmap):WindowRead{
        val thumb=scaled(src,600,960)
        val icons=try{
            val w=thumb.width
            val h=thumb.height
            val pixels=IntArray(w*h)
            thumb.getPixels(pixels,0,w,0,0,w,h)
            for(i in pixels.indices){
                val p=pixels[i]
                pixels[i]=((p shr 16 and 255)*77+(p shr 8 and 255)*150+(p and 255)*29) shr 8
            }
            IconMap.detect(pixels,w,h,src.width,src.height)
        }finally{if(thumb!==src)thumb.recycle()}
        val image=scaled(src,1440,1440)
        val lines=try{
            VisionOcr.locate(c,image,icons.isEmpty()).map{
                val b=it.box
                it.copy(box=PixelBox(b.x*src.width/image.width,b.y*src.height/image.height,
                    b.right*src.width/image.width,b.bottom*src.height/image.height))
            }
        }finally{if(image!==src)image.recycle()}
        return WindowRead(emptyList(),lines,src.width,src.height,icons)
    }
    fun describe(frame:WindowRead)=listOf(VisualPlan.summary(frame.lines,frame.height),IconMap.summary(frame))
        .filter{it.isNotBlank()}.joinToString("\n")
}
