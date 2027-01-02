package app.vee

import org.junit.Assert.*
import org.junit.Test

class RouteLearningTest {
    private val a="org.demo.clock"
    private val b="org.demo.library"
    private val c="org.demo.watch"
    private val search=CrossStep(ScreenFind("بيانات مؤقتة","المؤقت"),a,null)
    private val tab=CrossStep(ScreenFind("Reader","Books",true),b,null)
    private val open=CrossStep(ScreenFind("other",""),c,null)
    private val steps=listOf(search,tab,open)
    private fun book()=(1L..3L).fold(MemoryBook()){m,d->m.verifiedRoute(steps,"p",d).verifiedSearch(a,"Timer","p",d,1)}
    @Test fun keepsOnlyVocabularyAndRevalidates(){
        val saved=book().encode()
        assertFalse(saved.contains("مؤقتة"))
        assertFalse(saved.contains("Reader"))
        val restored=MemoryBook.decode(saved)
        val item=RouteLearning.ideas(restored,"p",3).single()
        val result=RouteLearning.replay(restored,item,"p",3)!!
        assertEquals(listOf(a,b,c),result.map{it.pkg})
        assertEquals("Timer",result.first().request.term)
        assertTrue(result[1].request.navigate)
        assertEquals(3,item.count)
        assertNull(RouteLearning.replay(restored,item,"q",3))
        assertNull(RouteLearning.replay(restored,item,"p",18))
        assertNull(RouteLearning.replay(restored.copy(enabled=false),item,"p",3))
        assertNull(RouteLearning.replay(restored.forget(item),item,"p",3))
        val excluded=MemoryBook.decode(restored.exclude(b,true).encode())
        assertTrue(b in excluded.excluded)
        assertTrue(excluded.items.none{it.type==MemoryType.ROUTE || b in it.key})
        assertTrue(excluded.items.any{it.type==MemoryType.SEARCH})
    }
    @Test fun rejectsUnreviewableOrPrivateSteps(){
        assertNull(RouteLearning.key(listOf(search.copy(request=ScreenFind("Clock","private query")),tab)))
        assertNull(RouteLearning.key(listOf(search,tab.copy(pkg="com.bank.app"))))
        assertNull(RouteLearning.key(listOf(search,tab.copy(request=tab.request.copy(followUp="secret")))))
        assertNull(RouteLearning.key(listOf(search,tab,search)))
        assertNull(RouteLearning.key(listOf(search,tab.copy(pkg=a))))
        val key=RouteLearning.key(steps)!!
        assertNull(RouteLearning.decode(key.replace("find","click")))
        assertNull(RouteLearning.decode(key.replace("Timer","Free Text")))
        assertNull(RouteLearning.decode(key.replace(a,"android")))
        assertNull(RouteLearning.decode(key+";"))
    }
    @Test fun noInflationOrLeakAfterExclusion(){
        val once=MemoryBook().verifiedRoute(steps,"p",3)
        assertEquals(once,once.verifiedRoute(steps,"p",3))
        assertEquals(once,once.verifiedRoute(steps,"p",2))
        assertTrue(RouteLearning.ideas(once,"p",3).isEmpty())
        assertTrue(once.exclude(b,true).verifiedRoute(steps,"p",4).items.isEmpty())
        assertTrue(RouteLearning.ideas(book().verifiedRoute(steps,"p",25),"p",25).isEmpty())
    }
    @Test fun downranksOnceAndCanRelearn(){
        val m=book()
        assertEquals(m,m.missedSearch(a,"Timer","p",3))
        assertEquals(m,m.missedSearch(a,"Timer","q",4))
        val stale=MemoryBook.decode(m.missedSearch(a,"Timer","p",4).encode())
        assertEquals(stale,stale.missedSearch(a,"Timer","p",4))
        assertTrue(stale.searchIdeas("p",4).isEmpty())
        assertTrue(RouteLearning.ideas(stale,"p",4).isEmpty())
        val fresh=stale.verifiedRoute(steps,"p",5).verifiedSearch(a,"Timer","p",5,1)
        assertEquals(1,RouteLearning.ideas(fresh,"p",5).size)
        assertEquals(1,fresh.searchIdeas("p",5).size)
    }
    @Test fun knownFallbackPreservesDependenciesAndChoices(){
        val apps=listOf(Installed("Clock",a),Installed("Watch",c))
        val m=(1L..3L).fold(MemoryBook()){mem,d->mem.verifiedSearch(c,"Timer","p",d,1)}
        fun suggest(s:List<CrossStep>)=RouteLearning.suggest(s,apps,m,"p",3).first().alternative
        assertEquals(c,suggest(steps))
        assertNull(suggest(listOf(search,tab.copy(pkg=a))))
        assertEquals(b,suggest(listOf(search.copy(alternative=b),open)))
        assertNull(suggest(listOf(tab,open)))
    }
    @Test fun proactiveOnlyForOneMatchingFirstStep(){
        val m=book()
        fun idea(book:MemoryBook,r:ScreenFind)=RouteLearning.continuation(book,"p",4,a,r)
        assertNotNull(idea(m,search.request.copy(term="Timer")))
        assertNull(idea(m,search.request.copy(alternative="other")))
        assertNull(idea(m,search.request.copy(navigate=true)))
        val ambiguous=(1L..3L).fold(m){mem,d->mem.verifiedRoute(listOf(search,open),"p",d)}
        assertNull(idea(ambiguous,search.request))
        assertNull(idea(m.exclude(b,true),search.request))
    }
    @Test fun horizontalRecoveryStaysOnOneList(){
        val row=RawUiNode(pkg=a,nodeId="bar",className="androidx.recyclerview.widget.RecyclerView",
            text="Books",scrollable=true,horizontalOnly=true,canRight=true)
        fun next(rows:List<RawUiNode>,pages:Int=0,d:String="")=SearchPlan.decide(a,"Timer",rows,pages,null,d,false)
        assertEquals(SearchPlan.Next.Scroll(row,"right"),next(listOf(row)))
        assertEquals(SearchPlan.Next.Unclear,next(listOf(row,row.copy(nodeId="other"))))
        assertEquals(SearchPlan.Next.Unclear,next(listOf(row.copy(className="SeekBar"))))
        assertEquals(SearchPlan.Next.Unclear,next(listOf(row,row.copy(editable=true,nodeId="input"))))
        assertEquals(SearchPlan.Next.Miss,next(listOf(row.copy(canRight=false,canLeft=true)),1,"right"))
        assertEquals(SearchPlan.Next.Miss,next(listOf(row),2,"right"))
        assertEquals(SearchPlan.Next.Found(1),next(listOf(row.copy(text="Timer"))))
    }
}
