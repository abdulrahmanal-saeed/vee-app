package app.vee

import org.junit.Test
import org.junit.Assert.*

class OpenToolsTest {
    @Test fun selectors(){
        val ids=ToolSelection.catalog.map{it.id}
        assertEquals(146,ids.size)
        ids.forEachIndexed{i,id->
            assertEquals(id,OpenTools.named(id)?.id)
            assertEquals(listOf(id),ToolSelection.parse((i+1).toString(),1))
        }
        for(raw in listOf("0","147","1,1","1;2","1,2,3,4,5,6,7,8,9","open","1,2 then delete"))
            assertNull(ToolSelection.parse(raw,1))
        assertNull(ToolSelection.parse("1",2))
        assertNull(ToolSelection.parse("1,2",1))
        assertEquals(ids.take(2),ToolSelection.parse("1, 2",2))
        assertEquals("device_battery_status",OpenTools.alias("البطارية كام"))
        assertEquals("device_time_status",OpenTools.alias("الساعة كام"))
    }
    @Test fun planLimits(){
        assertEquals(listOf("الرام","البطارية كام","الساعة كام"),OpenTools.parts("الرام وبعدين البطارية كام ثم الساعة كام"))
        assertNull(OpenTools.parts(List(9){"a"}.joinToString(" then ")))
        assertNull(OpenTools.parts(""))
        assertNull(OpenTools.fields("travel_plan_append_days","رحلة"))
        assertEquals("رحلة" to "اليوم الأول",OpenTools.fields("travel_plan_create","رحلة | اليوم الأول"))
        assertNull(OpenTools.fields("send_to_sms_message","رقم | رسالة"))
    }
    @Test fun outcomes(){
        assertEquals(ToolOutcome.FAILED,Evidence.classify("sms_list",Mood.Confused,false,false))
        assertEquals(ToolOutcome.REVIEW,Evidence.classify("memo_create",Mood.Wink,false,false))
        assertEquals(ToolOutcome.REVIEW,Evidence.classify("launch_app",Mood.Wink,true,true))
        assertEquals(ToolOutcome.VERIFIED,Evidence.classify("memo_create",Mood.Wink,false,true))
        assertEquals(ToolOutcome.VERIFIED,Evidence.classify("device_time_status",Mood.Idle,false,false))
        assertTrue(OpenTools.reads.all{ToolCatalog.byId(it)!=null})
    }
    @Test fun learnsEveryCatalogId(){
        for(tool in ToolCatalog.live()){
            val memory=(1L..3L).fold(MemoryBook()){m,d->m.verifiedTool(tool.id,"HOME",d)}
            val proposal=GuideLibrary().suggest(memory.tools("HOME").single()).proposals.single()
            assertEquals(listOf(tool.id),GuideFormat.parse(proposal.markdown).tools)
        }
    }
    @Test fun orderedGrowth(){
        val ids=listOf("device_battery_status","device_time_status","device_memory_status")
        var m=MemoryBook()
        for(d in listOf(1L,1L,2L))m=m.verifiedChain(ids,"HOME",d)
        assertTrue(m.tools("HOME").isEmpty())
        assertEquals(m,m.verifiedChain(ids+ids,"HOME",3))
        assertEquals(m,m.verifiedChain(ids+"unknown","HOME",3))
        m=MemoryBook.decode(m.verifiedChain(ids,"HOME",3).encode())
        val item=m.tools("HOME").single()
        assertTrue(m.tools("WORK").isEmpty())
        val lib=GuideLibrary().suggest(item)
        val proposal=lib.proposals.single()
        val row=lib.decide(proposal,true).find(proposal.target)!!
        assertEquals(ids,row.guide.tools)
        assertFalse(row.enabled)
        assertTrue(m.forget(item).tools("HOME").isEmpty())
        assertTrue(lib.decide(proposal,false).suggest(item).proposals.isEmpty())
    }
}
