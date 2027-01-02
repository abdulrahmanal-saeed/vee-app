package app.vee

import android.graphics.*
import kotlin.math.*

/**
 * The whole Vee in 2D with Android's Canvas: the same layers, shapes and colours as render() in
 * "Claude Duet/rig/vee-rig.js" (shadow, rings and their light dot, ears, glass shell, screen and face,
 * highlight, all 21 wardrobe pieces, particles). Coordinates are rig units: a 1000 x 1000 box, shell
 * centre (500,500), radius 300. No GL, no model file and no bitmaps per frame: gradients are cached
 * per colour and every shape is a vector path, so a frame is a few dozen cheap draw calls.
 *
 * One instance per drawing thread (it keeps its own paints).
 */
internal class VeeArt {
    private val face=VeeFace()
    private val fill=Paint(Paint.ANTI_ALIAS_FLAG)
    private val line=Paint(Paint.ANTI_ALIAS_FLAG).apply { style=Paint.Style.STROKE; strokeCap=Paint.Cap.ROUND; strokeJoin=Paint.Join.ROUND }
    private val path=Path()
    private val m=Matrix()
    private val pt=FloatArray(3)
    private val shellClip=Path().apply { addCircle(500f,500f,300f,Path.Direction.CW) }
    private val scarfDash=DashPathEffect(floatArrayOf(26f,18f),0f)
    private val muffDash=DashPathEffect(floatArrayOf(4f,14f),0f)

    // gradients that only change with the shell colour
    private var tone=0
    private var shell:Shader?=null
    private var glass:Shader?=null
    private var floor:Shader?=null
    private val sunGlow=RadialGradient(500f,500f,470f,intArrayOf(0x8CFFD27A.toInt(),0x2EFFB547,0x00FFB547),floatArrayOf(0f,.6f,1f),Shader.TileMode.CLAMP)
    private val soft=RadialGradient(0f,0f,1f,intArrayOf(0x99FFFFFF.toInt(),0x73FFFFFF,0x00FFFFFF),floatArrayOf(0f,.55f,1f),Shader.TileMode.CLAMP)
    private val ears=HashMap<String,Shader>()
    private var cotton:Shader?=null
    private var wool:Shader?=null

    private fun alpha(c:Int,a:Float)=(c and 0xffffff) or ((a.coerceIn(0f,1f)*((c ushr 24) and 0xff)).roundToInt() shl 24)
    private fun mix(a:Int,b:Int,t:Float)=VeeColor.mix(a,b,t)
    private fun col(hex:Long)=hex.toInt()

    private fun colours(accent:Int){
        if(shell!=null && tone==accent) return
        tone=accent
        // rig: radialGradient cx .4 cy .32 r .78 over the shell's box (200..800)
        shell=RadialGradient(440f,392f,468f,
            intArrayOf(mix(accent,VeeColor.WHITE,.84f),mix(accent,VeeColor.WHITE,.58f),mix(accent,VeeColor.WHITE,.3f),mix(accent,VeeColor.WHITE,.12f)),
            floatArrayOf(0f,.5f,.86f,1f),Shader.TileMode.CLAMP)
        glass=RadialGradient(500f,530f,330f,intArrayOf(0x00FFFFFF,0x00FFFFFF,0x59FFFFFF),floatArrayOf(0f,.6f,1f),Shader.TileMode.CLAMP)
        val f=mix(accent,0xFF3A3550.toInt(),.75f)
        floor=RadialGradient(0f,0f,1f,intArrayOf(alpha(f,.42f),alpha(f,0f)),null,Shader.TileMode.CLAMP)
    }

    private fun earShader(style:String)=ears.getOrPut(style){
        val (c,s)=when(style){
            "gold" -> intArrayOf(col(0xFFF3DFA6),col(0xFFC9A453),col(0xFF9C7A34)) to floatArrayOf(0f,.5f,1f)
            "copper" -> intArrayOf(col(0xFFF4C3A0),col(0xFFC0703F),col(0xFF8A4A24)) to floatArrayOf(0f,.5f,1f)
            "ice" -> intArrayOf(col(0xF2FFFFFF),col(0x73D8F0FF),col(0xB3A9D6F5)) to floatArrayOf(0f,.5f,1f)
            else -> intArrayOf(col(0xFFFBFBFD),col(0xFFC3C3CC),col(0xFFEEEEF3),col(0xFF8D8D99)) to floatArrayOf(0f,.45f,.7f,1f)
        }
        LinearGradient(0f,0f,1f,1f,c,s,Shader.TileMode.CLAMP)
    }

