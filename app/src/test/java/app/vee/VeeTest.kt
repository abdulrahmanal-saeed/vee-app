package app.vee

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.abs

/** The 2D Vee: rig timings and poses, the wardrobe data, the shape reader and the drawing's geometry. */
class VeeTest {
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

    private class Recorder:PathSink {
        val ops=ArrayList<String>(); var x=0f; var y=0f
        override fun moveTo(x:Float,y:Float){ ops+="M"; this.x=x; this.y=y }
        override fun lineTo(x:Float,y:Float){ ops+="L"; this.x=x; this.y=y }
        override fun quadTo(x1:Float,y1:Float,x:Float,y:Float){ ops+="Q"; this.x=x; this.y=y }
        override fun cubicTo(x1:Float,y1:Float,x2:Float,y2:Float,x:Float,y:Float){ ops+="C"; this.x=x; this.y=y }
        override fun close(){ ops+="Z" }
    }

    @Test fun shapeReaderFollowsTheRigsPaths(){
        assertEquals(listOf(-36f,-58f,20f,.5f,1e-3f),SvgPath.tokens("-36-58 20 .5 1e-3"))
        // relative commands, lines after a move, and close
        val r=Recorder(); SvgPath.parse("M650,880 l8,30 M668,882 l6,30 M686,880 l6,28",r)
        assertEquals(listOf("M","L","M","L","M","L"),r.ops); assertEquals(692f,r.x,1e-3f); assertEquals(908f,r.y,1e-3f)
        val q=Recorder(); SvgPath.parse("M470,190 Q507,168 470,190 Z M-30,10 q7.5,-12 15,0 t15,0 t15,0",q)
        assertEquals(listOf("M","Q","Z","M","Q","Q","Q"),q.ops); assertEquals(15f,q.x,1e-3f); assertEquals(10f,q.y,1e-3f)
        // an arc ends exactly where it says, as cubic curves
        val a=Recorder(); SvgPath.parse("M470,190 A220,130 0 0 1 910,190",a)
        assertTrue(a.ops.drop(1).all { it=="C" }); assertEquals(910f,a.x,1e-3f); assertEquals(190f,a.y,1e-3f)
        val h=Recorder(); SvgPath.parse("M280,650 A282,282 0 0 0 720,650",h)
        assertEquals(720f,h.x,1e-3f)
        val l=Recorder(); SvgPath.parse("M-36,-58 a20,20 0 1 0 16,34 a15,15 0 1 1 -16,-34 Z",l)
        assertEquals(-36f,l.x,1e-3f); assertEquals(-58f,l.y,1e-3f); assertEquals("Z",l.ops.last())
    }

    @Test fun everyShapeInTheDrawingParses(){
        val src=listOf("src/main/java/app/vee/VeeArt.kt","app/src/main/java/app/vee/VeeArt.kt").map(::File).first { it.exists() }.readText()
        val paths=Regex("\"(M[-0-9., MLHVCSQTAZmlhvcsqtaz]+)\"").findAll(src).map { it.groupValues[1] }.toList()
        assertTrue(paths.size>40)
        for(d in paths){ val r=Recorder(); SvgPath.parse(d,r); assertEquals(d,"M",r.ops.first()); assertTrue(d,r.ops.size>1) }
        // every wardrobe piece is drawn: body pieces in VeeArt, face pieces on the screen in VeeFace
        val face=File(File(listOf("src/main/java/app/vee","app/src/main/java/app/vee").first { File(it).exists() }),"VeeFace.kt").readText()
        for(it in VeeLook.ITEMS) assertTrue(it.id,"\"${it.id}\" ->" in (if(it.slot=="face") face else src))
    }

    @Test fun earsAndRingsMatchTheRig(){
        val p=VeePose()
        val l=VeeRig.earPos(p,"L"); val r=VeeRig.earPos(p,"R")
        assertEquals(228f,l.cx,1e-3f); assertEquals(772f,r.cx,1e-3f); assertEquals(1f,l.k,1e-3f)
        // looking right: the right ear narrows and everything shifts right
        p.lookX=.5f
        val r2=VeeRig.earPos(p,"R"); val l2=VeeRig.earPos(p,"L")
        assertEquals(.775f,r2.k,1e-3f); assertEquals(500+272*1.03f+12,r2.cx,1e-3f); assertEquals(500-272*.94f+12,l2.cx,1e-3f)
        // a quarter turn: the right ear goes behind her, the left comes to the front
        assertTrue(VeeRig.earPos(VeePose().apply { spin=.25f },"R").z<0f); assertTrue(VeeRig.earPos(VeePose().apply { spin=.25f },"L").z>0f)
        // the rings cross in front of her at the bottom (angle pi/2) and behind at the top
        val front=VeeRig.ringPoint(VeeRig.RINGS[0],(Math.PI/2).toFloat(),0f,1f)
        assertTrue(front[2]>0f && front[1]>552f)
        val back=VeeRig.ringPoint(VeeRig.RINGS[0],(Math.PI*1.5).toFloat(),0f,1f)
        assertTrue(back[2]<0f && back[1]<552f)
        val tip=VeeRig.ringPoint(VeeRig.RINGS[0],0f,0f,1f)
        assertEquals(500+392*Math.cos(Math.toRadians(15.0)).toFloat(),tip[0],1e-2f)
    }

    @Test fun screenFollowsTheLookAndHidesWhenSheTurnsAway(){
        val still=VeeRig.screenAt(VeePose())
        assertArrayEquals(floatArrayOf(0f,0f,1f,1f,0f),still,1e-4f)
        val look=VeeRig.screenAt(VeePose().apply { lookX=-.5f; lookY=.5f })
        assertEquals(-36f,look[0],1e-3f); assertEquals(26f,look[1],1e-3f); assertEquals(.94f,look[2],1e-3f)
        assertEquals(1f,VeeRig.screenAt(VeePose().apply { spin=.5f })[4],0f)
        assertEquals(0f,VeeRig.screenAt(VeePose().apply { spin=.02f })[4],0f)
        // the Spin gesture turns her all the way round
        val mid=VeeRig.gestureAt("Spin",.41f)
        assertTrue(abs(mid.spin!!-.5f)<.2f)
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
