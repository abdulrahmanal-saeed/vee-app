package app.vee

import android.graphics.Path
import kotlin.math.*

/** Where a parsed SVG path goes: an Android Path in the app, a plain recorder in the JVM tests. */
internal interface PathSink {
    fun moveTo(x:Float,y:Float)
    fun lineTo(x:Float,y:Float)
    fun quadTo(x1:Float,y1:Float,x:Float,y:Float)
    fun cubicTo(x1:Float,y1:Float,x2:Float,y2:Float,x:Float,y:Float)
    fun close()
}

/**
 * A small SVG path-data reader (M L H V C S Q T A Z, absolute and relative), so the 2D Vee can use the
 * rig's own shapes from "Claude Duet/rig/vee-rig.js" as written. Arcs become cubic curves.
 * Parsed paths are cached, so each shape is read once per process.
 */
internal object SvgPath {
    private val cache=HashMap<String,Path>()

    fun path(d:String):Path = synchronized(cache){ cache.getOrPut(d){ Path().also { parse(d,AndroidSink(it)) } } }

    private class AndroidSink(val p:Path):PathSink {
        override fun moveTo(x:Float,y:Float)=p.moveTo(x,y)
        override fun lineTo(x:Float,y:Float)=p.lineTo(x,y)
        override fun quadTo(x1:Float,y1:Float,x:Float,y:Float)=p.quadTo(x1,y1,x,y)
        override fun cubicTo(x1:Float,y1:Float,x2:Float,y2:Float,x:Float,y:Float)=p.cubicTo(x1,y1,x2,y2,x,y)
        override fun close()=p.close()
    }

    /** Numbers and command letters, in order. */
    internal fun tokens(d:String):List<Any> {
        val out=ArrayList<Any>()
        var i=0
        while(i<d.length){
            val c=d[i]
            when {
                c.isLetter() && c!='e' && c!='E' -> { out+=c; i++ }
                c=='-' || c=='+' || c=='.' || c.isDigit() -> {
                    val start=i
                    if(c=='-' || c=='+') i++
                    var dot=false
                    while(i<d.length){
                        val ch=d[i]
                        if(ch.isDigit()) i++
                        else if(ch=='.' && !dot){ dot=true; i++ }
                        else if((ch=='e' || ch=='E') && i+1<d.length){
                            i++; if(d[i]=='-' || d[i]=='+') i++
                        } else break
                    }
                    out+=d.substring(start,i).toFloat()
                }
                else -> i++
            }
        }
        return out
    }

    fun parse(d:String,sink:PathSink){
        val t=tokens(d)
        var i=0
        var cmd=' '
        var x=0f; var y=0f; var sx=0f; var sy=0f
        var cx=0f; var cy=0f // last control point, for S and T
        var last=' '
        fun num():Float = (t[i++] as Float)
        fun more()=i<t.size && t[i] is Float
        while(i<t.size){
            if(t[i] is Char){ cmd=t[i] as Char; i++ }
            else if(cmd==' ') { i++; continue }
            val rel=cmd.isLowerCase()
            val ox=if(rel) x else 0f; val oy=if(rel) y else 0f
            when(cmd.uppercaseChar()){
                'M' -> {
                    x=ox+num(); y=oy+num(); sx=x; sy=y; sink.moveTo(x,y)
                    cmd=if(rel) 'l' else 'L' // further pairs are lines
                    last='M'
                }
                'L' -> { x=ox+num(); y=oy+num(); sink.lineTo(x,y); last='L' }
                'H' -> { x=ox+num(); sink.lineTo(x,y); last='L' }
                'V' -> { y=(if(rel) y else 0f)+num(); sink.lineTo(x,y); last='L' }
                'C' -> {
                    val x1=ox+num(); val y1=oy+num(); val x2=ox+num(); val y2=oy+num(); x=ox+num(); y=oy+num()
                    sink.cubicTo(x1,y1,x2,y2,x,y); cx=x2; cy=y2; last='C'
                }
                'S' -> {
                    val x1=if(last=='C') 2*x-cx else x; val y1=if(last=='C') 2*y-cy else y
                    val x2=ox+num(); val y2=oy+num(); x=ox+num(); y=oy+num()
                    sink.cubicTo(x1,y1,x2,y2,x,y); cx=x2; cy=y2; last='C'
                }
                'Q' -> {
                    val x1=ox+num(); val y1=oy+num(); x=ox+num(); y=oy+num()
                    sink.quadTo(x1,y1,x,y); cx=x1; cy=y1; last='Q'
                }
                'T' -> {
                    val x1=if(last=='Q') 2*x-cx else x; val y1=if(last=='Q') 2*y-cy else y
                    x=ox+num(); y=oy+num()
                    sink.quadTo(x1,y1,x,y); cx=x1; cy=y1; last='Q'
                }
                'A' -> {
                    val rx=num(); val ry=num(); val rot=num(); val large=num()!=0f; val sweep=num()!=0f
                    val ex=ox+num(); val ey=oy+num()
                    arc(sink,x,y,rx,ry,rot,large,sweep,ex,ey)
                    x=ex; y=ey; last='A'
                }
                'Z' -> { sink.close(); x=sx; y=sy; last='Z' }
                else -> i++
            }
            if(cmd.uppercaseChar()=='Z' && more()) cmd=' ' // stray numbers after Z are ignored
        }
    }

