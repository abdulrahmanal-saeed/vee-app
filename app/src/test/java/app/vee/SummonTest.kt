package app.vee

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SummonTest {
    @Test fun phoneCentresASquareAcrossTheWidth() {
        // Galaxy A15 portrait: 1080 x 2196 usable, dot 168 px
        val b=Summon.box(1080,2196,0,168)
        assertEquals(540,b.size)
        assertEquals(270,b.left)
        assertEquals(828,b.top)
        assertEquals(b.left,1080-b.left-b.size+0) // same margin both sides (within rounding)
    }
    @Test fun keyboardMovesTheSquareIntoTheFreeArea() {
        val b=Summon.box(1080,2196,1396,168)
        assertTrue(b.top+b.size<=2196-1396)
        assertEquals(b.size,400)
    }
    @Test fun landscapeUsesTheShortSide() {
        val b=Summon.box(2196,1080,0,168)
        assertEquals(540,b.size)
        assertEquals(270,b.top)
    }
    @Test fun neverSmallerThanTheDot() {
        assertEquals(168,Summon.box(100,100,0,168).size)
        assertEquals(168,Summon.render(120,168))
    }
    @Test fun rendersBelowScreenSize() {
        assertEquals(405,Summon.render(540,168))
    }
    @Test fun largeScreenIsCapped(){
        assertEquals(672,Summon.box(2200,2800,0,168).size)
    }
    @Test fun staysBigWhileActiveAndBriefly() {
        assertFalse(Summon.shouldRelease(true,10_000,0,0))
        assertFalse(Summon.shouldRelease(false,10_000,0,0))
        assertFalse(Summon.shouldRelease(false,10_000,0,9_500))
        assertTrue(Summon.shouldRelease(false,10_000,0,9_000))
        assertFalse(Summon.shouldRelease(false,1_000,0,50))
    }
}
