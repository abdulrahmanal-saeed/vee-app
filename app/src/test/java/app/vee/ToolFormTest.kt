package app.vee
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class ToolFormTest {
    @Test fun formsHaveDistinctRoutes(){
        for((id,title) in ExtraRequests.labels){
            assertEquals(id,ExtraRequests.match(title))
            assertNotNull(ToolCatalog.byId(id))
            assertTrue(ToolCatalog.byId(id)!!.status in setOf(ToolStatus.LIVE,ToolStatus.HANDOFF))
        }
        assertNull(ExtraRequests.match("احذفي رسالة البريد وبعدين اتصلي"))
    }
    @Test fun accountValidation(){
        assertTrue(MailBox.valid("imap.example.org","user@example.org"))
        assertFalse(MailBox.valid("http://mail.example.org","user@example.org"))
        assertFalse(MailBox.valid("localhost","user@example.org"))
        assertFalse(MailBox.valid("imap.example.org",""))
    }
    @Test fun tripsAreExactAndDistinct(){
        val one=ExtraRequests.trips("{}","القاهرة","اليوم الأول",true)
        assertTrue(runCatching{ ExtraRequests.trips(one,"القاهرة","duplicate",true) }.isFailure)
        assertTrue(runCatching{ ExtraRequests.trips(one,"القاهر","wrong",false) }.isFailure)
        assertEquals("new",JSONObject(ExtraRequests.trips(one,"القاهرة","new",false)).getString("القاهرة"))
    }
    @Test fun delegatedIsNotVerified(){
        val tool=ToolCatalog.byId("wifi_forget")!!
        assertEquals(ToolStatus.HANDOFF,tool.status)
        assertEquals(Gate.STOP,ToolGate.decide(tool,false,ToolPolicy.AUTO,0,0))
        assertEquals(Gate.STOP,ToolGate.decide(tool.copy(status=ToolStatus.UNVERIFIED),true,ToolPolicy.AUTO,0,0))
    }
}