    /** SVG endpoint arc to cubic curves (SVG 1.1, appendix F.6). */
    internal fun arc(sink:PathSink,x0:Float,y0:Float,rxIn:Float,ryIn:Float,rotDeg:Float,large:Boolean,sweep:Boolean,x:Float,y:Float){
        if(x0==x && y0==y) return
        var rx=abs(rxIn.toDouble()); var ry=abs(ryIn.toDouble())
        if(rx==0.0 || ry==0.0){ sink.lineTo(x,y); return }
        val phi=Math.toRadians(rotDeg.toDouble()); val cp=cos(phi); val sp=sin(phi)
        val dx=(x0-x)/2.0; val dy=(y0-y)/2.0
        val x1=cp*dx+sp*dy; val y1=-sp*dx+cp*dy
        val lam=x1*x1/(rx*rx)+y1*y1/(ry*ry)
        if(lam>1){ val s=sqrt(lam); rx*=s; ry*=s }
        val num=rx*rx*ry*ry-rx*rx*y1*y1-ry*ry*x1*x1
        val den=rx*rx*y1*y1+ry*ry*x1*x1
        var co=sqrt(max(0.0,num/den)); if(large==sweep) co=-co
        val cxp=co*rx*y1/ry; val cyp=-co*ry*x1/rx
        val ccx=cp*cxp-sp*cyp+(x0+x)/2.0; val ccy=sp*cxp+cp*cyp+(y0+y)/2.0
        fun ang(ux:Double,uy:Double,vx:Double,vy:Double):Double {
            val a=atan2(ux*vy-uy*vx,ux*vx+uy*vy); return a
        }
        val th1=ang(1.0,0.0,(x1-cxp)/rx,(y1-cyp)/ry)
        var dth=ang((x1-cxp)/rx,(y1-cyp)/ry,(-x1-cxp)/rx,(-y1-cyp)/ry)
        if(!sweep && dth>0) dth-=2*PI else if(sweep && dth<0) dth+=2*PI
        val segs=ceil(abs(dth)/(PI/2)).toInt().coerceAtLeast(1)
        val step=dth/segs
        val k=4.0/3.0*tan(step/4)
        var a=th1
        var px=x0.toDouble(); var py=y0.toDouble()
        for(s in 0 until segs){
            val a2=a+step
            val c1=cos(a); val s1=sin(a); val c2=cos(a2); val s2=sin(a2)
            fun map(ex:Double,ey:Double)=doubleArrayOf(ccx+rx*ex*cp-ry*ey*sp,ccy+rx*ex*sp+ry*ey*cp)
            val p1=map(c1-k*s1,s1+k*c1); val p2=map(c2+k*s2,s2-k*c2)
            val e=if(s==segs-1) doubleArrayOf(x.toDouble(),y.toDouble()) else map(c2,s2)
            sink.cubicTo(p1[0].toFloat(),p1[1].toFloat(),p2[0].toFloat(),p2[1].toFloat(),e[0].toFloat(),e[1].toFloat())
            px=e[0]; py=e[1]; a=a2
        }
    }
}
