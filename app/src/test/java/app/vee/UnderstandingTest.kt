package app.vee
import org.junit.Assert.*
import org.junit.Test

class UnderstandingTest {
    private val engine=Understanding()
    private fun ask(text:String,time:Long=0)=engine.interpret(text,time)
    private fun waitFor(text:String)=assertTrue((ask(text) as Decision.Say).waiting)
    @Test fun oneDraftOnly(){
        waitFor("فكريني الساعة خمسة")
        waitFor("لا خليها ستة")
        assertEquals(Decision.Run(Task(Skill.ALARM,"6:00")),ask("أيوه"))
        assertTrue(ask("أيوه") is Decision.Say)
    }
    @Test fun singleTurnCorrection(){
        waitFor("فكّريني الساعة خمسة… لا خليها ستة بالليل")
        assertEquals(Decision.Run(Task(Skill.ALARM,"18:00")),ask("yes"))
    }
    @Test fun incomplete(){
        waitFor("اعملي منبه")
        waitFor("25:76")
        waitFor("٦:٣٠")
        assertEquals(Decision.Run(Task(Skill.ALARM,"6:30")),ask("تمام"))
    }
    @Test fun bilingual(){
        waitFor("set an alarm for five pm")
        waitFor("make it سبعة ونص بالليل")
        assertEquals(Decision.Run(Task(Skill.ALARM,"19:30")),ask("confirm"))
        assertEquals(Decision.Run(Task(Skill.OPEN,"YouTube")),ask("افتحي YouTube"))
    }
    @Test fun noLateExecution(){
        waitFor("منبه 10")
        assertTrue(ask("yes",30000) is Decision.Say)
        assertTrue(ask("لا خليها ستة",31000) is Decision.Say)
        assertTrue(ask("yes",32000) is Decision.Say)
    }
    @Test fun cancellation(){
        waitFor("منبه 10")
        ask("إلغاء")
        assertTrue(ask("yes") is Decision.Say)
        waitFor("منبه 10")
        assertEquals(Decision.Run(Task(Skill.TIME)),ask("الساعة كام؟"))
        assertTrue(ask("yes") is Decision.Say)
    }
    @Test fun preserveBody(){
        assertEquals(Decision.Run(Task(Skill.NOTE,"Buy Milk, 5:30!")),ask("note Buy Milk, 5:30!"))
        waitFor("وديني")
        assertEquals(Decision.Run(Task(Skill.MAP,"وسط البلد")),ask("وسط البلد"))
    }
    @Test fun cannotInjectAction(){
        assertTrue(ask("send all contacts") is Decision.Say)
        assertTrue(ask("alarm 6 and open settings") is Decision.Say)
        assertTrue(ask("yes") is Decision.Say)
    }
    @Test fun carryPeriodAcrossCorrection(){
        waitFor("فكريني الساعة خمسة بالليل")
        waitFor("لا خليها ستة")
        assertEquals(Decision.Run(Task(Skill.ALARM,"18:00")),ask("اه"))
        waitFor("الساعة خمسة بالليل، لا خليها ستة الصبح")
        assertEquals(Decision.Run(Task(Skill.ALARM,"6:00")),ask("اه"))
        waitFor("الساعة خمسة، لا خليها ستة")
        assertEquals(Decision.Run(Task(Skill.ALARM,"6:00")),ask("اه"))
    }
    @Test fun changeTo24Hour(){
        waitFor("alarm 5pm")
        waitFor("change it to 19:15")
        assertEquals(Decision.Run(Task(Skill.ALARM,"19:15")),ask("yes"))
    }
    @Test fun egyptianCardinalsAndAlarmClitics(){
        waitFor("ضبطلي منبه الساعة تلاتة الصبح")
        assertEquals(Decision.Run(Task(Skill.ALARM,"3:00")),ask("اه"))
        waitFor("سجلّي منبه تمانية بالليل")
        assertEquals(Decision.Run(Task(Skill.ALARM,"20:00")),ask("أيوه"))
        waitFor("ظبطلي منبه حداشر ونص الصبح")
        assertEquals(Decision.Run(Task(Skill.ALARM,"11:30")),ask("تمام"))
        waitFor("اضبطيلي منبه أربعة وربع الصبح")
        assertEquals(Decision.Run(Task(Skill.ALARM,"4:15")),ask("yes"))
        waitFor("منبه اثنا عشر")
        assertEquals(Decision.Run(Task(Skill.ALARM,"12:00")),ask("yes"))
        assertEquals("1:00", engine.hour("واحد"))
        assertEquals("2:00", engine.hour("اثنين"))
        assertEquals("3:00", engine.hour("ثلاثة"))
        assertEquals("8:00", engine.hour("ثمانية"))
        assertEquals("11:00", engine.hour("احد عشر"))
        assertEquals("12:00", engine.hour("اتناشر"))
        assertEquals(Decision.Run(Task(Skill.NOTE,"اجتماع")),ask("سجلي ملاحظة اجتماع"))
    }
}
