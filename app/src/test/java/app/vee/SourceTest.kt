package app.vee
import org.junit.Assert.*
import org.junit.Test

class SourceTest {
    @Test fun separateSources(){
        assertEquals(20,Source.entries.size)
        assertEquals(20,Source.entries.map { it.ar }.distinct().size)
        assertFalse(Source.GPS.runtime(36).any { it.contains("BACKGROUND") })
        assertEquals(1,Source.BACKGROUND.runtime(36).size)
        assertTrue(Source.GALLERY.runtime(32).single().endsWith("READ_EXTERNAL_STORAGE"))
        assertEquals(2,Source.GALLERY.runtime(34).size)
        assertTrue(Source.LAN.runtime(36).isEmpty())
        assertTrue(Source.WIFI.runtime(33).single().endsWith("NEARBY_WIFI_DEVICES"))
        assertFalse(Source.SMS.runtime(36).any { it.contains("SEND") })
    }
}
