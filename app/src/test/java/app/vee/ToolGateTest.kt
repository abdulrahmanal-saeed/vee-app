package app.vee
import org.junit.Assert.*
import org.junit.Test

class ToolGateTest {
    @Test fun policies() {
        val tool=requireNotNull(ToolCatalog.byId("sms_list"))
        assertEquals(Gate.STOP,ToolGate.decide(null,true,ToolPolicy.AUTO,0,0))
        assertEquals(Gate.STOP,ToolGate.decide(tool,false,ToolPolicy.AUTO,0,0))
        assertEquals(Gate.STOP,ToolGate.decide(tool,true,ToolPolicy.DENY,200,2))
        assertEquals(Gate.ASK,ToolGate.decide(tool,true,ToolPolicy.ASK_EVERY,200,2))
        assertEquals(Gate.RUN,ToolGate.decide(tool,true,ToolPolicy.ASK_ONCE,200,2))
        assertEquals(Gate.ASK,ToolGate.decide(tool,true,ToolPolicy.ASK_ONCE,200,200))
        assertEquals(Gate.ASK,ToolGate.decide(tool.copy(risk=ToolRisk.DESTRUCTIVE),true,ToolPolicy.AUTO,200,2))
        assertEquals(Gate.STOP,ToolGate.decide(tool.copy(status=ToolStatus.PLANNED),true,ToolPolicy.AUTO,200,2))
        assertEquals(ToolCatalog.all.size,ToolCatalog.all.distinctBy { it.id }.size)
    }
    @Test fun reviewingDoesNotErase(){
        NotificationLog.clear()
        NotificationLog.add("test","a")
        assertEquals(1,NotificationLog.review())
        assertEquals(1,NotificationLog.snapshot().size)
        assertTrue(NotificationLog.pending().isEmpty())
        NotificationLog.add("test","b")
        assertEquals("b",NotificationLog.pending().single().second)
        NotificationLog.clear()
    }
}
