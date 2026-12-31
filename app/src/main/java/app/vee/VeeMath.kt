package app.vee

import kotlin.math.*

/** Small column-major 4x4 matrix and quaternion helpers for the 3D Vee (no Android types, so tests can run them). */
internal object M4 {
    fun identity()=FloatArray(16).also { it[0]=1f;it[5]=1f;it[10]=1f;it[15]=1f }

    fun mul(a:FloatArray,b:FloatArray,out:FloatArray=FloatArray(16)):FloatArray {
        val r=FloatArray(16)
        for(c in 0..3) for(row in 0..3){
            var s=0f
            for(k in 0..3) s+=a[k*4+row]*b[c*4+k]
            r[c*4+row]=s
        }
        r.copyInto(out)
        return out
    }

    /** Translation, rotation (quaternion x,y,z,w) and scale, in glTF order T*R*S. */
    fun trs(t:FloatArray,q:FloatArray,s:FloatArray,out:FloatArray=FloatArray(16)):FloatArray {
        val (x,y,z,w)=q
        val xx=x*x; val yy=y*y; val zz=z*z; val xy=x*y; val xz=x*z; val yz=y*z; val wx=w*x; val wy=w*y; val wz=w*z
        out[0]=(1-2*(yy+zz))*s[0]; out[1]=2*(xy+wz)*s[0]; out[2]=2*(xz-wy)*s[0]; out[3]=0f
        out[4]=2*(xy-wz)*s[1]; out[5]=(1-2*(xx+zz))*s[1]; out[6]=2*(yz+wx)*s[1]; out[7]=0f
        out[8]=2*(xz+wy)*s[2]; out[9]=2*(yz-wx)*s[2]; out[10]=(1-2*(xx+yy))*s[2]; out[11]=0f
        out[12]=t[0]; out[13]=t[1]; out[14]=t[2]; out[15]=1f
        return out
    }

    fun perspective(fovYDeg:Float,aspect:Float,near:Float,far:Float):FloatArray {
        val f=1f/tan(fovYDeg*PI.toFloat()/360f)
        return FloatArray(16).also {
            it[0]=f/aspect; it[5]=f; it[10]=(far+near)/(near-far); it[11]=-1f; it[14]=2*far*near/(near-far)
        }
    }

    fun lookAt(eye:FloatArray,target:FloatArray,up:FloatArray=floatArrayOf(0f,1f,0f)):FloatArray {
        val f=V3.norm(V3.sub(target,eye))
        val s=V3.norm(V3.cross(f,up))
        val u=V3.cross(s,f)
        return FloatArray(16).also {
            it[0]=s[0]; it[4]=s[1]; it[8]=s[2]
            it[1]=u[0]; it[5]=u[1]; it[9]=u[2]
            it[2]=-f[0]; it[6]=-f[1]; it[10]=-f[2]
            it[12]=-V3.dot(s,eye); it[13]=-V3.dot(u,eye); it[14]=V3.dot(f,eye); it[15]=1f
        }
    }

    /** x,y,z,w of m*(x,y,z,1). */
    fun apply(m:FloatArray,x:Float,y:Float,z:Float)=floatArrayOf(
        m[0]*x+m[4]*y+m[8]*z+m[12], m[1]*x+m[5]*y+m[9]*z+m[13],
        m[2]*x+m[6]*y+m[10]*z+m[14], m[3]*x+m[7]*y+m[11]*z+m[15])

    /** Inverse-transpose of the upper 3x3 (cofactors / det), column-major, for normals. */
    fun normal(m:FloatArray):FloatArray {
        val a=m[0]; val b=m[4]; val c=m[8]
        val d=m[1]; val e=m[5]; val f=m[9]
        val g=m[2]; val h=m[6]; val i=m[10]
        val c00=e*i-f*h; val c01=-(d*i-f*g); val c02=d*h-e*g
        val c10=-(b*i-c*h); val c11=a*i-c*g; val c12=-(a*h-b*g)
        val c20=b*f-c*e; val c21=-(a*f-c*d); val c22=a*e-b*d
        val det=a*c00+b*c01+c*c02
        val k=if(abs(det)<1e-12f) 0f else 1f/det
        return floatArrayOf(c00*k,c10*k,c20*k, c01*k,c11*k,c21*k, c02*k,c12*k,c22*k)
    }
}

internal object V3 {
    fun sub(a:FloatArray,b:FloatArray)=floatArrayOf(a[0]-b[0],a[1]-b[1],a[2]-b[2])
    fun dot(a:FloatArray,b:FloatArray)=a[0]*b[0]+a[1]*b[1]+a[2]*b[2]
    fun cross(a:FloatArray,b:FloatArray)=floatArrayOf(a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0])
    fun norm(a:FloatArray):FloatArray { val l=sqrt(dot(a,a)).coerceAtLeast(1e-9f); return floatArrayOf(a[0]/l,a[1]/l,a[2]/l) }
}

internal object Quat {
    val ID get()=floatArrayOf(0f,0f,0f,1f)
    fun axis(x:Float,y:Float,z:Float,angle:Float):FloatArray {
        val s=sin(angle/2)
        return floatArrayOf(x*s,y*s,z*s,cos(angle/2))
    }
    fun mul(a:FloatArray,b:FloatArray)=floatArrayOf(
        a[3]*b[0]+a[0]*b[3]+a[1]*b[2]-a[2]*b[1],
        a[3]*b[1]-a[0]*b[2]+a[1]*b[3]+a[2]*b[0],
        a[3]*b[2]+a[0]*b[1]-a[1]*b[0]+a[2]*b[3],
        a[3]*b[3]-a[0]*b[0]-a[1]*b[1]-a[2]*b[2])
    /** Rotation that turns unit vector a onto unit vector b. */
    fun between(a:FloatArray,b:FloatArray):FloatArray {
        val c=V3.cross(a,b); val d=V3.dot(a,b)
        if(d<-.9999f) return axis(1f,0f,0f,PI.toFloat())
        val q=floatArrayOf(c[0],c[1],c[2],1+d)
        val l=sqrt(q[0]*q[0]+q[1]*q[1]+q[2]*q[2]+q[3]*q[3])
        return floatArrayOf(q[0]/l,q[1]/l,q[2]/l,q[3]/l)
    }
    /** Euler angles in three.js XYZ order: R = Rx * Ry * Rz. */
    fun euler(x:Float,y:Float,z:Float)=mul(mul(axis(1f,0f,0f,x),axis(0f,1f,0f,y)),axis(0f,0f,1f,z))
}
