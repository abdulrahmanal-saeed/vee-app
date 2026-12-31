package app.vee

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.*


/** Render the cutout on a deformable grid. Only the eye areas follow a touch. */
class Orb(context:Context,val side:Int):View(context){
    private val face=floatingFace(resources,side)
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glow=Paint(Paint.ANTI_ALIAS_FLAG)
    private val n=40
    private val mesh=FloatArray((n+1)*(n+1)*2)
    private val weights=FloatArray(mesh.size/2)
    var tint=context.accent
        set(value){ field=value;ink.colorFilter=shellFilter(value);invalidate() }
    var shift=0f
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
        moveTo(.82f*side,.61f*side)
        lineTo(.73f*side,.75f*side)
        lineTo(.80f*side,.75f*side)
        lineTo(.77f*side,.85f*side)
        lineTo(.88f*side,.70f*side)
        lineTo(.81f*side,.70f*side)
        close()
    }
    init {
        tint=context.accent
        contentDescription="فتح Vee"
        for(j in 0..n) for(i in 0..n) {
            val dx=(abs(i.toFloat()/n-.5f)-.17f)/.16f
            val dy=(j.toFloat()/n-.46f)/.17f
            weights[j*(n+1)+i]=((1.25f-dx*dx-dy*dy)*2).coerceIn(0f,1f)
        }
    }
    override fun onDraw(canvas:Canvas){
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
        canvas.translate(shift,0f)
        canvas.rotate(tilt,r,r)
        canvas.scale(compact,compact,r,r)
        ink.alpha=((1f-.32f*closed)*255).roundToInt()
        var k=0
        for(j in 0..n) for(i in 0..n){
            val weight=weights[k/2]
            val squash=if(i<n/2) max(closed,wink) else closed
            val x=i.toFloat()/n
            val y=j.toFloat()/n
            mesh[k++]=(x+weight*gazeX*.026f*(1f-squash))*side
            mesh[k++]=(y+weight*((.47f-y)*squash*.94f+gazeY*.024f*(1f-squash)))*side
        }
        canvas.drawBitmapMesh(face,n,n,mesh,0,null,0,ink)
        if(closed>0f || wink>0f){
            for(i in 0..1){
                val amount=if(i==0) max(wink,closed) else closed
                if(amount<=0f) continue
                val cx=side*(if(i==0) .33f else .67f)
                val cy=side*.47f
                glow.color=Color.rgb(32,30,54)
                glow.alpha=(amount*230).toInt()
                canvas.drawOval(cx-.078f*side,cy-.047f*side,cx+.078f*side,cy+.047f*side,glow)
                glow.color=Color.rgb(230,228,255)
                glow.alpha=(amount*229).toInt()
                glow.style=Paint.Style.STROKE
                glow.strokeWidth=1.65f*d
                glow.strokeCap=Paint.Cap.ROUND
                canvas.drawArc(cx-.055f*side,cy-.054f*side,cx+.055f*side,cy+.016f*side,14f,152f,false,glow)
                glow.style=Paint.Style.FILL
            }
        }
        if(spark>0f){
            glow.color=Color.rgb(22,109,85)
            glow.alpha=(spark*246).toInt()
            canvas.drawCircle(.80f*side,.73f*side,.137f*side,glow)
            glow.color=Color.WHITE
            glow.alpha=(spark*255).toInt()
            canvas.drawPath(bolt,glow)
        }
        if(pulse>0f){
            val x=if(onRight) side*.095f else side*.905f
            glow.color=Color.WHITE
            glow.alpha=(pulse*245).toInt()
            canvas.drawOval(x-d*1.7f,r-d*6,x+d*1.7f,r+d*6,glow)
            glow.alpha=(pulse*80).toInt()
            canvas.drawCircle(x,r,d*9,glow)
        }
        canvas.restore()
    }
}


