package app.vee

import org.junit.Assert.*
import org.junit.Test

class MapRouteTest {
    private val trip=TripPlan("محطة مصر الإسكندرية","مكتبة إسكندرية","أحمد")
    private val header=listOf(
        RawUiNode(desc="Start location, محطة مصر اسكندرية",pkg="maps"),
        RawUiNode(desc="Destination, Library of Alexandria",pkg="maps"),
        RawUiNode(desc="Driving mode: 9 minutes",selected=true,pkg="maps"),
        RawUiNode(desc="Walking mode: 36 minutes",pkg="maps"))
    private val time=RawUiNode(text="9 min",leftEdge=10,rightEdge=50,pairId=4,pkg="maps")
    private val km=RawUiNode(text="(2.6\u00a0km)",leftEdge=50,rightEdge=110,pairId=4,pkg="maps")
    private fun read(nodes:List<RawUiNode>,plan:TripPlan=trip)=MapRoute.verified(plan,nodes,"maps")
    @Test fun customHintNeedsEmptyControls(){
        assertTrue(TripDraft.placeholder("Message",0,0,true,false))
        assertFalse(TripDraft.placeholder("Message",0,0,true,true))
        assertFalse(TripDraft.placeholder("Message",0,0,false,false))
        assertFalse(TripDraft.placeholder("Message",0,7,true,false))
        assertFalse(TripDraft.placeholder("existing",0,0,true,false))
        assertFalse(TripDraft.placeholder(" ",0,0,true,false))
    }
    @Test fun exactEmptyDraftOnly(){
        assertTrue(TripDraft.matches("Test","Test ☀"))
        assertFalse(TripDraft.matches("Test","Test Work"))
        assertFalse(TripDraft.matches("Test ☀","Test 🌙"))
        assertTrue(TripDraft.canFill("Test",listOf("Test"),listOf("")))
        assertFalse(TripDraft.canFill("Test",listOf("Test","Test"),listOf("")))
        assertFalse(TripDraft.canFill("Test",listOf("Test Work"),listOf("")))
        assertFalse(TripDraft.canFill("Test",listOf("Test"),listOf(" ")))
        assertFalse(TripDraft.canFill("Test",listOf("Test"),listOf("","")))
        assertFalse(TripDraft.valid("","text"))
    }
    @Test fun pairedSummary(){
        assertEquals(TravelEstimate(2.6,9),read(header+time+km))
        assertEquals(TravelEstimate(2.6,9),read(header+km.copy(text="9 min (2.6 km)")))
    }
    @Test fun sameModeSameRouteOnly(){
        val screen=header+time+km
        assertNull(read(screen,trip.copy(walking=true)))
        assertNull(read(screen,trip.copy(origin=trip.destination,destination=trip.origin)))
        assertNull(read(screen,trip.copy(origin="محطة مصر")))
        assertNull(read(screen,trip.copy(origin="محطة مصر القاهرة")))
        assertNull(read(screen.drop(1)))
        assertNull(read(header+time.copy(text="10 min")+km))
        assertNull(read(header.take(2)+time+km))
    }
    @Test fun noCrossRowOrCrossApp(){
        for(other in listOf(km.copy(pairId=3),km.copy(leftEdge=60),km.copy(pkg="other"),km.copy(visible=false),
            km.copy(password=true),km.copy(editable=true),km.copy(desc="9 km"))){
            assertNull(read(header+time+other))
        }
        assertNull(read(header+time+km+km.copy(text="9 min 7 km",pairId=0)))
    }
    @Test fun arabicWalking(){
        val nodes=listOf(RawUiNode(pkg="maps",desc="نقطة البداية، محطة مصر الإسكندرية"),
            RawUiNode(pkg="maps",desc="الوجهة، مكتبة الإسكندرية"),
            RawUiNode(pkg="maps",desc="وضع المشي: ٣٦ دقيقة",selected=true),
            time.copy(text="٣٦ دقيقة"),km.copy(text="(٢٫٦ كم)"))
        assertEquals(TravelEstimate(2.6,36),read(nodes,trip.copy(walking=true)))
    }
}
