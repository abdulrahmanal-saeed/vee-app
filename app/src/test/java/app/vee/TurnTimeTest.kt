package app.vee
import org.junit.Assert.*
import org.junit.Test
class TurnTimeTest{
    @Test fun local(){
        val t=TurnTime(1000,1450)
        t.recognized=1800
        val line=t.summary(1850,"تنفيذ")
        assertTrue(line.contains("450") && line.contains("350") && line.contains("850"))
        assertFalse(line.contains("الخادم"))
    }
    @Test fun cloud(){
        val t=TurnTime(null,1200)
        t.recognized=1700
        t.networkStart=1720
        t.networkEnd=2420
        val line=t.summary(2510,"تشغيل")
        assertTrue(line.contains("700") && line.contains("1310"))
        assertFalse(line.contains("آخر صوت"))
    }
}