    /** Soft fabric as a small repeating tile (the rig's knit() patterns), drawn once. */
    private fun fabric(kind:String):Shader {
        (if(kind=="cotton") cotton else wool)?.let { return it }
        val w=if(kind=="cotton") 16 else 22; val h=if(kind=="cotton") 16 else 20
        val bmp=Bitmap.createBitmap(w*2,h*2,Bitmap.Config.ARGB_8888)
        val c=Canvas(bmp); c.scale(2f,2f)
        val p=Paint(Paint.ANTI_ALIAS_FLAG)
        if(kind=="cotton"){
            c.drawColor(col(0xFFEDE3D3))
            p.style=Paint.Style.STROKE; p.strokeWidth=1.5f; p.color=alpha(col(0xFFD8CBB6),.5f)
            c.drawLine(0f,8f,16f,8f,p); c.drawLine(8f,0f,8f,16f,p)
            p.style=Paint.Style.FILL; p.color=alpha(VeeColor.WHITE,.35f); c.drawCircle(4f,4f,1.5f,p)
        } else {
            c.drawColor(col(0xFFE9A23B))
            p.style=Paint.Style.STROKE; p.strokeCap=Paint.Cap.ROUND; p.strokeJoin=Paint.Join.ROUND
            p.strokeWidth=4f; p.color=alpha(col(0xFFD48A2A),.8f)
            c.drawPath(Path().apply { moveTo(2f,2f); lineTo(11f,16f); lineTo(20f,2f) },p)
            p.strokeWidth=2f; p.color=alpha(VeeColor.WHITE,.25f); c.drawLine(5f,4f,11f,13f,p)
        }
        val s=BitmapShader(bmp,Shader.TileMode.REPEAT,Shader.TileMode.REPEAT).apply { setLocalMatrix(Matrix().apply { setScale(.5f,.5f) }) }
        if(kind=="cotton") cotton=s else wool=s
        return s
    }

    // ------------------------------------------------------------------ small drawing helpers
    private fun fillPath(c:Canvas,d:String,color:Int,a:Float=1f){ fill.shader=null; fill.color=alpha(color,a); c.drawPath(SvgPath.path(d),fill) }
    private fun strokePath(c:Canvas,d:String,color:Int,w:Float,a:Float=1f,round:Boolean=true,effect:PathEffect?=null){
        line.strokeWidth=w; line.color=alpha(color,a); line.strokeCap=if(round) Paint.Cap.ROUND else Paint.Cap.BUTT
        line.pathEffect=effect
        c.drawPath(SvgPath.path(d),line)
        line.pathEffect=null; line.strokeCap=Paint.Cap.ROUND
    }
    private fun circle(c:Canvas,x:Float,y:Float,r:Float,color:Int,a:Float=1f){ fill.shader=null; fill.color=alpha(color,a); c.drawCircle(x,y,r,fill) }
    private fun rrect(c:Canvas,x:Float,y:Float,w:Float,h:Float,r:Float,color:Int){ fill.shader=null; fill.color=color; c.drawRoundRect(x,y,x+w,y+h,r,r,fill) }

