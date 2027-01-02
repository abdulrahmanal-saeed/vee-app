package app.vee

import org.junit.Assert.*
import org.junit.Test

class VisualPlanTest {
    private val pkg="org.example.reader"
    private val window=RawUiNode(pkg=pkg,nodeId="bar",box=PixelBox(0,0,400,800),className="TabLayout")
    private val first=RawUiNode(pkg=pkg,nodeId="one",parentId="bar",parentGroup=1,
        box=PixelBox(0,650,200,770),selected=true)
    private val second=first.copy(nodeId="two",selected=false,clickable=true,box=PixelBox(200,650,400,770))
    private val labels=listOf(VisualLine("Discover",PixelBox(20,680,150,730),94f),
        VisualLine("Highlights",PixelBox(220,680,380,730),91f))
    private val frame=WindowRead(listOf(window,first,second),labels,400,800)
    private fun target(f:WindowRead)=ScreenMap.inspect(pkg,VisualPlan.enrich(pkg,f)).target("Highlights")

    @Test fun matchesOnlyInsideTheActualTab(){
        assertEquals("two",target(frame)?.nodeId)
        assertNull(target(frame.copy(width=410)))
        assertNull(target(frame.copy(nodes=listOf(window.copy(className="View"),first,second))))
        assertNull(target(frame.copy(nodes=frame.nodes+second.copy(nodeId="third"))))
        assertNull(target(frame.copy(nodes=listOf(window,first,second.copy(editable=true)))))
        assertNull(target(frame.copy(nodes=listOf(window,first,second.copy(toggle=true)))))
        assertNull(target(frame.copy(nodes=listOf(window,first,second.copy(desc="Other")))))
    }
    @Test fun ambiguousOrSensitiveTextIsNeverActionable(){
        for(bad in listOf(labels.last().copy(confidence=75f),labels.last().copy(text="Delete"),
            labels.last().copy(box=PixelBox(170,670,270,710)),labels.last().copy(text="01234567890"))){
            assertNull(target(frame.copy(lines=listOf(labels.first(),bad))))
        }
        assertNull(target(frame.copy(lines=labels+labels.last())))
        assertEquals("",VisualPlan.summary(labels+labels.first().copy(text="01234567890"),800))
        assertTrue(VisualPlan.summary(labels,800).contains("تحت"))
    }
    @Test fun boundedRecovery(){
        assertEquals(VisualPlan.Action.USE_TREE,VisualPlan.choose(false,0,true,false,false))
        assertEquals(VisualPlan.Action.READ_WINDOW,VisualPlan.choose(true,1,true,false,false))
        assertEquals(VisualPlan.Action.USE_TREE,VisualPlan.choose(true,2,true,false,false))
        assertEquals(VisualPlan.Action.STOP,VisualPlan.choose(true,1,true,true,false))
        assertEquals(VisualPlan.Action.STOP,VisualPlan.choose(true,1,true,false,true))
    }
    @Test fun recoveryUsesOnlyApprovedAlternatives(){
        val unclear=SearchPlan.Next.Unclear
        assertEquals(SearchPlan.Next.Found(1),VisualPlan.replan(unclear,labels,"Highlights",true,true))
        assertEquals(SearchPlan.Next.Alternative,VisualPlan.replan(unclear,labels,"Books",true,true))
        assertEquals(unclear,VisualPlan.replan(unclear,labels,"Books",true,false))
        assertEquals(unclear,VisualPlan.replan(unclear,labels,"Books",false,true))
        assertEquals(unclear,VisualPlan.replan(unclear,emptyList(),"Books",true,true))
        assertEquals(unclear,VisualPlan.replan(unclear,labels.take(1),"Books",true,true))
        assertEquals(SearchPlan.Next.Found(2),VisualPlan.replan(unclear,labels+labels,"Highlights",true,true))
        assertEquals(1,VisualPlan.match("Downloads",listOf(labels.first().copy(text="التنزيلات"))))
    }
}
