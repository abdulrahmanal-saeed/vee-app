package app.vee

import org.junit.Assert.*
import org.junit.Test

class BubblePaceTest {
    @Test fun accountsForWorkAndRefresh(){
        assertEquals(25L,BubblePace.delay(33,0,60f))
        assertEquals(19L,BubblePace.delay(33,6,60f))
        assertEquals(28L,BubblePace.delay(33,0,90f))
        assertEquals(46L,BubblePace.delay(50,0,120f))
    }
    @Test fun lateFrameDoesNotQueueCatchUpTicks(){
        assertEquals(0L,BubblePace.delay(33,110,60f))
        assertEquals(92L,BubblePace.delay(100,-1,Float.NaN))
    }
}
