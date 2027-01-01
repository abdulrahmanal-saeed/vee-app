package app.vee

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class ClockContextTest {
    private val time=Instant.parse("2027-01-01T12:54:00Z")
    @Test fun cairoThenCalculator(){
        val c=ClockContext()
        assertEquals("بتوقيت القاهرة 14:54",(c.interpret("الساعة كام في القاهرة؟",10,time) as Decision.Say).message)
        val t=(c.interpret("زوّدي ساعة ونص وافتحي الحاسبة",101) as Decision.Run).task
        assertEquals("بتوقيت القاهرة 16:24",t.timeAnswer)
        assertEquals("الحاسبة",t.value)
    }
    @Test fun missingExpiredOrInterruptedNeverLaunch(){
        val c=ClockContext()
        val follow="زودي عليها ٩٠ دقيقة وافتحي الحاسبة"
        assertTrue(c.interpret(follow,0) is Decision.Say)
        c.interpret("الساعه كام في القاهره",10,time)
        assertTrue(c.interpret(follow,30011) is Decision.Say)
        c.interpret("الساعة كام في القاهرة",40000,time)
        assertNull(c.interpret("خلاص",41000))
        assertTrue(c.interpret(follow,42000) is Decision.Say)
    }
    @Test fun midnight(){
        val c=ClockContext()
        c.interpret("الساعة كام في القاهرة",0,Instant.parse("2027-01-01T21:55:00Z"))
        assertEquals("بتوقيت القاهرة 00:10 تاني يوم",(c.interpret("زودي ١٥ دقيقة",200) as Decision.Say).message)
    }
}
