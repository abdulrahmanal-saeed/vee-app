package app.vee

import org.junit.Assert.*
import org.junit.Test

class CrossPlanTest {
    @Test fun orderedArabicAndEnglish(){
        val parsed=CrossPlan.parse("خططي افتحي الساعة واختاري تبويب المؤقت وبعدين افتحي الحاسبة")!!
        assertEquals(2,parsed.size)
        assertTrue(parsed.first().navigate)
        assertEquals("الحاسبة",parsed.last().app)
        val english=CrossPlan.parse("open Clock and select Timer then scroll down then open Reader and find Settings")!!
        assertEquals("down",english.first().direction)
        assertEquals("Settings",english.last().term)
        val bound=CrossPlan.resolve(english){"com.example."+it.lowercase()}!!
        assertTrue(bound.first().tools.containsAll(setOf("launch_app","tap_node","scroll","screen_run_segment")))
        assertFalse("tap_node" in bound.last().tools)
    }
    @Test fun rejectIncompleteOrBlockedRoutes(){
        assertNull(CrossPlan.parse("افتحي الساعة"))
        assertNull(CrossPlan.parse(List(7){"open Clock"}.joinToString(" then ")))
        val plan=CrossPlan.parse("open Clock then open Reader")!!
        assertNull(CrossPlan.resolve(plan){if(it=="Clock")"clock" else null})
        for(pkg in listOf("com.bank.app","com.android.settings","app.vee","android","com.android.permissioncontroller")){
            assertNull(CrossPlan.resolve(plan){if(it=="Reader")pkg else "clock"})
        }
        assertEquals(setOf("launch_app"),CrossPlan.resolve(plan){it.lowercase()}!!.first().tools)
    }
    @Test fun explicitAlternativeOnly(){
        val plan=CrossPlan.parse("find Timer in Clock otherwise try Watch then open Reader")!!
        assertEquals("Watch",plan.first().alternative)
        assertNull(CrossPlan.resolve(plan){"same"})
        assertEquals("watch",CrossPlan.resolve(plan){it.lowercase()}!!.first().alternative)
    }
    @Test fun burstIsBatchedAndOldTokensAreDiscarded(){
        val frames=FrameBatch()
        val first=Any()
        val second=Any()
        assertEquals(1,(1..1000).count{frames.offer(first)})
        assertTrue(frames.offer(second))
        assertFalse(frames.consume(first))
        assertTrue(frames.consume(second))
        assertFalse(frames.consume(second))
        assertTrue(frames.offer(second))
        frames.clear()
        assertFalse(frames.consume(second))
    }
}
