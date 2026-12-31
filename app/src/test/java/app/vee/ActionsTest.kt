package app.vee

import org.junit.Test
import org.junit.Assert.*
import java.time.*

class ActionsTest {
    private fun parse(text:String)=(Understanding().interpret(text,0) as Decision.Prepare).spec
    @Test fun exactText(){
        val s=parse("ابعتي لأحمد على واتساب بالنص: هتأخر عشر دقايق، اتصل بي 5:30!")
        assertEquals("أحمد",s.target)
        assertEquals("هتأخر عشر دقايق، اتصل بي 5:30!",s.body)
        assertEquals(Messenger.PERSONAL.pkg,s.app)
    }
    @Test fun business(){
        val s=parse("واتس الشغل لمحمد علي: Hello, Vee!")
        assertEquals(Messenger.BUSINESS.pkg,s.app)
        assertEquals("محمد علي",s.target)
        assertEquals("Hello, Vee!",s.body)
    }
    @Test fun english(){
        val s=parse("send to Alex on WhatsApp Business: meet at 10:45.")
        assertEquals("Alex",s.target)
        assertEquals(Messenger.BUSINESS.pkg,s.app)
        assertEquals("meet at 10:45.",s.body)
    }
    @Test fun contacts(){
        val people=listOf(Person("أحمد","01000000000"),Person("احمد علي","+201100000000"),Person("Ahmed","01200000000"),Person("احمد","+201000000000"))
        assertEquals(2,Actions.people("احمد",people).size)
        assertEquals(1,Actions.people("أحمد علي",people).size)
        assertTrue(Actions.people("",people).isEmpty())
        assertTrue(Actions.people("أحمد",emptyList()).isEmpty())
    }
    @Test fun phones(){
        assertEquals("201000000000",Actions.international("٠١٠ ٠٠٠٠ ٠٠٠٠"))
        assertEquals("441234567890",Actions.international("0044 1234567890"))
        assertEquals("201000000000",Actions.international("+201000000000"))
        assertEquals("971501234567",Actions.international("+971 50 123 4567"))
        assertEquals("971501234567",Actions.international("050 123 4567","971"))
        assertEquals("971509876543",Actions.international("50 987 6543","+971"))
        assertEquals("971501234567",Actions.international("971501234567","971"))
        assertEquals("201000000000",Actions.international("+201000000000","971"))
        assertNull(Actions.international("05012345","971"))
        assertNull(Actions.international("12345678"))
        val prev=Actions.defaultCountryCode
        try {
            Actions.configureCountryCode("+971")
            assertEquals("971",Actions.defaultCountryCode)
            assertEquals("971501234567",Actions.international("0501234567"))
            Actions.configureCountryCode("invalid")
            assertEquals("20",Actions.defaultCountryCode)
        } finally {
            Actions.defaultCountryCode=prev
        }
        listOf("*123#","0100000,123","01000;23","tel:123456","abc123456","12345").forEach{assertNull(Actions.number(it))}
    }
    @Test fun dial(){
        assertEquals("أحمد",parse("اتصلي بأحمد").target)
        assertEquals("باسم",parse("كلمي باسم").target)
        assertEquals(Operation.DIAL,parse("call +441234567890").op)
    }
    @Test fun calendar(){
        val s=parse("ضيفي موعد مراجعة المشروع بكرة الساعة خمسة ونص بالليل")
        assertEquals("مراجعة المشروع",s.target)
        assertEquals("17:30",s.time)
        assertEquals(LocalDate.of(2027,1,1),Actions.date(s.day,LocalDate.of(2026,12,31)))
    }
    @Test fun timeZones(){
        val z=ZoneId.of("Europe/Berlin")
        val now=Instant.parse("2025-01-01T00:00:00Z")
        assertNull(Actions.event("2026-03-29","02:30",z,now))
        assertNull(Actions.event("2026-10-25","02:30",z,now))
        assertNull(Actions.event("2024-12-31","23:30",z,now))
        assertNull(Actions.event("2026-02-29","19:00",z,now))
        assertEquals(Instant.parse("2026-03-29T15:30:00Z"),Actions.event("2026-03-29","17:30",z,now)?.toInstant())
    }
    @Test fun rides(){
        val s=parse("احجزيلي كريم من هنا لمطار القاهرة")
        assertEquals(Operation.RIDE,s.op)
        assertEquals("مطار القاهرة",s.target)
    }
    @Test fun email(){
        val s=parse("email test@example.org: Hi, there!")
        assertEquals("test@example.org",s.target)
        assertEquals("Hi, there!",s.body)
    }
    @Test fun pdfAndOpen(){
        assertEquals(Operation.PDF,parse("افتحي ملف PDF").op)
        assertNull(Actions.parse("افتحي واتساب"))
        assertNull(Actions.parse("ملاحظة اتصلي بأحمد"))
        assertNull(Actions.parse("الساعة كام؟"))
    }
    @Test fun expired(){
        val t=Ticket(ActionSpec(Operation.CHAT),5)
        assertFalse(t.take(30005))
    }
    @Test fun oneShot(){
        val t=Ticket(ActionSpec(Operation.DIAL),5)
        assertTrue(t.take(30004))
        assertFalse(t.take(30004))
    }
    @Test fun cancelOldAlarm(){
        val u=Understanding()
        u.interpret("منبه خمسة",1)
        assertTrue(u.interpret("كلمي أحمد",2) is Decision.Prepare)
        assertTrue(u.interpret("yes",3) is Decision.Say)
    }
    @Test fun changeMeridiemOnly(){
        val u=Understanding()
        u.interpret("منبه 5:20",0)
        u.interpret("بالليل",100)
        assertEquals(Decision.Run(Task(Skill.ALARM,"17:20")),u.interpret("أيوه",101))
    }
    @Test fun midnight(){
        val u=Understanding()
        u.interpret("منبه 12:10",0)
        u.interpret("الصبح",100)
        assertEquals(Decision.Run(Task(Skill.ALARM,"0:10")),u.interpret("yes",101))
    }
    @Test fun preserveVoiceTranscript(){
        val s=parse(Spoken.commandText("بقولك إيه يا في، ابعتي لأحمد على واتساب بالنص: الساعة 5:30!"))
        assertEquals("الساعة 5:30!",s.body)
    }
}
