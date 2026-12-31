package app.vee

import org.junit.Test
import org.junit.Assert.*

class ConversationTest {
    private val c=Conversation()
    @Test fun smartStartsAfterTts(){
        c.begin(ChatMode.SMART,5)
        c.decode()
        val serial=c.answer(false)
        assertFalse(c.expire(30000))
        c.finishReply(31000,serial)
        assertFalse(c.expire(40999))
        assertTrue(c.expire(41000))
    }
    @Test fun openWaitsForExit(){
        c.begin(ChatMode.OPEN,0)
        assertFalse(c.expire(600000))
        c.finishReply(650000,c.answer(false))
        assertFalse(c.expire(800000))
        c.cancel()
        assertFalse(c.active)
    }
    @Test fun oneAllowsQuestions(){
        c.begin(ChatMode.ONE,0)
        c.finishReply(200,c.answer(true))
        assertEquals(Turn.WAIT,c.turn)
        c.decode()
        c.finishReply(900,c.answer(false))
        assertFalse(c.active)
    }
    @Test fun timeoutForAllModes(){
        for(mode in ChatMode.entries){
            c.begin(mode,0)
            c.finishReply(500,c.answer(true))
            assertFalse(c.expire(30499))
            assertTrue(c.expire(30500))
            assertFalse(c.clarification)
            assertFalse(c.active)
        }
    }
    @Test fun ignoreLateResponse(){
        c.begin(ChatMode.ONE,0)
        val token=c.answer(false)
        c.interrupt(150)
        c.finishReply(200,token)
        assertEquals(Turn.LISTEN,c.turn)
        assertFalse(c.expire(10000))
        assertTrue(c.expire(10150))
    }
    @Test fun canceledVoiceNeverRestarts(){
        c.begin(ChatMode.SMART,0)
        val token=c.answer(true)
        c.cancel()
        c.finishReply(700,token)
        assertEquals(Turn.IDLE,c.turn)
    }
    @Test fun arabicAndEnglish(){
        listOf("يا ڤي","يا في","Hey Vee","بقولك إيه يا في","إيه الدنيا يا في","بقولك يا في").forEach {
            assertEquals("الساعة كام",Spoken.afterCall("$it، الساعة كام؟"))
        }
        assertEquals("افتحي الخرائط",Spoken.afterCall("افتحي الخرائط"))
        assertTrue(Spoken.stop("خلاص يا Vee"))
        assertTrue(Spoken.pause("استنى"))
        assertEquals(ChatMode.OPEN,Spoken.mode("محادثة مفتوحة"))
    }
    @Test fun blockPrivateWhenLocked(){
        assertTrue(Spoken.safeLocked("الساعة كام؟"))
        assertFalse(Spoken.safeLocked("الساعة كام واقري رسائلي"))
        assertFalse(Spoken.safeLocked("افتحي واتساب"))
    }
    @Test fun clarifyClock(){
        assertEquals("منبه 18:00",Spoken.alarm("ستة بالليل"))
        assertEquals("منبه 6:30",Spoken.alarm("٦:٣٠"))
        assertEquals("منبه 0:00",Spoken.alarm("١٢ الصبح"))
        assertNull(Spoken.alarm("25:80"))
        assertNull(Spoken.alarm("أيوه"))
    }
    @Test fun rollingPcm(){
        val ring=Samples(4)
        ring.add(shortArrayOf(1,2,3),3)
        ring.add(shortArrayOf(4,5,6),3)
        assertArrayEquals(shortArrayOf(3,4,5,6),ring.take())
        assertArrayEquals(shortArrayOf(5,6),ring.take(2))
        ring.clear()
        assertEquals(0,ring.take().size)
    }
}
