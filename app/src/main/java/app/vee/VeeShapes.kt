package app.vee

import kotlin.math.*

/** Plain triangle mesh: xyz positions, xyz normals, uv, 16-bit indices. */
class Shape(val positions:FloatArray,val normals:FloatArray,val uvs:FloatArray,val indices:ShortArray)

/**
 * Geometry for Vee's 3D wardrobe, generated the same way as the three.js primitives the 3D page uses
 * (same vertex order, uv layout and winding), so its textures and sizes carry over one to one.
 */
internal object Shapes {
    private class B { val p=ArrayList<Float>(); val n=ArrayList<Float>(); val u=ArrayList<Float>(); val i=ArrayList<Int>()
        fun v(x:Float,y:Float,z:Float,nx:Float,ny:Float,nz:Float,uu:Float,vv:Float):Int { p+=x;p+=y;p+=z;n+=nx;n+=ny;n+=nz;u+=uu;u+=vv;return p.size/3-1 }
        fun tri(a:Int,b:Int,c:Int){ i+=a;i+=b;i+=c }
        fun build():Shape { require(p.size/3<=65536); return Shape(p.toFloatArray(),n.toFloatArray(),u.toFloatArray(),ShortArray(i.size){ i[it].toShort() }) } }

    fun sphere(r:Float,ws:Int,hs:Int,phiStart:Float=0f,phiLen:Float=(2*PI).toFloat(),thetaStart:Float=0f,thetaLen:Float=PI.toFloat()):Shape {
        val b=B(); val grid=Array(hs+1){ IntArray(ws+1) }
        val thetaEnd=min(thetaStart+thetaLen,PI.toFloat())
        for(iy in 0..hs){
            val v=iy.toFloat()/hs
            for(ix in 0..ws){
                val u=ix.toFloat()/ws
                val ph=phiStart+u*phiLen; val th=thetaStart+v*thetaLen
                val x=-r*cos(ph)*sin(th); val y=r*cos(th); val z=r*sin(ph)*sin(th)
                val l=sqrt(x*x+y*y+z*z).coerceAtLeast(1e-9f)
                grid[iy][ix]=b.v(x,y,z,x/l,y/l,z/l,u,1-v)
            }
        }
        for(iy in 0 until hs) for(ix in 0 until ws){
            val a=grid[iy][ix+1]; val bb=grid[iy][ix]; val c=grid[iy+1][ix]; val d=grid[iy+1][ix+1]
            if(iy!=0 || thetaStart>0) b.tri(a,bb,d)
            if(iy!=hs-1 || thetaEnd<PI.toFloat()) b.tri(bb,c,d)
        }
        return b.build()
    }

    fun torus(radius:Float,tube:Float,radial:Int,tubular:Int,arc:Float=(2*PI).toFloat()):Shape {
        val b=B()
        for(j in 0..radial) for(i in 0..tubular){
            val u=i.toFloat()/tubular*arc; val v=j.toFloat()/radial*(2*PI).toFloat()
            val x=(radius+tube*cos(v))*cos(u); val y=(radius+tube*cos(v))*sin(u); val z=tube*sin(v)
            val cx=radius*cos(u); val cy=radius*sin(u)
            val nx=x-cx; val ny=y-cy; val l=sqrt(nx*nx+ny*ny+z*z).coerceAtLeast(1e-9f)
            b.v(x,y,z,nx/l,ny/l,z/l,i.toFloat()/tubular,j.toFloat()/radial)
        }
        for(j in 1..radial) for(i in 1..tubular){
            val a=(tubular+1)*j+i-1; val bb=(tubular+1)*(j-1)+i-1; val c=(tubular+1)*(j-1)+i; val d=(tubular+1)*j+i
            b.tri(a,bb,d); b.tri(bb,c,d)
        }
        return b.build()
    }

    fun cylinder(top:Float,bottom:Float,h:Float,radial:Int,open:Boolean=false,thetaStart:Float=0f,thetaLen:Float=(2*PI).toFloat()):Shape {
        val b=B(); val half=h/2; val slope=(bottom-top)/h
        val rows=Array(2){ IntArray(radial+1) }
        for(y in 0..1){
            val v=y.toFloat(); val r=v*(bottom-top)+top
            for(x in 0..radial){
                val u=x.toFloat()/radial; val th=thetaStart+u*thetaLen
                val st=sin(th); val ct=cos(th); val l=sqrt(st*st+slope*slope+ct*ct)
                rows[y][x]=b.v(r*st,-v*h+half,r*ct,st/l,slope/l,ct/l,u,1-v)
            }
        }
        for(x in 0 until radial){
            val a=rows[0][x]; val bb=rows[1][x]; val c=rows[1][x+1]; val d=rows[0][x+1]
            b.tri(a,bb,d); b.tri(bb,c,d)
        }
        if(!open){
            for(top1 in listOf(true,false)){
                val r=if(top1) top else bottom
                if(r<=0f) continue
                val sign=if(top1) 1f else -1f
                val centre=IntArray(radial){ b.v(0f,half*sign,0f,0f,sign,0f,.5f,.5f) }
                val ring=IntArray(radial+1){ x ->
                    val th=thetaStart+x.toFloat()/radial*thetaLen
                    b.v(r*sin(th),half*sign,r*cos(th),0f,sign,0f,cos(th)*.5f+.5f,sin(th)*.5f*sign+.5f)
                }
                for(x in 0 until radial){
                    if(top1) b.tri(ring[x],ring[x+1],centre[x]) else b.tri(ring[x+1],ring[x],centre[x])
                }
            }
        }
        return b.build()
    }

    fun cone(r:Float,h:Float,radial:Int)=cylinder(0f,r,h,radial)

    fun box(w:Float,h:Float,d:Float):Shape {
        val b=B()
        // (normal axis, sign, u axis, v axis)
        val faces=listOf(intArrayOf(0,1,2,1),intArrayOf(0,-1,2,1),intArrayOf(1,1,0,2),intArrayOf(1,-1,0,2),intArrayOf(2,1,0,1),intArrayOf(2,-1,0,1))
        val size=floatArrayOf(w/2,h/2,d/2)
        for(f in faces){
            val (ax,sgn,ua,va)=f
            val idx=IntArray(4)
            var k=0
            for((su,sv) in listOf(-1 to 1,1 to 1,-1 to -1,1 to -1)){
                val pos=FloatArray(3); val nor=FloatArray(3)
                pos[ax]=size[ax]*sgn; nor[ax]=sgn.toFloat()
                pos[ua]=size[ua]*su*(if(ax==0) -sgn else if(ax==2) sgn else 1).toFloat()
                pos[va]=size[va]*sv
                idx[k++]=b.v(pos[0],pos[1],pos[2],nor[0],nor[1],nor[2],(su+1)/2f,(sv+1)/2f)
            }
            b.tri(idx[0],idx[2],idx[1]); b.tri(idx[2],idx[3],idx[1])
        }
        return b.build()
    }

    /** Bake a local transform into a shape (used for the night cap's translated cone). */
    fun Shape.moved(dx:Float,dy:Float,dz:Float):Shape {
        val p=positions.copyOf()
        for(i in p.indices step 3){ p[i]+=dx;p[i+1]+=dy;p[i+2]+=dz }
        return Shape(p,normals,uvs,indices)
    }
}