    /**
     * Draw one frame. The canvas must already map rig units to pixels (see [frame]).
     * [worn] is slot -> piece from the wardrobe; the pose may add pieces of its own (glasses while searching).
     */
    fun draw(c:Canvas,p:VeePose,accent:Int,worn:Map<String,String>,ear:String,sec:Float,shadow:Boolean=true){
        colours(accent)
        val wear=VeeLook.ITEMS.filter { worn[it.slot]==it.id || it.id in p.acc }
        val faceAcc=wear.filter { it.slot=="face" }.map { it.id }
        val ringCol=p.ringColor ?: if(p.weather=="sun") col(0xFFFFD98A) else if(p.weather=="rain") mix(accent,col(0xFFBFE6FF),.75f) else mix(accent,VeeColor.WHITE,.7f)

        if(p.weather=="sun"){ fill.shader=sunGlow; fill.alpha=255; c.drawCircle(500f,500f,470f,fill); fill.shader=null }
        if(shadow){
            val h=clamp(-p.y/200,-.3f,1f); val k=1-.35f*h
            m.setScale(250*k,34*k); m.postTranslate(500+p.x*.6f,930f)
            floor!!.setLocalMatrix(m)
            fill.shader=floor; fill.alpha=(255*clamp(1-.5f*h,.3f,1f)).roundToInt()
            c.drawOval(500+p.x*.6f-250*k,930-34*k,500+p.x*.6f+250*k,930+34*k,fill)
            fill.shader=null; fill.alpha=255
        }

        c.save()
        c.translate(p.x,p.y); c.rotate(p.tilt,500f,500f); c.scale(p.sx,p.sy,500f,500f)

        for(it in wear) behind(c,it.id,p,accent)
        // light dots behind her, then the back half of the rings
        if(p.ringComet) comets(c,p,false)
        for(r in VeeRig.RINGS){
            ring(r,p,false)
            line.strokeWidth=4f; line.color=alpha(ringCol,.45f*p.ringGlow); c.drawPath(path,line)
        }
        if(p.spin!=null) for(side in SIDES) VeeRig.earPos(p,side).let { if(it.z<=0f) ear(c,it,ear) }

        // glass shell
        fill.shader=shell; fill.alpha=255; c.drawCircle(500f,500f,300f,fill)
        fill.shader=glass; c.drawCircle(500f,500f,300f,fill); fill.shader=null
        line.strokeWidth=4f; line.color=alpha(mix(accent,VeeColor.WHITE,.45f),.7f); c.drawCircle(500f,500f,298f,line)
        fill.color=mix(accent,VeeColor.WHITE,.7f); c.drawRoundRect(448f,226f,552f,252f,13f,13f,fill)
        line.strokeWidth=3f; line.color=mix(accent,VeeColor.WHITE,.35f); c.drawRoundRect(448f,226f,552f,252f,13f,13f,line)
        strokePath(c,"M280,650 A282,282 0 0 0 720,650",VeeColor.WHITE,6f,.35f,round=false)

        for(side in SIDES) VeeRig.earPos(p,side).let { if(it.z>0f) ear(c,it,ear) }

        // screen and face; it slides and narrows toward where she looks, and hides when she turns away
        val s=VeeRig.screenAt(p)
        if(s[4]==0f){
            c.save()
            c.translate(500+s[0],500+s[1]); c.scale(s[2],s[3]); c.translate(-500f,-500f)
            face.drawScreen(c,p,accent,faceAcc)
            c.restore()
        }

        // front half of the rings, with a soft glow, and the light dot
        val g=clamp(p.ringGlow,0f,1.3f)
        for(r in VeeRig.RINGS){
            ring(r,p,true)
            line.strokeWidth=18f; line.color=alpha(ringCol,.18f*g); c.drawPath(path,line)
            line.strokeWidth=5f; line.color=alpha(ringCol,g); c.drawPath(path,line)
        }
        if(p.ringComet) comets(c,p,true)

        // highlight on the glass
        c.save(); c.clipPath(shellClip)
        c.save(); c.rotate(-34f,392f,318f)
        m.setScale(124f,76f); m.postTranslate(392f,318f); soft.setLocalMatrix(m)
        fill.shader=soft; fill.alpha=255; c.drawOval(268f,242f,516f,394f,fill); fill.shader=null
        c.restore()
        c.save(); c.rotate(-34f,380f,314f); fill.color=alpha(VeeColor.WHITE,.85f); c.drawOval(340f,298f,420f,330f,fill); c.restore()
        c.restore()

        for(it in wear) if(it.slot!="face") piece(c,it.id,p,accent,sec)
        c.restore()

        if(p.fx.particles) face.drawParticles(c,p,accent)
    }

    private fun ring(r:FloatArray,p:VeePose,front:Boolean){
        path.reset()
        val a0=if(front) 0f else PIf;
        for(i in 0..48){
            VeeRig.ringPoint(r,a0+PIf*i/48,p.ringTilt,p.ringScale,pt)
            if(i==0) path.moveTo(pt[0],pt[1]) else path.lineTo(pt[0],pt[1])
        }
    }
    private fun comets(c:Canvas,p:VeePose,front:Boolean){
        VeeRig.RINGS.forEachIndexed { i,r ->
            VeeRig.ringPoint(r,(p.ringPhase+i*.5f)*PIf*2,p.ringTilt,p.ringScale,pt)
            if(front && pt[2]>0f){ circle(c,pt[0],pt[1],18f,VeeColor.WHITE,.28f); circle(c,pt[0],pt[1],9f,VeeColor.WHITE) }
            else if(!front && pt[2]<=0f) circle(c,pt[0],pt[1],7f,VeeColor.WHITE,.5f)
        }
    }

