package app.vee

import org.junit.Assert.*
import org.junit.Test

class QuickChatTest{
    private val app="com.whatsapp"
    private val person=Person("أحمد حسن","01000000000")
    @Test fun directMessage(){
        val d=QuickChat.parse("ابعتي لأحمد على واتساب بالنص أنا وصلت",null)!!
        assertEquals("أحمد",d.target)
        assertEquals("أنا وصلت",d.text)
        assertEquals(app,d.app)
    }
    @Test fun followup(){
        val raw="ابعتي لأحمد بالنص أنا وصلت!"
        assertNull(QuickChat.parse(raw,null))
        val d=QuickChat.parse(raw,app)!!
        assertEquals("أحمد",d.target)
        assertEquals("أنا وصلت!",d.text)
        assertTrue(QuickChat.matches(d,person,"أحمد حسن","أنا وصلت!"))
        assertFalse(QuickChat.matches(d,person,"أحمد","أنا وصلت!"))
        assertFalse(QuickChat.matches(d,person,"أحمد حسن","أنا وصلت"))
    }
    @Test fun contextualThread(){
        assertEquals("أحمد",QuickChat.thread("كلمي أحمد"))
        assertEquals("أنا وصلت",QuickChat.followup("ابعتي له بالنص أنا وصلت"))
        assertNull(QuickChat.followup("أنا وصلت"))
        val both=QuickChat.parse("كلمي أحمد وابعتي له أنا وصلت",app)!!
        assertEquals("أحمد",both.target)
        assertEquals("أنا وصلت",both.text)
        assertNull(QuickChat.parse("كلمي أحمد وابعتي له أنا وصلت",null))
    }
    @Test fun compound(){
        val d=QuickChat.parse("افتحي الواتساب وكلمي أحمد وابعتي له أنا وصلت",null)!!
        assertEquals(Dictation("أحمد","أنا وصلت",app),d)
        assertNull(QuickChat.parse("افتحي الواتساب وكلمي أحمد",null))
    }
    @Test fun noInferredSend(){
        assertNull(QuickChat.parse("اكتبي لأحمد على واتساب نص جديد",app))
        assertNull(QuickChat.parse("ابعتي إيميل لفلان: مساء الخير",app))
        assertNull(QuickChat.parse("افتحي واتساب",app))
        assertFalse(QuickChat.allowed(Dictation("أحمد","رمز التحقق ١٢٣٤",app)))
        assertFalse(QuickChat.allowed(Dictation("أحمد","hi","other")))
    }
    @Test fun privacy(){
        assertTrue(CloudPlan.create("إزاي أعمل قهوة؟",true,0)!!.ordinary())
        for(t in listOf("اقري رسائلي","عنواني فين","تليفون أحمد","my bank details","hi@example.com"))
            assertFalse(CloudPlan.create(t,true,0)!!.ordinary())
    }
    @Test fun quietCommands(){
        val open=Understanding().interpret("افتحي الواتساب",0)
        assertTrue(open.quiet(Reply("",Mood.Wink)))
        assertFalse(open.quiet(Reply("",Mood.Confused)))
        assertFalse(Decision.Run(Task(Skill.TIME)).quiet(Reply("",Mood.Wink)))
    }
}
