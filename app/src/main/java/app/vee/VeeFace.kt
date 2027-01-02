package app.vee

import android.graphics.*
import kotlin.math.*

// Screen rectangle of the 2D design, in rig units.
internal const val SCREEN_X=271f; internal const val SCREEN_Y=331f; internal const val SCREEN_W=458f; internal const val SCREEN_H=338f; internal const val SCREEN_R=160f
private const val SX=SCREEN_X; private const val SY=SCREEN_Y; private const val SW=SCREEN_W; private const val SH=SCREEN_H; private const val SR=SCREEN_R
private const val EYE_DX=112f; private const val EYE_Y=474f; private const val EYE_RX=38f; private const val EYE_RY=48f
private const val MOUTH_Y=556f
private const val CX=500f; private const val SCY=500f

/**
 * Draws Vee's screen (eyes, mouth, on-screen effects, face accessories) and her particles with Android's Canvas,
 * following "Claude Duet/rig/vee-rig.js" shape for shape. All coordinates are rig units (shell centre 500,500).
 * One per drawing thread: it keeps its own paints and paths.
 */
internal class VeeFace {
    private val fill=Paint(Paint.ANTI_ALIAS_FLAG)
    private val line=Paint(Paint.ANTI_ALIAS_FLAG).apply { style=Paint.Style.STROKE; strokeCap=Paint.Cap.ROUND; strokeJoin=Paint.Join.ROUND }
    private val glowBlur=BlurMaskFilter(15f,BlurMaskFilter.Blur.NORMAL)
    private val softBlur=BlurMaskFilter(10f,BlurMaskFilter.Blur.NORMAL)
    private val path=Path()
    private val screenPath=Path().apply { addRoundRect(SX,SY,SX+SW,SY+SH,SR,SR,Path.Direction.CW) }

    private fun alpha(c:Int,a:Float)=(c and 0xffffff) or ((a.coerceIn(0f,1f)*((c ushr 24) and 0xff)).roundToInt() shl 24)

    private var glassAccent=0
    private var glass:Shader?=null

