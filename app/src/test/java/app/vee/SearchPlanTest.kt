package app.vee

import org.junit.Assert.*
import org.junit.Test

class SearchPlanTest {
    private val title=RawUiNode(pkg="reader",text="Library")
    private val list=RawUiNode(pkg="reader",nodeId="feed",scrollable=true,forward=true)
    private fun decide(rows:List<RawUiNode>,pages:Int=0,previous:Int?=null,direction:String="",alternative:Boolean=true)=
        SearchPlan.decide("reader","Downloads",rows,pages,previous,direction,alternative)

    @Test fun understandGoal(){
        assertEquals(ScreenFind("الملفات","التنزيلات",alternative="المتصفح"),
            ScreenFind.parse("خططي دوري على التنزيلات في الملفات، ولو ملقتيهاش جربي المتصفح"))
        assertEquals(ScreenFind("Reader","Downloads",alternative="Files"),
            ScreenFind.parse("find Downloads in Reader otherwise try Files"))
        assertEquals(ScreenFind("الساعة","المؤقت"),ScreenFind.parse("فين المؤقت في الساعة؟"))
        assertNull(ScreenFind.parse("find Downloads in Reader otherwise try Reader"))
        assertNull(ScreenFind.parse("find Downloads in Reader otherwise try Files otherwise try Browser"))
        assertNull(ScreenFind.parse("find 01234567890 in Reader"))
    }
    @Test fun decideFromCurrentUi(){
        assertEquals(SearchPlan.Next.Scroll(list,"down"),decide(listOf(title,list)))
        val up=list.copy(forward=false,backward=true)
        assertEquals(SearchPlan.Next.Scroll(up,"up"),decide(listOf(title,up)))
        assertEquals(SearchPlan.Next.Alternative,decide(listOf(title,up),1,direction="down"))
        assertEquals(SearchPlan.Next.Alternative,decide(listOf(title,list),2))
        assertEquals(SearchPlan.Next.Miss,decide(listOf(title),alternative=false))
        val match=title.copy(text="Downloads")
        assertEquals(SearchPlan.Next.Found(1),decide(listOf(list,match)))
        assertEquals(SearchPlan.Next.Found(2),decide(listOf(match,match)))
    }
    @Test fun shortGoalAndTranslatedLabels(){
        assertEquals("Downloads",SearchPlan.shortLabel("فين التنزيلات؟"))
        assertNull(SearchPlan.shortLabel("فين ورقي الشخصي"))
        assertEquals("عروض الصيف",SearchPlan.shortLabel("دوري على عروض الصيف في تطبيق من عندي"))
        assertNull(SearchPlan.shortLabel("دوري على 01234567890 في تطبيق من عندي"))
        assertEquals(1,ScreenFind.find("reader","Downloads",listOf(title.copy(text="التنزيلات"))))
        assertEquals(1,ScreenFind.find("reader","التنزيلات",listOf(title.copy(text="Downloads"))))
    }
    @Test fun verifiedIdeasAreScopedAndForgettable(){
        var b=MemoryBook()
        for(day in listOf(5L,5L,6L,7L))b=b.verifiedSearch("reader","التنزيلات","HOME",day,1)
        val saved=MemoryBook.decode(b.encode())
        val idea=saved.searchIdeas("HOME",7).single()
        assertEquals(3,idea.count)
        assertEquals("reader|Downloads",idea.key)
        assertTrue(saved.searchIdeas("WORK",7).isEmpty())
        assertTrue(saved.searchIdeas("HOME",22).isEmpty())
        assertTrue(saved.exclude("reader",true).items.isEmpty())
        assertTrue(saved.forget(idea).items.isEmpty())
        assertTrue(saved.copy(enabled=false).searchIdeas("HOME",7).isEmpty())
        for(day in 5L..7L)b=b.verifiedSearch("files","Downloads","HOME",day,1)
        assertTrue(b.searchIdeas("HOME",7).isEmpty())
        assertEquals(2,b.searchHistory("HOME",7).size)
    }
    @Test fun noLearningFromPrivateOrUncertainText(){
        val book=MemoryBook()
        for(count in listOf(0,2))assertEquals(book,book.verifiedSearch("reader","Downloads","HOME",1,count))
        assertEquals(book,book.verifiedSearch("reader","private filename","HOME",1,1))
        assertEquals(book,book.verifiedSearch("com.wallet","Downloads","HOME",1,1))
    }
    @Test fun rankAppsButPreserveUserChoice(){
        val files=Installed("My Files","com.sec.android.app.myfiles")
        val browser=Installed("Browser","org.mozilla.firefox")
        val other=Installed("Other","com.example.other")
        val options=SearchPlan.options("Downloads",listOf(other,browser,files,files,
            Installed("Vee","app.vee"),Installed("Wallet","com.wallet")),MemoryBook())
        assertEquals(listOf(files,browser,other),options)
        assertEquals(files,SearchPlan.preferred("Downloads",options))
        assertNull(SearchPlan.preferred("Downloads",options+Installed("Files","com.google.android.apps.nbu.files")))
        assertNull(SearchPlan.preferred("Search",options))
        assertEquals(listOf(browser,other),SearchPlan.options("Downloads",options,MemoryBook().exclude(files.pkg,true)))
    }
    @Test fun categorySupportsUnknownApps(){
        val gallery=Installed("Gallery","example.newgallery",category=3)
        assertEquals(gallery,SearchPlan.options("Photos",listOf(Installed("A","example.other"),gallery),MemoryBook()).first())
        assertNull(SearchPlan.preferred("Photos",listOf(gallery)))
    }
    @Test fun stopWithoutReliableEvidence(){
        val rows=listOf(title,list)
        assertEquals(SearchPlan.Next.Unclear,decide(rows,1,SearchPlan.signature(rows)))
        for(nodes in listOf(emptyList(),listOf(title.copy(password=true)),listOf(title.copy(pkg="other")),
            listOf(title.copy(editable=true)),rows+list.copy(nodeId="other"))){
            assertEquals(SearchPlan.Next.Unclear,decide(nodes))
        }
    }
}