    private fun ear(c:Canvas,e:VeeRig.Ear,style:String){
        val rx=VeeRig.EAR_RX*e.k; val ry=VeeRig.EAR_RY
        m.setScale(2*rx,2*ry); m.postTranslate(e.cx-rx,e.cy-ry)
        val sh=earShader(style); sh.setLocalMatrix(m)
        fill.shader=sh; fill.alpha=255
        c.drawOval(e.cx-rx,e.cy-ry,e.cx+rx,e.cy+ry,fill); fill.shader=null
        if(style=="ice"){ line.strokeWidth=4f; line.color=VeeColor.WHITE; c.drawOval(e.cx-rx,e.cy-ry,e.cx+rx,e.cy+ry,line) }
        val ix=e.cx+e.s*10*e.k; val irx=VeeRig.EAR_RX*.55f*e.k; val iry=VeeRig.EAR_RY*.78f
        line.strokeWidth=4f; line.color=alpha(col(0xFF9C9CA8),.7f); c.drawOval(ix-irx,e.cy-iry,ix+irx,e.cy+iry,line)
        val hx=e.cx-e.s*14*e.k
        fill.color=alpha(VeeColor.WHITE,if(style=="gold") .25f else .8f); c.drawOval(hx-8*e.k,e.cy-78,hx+8*e.k,e.cy-2,fill)
    }

    // ------------------------------------------------------------------ wardrobe
    /** Pieces that sit behind her body: the hood's back and the cape. */
    private fun behind(c:Canvas,id:String,p:VeePose,accent:Int){
        when(id){
            "hoodie" -> {
                fill.shader=fabric("cotton"); fill.alpha=255
                c.drawPath(SvgPath.path("M150,560 C140,300 290,130 500,126 C710,130 860,300 850,560 C860,700 820,800 780,850 Q500,890 220,850 C180,800 140,700 150,560 Z"),fill)
                fill.shader=null
                strokePath(c,"M220,850 Q500,890 780,850",col(0xFFD2C3AA),14f)
            }
            "cape" -> {
                val a=mix(accent,col(0xFF140F2E),.55f); val b=mix(accent,col(0xFF140F2E),.3f)
                fillPath(c,"M240,560 C190,700 150,840 118,960 Q220,930 300,968 Q400,930 500,972 Q600,930 700,968 Q780,930 882,960 C850,840 810,700 760,560 Z",a)
                strokePath(c,"M300,968 Q400,930 500,972 Q600,930 700,968",col(0xFFF2C14E),10f,round=false)
                strokePath(c,"M118,960 Q220,930 300,968 M700,968 Q780,930 882,960",col(0xFFF2C14E),10f,round=false)
                strokePath(c,"M330,640 C300,760 280,860 300,960 M670,640 C700,760 720,860 700,960",b,12f,.7f,round=false)
            }
        }
    }

