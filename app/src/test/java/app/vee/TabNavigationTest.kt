package app.vee
import org.junit.Assert.*
import org.junit.Test

class TabNavigationTest {
    private val a=RawUiNode(pkg="clock",parentGroup=7,desc="Timer",selected=true)
    private val b=a.copy(desc="Stopwatch",selected=false,clickable=true)
    @Test fun suggestionsRespectDaysScopeAndForget(){
        var b=MemoryBook()
        for(day in listOf(4L,4L,5L,4L))b=b.verifiedTab("clock","Timer","HOME",day)
        assertTrue(b.tabs("HOME").isEmpty())
        b=MemoryBook.decode(b.verifiedTab("clock","المؤقت","HOME",6L).encode())
        val saved=b.tabs("HOME").single()
        assertEquals(3,saved.count)
        assertTrue(b.tabs("WORK").isEmpty())
        assertTrue(b.copy(enabled=false).tabs("HOME").isEmpty())
        assertTrue(b.exclude("clock",true).items.isEmpty())
        assertTrue(b.forget(saved).items.isEmpty())
        assertEquals(b,b.verifiedTab("com.wallet","Timer","HOME",7))
        assertEquals(b,b.verifiedTab("clock","private name","HOME",7))
    }
    @Test fun tabThenSearch(){
        val time=ScreenFind.parse("افتحي الساعة واختاري تبويب المؤقت وبعدين دوري على ابدأ")
        assertEquals("المؤقت",time?.term)
        assertEquals("ابدأ",time?.followUp)
        assertTrue(time?.navigate==true)
        assertEquals("Start",ScreenFind.parse("open Clock and select Timer then find Start")?.followUp)
        assertNull(ScreenFind.parse("open Clock and select Delete then find Start"))
        assertNull(ScreenFind.parse("open Clock and select Timer then find 01234567890"))
        assertFalse(ScreenFind.parse("open Clock and find Timer")!!.navigate)
    }
    @Test fun oneScrollableBranchOnly(){
        val outer=RawUiNode(pkg="app",nodeId="1",scrollable=true,forward=true)
        val inner=outer.copy(nodeId="2",parentId="1",backward=true)
        val second=inner.copy(nodeId="3")
        assertEquals(inner,ScreenFind.listFor("app",listOf(outer,inner),"down"))
        assertEquals(inner,ScreenFind.listFor("app",listOf(outer,inner),"up"))
        assertNull(ScreenFind.listFor("app",listOf(outer,inner,second),"down"))
        assertNull(ScreenFind.listFor("app",listOf(outer),"up"))
        assertNull(ScreenFind.listFor("other",listOf(outer,inner),"down"))
        assertNull(ScreenFind.listFor("app",listOf(inner.copy(password=true)),"down"))
    }
    @Test fun oneScrollAndNoChainedAction(){
        assertEquals("up",ScreenFind.parse("افتحي الإعدادات واطلعي لفوق")?.direction)
        assertEquals("down",ScreenFind.parse("open Settings and scroll down")?.direction)
        assertNull(ScreenFind.parse("افتحي الساعة وانزلي لفوق"))
        assertNull(ScreenFind.parse("open Settings and scroll down then delete"))
    }
    @Test fun sameGoalAfterReorder(){
        val input=ScreenFind.parse("افتحي الساعة واختاري تبويب ساعة الإيقاف")
        assertTrue(input?.navigate==true)
        assertEquals(b,TabNavigation.target("clock",input!!.term,listOf(b,a)))
        assertEquals(ScreenFind("Clock","Timer",true),ScreenFind.parse("open Clock and select Timer"))
        assertNull(ScreenFind.parse("open Clock and select Delete"))
        assertEquals(a,TabNavigation.target("clock","المؤقت",listOf(a,b)))
    }
    @Test fun nestedLabelAndChangedChild(){
        val selected=a.copy(desc="",nodeId="a")
        val target=b.copy(desc="",nodeId="b")
        val title=RawUiNode(pkg="clock",text="Apps",parentId="b")
        val group=listOf(selected,target,title.copy(parentId="a",text="Games"))
        assertEquals(target,TabNavigation.target("clock","التطبيقات",group+title))
        assertNull(TabNavigation.target("clock","Apps",group+title.copy(text="Install")))
        assertNull(TabNavigation.target("clock","Apps",group+title+title.copy(text="Buy")))
        assertNull(TabNavigation.target("clock","Apps",group+title.copy(clickable=true)))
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
