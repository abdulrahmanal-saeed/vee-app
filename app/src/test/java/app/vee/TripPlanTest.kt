package app.vee

import org.junit.Assert.*
import org.junit.Test

class TripPlanTest {
    @Test fun clarifyInsteadOfSharingLocation(){
        val short=requireNotNull(TripPlan.parse("شوفي الطريق لمكتبة إسكندرية مشي وجهزي رسالة لأحمد"))
        assertTrue(short.needsStart)
        assertNull(short.withStart("موقعي"))
        assertNull(short.withStart("مكتبة إسكندرية"))
        assertNull(short.withStart(" "))
        assertEquals("محطة مصر",short.withStart("محطة مصر")?.origin)
        assertTrue(short.withStart("محطة مصر")!!.walking)
    }
    @Test fun routeToDraftOnly(){
        val p=requireNotNull(TripPlan.parse("يا Vee، شوفي من محطة مصر لمكتبة إسكندرية بالعربية كام كيلو وهناخد وقت قد إيه، وجهّزي رسالة لأحمد بالتفاصيل"))
        assertEquals("محطة مصر",p.origin)
        assertEquals("مكتبة إسكندرية",p.destination)
        val spec=p.draft(requireNotNull(TravelEstimate.parse("٢٥ دقيقة (٨٫٥ كم)")))
        assertEquals("أحمد",spec.target)
        assertTrue(spec.authored)
        assertEquals(Operation.CHAT,spec.op)
        assertTrue("8.5 كم • 25 دقيقة" in spec.body)
    }
    @Test fun noMixingOrInventedNumbers(){
        listOf("20 min","8 km","5 km 8 km 20 min","10-15 min 5 km","1 hr 80 min 18 km","0 km 0 min").forEach {
            assertNull(it,TravelEstimate.parse(it))
        }
        assertNull(TripPlan.parse("افتحي واتساب"))
        assertNull(TripPlan.parse("من هنا للمكتبة مشي وابعتي رسالة لعلي"))
    }
    @Test fun sameNodeFallbackAndHours(){
        assertEquals(TravelEstimate(18.0,80),TravelEstimate.parse("1 hr 20 min 18 km"))
        val item=RawUiNode(text="١ س ٢٠ د",desc="١٨ كم",pkg="maps")
        assertEquals(listOf(TravelEstimate(18.0,80)),TravelEstimate.candidates(listOf(item),"maps"))
        val conflicting=item.copy(text="1 min 2 km",desc="7 min 4 km")
        assertTrue(TravelEstimate.candidates(listOf(conflicting),"maps").isEmpty())
        assertNull(TravelEstimate.parse("ساعة و 5 دقائق 12 كم"))
    }
    @Test fun packageAndVisibility(){
        val node=RawUiNode(text="15 min (2.1 km)",pkg="maps")
        val rows=listOf(node.copy(password=true),node.copy(visible=false),node.copy(editable=true),
            node.copy(pkg="other"),node.copy(text="40 min"),node.copy(desc="5 km",text=""))
        assertTrue(TravelEstimate.candidates(rows,"maps").isEmpty())
        assertEquals(listOf(TravelEstimate(2.1,15)),TravelEstimate.candidates(rows+node+node,"maps"))
    }
}