    /** The screen, face, on-screen effects and face accessories, in rig units, as the rig's render() draws them. */
    fun drawScreen(canvas:Canvas,p:VeePose,accent:Int,faceAcc:List<String>){
        // screen glass
        if(glass==null || glassAccent!=accent){
            glassAccent=accent
            glass=RadialGradient(SX+.45f*SW,SY+.38f*SH,.75f*SW,
                intArrayOf(VeeColor.mix(VeeColor.SCREEN,accent,.12f),VeeColor.mix(VeeColor.SCREEN,VeeColor.BLACK,.25f),VeeColor.mix(VeeColor.SCREEN,accent,.5f)),
                floatArrayOf(0f,.7f,1f),Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(1f,SH/SW,SX+.45f*SW,SY+.38f*SH) }) }
        }
        fill.shader=glass; fill.alpha=255
        canvas.drawPath(screenPath,fill)
        fill.shader=null
        line.strokeWidth=7f; line.color=alpha(VeeColor.mix(accent,VeeColor.WHITE,.25f),.75f)
        canvas.drawPath(screenPath,line)
        // face, clipped to the screen; it shifts a little toward where she looks
        canvas.save()
        canvas.clipPath(screenPath)
        canvas.translate(p.lookX*26+p.eyeX,p.lookY*20+p.eyeY)
        val dim=1-.55f*p.screenDim
        val glowA=clamp(p.glow,0f,1.2f).coerceAtMost(1f)*dim
        for(pass in 0..1){
            val blur=pass==0
            fill.maskFilter=if(blur) glowBlur else null; line.maskFilter=if(blur) glowBlur else null
            val a=if(blur) glowA*.9f else glowA
            val gap=EYE_DX*p.eyeGap
            eye(canvas,CX-gap,p.eye,p.openL,p.eyeScale,p.lid,"L",p.eyeSpin,a)
            eye(canvas,CX+gap,p.eyeR ?: p.eye,p.openR,p.eyeScale,p.lidR ?: p.lid,"R",p.eyeSpin,a)
            if(p.fx.battery==null) mouth(canvas,p,a)
        }
        fill.maskFilter=null; line.maskFilter=null
        screenFx(canvas,p,accent,dim)
        canvas.restore()
        if(faceAcc.isNotEmpty()){
            canvas.save(); canvas.translate(p.lookX*26,p.lookY*20)
            for(id in faceAcc) faceAccessory(canvas,id,accent)
            canvas.restore()
        }
        line.strokeWidth=12f; line.color=alpha(VeeColor.WHITE,.14f)
        path.reset(); path.moveTo(CX-170,SCY-118); path.quadTo(CX-120,SCY-150,CX-20,SCY-146)
        canvas.drawPath(path,line)
    }

    private fun eye(c:Canvas,x:Float,shape:String,open:Float,s:Float,lid:Float,side:String,spin:Float,a:Float){
        c.save(); c.translate(x,EYE_Y)
        val col=alpha(VeeColor.EYE,a)
        fun stroke(w:Float){ line.strokeWidth=w*s; line.color=col; c.drawPath(path,line) }
        path.reset()
        when(shape){
            "happy" -> { path.moveTo(-34*s,14*s); path.quadTo(0f,-44*s,34*s,14*s); stroke(15f) }
            "closed" -> { path.moveTo(-34*s,-8*s); path.quadTo(0f,28*s,34*s,-8*s); stroke(13f) }
            "line" -> { fill.color=col; c.drawRoundRect(-36*s,-8*s,36*s,8*s,8*s,8*s,fill) }
            "heart" -> { c.scale(s*1.05f,s*1.05f); heart(path); fill.color=alpha(0xFFFFD3E6.toInt(),a); c.drawPath(path,fill) }
            "spiral" -> {
                c.rotate(spin)
                for(i in 0..40){ val an=i/40f*PI.toFloat()*4.2f; val r=4+i*1.05f
                    if(i==0) path.moveTo(r*cos(an)*s,r*sin(an)*s) else path.lineTo(r*cos(an)*s,r*sin(an)*s) }
                stroke(9f)
            }
            "star" -> { c.scale(s,s); sparkle(path,50f,46f,6f,14f); fill.color=col; c.drawPath(path,fill) }
            else -> {
                val wide=shape=="wide"
                val o=if(wide) max(open,1f) else open
                val rx=EYE_RX*(if(wide) 1.18f else 1f)*s
                val ry=max(5f,EYE_RY*(if(wide) 1.18f else 1f)*s*clamp(o,0f,1.3f))
                fill.color=col
                if(lid!=0f){
                    val outer=if(side=="L") -1f else 1f
                    val depth=abs(lid)*ry*1.1f
                    val yo=-ry+(if(lid>0) depth else 0f); val yi=-ry+(if(lid<0) depth else 0f)
                    val xo=outer*(rx+4); val xi=-outer*(rx+4)
                    path.moveTo(xo,yo); path.lineTo(xi,yi); path.lineTo(xi,ry+4); path.lineTo(xo,ry+4); path.close()
                    c.save(); c.clipPath(path); c.drawOval(-rx,-ry,rx,ry,fill); c.restore()
                } else c.drawOval(-rx,-ry,rx,ry,fill)
            }
        }
        c.restore()
    }

    private fun heart(p:Path){
        p.reset(); p.moveTo(0f,30f); p.cubicTo(-8f,22f,-44f,4f,-44f,-16f); p.cubicTo(-44f,-32f,-30f,-42f,-18f,-42f)
        p.cubicTo(-8f,-42f,-2f,-36f,0f,-30f); p.cubicTo(2f,-36f,8f,-42f,18f,-42f); p.cubicTo(30f,-42f,44f,-32f,44f,-16f)
        p.cubicTo(44f,4f,8f,22f,0f,30f); p.close()
    }
    /** Four-point sparkle like the rig's star eyes and glints: tip at r, waist curves through (a,b). */
    private fun sparkle(p:Path,r:Float,side:Float,a:Float,b:Float){
        p.reset(); p.moveTo(0f,-r)
        p.cubicTo(a,-b,b,-a,side,0f); p.cubicTo(b,a,a,b,0f,r)
        p.cubicTo(-a,b,-b,a,-side,0f); p.cubicTo(-b,-a,-a,-b,0f,-r); p.close()
    }

    private fun mouth(c:Canvas,p:VeePose,a:Float){
        val w=p.mouthW; val o=p.mouthOpen; val col=alpha(VeeColor.EYE,a)
        c.save(); c.translate(CX,MOUTH_Y)
        path.reset(); fill.color=col; line.color=col; line.strokeWidth=9f
        when(p.mouth){
            "none" -> {}
            "grin" -> { path.moveTo(-40*w,-4f); path.quadTo(0f,2f,40*w,-4f); path.quadTo(34*w,38+10*o,0f,40+10*o); path.quadTo(-34*w,38+10*o,-40*w,-4f); path.close(); c.drawPath(path,fill) }
            "open" -> { val cy=6+6*o; val rx=18*w+6*o; val ry=8+20*o; c.drawOval(-rx,cy-ry,rx,cy+ry,fill) }
            "o" -> { val rx=11*w; val ry=13+4*o; c.drawOval(-rx,8-ry,rx,8+ry,fill) }
            "flat" -> c.drawRoundRect(-26*w,4f,26*w,15f,5.5f,5.5f,fill)
            "small" -> { path.moveTo(-16*w,4f); path.quadTo(0f,16f,16*w,4f); c.drawPath(path,line) }
            "wavy" -> { path.moveTo(-30*w,10f); path.quadTo(-22.5f*w,-2f,-15*w,10f); path.quadTo(-7.5f*w,22f,0f,10f)
                path.quadTo(7.5f*w,-2f,15*w,10f); path.quadTo(22.5f*w,22f,30*w,10f); c.drawPath(path,line) }
            "cat" -> { path.moveTo(-26*w,4f); path.quadTo(-13*w,20f,0f,4f); path.quadTo(13*w,20f,26*w,4f); c.drawPath(path,line) }
            else -> { path.moveTo(-30*w,0f); path.quadTo(0f,4f,30*w,0f); path.quadTo(26*w,28+10*o,0f,30+10*o); path.quadTo(-26*w,28+10*o,-30*w,0f); path.close(); c.drawPath(path,fill) }
        }
        c.restore()
    }

    private fun screenFx(c:Canvas,p:VeePose,accent:Int,dim:Float){
        val fx=p.fx
        fx.battery?.let { b ->
            val lv=clamp(b,0f,1f); val x=CX-70; val y=MOUTH_Y-4; val w=140f; val h=50f
            line.maskFilter=null; line.strokeWidth=7f; line.color=alpha(VeeColor.EYE,.85f*dim)
            c.drawRoundRect(x,y,x+w,y+h,14f,14f,line)
            fill.maskFilter=null; fill.color=alpha(VeeColor.EYE,.85f*dim)
            c.drawRoundRect(x+w+4,y+15,x+w+14,y+35,4f,4f,fill)
            val gcol=fx.batteryColor ?: VeeColor.mix(0xFF3DDC97.toInt(),VeeColor.CHARGE,.15f)
            for(pass in 0..1){ fill.maskFilter=if(pass==0) glowBlur else null; fill.color=alpha(gcol,dim)
                c.drawRoundRect(x+9,y+9,x+9+(w-18)*lv,y+h-9,7f,7f,fill) }
            fill.maskFilter=null
            c.save(); c.translate(CX,y+h/2); c.scale(.9f,.9f)
            path.reset(); path.moveTo(6f,-22f); path.lineTo(-14f,4f); path.lineTo(0f,4f); path.lineTo(-6f,22f); path.lineTo(14f,-4f); path.lineTo(0f,-4f); path.close()
            fill.color=alpha(VeeColor.WHITE,(.6f+.4f*sin(fx.batteryPulse*PI.toFloat()*2))*dim); c.drawPath(path,fill)
            c.restore()
        }
        fx.dots?.let { d ->
            for(i in 0..2){
                val b=max(0f,sin((d*2-i*.18f)*PI.toFloat()*2))
                for(pass in 0..1){ fill.maskFilter=if(pass==0) glowBlur else null; fill.color=alpha(VeeColor.EYE,(.45f+.55f*b)*dim)
                    c.drawCircle(CX-40+i*40,MOUTH_Y+14-b*16,11f,fill) }
            }
            fill.maskFilter=null
        }
        fx.scan?.let { s ->
            val y=SCY-SH/2+SH*s; val col=VeeColor.mix(accent,VeeColor.WHITE,.55f)
            fill.color=alpha(col,.85f); c.drawRect(CX-SW/2,y-3,CX+SW/2,y+3,fill)
            val sc=VeeColor.mix(accent,VeeColor.WHITE,.5f)
            fill.shader=LinearGradient(0f,y-46,0f,y,alpha(sc,0f),alpha(sc,.35f),Shader.TileMode.CLAMP)
            c.drawRect(CX-SW/2,y-46,CX+SW/2,y,fill); fill.shader=null
        }
        fx.blush?.let { b -> if(b>0f){
            fill.maskFilter=softBlur; fill.color=alpha(0xFFFF8FB8.toInt(),.45f*b)
            c.drawOval(CX-184,MOUTH_Y-20,CX-116,MOUTH_Y+8,fill); c.drawOval(CX+116,MOUTH_Y-20,CX+184,MOUTH_Y+8,fill)
            fill.maskFilter=null } }
    }

    private fun faceAccessory(c:Canvas,id:String,accent:Int){
        fill.maskFilter=null; line.maskFilter=null
        when(id){
            "glasses" -> {
                line.strokeWidth=9f; line.color=0xFFE9C46A.toInt()
                c.drawCircle(CX-EYE_DX,EYE_Y,66f,line); c.drawCircle(CX+EYE_DX,EYE_Y,66f,line)
                path.reset(); path.moveTo(CX-46,EYE_Y-6); path.quadTo(CX,EYE_Y-30,CX+46,EYE_Y-6); c.drawPath(path,line)
            }
            "visor" -> {
                fill.color=alpha(0xFF0D0C18.toInt(),.92f); c.drawRoundRect(CX-205,EYE_Y-62,CX+205,EYE_Y+62,62f,62f,fill)
                line.strokeWidth=6f; line.color=VeeColor.mix(accent,VeeColor.WHITE,.55f); c.drawRoundRect(CX-205,EYE_Y-62,CX+205,EYE_Y+62,62f,62f,line)
                line.strokeWidth=8f; line.color=VeeColor.EYE
                path.reset(); path.moveTo(CX-22,EYE_Y-4); path.lineTo(CX-22,EYE_Y-16); path.arcTo(CX-22,EYE_Y-38,CX+22,EYE_Y+6,180f,180f,false); path.lineTo(CX+22,EYE_Y-4)
                c.drawPath(path,line)
                fill.color=VeeColor.EYE; c.drawRoundRect(CX-30,EYE_Y-6,CX+30,EYE_Y+38,10f,10f,fill)
            }
            "sunglasses" -> {
                line.strokeWidth=12f; line.color=0xFF1A1828.toInt()
                path.reset(); path.moveTo(CX-36,EYE_Y-22); path.quadTo(CX,EYE_Y-40,CX+36,EYE_Y-22); c.drawPath(path,line)
                for(sx in listOf(CX-EYE_DX,CX+EYE_DX)){
                    fill.shader=LinearGradient(0f,EYE_Y-50,0f,EYE_Y+54,intArrayOf(0x8C5B3F9E.toInt(),0x732A1D52,0x99E26AA0.toInt()),floatArrayOf(0f,.55f,1f),Shader.TileMode.CLAMP)
                    c.drawRoundRect(sx-72,EYE_Y-50,sx+72,EYE_Y+54,46f,46f,fill); fill.shader=null
                    line.strokeWidth=6f; line.color=0xFFF2C14E.toInt(); c.drawRoundRect(sx-72,EYE_Y-50,sx+72,EYE_Y+54,46f,46f,line)
                    line.strokeWidth=10f; line.color=alpha(VeeColor.WHITE,.35f); c.drawLine(sx-44,EYE_Y-22,sx-4,EYE_Y-36,line)
                }
            }
        }
    }

    // ------------------------------------------------------------------ particles (around her, outside the body transform)
    fun drawParticles(c:Canvas,p:VeePose,accent:Int){
        val fx=p.fx
        fill.maskFilter=null; line.maskFilter=null; fill.shader=null
        fx.zzz?.let { z ->
            line.strokeWidth=9f
            for(i in 0..2){
                val t=(z+i/3f)%1f; val x=760+t*120; val y=330-t*210; val sc=.6f+t*.8f
                line.color=alpha(VeeColor.mix(accent,VeeColor.WHITE,.35f),bump(t,0f,1f))
                c.save(); c.translate(x,y); c.scale(sc,sc)
                path.reset(); path.moveTo(-20f,-20f); path.lineTo(20f,-20f); path.lineTo(-20f,20f); path.lineTo(20f,20f); c.drawPath(path,line)
                c.restore()
            }
        }
        fx.hearts?.let { h ->
            for((dx,off,sc) in listOf(Triple(-230f,0f,1f),Triple(250f,.22f,.8f),Triple(-140f,.45f,.7f),Triple(180f,.62f,1.1f),Triple(40f,.8f,.6f))){
                val t=h-off; if(t<0 || t>.5f) continue
                val u=t/.5f; val k=sc*(.6f+u*.5f)
                c.save(); c.translate(500+dx+sin(u*6)*20,300-u*260); c.scale(k,k)
                heart(path); fill.color=alpha(0xFFFF8FB8.toInt(),bump(u,0f,1f)); c.drawPath(path,fill); c.restore()
            }
        }
        fx.sparkle?.let { t -> if(t>0f){
            for((dx,dy,k) in listOf(Triple(-320f,-200f,1f),Triple(330f,-170f,.8f),Triple(-280f,160f,.6f),Triple(300f,190f,.9f),Triple(0f,-360f,.7f),Triple(-380f,-20f,.5f))){
                val sc=k*bump(t,0f,1f)*1.2f
                if(sc<=0f) continue
                c.save(); c.translate(500+dx*(.8f+t*.3f),500+dy*(.8f+t*.3f)); c.rotate(t*90)
                c.save(); c.scale(sc,sc); sparkle(path,30f,30f,4f,8f); fill.color=VeeColor.WHITE; c.drawPath(path,fill); c.restore()
                c.scale(sc*.75f,sc*.75f); fill.color=VeeColor.mix(accent,VeeColor.WHITE,.6f); c.drawPath(path,fill)
                c.restore()
            }
        } }
        fx.waves?.let { w -> if(w>0f){
            line.strokeWidth=10f
            for(i in 0..2){
                val u=(fx.wavesPhase+i/3f)%1f; val r=60+u*150
                line.color=alpha(VeeColor.mix(accent,VeeColor.WHITE,.3f),w*(1-u))
                c.drawArc(840+r*.25f-r,500-r,840+r*.25f+r,500+r,-90f,180f,false,line)
            }
        } }
        fx.check?.let { t -> if(t>0f){
            c.save(); c.translate(800f,250f); val s=.8f+.2f*bump(t,0f,.6f); c.scale(s,s)
            val a=min(1f,t*3)
            fill.color=alpha(VeeColor.WHITE,.9f*a); c.drawCircle(0f,0f,62f,fill)
            line.strokeWidth=8f; line.color=alpha(VeeColor.mix(accent,0xFF2FBF71.toInt(),.75f),a); c.drawCircle(0f,0f,62f,line)
            path.reset(); path.moveTo(-28f,2f); path.lineTo(-8f,22f); path.lineTo(30f,-20f)
            val len=150*ease(t*1.6f)
            line.strokeWidth=13f; line.color=alpha(0xFF2FBF71.toInt(),a)
            line.pathEffect=DashPathEffect(floatArrayOf(max(.01f,len),200f),0f); c.drawPath(path,line); line.pathEffect=null
            c.restore()
        } }
        fx.notes?.let { n ->
            for((dx,off,k) in listOf(Triple(-300f,0f,1f),Triple(320f,.33f,.85f),Triple(-220f,.66f,.7f))){
                val u=(n+off)%1f
                c.save(); c.translate(500+dx+sin(u*7)*26,520-u*380); c.scale(k,k); c.rotate(sin(u*6)*14)
                fill.color=alpha(VeeColor.mix(accent,0xFF2A2140.toInt(),.25f),bump(u,0f,1f))
                c.save(); c.rotate(-20f,-14f,22f); c.drawOval(-32f,9f,4f,35f,fill); c.restore()
                c.drawRect(0f,-40f,7f,22f,fill)
                path.reset(); path.moveTo(3f,-40f); path.quadTo(30f,-30f,28f,-6f); path.quadTo(22f,-22f,3f,-24f); path.close(); c.drawPath(path,fill)
                c.restore()
            }
        }
        fx.dizzy?.let { d ->
            val a=fx.dizzyAmt ?: 1f
            for(i in 0..3){
                val an=(d*2+i/4f)*PI.toFloat()*2
                val sc=.7f+.3f*sin(an)
                c.save(); c.translate(500+250*cos(an),175+48*sin(an)); c.scale(sc,sc)
                path.reset(); val pts=floatArrayOf(0f,-26f,7f,-8f,26f,-8f,11f,4f,16f,24f,0f,12f,-16f,24f,-11f,4f,-26f,-8f,-7f,-8f)
                path.moveTo(pts[0],pts[1]); for(j in 2 until pts.size step 2) path.lineTo(pts[j],pts[j+1]); path.close()
                fill.color=alpha(0xFFFFD166.toInt(),a); c.drawPath(path,fill)
                line.strokeWidth=3f; line.color=alpha(0xFFE9A23B.toInt(),a); c.drawPath(path,line)
                c.restore()
            }
        }
        if(fx.weather=="rain"){ // soft drops of light falling around the glass
            line.strokeWidth=8f
            for(i in 0 until 14){
                val x=130f+((i*271)%740); val u=(fx.rain*(1+(i%3)*.25f)+i*.137f)%1f; val y=60+u*880
                line.color=alpha(VeeColor.mix(accent,0xFF8FD0FF.toInt(),.65f),.85f*bump(u,0f,1f))
                c.drawLine(x,y,x-6,y+26,line)
            }
        }
        if(fx.weather=="sun"){ // warm glints running along the front of the rings
            for(i in 0..2){
                val rot=(if(i%2==0) 15f else -15f)+p.ringTilt
                val ang=(fx.sun+i/3f)*PI.toFloat()*2
                if(sin(ang)<=0f) continue
                val a=rot*PI.toFloat()/180; val px=392*p.ringScale*cos(ang); val py=118*p.ringScale*sin(ang)
                val k=.6f+.4f*sin(fx.sun*12+i)
                c.save(); c.translate(500+px*cos(a)-py*sin(a),552+px*sin(a)+py*cos(a)); c.scale(k,k)
                sparkle(path,24f,24f,3f,6f); fill.color=0xFFFFE7A3.toInt(); c.drawPath(path,fill); c.restore()
            }
        }
        fx.question?.let { t -> if(t>0f){
            c.save(); c.translate(790f,230f); c.rotate(10*sin(t*6))
            val col=alpha(VeeColor.mix(accent,VeeColor.WHITE,.25f),min(1f,t*3))
            path.reset(); path.moveTo(-26f,-30f); path.cubicTo(-26f,-62f,26f,-62f,26f,-30f); path.cubicTo(26f,-6f,0f,-4f,0f,18f)
            line.strokeWidth=16f; line.color=col; c.drawPath(path,line)
            fill.color=col; c.drawCircle(0f,48f,10f,fill)
            c.restore()
        } }
    }
}
