package app.vee
import org.junit.Assert.*
import org.junit.Test
class CloudPlanTest {
    @Test fun classify(){
        assertEquals(Tier.EASY,CloudPlan.create("مين اخترع التليفون",false,0)?.tier)
        assertEquals(Tier.NORMAL,CloudPlan.create("اكتب لي قصة",false,0)?.tier)
        assertEquals(Tier.HARD,CloudPlan.create("حلل المشكلة دي",true,0)?.tier)
    }
    @Test fun secretFilter(){
        listOf("رمز التحقق 1234","sk-123456789012345","1234-abcd-1234-abcd-1234-abcd","password test","س".repeat(5000)).forEach {
            assertNull(CloudPlan.create(it,true,10))
        }
    }
    @Test fun approval(){
        val p=CloudPlan.create("hello",true,20)!!
        assertEquals(30020L,p.until)
        assertTrue(p.destination.contains("OpenAI"))
        assertFalse(p.copy(audio=false).destination.contains("OpenAI"))
    }
}
