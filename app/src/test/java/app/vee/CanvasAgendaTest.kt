package app.vee

import java.time.ZoneId
import org.junit.Test
import org.junit.Assert.*

class CanvasAgendaTest {
    private val root=RawUiNode(pkg="org.demo.canvas",nodeId="root",box=PixelBox(0,0,1080,2200))
    private val bar=listOf(Glyph("Home",PixelBox(120,1840,190,1910),91),Glyph("Search",PixelBox(780,1840,850,1910),93))
    private val frame=WindowRead(listOf(root),emptyList(),1080,2200,bar,listOf(1,2))
    @Test fun fromRasterToNavigationTarget(){
        val w=360
        val h=720
        val pixels=IntArray(w*h){255}
        fun stroke(ax:Int,ay:Int,bx:Int,by:Int){
            for(y in 0..23)for(x in 0..23){
                val dx=bx-ax
                val dy=by-ay
                val t=(((x-ax)*dx+(y-ay)*dy).toDouble()/(dx*dx+dy*dy)).coerceIn(0.0,1.0)
                if(kotlin.math.hypot(x-ax-t*dx,y-ay-t*dy)<=1.85)pixels[(600+y)*w+70+x]=0
            }
        }
        listOf(1 to 10,11 to 1,22 to 10,22 to 22,14 to 22,14 to 15,9 to 15,9 to 22,1 to 22,1 to 10)
            .zipWithNext().forEach{(a,b)->stroke(a.first,a.second,b.first,b.second)}
        for(y in 0..23)for(x in 0..23){
            if(kotlin.math.abs(kotlin.math.hypot(x-9.0,y-9.0)-8.0)<=1.85 ||
                (x>=14 && y>=14 && kotlin.math.abs(x-y)<=2))pixels[(600+y)*w+260+x]=0
        }
        for(invert in listOf(false,true)){
            val bitmap=if(invert)IntArray(pixels.size){255-pixels[it]} else pixels
            val icons=IconMap.detect(bitmap,w,h,1080,2160)
            val screen=frame.copy(height=2160,nodes=listOf(root.copy(box=PixelBox(0,0,1080,2160))),icons=icons)
            assertEquals(setOf("Search","Home"),icons.map{it.name}.toSet())
            assertNotNull(icons.toString(),CanvasAction.target(screen,"Home"))
            assertNotNull(icons.toString(),CanvasAction.target(screen,"Search"))
        }
    }
    @Test fun stableCanvasOnly(){
        assertEquals(bar.last().box,CanvasAction.target(frame,"Search"))
        assertTrue(CanvasAction.matches(frame,frame.copy(icons=emptyList())))
        assertFalse(CanvasAction.matches(frame,frame.copy(width=900)))
        assertFalse(CanvasAction.matches(frame,frame.copy(pixels=listOf(0,2))))
        assertFalse(CanvasAction.matches(frame,frame.copy(nodes=listOf(root.copy(password=true)))))
        assertNull(CanvasAction.target(frame.copy(icons=bar+bar),"Home"))
        assertNull(CanvasAction.target(frame.copy(icons=bar.take(1)),"Home"))
        assertNull(CanvasAction.target(frame.copy(icons=bar.map{it.copy(score=81)}),"Search"))
        assertNull(CanvasAction.target(frame.copy(nodes=listOf(root.copy(editable=true))),"Search"))
        assertNull(CanvasAction.target(frame.copy(lines=listOf(VisualLine("Confirm",bar.first().box,10f))),"Search"))
        assertNull(CanvasAction.target(frame.copy(icons=bar+bar.first().copy(name="Saved")),"Saved"))
    }
    @Test fun parseAppointmentWithoutDeviceLocale(){
        val row=LocalAgenda.parse("12 | Train | 2027-04-20 17:15 | 45",ZoneId.of("UTC"))
        assertEquals(12L,row.id)
        assertEquals("Train",row.title)
        assertEquals(2700000L,row.end-row.start)
        assertEquals("2027-04-20T17:15:00Z",java.time.Instant.ofEpochMilli(row.start).toString())
    }
    @Test fun refuseBadDateAndAmbiguousTime(){
        val zone=ZoneId.of("America/New_York")
        for(x in listOf("0 | Event | 2027-04-01 17:00 | 10","8 | Event | 2027-02-30 17:00 | 10",
            "8 | Event | 2027-03-14 02:30 | 10","8 | Event | 2027-11-07 01:30 | 10",
            "1 | Event | 2027-04-02 17:00 | 0","1 | | 2027-04-02 17:00 | 30","1 | Error")){
            assertTrue(x,runCatching{LocalAgenda.parse(x,zone)}.isFailure)
        }
    }
    @Test fun radioChecksNeverInferFromAmbiguousRequest(){
        assertEquals(true,RadioEvidence.desired("open_bluetooth","شغل البلوتوث"))
        assertEquals(false,RadioEvidence.desired("wifi_set_enabled","wifi_set_enabled: اقفل الواي فاي"))
        assertNull(RadioEvidence.desired("close_bluetooth","شغل البلوتوث"))
        assertNull(RadioEvidence.desired("wifi_set_enabled","شغل واقفل الواي فاي"))
        assertNull(RadioEvidence.desired("wifi_forget","شغل الواي فاي"))
    }
    @Test fun contactFieldsAreValidated(){
        assertEquals("Demo" to "+1234567890",ContactInsert.parse("Demo | +١٢٣ ٤٥٦ ٧٨٩٠"))
        for(s in listOf("Demo | 123","Demo | *1234567#","Demo | 12345678 | more","A | 12345678")){
            assertFalse(ReviewedWrite.valid(ContactInsert.ID,s))
        }
        assertTrue(ContactInsert.ID in MoreTools.background)
        assertEquals(ToolStatus.LIVE,ToolCatalog.byId(ContactInsert.ID)?.status)
    }
    @Test fun exactMediaRequests(){
        for(id in ReviewedMedia.ids){
            assertEquals(ToolStatus.LIVE,ToolCatalog.byId(id)?.status)
            assertFalse(id in OpenTools.external)
        }
        assertTrue(ReviewedMedia.accepts("screenshot_open","101"))
        assertTrue(ReviewedMedia.accepts("screenshot_open_latest",""))
        assertFalse(ReviewedMedia.accepts("screenshot_open","0"))
        assertFalse(ReviewedMedia.accepts("screenshot_open","101 OR 1=1"))
        assertFalse(ReviewedMedia.accepts("camera_open_latest_photo","123"))
    }
    @Test fun calendarWritesRequireDedicatedRoute(){
        for(id in LocalAgenda.writes+LocalAgenda.OPEN){
            assertEquals(ToolStatus.LIVE,ToolCatalog.byId(id)?.status)
            assertTrue(id in MoreTools.background)
            assertEquals(id,ExtraRequests.match(id))
        }
        assertEquals(ToolRisk.DESTRUCTIVE,ToolCatalog.byId("calendar_delete_event")!!.risk)
        assertTrue(LocalAgenda.writes.none{it in OpenTools.reads})
    }
}
