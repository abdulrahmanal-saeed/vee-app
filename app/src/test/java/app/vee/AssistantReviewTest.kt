package app.vee

import org.junit.Assert.*
import org.junit.Test

class AssistantReviewTest {
    @Test fun searchAcrossLanguages(){
        assertEquals(ScreenFind("Clock","Search"),ScreenFind.parse("open Clock and find Search"))
        assertEquals(1,ScreenFind.find("app","بحث",listOf(RawUiNode(pkg="app",desc="Search settings"))))
        assertEquals(1,ScreenFind.find("app","battery",listOf(RawUiNode(pkg="app",text="البطارية"))))
        assertEquals(0,ScreenFind.find("app","بحث",listOf(RawUiNode(pkg="app",text="research"))))
    }
    @Test fun twoInterfacesNoFixedCoordinates() {
        val request=requireNotNull(ScreenFind.parse("افتحي المتجر ودوري على عروض"))
        assertEquals("المتجر",request.app)
        val first=RawUiNode(pkg="one",text="عروض اليوم")
        val second=RawUiNode(pkg="two",desc="كل العروض • عروض",nodeId="new")
        assertEquals(1,ScreenFind.find("one",request.term,listOf(first)))
        assertEquals(1,ScreenFind.find("two",request.term,listOf(second)))
        assertEquals(0,ScreenFind.find("one",request.term,listOf(first.copy(password=true),second,first.copy(editable=true))))
    }
    @Test fun rejectUnapprovedTargetsAndRebuildEveryStep(){
        val pkg="com.example.demo"
        val step=PlanStep("a",PlanOp.APP_OPEN,pkg,params=mapOf("text" to "ignored"),onFail=OnFailPolicy.FALLBACK_UI)
        val source=StructuredPlan(PlanSchema.VERSION,"demo","",PlanRisk.SAFE,true,listOf(step))
        val clean=requireNotNull(LaunchReview.checked(source,setOf(pkg))).steps.single()
        assertEquals(listOf(pkg),clean.expect.packages)
        assertTrue(clean.params.isEmpty())
        assertEquals(OnFailPolicy.STOP_HANDOVER,clean.onFail)
        assertNull(LaunchReview.checked(source,emptySet()))
        assertNull(LaunchReview.checked(source.copy(steps=listOf(step.copy(op=PlanOp.UI_TAP_SUBMIT))),setOf(pkg)))
    }
}
