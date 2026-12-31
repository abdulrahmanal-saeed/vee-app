package app.vee

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WakeCheckTest {
    private val speech=JSONObject("""{"result":[{"word":"hey","conf":0.92,"start":0.1,"end":0.35},{"word":"vee","conf":0.96,"start":0.38,"end":0.64}]}""")
    @Test fun gates(){
        assertTrue(WakeCheck.confident(speech,"hey vee"))
        assertFalse(WakeCheck.confident(speech,"ya vee"))
        speech.getJSONArray("result").getJSONObject(1).put("conf",0.21)
        assertFalse(WakeCheck.confident(speech,"hey vee"))
        assertFalse(WakeCheck.confident(JSONObject(),"hey vee"))
    }
    @Test fun explicit(){
        for(call in listOf("بقولك اي يا في","اي الدنيا ي ڤي","hey vee","بقولك يا في","إيه يا ڤي"))
            assertTrue(call,Spoken.addressed(call))
        assertFalse(Spoken.addressed("الصوت جه من التلفزيون"))
    }
}
