package app.vee

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

class Vee3DTest {
    private val glb by lazy {
        val f=listOf("src/main/assets/vee.glb","app/src/main/assets/vee.glb").map(::File).first { it.exists() }
        Glb.parse(f.readBytes())
    }

    @Test fun modelHasTheNamedParts(){
        for(n in listOf("Vee","shadow","body","head","shell","shell_slot","screen","ear_L","ear_R","ear_L_cap","ear_R_cap",
            "ring_1","ring_2","ring_1_spin","ring_2_spin","ring_1_tube","ring_2_tube","comet_1","comet_2"))
            assertTrue("missing $n",glb.node(n)>=0)
        assertEquals(listOf("ears_silver","ears_gold","ears_copper","ears_ice"),glb.variants)
        assertEquals(2,glb.images.size)
        // PNG signature on both embedded images
        for(img in glb.images) assertEquals(0x89.toByte(),img[0])
    }

    @Test fun meshesAreValid(){
        for(prims in glb.meshes) for(m in prims){
            val n=m.positions.size/3
            assertEquals(n*3,m.normals.size); assertEquals(n*2,m.uvs.size)
            assertEquals(0,m.indices.size%3)
            assertTrue(m.indices.all { (it.toInt() and 0xffff)<n })
        }
        val ear=glb.meshes[glb.nodes[glb.node("ear_L")].mesh!!][0]
        assertEquals(4,ear.variants.size)
        assertEquals("ear_ice",glb.materials[ear.variants[glb.variant("ears_ice")]!!].name)
        // the screen sits just in front of the shell, so it never sinks into it
        val screen=glb.meshes[glb.nodes[glb.node("screen")].mesh!!][0]
        var maxZ=0f; for(i in 2 until screen.positions.size step 3) maxZ=maxOf(maxZ,screen.positions[i])
        assertTrue(maxZ>1f)
    }

    @Test fun rigListsMatchThePages(){
        assertEquals(listOf("Idle","Happy","Wink","Curious","Worried","Surprised","Focus","Love","StarStruck","Sleepy","Charging","Listening"),
            VeeRig.EXPRESSIONS.map { it.id })
        assertEquals(listOf("Charging","Summoned","Nod","Shake","Searching","Thanks","WakeUp","Dizzy","Giggle","Peek","Spin","Shy","Dance","LowBattery","Waiting"),
            VeeRig.GESTURES.map { it.id })
        for(m in Mood.entries){
            val a=m.act
            assertTrue(VeeRig.EXPRESSIONS.any { it.id==a.expression })
            if(a.gesture!=null) assertNotNull(VeeRig.gesture(a.gesture))
        }
    }

    @Test fun gesturesLoopCleanly(){
        // like the GIFs, each gesture starts and ends on (nearly) the same pose
        for(g in VeeRig.GESTURES){
            val a=VeeRig.gestureAt(g.id,0f); val b=VeeRig.gestureAt(g.id,.9999f)
            assertEquals(g.id,a.y,b.y,1.5f); assertEquals(g.id,a.tilt,b.tilt,1.5f); assertEquals(g.id,a.lookX,b.lookX,.05f)
        }
        val nod=VeeRig.gestureAt("Nod",.75f)
        assertTrue(nod.fx.check!!>0f); assertEquals("happy",nod.eye)
        assertEquals(listOf("glasses"),VeeRig.gestureAt("Searching",.3f).acc)
        assertNotNull(VeeRig.gestureAt("Spin",.4f).spin)
    }

    @Test fun idleBlinksTwiceEverySixSeconds(){
        val open=(0 until 600).map { VeeRig.held("Idle",it/100f).openL }
        assertEquals(2,open.windowed(2).count { (a,b) -> a>=.5f && b<.5f })
        val sleepy=VeeRig.held("Sleepy",1f)
        assertEquals(listOf("nightcap"),sleepy.acc); assertNotNull(sleepy.fx.zzz)
    }

    @Test fun directorPlaysOnceThenHolds(){
        val d=VeeDirector()
        d.act(Mood.Wink,0)
        assertEquals("Nod",d.gesture)
        assertTrue(d.pose(1000).fx.check!=null)
        val after=d.pose(3100)
        assertNull(d.gesture); assertEquals("closed",after.eyeR)
        // same mood again does not restart the nod
        d.act(Mood.Wink,3200); assertNull(d.gesture)
    }

    @Test fun thinkingLoopsUntilTheMoodChanges(){
        val d=VeeDirector()
        d.act(Mood.Thinking,0)
        assertNotNull(d.pose(7400).fx.dots)
        assertEquals("Waiting",d.gesture)
        d.act(Mood.Idle,7500)
        assertNull(d.gesture)
        assertNull(d.pose(7600).fx.dots)
    }

