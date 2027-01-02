package app.vee

import org.junit.Assert.*
import org.junit.Test

class ScreenMapTest {
    private val pkg="org.example.reader"
    private val bar=RawUiNode(pkg=pkg,nodeId="bar",className="com.google.android.material.tabs.TabLayout")
    private val first=RawUiNode(pkg=pkg,nodeId="a",parentGroup=4,parentId="bar",selected=true,text="Discover")
    private val last=first.copy(nodeId="b",selected=false,text="",clickable=true)
    private val wrapper=RawUiNode(pkg=pkg,nodeId="w",parentId="b")
    private val title=RawUiNode(pkg=pkg,nodeId="t",parentId="w",text="Highlights")
    private val nodes=listOf(bar,first,last,wrapper,title)
    @Test fun navigateUnknownTabByStructure(){
        assertEquals(last,ScreenMap.inspect(pkg,nodes.reversed()).target("Highlights"))
        assertEquals(2,ScreenMap.inspect(pkg,nodes).choices.size)
        assertEquals("Highlights",ScreenFind.parse("open Reader and select Highlights")?.term)
        assertEquals("الاكتشافات",ScreenFind.parse("افتحي القارئ واختاري تبويب الاكتشافات")?.term)
        assertEquals(last,ScreenMap.inspect(pkg,nodes.dropLast(1)+title.copy(text="",desc="Highlights, Tab 2 of 2")).target("Highlights"))
        assertNull(ScreenMap.inspect(pkg,nodes.drop(1)).target("Highlights"))
        assertNull(ScreenMap.inspect(pkg,nodes.drop(1)+bar.copy(className="CardView")).target("Highlights"))
    }
    @Test fun unsafeActionsAndConflictingLabels(){
        for(name in listOf("delete","Confirm","Buy now","Pay","حذف","تأكيد","إرسال","السماح","01234567890","Highlights then send")){
            assertFalse(name,ScreenMap.canRequest(name))
            assertNull(ScreenMap.inspect(pkg,nodes.dropLast(1)+title.copy(text=name)).target(name))
        }
        for(other in listOf(title.copy(toggle=true),title.copy(password=true),title.copy(editable=true),
            title.copy(clickable=true),title.copy(viewId="a:id/delete_item"),title.copy(desc="Other"),
            title.copy(pkg="other"),title.copy(visible=false),title.copy(enabled=false)))
            assertNull(ScreenMap.inspect(pkg,nodes.dropLast(1)+other).target("Highlights"))
        assertTrue(ScreenMap.inspect("com.bank.test",nodes).choices.isEmpty())
        assertTrue(ScreenMap.inspect(pkg,nodes+title).choices.isEmpty())
        assertTrue(ScreenMap.inspect(pkg,nodes+title.copy(nodeId="p",password=true)).choices.isEmpty())
    }
    @Test fun multipleLevelsInSameApplication(){
        val parsed=CrossPlan.parse("افتحي القارئ واختاري تبويب الاكتشافات وبعدين اختاري قسم المقالات ثم افتحي الساعة")!!
        assertEquals(listOf("القارئ","القارئ","الساعة"),parsed.map{it.app})
        assertEquals("المقالات",parsed[1].term)
        assertNull(CrossPlan.parse("open Reader then select Delete"))
        assertNull(CrossPlan.parse("find Timer in Clock otherwise try Watch then select Highlights"))
    }
    @Test fun ambiguityAcrossGroups(){
        val extra=listOf(first.copy(nodeId="c",parentGroup=7),last.copy(nodeId="d",parentGroup=7,text="Highlights"))
        assertNull(ScreenMap.inspect(pkg,nodes+extra).target("Highlights"))
        assertNull(ScreenMap.inspect(pkg,nodes+last.copy(nodeId="d",text="Highlights")).target("Highlights"))
    }
    @Test fun separateHorizontalCarousel(){
        val list=RawUiNode(pkg=pkg,nodeId="l",scrollable=true,forward=true)
        val row=list.copy(nodeId="r",parentId="l",horizontalOnly=true)
        assertEquals(list,ScreenFind.listFor(pkg,listOf(list,row),"down"))
        assertNull(ScreenFind.listFor(pkg,listOf(row),"down"))
        assertNull(ScreenFind.listFor(pkg,listOf(list,row.copy(horizontalOnly=false,parentId="")),"down"))
    }
    @Test fun alternativesPreferEvidenceAndRespectScope(){
        val primary=Installed("My Files","com.sec.android.app.myfiles")
        val browser=Installed("Browser","org.mozilla.firefox")
        val other=Installed("Reader",pkg)
        val apps=listOf(primary,other,browser)
        fun choose(b:MemoryBook,scope:String="HOME")=SearchPlan.alternative("التنزيلات",primary.pkg,apps,b,scope,5)
        assertEquals(browser,choose(MemoryBook()))
        assertNull(choose(MemoryBook().exclude(browser.pkg,true)))
        var b=MemoryBook()
        for(day in 1L..3L)b=b.verifiedSearch(pkg,"Downloads","HOME",day,1)
        assertEquals(other,choose(b))
        assertEquals(browser,choose(b,"WORK"))
        assertEquals(browser,choose(b.exclude(pkg,true)))
        for(day in 1L..3L)b=b.verifiedSearch(browser.pkg,"Downloads","HOME",day,1)
        assertNull(choose(b))
        assertNull(SearchPlan.alternative("personal name",pkg,apps,b,"HOME",5))
    }
}
