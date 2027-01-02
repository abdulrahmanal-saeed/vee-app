package app.vee

import org.junit.Test
import org.junit.Assert.*

class SearchTrailTest {
    private val reader="org.example.reader"
    private val files="org.example.files"
    private val browser="org.mozilla.firefox"
    @Test fun twoNamedFallbacksAndNoLoops(){
        val ar=ScreenFind.parse("دوري على التنزيلات في القارئ ولو ملقتيهاش جربي الملفات أو جربي المتصفح")!!
        assertEquals("الملفات",ar.alternative)
        assertEquals("المتصفح",ar.backup)
        val en=ScreenFind.parse("find Downloads in Reader otherwise try Files or try Browser")!!
        assertEquals("Browser",en.backup)
        assertNull(ScreenFind.parse("find Downloads in Reader otherwise try Files or try Reader"))
        assertNull(ScreenFind.parse("find Downloads in Reader otherwise try Files or try Files"))
        assertNull(ScreenFind.parse("find Downloads in Reader otherwise try Files or try Browser or try Other"))
        val request=listOf(en,ScreenFind("Clock",""))
        assertNull(CrossPlan.resolve(request){if(it=="Reader")reader else browser})
        assertNull(CrossPlan.resolve(request){if(it=="Browser")"com.bank.app" else it})
        assertEquals(listOf("Files","Browser"),CrossPlan.resolve(request){it}!!.first().candidates)
    }
    @Test fun queueNeverEscapesReview(){
        val order=listOf(files,browser)
        val plan=SearchTrail(reader,order)
        assertEquals(files,plan.take{true})
        assertEquals(browser,plan.take{true})
        assertNull(plan.take{true})
        assertEquals(2,plan.attempts)
        val revoked=SearchTrail(reader,order)
        assertEquals(browser,revoked.take{it!=files})
        assertFalse(revoked.available)
        for(bad in listOf(order+reader,listOf(reader),listOf(files,files),listOf("android"),order+"other")){
            assertFalse(SearchTrail(reader,bad).available)
        }
        assertFalse(CrossStep(ScreenFind("Reader","Home",true),reader,files).validTargets())
        assertFalse(CrossStep(ScreenFind("Reader","Home"),reader,null,files).validTargets())
    }
    @Test fun learnedAppThenUniqueRole(){
        val apps=listOf(Installed("Reader",reader),Installed("Files",files),Installed("Browser",browser))
        val memory=(1L..3L).fold(MemoryBook()){m,d->m.verifiedSearch(files,"Downloads","p",d,1)}
        fun choices(m:MemoryBook)=SearchPlan.alternatives("Downloads",reader,apps,m,"p",4).map{it.pkg}
        assertEquals(listOf(files,browser),choices(memory))
        assertEquals(listOf(files),choices(memory.exclude(browser,true)))
        assertEquals(listOf(browser),choices(memory.exclude(files,true)))
    }
    @Test fun egyptianContextResolvesOnlyUnambiguousApp(){
        val route=CrossPlan.parse("افتحي القارئ وبعدين دوري فيه على الفصول وبعدين انزلي فيه لتحت")!!
        assertEquals(3,route.size)
        assertEquals("الفصول",route[1].term)
        assertEquals("down",route[2].direction)
        assertTrue(route.all{it.app=="القارئ"})
        assertNull(CrossPlan.parse("دوري على الكتب في القارئ ولو ملقتيهاش جربي المكتبة وبعدين دوري فيه على الفصول"))
        assertNull(CrossPlan.parse("افتحي القارئ وبعدين دوري فيه على 01234567890"))
    }

    @Test fun differentQueriesLearnOneReusablePattern(){
        var book=MemoryBook()
        listOf("الفصول","الرياضيات","العلوم").forEachIndexed{i,text->
            val steps=listOf(CrossStep(ScreenFind("Reader",text),reader,null),
                CrossStep(ScreenFind("Files","Books",true,followUp=text),files,null))
            book=book.verifiedRoute(steps,"p",i+1L)
            assertFalse(book.encode().contains(text))
        }
        val m=MemoryBook.decode(book.encode())
        val item=RouteLearning.ideas(m,"p",3).single()
        val template=RouteLearning.replay(m,item,"p",3)!!
        assertNull(RouteLearning.bind(template,emptyMap()))
        assertNull(RouteLearning.bind(template,mapOf(0 to "first",1 to "01234567890")))
        assertNull(RouteLearning.bind(template,mapOf(0 to "first",1 to "second then open bank")))
        val bound=RouteLearning.bind(template,mapOf(0 to "الفهرس",1 to "الرحلات"))!!
        assertEquals("الفهرس",bound.first().request.term)
        assertEquals("الرحلات",bound.last().request.followUp)
        assertEquals("Books",bound.last().request.term)
        assertEquals(listOf(reader,files),bound.map{it.pkg})
        assertTrue(template.all{RouteLearning.needsInput(it.request)})
        assertTrue(bound.none{RouteLearning.needsInput(it.request)})
    }
}