    @Test fun speakingMovesTheMouthAndShieldWearsTheVisor(){
        val d=VeeDirector()
        d.act(Mood.Speaking,0)
        val mouths=(0 until 20).map { d.pose(it*50L).mouthOpen }
        assertEquals("open",d.pose(0).mouth)
        assertTrue(mouths.max()-mouths.min()>.2f)
        d.act(Mood.Shield,2000)
        assertTrue("visor" in d.pose(2100).acc)
        d.express("Happy",3000); d.hop(3000)
        assertTrue(d.pose(3300).y < VeeRig.held("Happy",3.3f).y)
    }

    @Test fun mathMatchesHandResults(){
        val m=M4.trs(floatArrayOf(1f,2f,3f),Quat.axis(0f,0f,1f,(Math.PI/2).toFloat()),floatArrayOf(2f,2f,2f))
        val p=M4.apply(m,1f,0f,0f)
        assertEquals(1f,p[0],1e-5f); assertEquals(4f,p[1],1e-5f); assertEquals(3f,p[2],1e-5f)
        // three.js Euler XYZ: rotation.x tips the face (+Z) down
        val q=Quat.euler(.3f,0f,0f)
        val f=M4.apply(M4.trs(floatArrayOf(0f,0f,0f),q,floatArrayOf(1f,1f,1f)),0f,0f,1f)
        assertTrue(f[1]<0f)
        // normal matrix of a non-uniform scale keeps normals perpendicular
        val n=M4.normal(M4.trs(floatArrayOf(0f,0f,0f),Quat.ID,floatArrayOf(1f,4f,1f)))
        assertEquals(.25f,n[4],1e-5f)
        val c=M4.apply(M4.mul(M4.perspective(30f,1f,1.5f,40f),M4.lookAt(floatArrayOf(0f,0f,7f),floatArrayOf(0f,0f,0f))),0f,0f,0f)
        assertEquals(0f,c[0]/c[3],1e-5f); assertEquals(0f,c[1]/c[3],1e-5f)
    }

    @Test fun wardrobeShapesAreClean(){
        val shapes=listOf(Shapes.sphere(1f,24,12),Shapes.sphere(1.045f,48,24,0f,6.283f,0f,.93f),Shapes.torus(1f,.1f,12,32),
            Shapes.torus(1.1f,.06f,16,64,3.1416f),Shapes.cylinder(.43f,.47f,.2f,48,open=true),Shapes.cone(.3f,.75f,40),Shapes.box(1f,2f,3f))
        for(s in shapes){
            val n=s.positions.size/3
            assertTrue(s.indices.all { (it.toInt() and 0xffff)<n })
            for(i in 0 until n){
                val l=sqrt(s.normals[i*3]*s.normals[i*3]+s.normals[i*3+1]*s.normals[i*3+1]+s.normals[i*3+2]*s.normals[i*3+2])
                assertEquals(1f,l,1e-3f)
            }
        }
        assertEquals(VeeColor.mix(VeeColor.ACCENT,VeeColor.WHITE,.55f),0xFFB8B0DB.toInt())
        assertTrue(abs(VeeRig.gestureAt("Dance",.0f).beat-1f)<1e-4f)
    }

    @Test fun wardrobeHasEveryPieceAndLook(){
        assertEquals(21,VeeLook.ITEMS.size)
        assertEquals(listOf("head","ears","face","body","charm"),VeeLook.SLOTS.map { it.first })
        assertEquals(VeeLook.ITEMS.size,VeeLook.ITEMS.map { it.id }.toSet().size)
        assertEquals(13,VeeLook.LOOKS.size)
        for(l in VeeLook.LOOKS){
            assertTrue(l.id,l.items.all { VeeLook.item(it)!=null })
            // one piece per slot in every look
            assertEquals(l.id,l.items.size,VeeLook.wornOf(l).size)
        }
        assertEquals("copper",VeeLook.look("cozy")!!.ear)
        assertEquals("sleep",VeeLook.autoLook(3,5,10,2).id)
        assertEquals("party",VeeLook.autoLook(20,12,31,3).id)
        assertEquals("winter",VeeLook.autoLook(12,1,15,3).id)
        assertEquals("summer",VeeLook.autoLook(12,7,15,6).id)
        assertEquals("meeting",VeeLook.autoLook(10,4,15,2).id)
        assertEquals("spring",VeeLook.autoLook(20,4,15,2).id)
    }

    @Test fun weatherAndVoiceChangeTheRings(){
        val sun=VeeRig.held("Idle",1f).apply { weatherAt("sun",1f,VeeColor.ACCENT) }
        assertEquals(0xFFFFD98A.toInt(),sun.ringColor); assertTrue(sun.fx.particles)
        val charging=VeeRig.held("Charging",1f).apply { weatherAt("rain",1f,VeeColor.ACCENT) }
        assertEquals(0xFF7CF5C8.toInt(),charging.ringColor) // charging keeps its own green
        val loud=VeeRig.held("Listening",1f).apply { voice(.8f) }
        assertEquals("open",loud.mouth); assertTrue(loud.ringScale>1f)
        val quiet=VeeRig.held("Listening",1f).apply { voice(0f) }
        assertEquals("small",quiet.mouth)
        assertTrue("glasses" in VeeDirector().apply { act(Mood.Thinking,0) }.pose(100).acc)
    }
}
