package app.vee
import org.junit.Assert.*
import org.junit.Test

class TabNavigationTest {
    private val a=RawUiNode(pkg="clock",parentGroup=7,desc="Timer",selected=true)
    private val b=a.copy(desc="Stopwatch",selected=false,clickable=true)
    @Test fun sameGoalAfterReorder(){
        val input=ScreenFind.parse("افتحي الساعة واختاري تبويب ساعة الإيقاف")
        assertTrue(input?.navigate==true)
        assertEquals(b,TabNavigation.target("clock",input!!.term,listOf(b,a)))
        assertEquals(ScreenFind("Clock","Timer",true),ScreenFind.parse("open Clock and select Timer"))
        assertNull(ScreenFind.parse("open Clock and select Delete"))
        assertEquals(a,TabNavigation.target("clock","المؤقت",listOf(a,b)))
    }
    @Test fun stopOnAmbiguityOrUnsafeChange(){
        for(node in listOf(b.copy(toggle=true),b.copy(editable=true),b.copy(password=true),b.copy(pkg="other"),
            b.copy(text="Send"),b.copy(visible=false),b.copy(enabled=false),b.copy(parentGroup=3),
            b.copy(selected=true),b.copy(desc="Start Stopwatch"))){
            assertNull(TabNavigation.target("clock","Stopwatch",listOf(a,node)))
        }
        assertNull(TabNavigation.target("clock","Stopwatch",listOf(a,b,b)))
    }
}