    /** Head, ears, body and charm pieces (face pieces ride on the screen, in VeeFace). */
    private fun piece(c:Canvas,id:String,p:VeePose,accent:Int,sec:Float){
        val gold=col(0xFFF2C14E); val dark=col(0xFF2B2840)
        when(id){
            "nightcap" -> {
                val a=mix(accent,col(0xFF1B1636),.35f); val b=mix(accent,VeeColor.WHITE,.75f)
                c.save(); c.rotate(-14f,500f,210f)
                fillPath(c,"M318,262 C330,150 430,95 540,80 C640,66 720,120 760,190 C700,150 640,150 610,175 C660,200 690,235 682,262 Z",a)
                strokePath(c,"M540,80 C600,70 660,92 712,140",b,14f,.55f)
                strokePath(c,"M395,150 C460,112 540,100 600,108",b,14f,.55f)
                rrect(c,304f,240f,392f,52f,26f,b); circle(c,770f,205f,38f,b)
                c.restore()
            }
            "partyhat" -> {
                c.save(); c.rotate(12f,520f,200f)
                fillPath(c,"M430,232 L520,40 L610,232 Z",col(0xFFFFB84D))
                fillPath(c,"M466,155 L540,128 L552,155 L476,183 Z M447,196 L570,152 L585,186 L460,232 Z",mix(accent,VeeColor.WHITE,.2f),.85f)
                circle(c,520f,40f,26f,col(0xFFFF6FA8))
                strokePath(c,"M424,232 Q520,252 616,232",VeeColor.WHITE,12f)
                c.restore()
            }
            "grad" -> {
                fillPath(c,"M392,212 Q500,172 608,212 L600,262 Q500,236 400,262 Z",col(0xFF23203A))
                fillPath(c,"M290,180 L500,110 L710,180 L500,250 Z",col(0xFF2D2A48))
                strokePath(c,"M290,180 L500,110 L710,180 L500,250 Z",mix(accent,VeeColor.WHITE,.5f),4f,.6f)
                circle(c,500f,180f,12f,gold)
                strokePath(c,"M500,180 Q620,190 650,262",gold,7f,round=false)
                fillPath(c,"M640,258 L660,258 L668,312 L632,312 Z",gold)
            }
            "cap" -> {
                val a=mix(accent,VeeColor.WHITE,.15f); val d=mix(accent,VeeColor.BLACK,.25f)
                fillPath(c,"M268,330 C262,200 370,140 500,140 C630,140 738,200 732,330 C640,300 360,300 268,330 Z",a)
                strokePath(c,"M500,142 L500,312",d,5f,.5f,round=false)
                circle(c,500f,146f,14f,d)
                fillPath(c,"M268,326 C360,296 640,296 732,326 C760,346 700,380 500,372 C300,380 240,346 268,326 Z",d)
            }
            "headset" -> {
                strokePath(c,"M232,430 C232,170 768,170 768,430",dark,26f)
                strokePath(c,"M232,430 C232,170 768,170 768,430",col(0xFF5C5878),8f,.7f)
                strokePath(c,"M770,560 C770,660 700,700 610,690",dark,12f)
                rrect(c,566f,672f,56f,34f,17f,dark); circle(c,580f,689f,6f,col(0xFF7CF5C8))
            }
            "hoodie" -> {
                val d=col(0xFFC9B89C)
                fillPath(c,"M150,560 C140,300 290,130 500,126 C710,130 860,300 850,560 L790,560 C790,330 670,196 500,196 C330,196 210,330 210,560 Z",col(0xFFE6DAC6))
                strokePath(c,"M210,560 C210,330 330,196 500,196 C670,196 790,330 790,560",d,12f,.7f,round=false)
                strokePath(c,"M150,560 C140,300 290,130 500,126 C710,130 860,300 850,560",VeeColor.WHITE,6f,.35f,round=false)
                strokePath(c,"M330,740 C300,800 320,860 300,900 M670,740 C700,800 680,860 700,900",d,8f)
                circle(c,300f,906f,12f,col(0xFFE2B652)); circle(c,700f,906f,12f,col(0xFFE2B652))
            }
            "beanie" -> {
                fill.shader=fabric("knit"); fill.alpha=255
                c.drawPath(SvgPath.path("M262,342 C255,182 380,140 500,140 C620,140 745,182 738,342 Z"),fill); fill.shader=null
                strokePath(c,"M330,200 C360,180 400,170 430,166 M570,166 C600,170 640,180 670,200",col(0xFFF6C66B),10f,.7f)
                fillPath(c,"M248,318 C360,288 640,288 752,318 L748,374 C640,344 360,344 252,374 Z",col(0xFFC9822A))
                line.strokeWidth=6f; line.color=alpha(col(0xFFA86A1E),.6f)
                for(x in 290..690 step 50){ val y=312-abs(500-x)*.02f; c.drawLine(x.toFloat(),y,x.toFloat(),y+46,line) }
                circle(c,500f,138f,46f,col(0xFFFFF7EA)); circle(c,486f,124f,14f,VeeColor.WHITE)
            }
            "flowercrown" -> {
                val cols=longArrayOf(0xFFFF8FB8,0xFFFFD166,0xFFFFFFFF,0xFFC3A6FF,0xFFFF8FB8,0xFFFFD166,0xFFFFFFFF)
                for(i in 0 until 7){
                    val a=(-150+i*20)*PIf/180; val x=500+312*cos(a); val y=515+312*sin(a)
                    c.save(); c.rotate(-30f,x-22,y+14); fill.color=col(0xFF6BBF8A); c.drawOval(x-40,y+6,x-4,y+22,fill); c.restore()
                    for(k in 0 until 5){ val b=k*72*PIf/180; circle(c,x+15*cos(b),y+15*sin(b),13f,cols[i].toInt()) }
                    circle(c,x,y,9f,col(0xFFF4A259))
                }
            }
            "crown" -> {
                c.save(); c.rotate(-8f,500f,170f)
                val d="M390,222 L376,110 L444,160 L500,84 L556,160 L624,110 L610,222 Z"
                fillPath(c,d,gold); strokePath(c,d,col(0xFFC9962B),6f)
                rrect(c,386f,200f,228f,34f,10f,col(0xFFD9A836))
                circle(c,500f,217f,11f,col(0xFFFF6FA8)); circle(c,445f,217f,8f,col(0xFF7CC6FE)); circle(c,555f,217f,8f,col(0xFF7CC6FE))
                circle(c,376f,110f,10f,col(0xFFFFF1B8)); circle(c,500f,84f,12f,col(0xFFFFF1B8)); circle(c,624f,110f,10f,col(0xFFFFF1B8))
                c.restore()
            }
            "earmuffs" -> {
                val l=VeeRig.earPos(p,"L"); val r=VeeRig.earPos(p,"R")
                path.reset(); path.moveTo(l.cx,l.cy-100); path.cubicTo(l.cx,140f,r.cx,140f,r.cx,r.cy-100)
                line.strokeWidth=22f; line.color=col(0xFFF28AB2); c.drawPath(path,line)
                for(e in listOf(l,r)){
                    val rx=(VeeRig.EAR_RX+30)*e.k; val ry=VeeRig.EAR_RY-6
                    fill.color=col(0xFFFFF4F8); c.drawOval(e.cx-rx,e.cy-ry,e.cx+rx,e.cy+ry,fill)
                    line.strokeWidth=8f; line.color=col(0xFFF7B6CF); line.pathEffect=muffDash
                    c.drawOval(e.cx-rx,e.cy-ry,e.cx+rx,e.cy+ry,line); line.pathEffect=null
                }
            }
            "headphones" -> {
                val l=VeeRig.earPos(p,"L"); val r=VeeRig.earPos(p,"R")
                val hi=mix(accent,VeeColor.WHITE,.35f)
                path.reset(); path.moveTo(l.cx,l.cy-110); path.cubicTo(l.cx-10,120f,r.cx+10,120f,r.cx,r.cy-110)
                line.strokeWidth=30f; line.color=dark; c.drawPath(path,line)
                path.reset(); path.moveTo(l.cx+30,l.cy-150); path.cubicTo(l.cx+40,170f,r.cx-40,170f,r.cx-30,r.cy-150)
                line.strokeWidth=8f; line.color=alpha(hi,.8f); c.drawPath(path,line)
                val b=1+.07f*p.beat
                for(e in listOf(l,r)){
                    c.save(); c.scale(b,b,e.cx,e.cy)
                    val o=(VeeRig.EAR_RX+22)*e.k
                    fill.color=dark; c.drawRoundRect(e.cx-o,e.cy-112,e.cx+o,e.cy+112,40*e.k,40*e.k,fill)
                    val i=(VeeRig.EAR_RX+6)*e.k
                    line.strokeWidth=8+6*p.beat; line.color=mix(accent,VeeColor.WHITE,.35f+.4f*p.beat)
                    c.drawRoundRect(e.cx-i,e.cy-90,e.cx+i,e.cy+90,32*e.k,32*e.k,line)
                    c.restore()
                }
            }
            "scarf" -> {
                fillPath(c,"M232,690 C350,770 650,770 768,690 L752,742 C640,820 360,820 248,742 Z",col(0xFFD9534F))
                strokePath(c,"M260,712 C370,786 630,786 740,712",col(0xFFF7E3C4),10f,.85f,round=false,effect=scarfDash)
                fillPath(c,"M640,770 L690,770 L708,900 L650,905 Z",col(0xFFC64541))
                strokePath(c,"M650,880 l8,30 M668,882 l6,30 M686,880 l6,28",col(0xFFF7E3C4),6f)
            }
            "bowtie" -> {
                c.save(); c.translate(500f,724f)
                fillPath(c,"M-14,-8 L-92,-46 C-104,-20 -104,20 -92,46 L-14,8 Z",col(0xFFD94F70))
                fillPath(c,"M14,-8 L92,-46 C104,-20 104,20 92,46 L14,8 Z",col(0xFFD94F70))
                strokePath(c,"M-70,-24 L-70,24 M70,-24 L70,24",col(0xFFB83B5C),6f,.6f)
                rrect(c,-20f,-24f,40f,48f,12f,col(0xFFB83B5C))
                c.restore()
            }
            "suit" -> {
                c.save(); c.clipPath(shellClip)
                fillPath(c,"M180,690 L420,684 L500,820 L580,684 L820,690 L820,860 L180,860 Z",col(0xFF2E3555))
                fillPath(c,"M420,684 L500,820 L580,684 Z",col(0xFFF7F6FB))
                fillPath(c,"M486,690 L514,690 L522,716 L512,790 L500,804 L488,790 L478,716 Z",col(0xFFC64541))
                fillPath(c,"M420,684 L470,760 L440,790 Z M580,684 L530,760 L560,790 Z",col(0xFF232944))
                circle(c,600f,790f,9f,col(0xFFE9C46A))
                strokePath(c,"M640,740 l34,0",col(0xFFF7F6FB),8f)
                c.restore()
            }
            "cape" -> {
                strokePath(c,"M226,620 C330,700 670,700 774,620",gold,10f)
                circle(c,500f,682f,22f,gold); circle(c,500f,682f,10f,col(0xFFC9962B))
            }
            "lantern" -> {
                c.save(); c.rotate(4*sin(sec*1.1f),905f,492f) // it hangs from the ring and sways a little
                c.translate(905f,560f); c.scale(1.7f,1.7f)
                strokePath(c,"M0,-40 L0,0",gold,4f,round=false)
                fillPath(c,"M-36,-58 a20,20 0 1 0 16,34 a15,15 0 1 1 -16,-34 Z",gold)
                fillPath(c,"M-24,0 L24,0 L34,18 L-34,18 Z",col(0xFFC9962B))
                fillPath(c,"M-34,18 L34,18 L26,88 L-26,88 Z",gold)
                fillPath(c,"M-20,26 L20,26 L14,80 L-14,80 Z",col(0xFFFFF1B8))
                circle(c,0f,53f,10f,col(0xFFFFB84D))
                fillPath(c,"M-32,88 L32,88 L14,106 L-14,106 Z",col(0xFFC9962B))
                circle(c,0f,112f,6f,col(0xFFC9962B))
                c.restore()
            }
            "umbrella" -> {
                c.save(); c.translate(150f,0f); c.rotate(-12f,690f,150f)
                fillPath(c,"M470,190 A220,130 0 0 1 910,190 Q873,168 836,190 Q799,168 763,190 Q726,168 690,190 Q653,168 617,190 Q580,168 543,190 Q507,168 470,190 Z",col(0xFF5BC0EB))
                strokePath(c,"M690,60 Q640,120 617,190 M690,60 Q740,120 763,190",col(0xFF3A9BC8),6f,round=false)
                strokePath(c,"M690,60 L690,40",dark,8f)
                strokePath(c,"M690,190 L690,430 a26,26 0 0 1 -52,0",dark,10f)
                c.restore()
            }
            "balloon" -> {
                c.save(); c.rotate(7*sin(sec*1.3f),884f,468f) // floats a little on its string
                strokePath(c,"M884,468 C920,400 860,330 905,250",col(0xFF8A84A8),4f,round=false)
                fill.color=col(0xFFFF6FA8); c.drawOval(838f,72f,982f,248f,fill)
                fillPath(c,"M900,246 l10,-6 l10,6 Z",col(0xFFE0558F))
                c.save(); c.rotate(-20f,886f,124f); fill.color=alpha(VeeColor.WHITE,.55f); c.drawOval(870f,98f,902f,150f,fill); c.restore()
                c.restore()
            }
        }
    }

    companion object {
        private val SIDES=arrayOf("L","R")
        private val PIf=PI.toFloat()

        /** How much of the rig's box a view shows: [FULL] keeps the charms (umbrella, balloon) in; [DOT] is tighter. */
        const val FULL=1120f
        const val DOT=960f

        /** Map rig units into a w x h view: the box [span] wide, centred, fitted to the shorter side. */
        fun frame(c:Canvas,w:Float,h:Float,span:Float=FULL,zoom:Float=1f){
            val k=min(w,h)/span*zoom
            c.translate(w/2,h/2); c.scale(k,k)
            // the full box leans right for the charms; the dot's box sits a touch higher (no shadow under her)
            if(span>=FULL) c.translate(-520f,-500f) else c.translate(-510f,-490f)
        }
    }
}
