package app.vee

import org.junit.Assert.*
import org.junit.Test

class HabitMotionTest {
    private val first=CrossStep(ScreenFind("Clock","Timer"),"org.demo.clock",null)
    private val second=CrossStep(ScreenFind("Reader",""),"org.demo.reader",null)
    private val steps=listOf(first,second)
    private fun learn(steps:List<CrossStep>,book:MemoryBook=MemoryBook())=
        (1L..3L).fold(book){m,d->m.verifiedRoute(steps,"p",d,8+d.toInt())}
    @Test fun noEarlyStaleOrWrongTimePrompts(){
        val m=MemoryBook.decode(learn(steps).encode())
        assertNotNull(RouteLearning.timely(m,"p",4,8))
        assertNull(RouteLearning.timely(m,"p",3,8))
        assertNull(RouteLearning.timely(m,"p",4,12))
        assertNull(RouteLearning.timely(m,"p",11,8))
        assertNull(RouteLearning.timely(m,"q",4,8))
        assertNull(RouteLearning.timely(m.exclude(second.pkg,true),"p",4,8))
        assertNull(RouteLearning.timely(m.verifiedRoute(steps,"p",4,16),"p",5,8))
        assertNull(RouteLearning.timely(m.missedSearch(first.pkg,"Timer","p",4),"p",5,9))
    }
    @Test fun twoHabitsAtSameTimeAreAmbiguous(){
        val m=learn(listOf(first,second.copy(pkg="org.test.other")),learn(steps))
        assertNull(RouteLearning.timely(m,"p",4,10))
    }
    @Test fun excludesIdleAndPausedTime(){
        val sample=MotionSample()
        sample.schedule(10,17,33)
        sample.arrive(44)
        sample.schedule(44,48,33)
        sample.arrive(101)
        sample.schedule(101,103,66)
        sample.pause()
        sample.arrive(30000)
        assertEquals(MotionSample.Report(2,1,24,7),sample.report())
        sample.reset()
        assertEquals(MotionSample.Report(0,0,0,0),sample.report())
    }
}
