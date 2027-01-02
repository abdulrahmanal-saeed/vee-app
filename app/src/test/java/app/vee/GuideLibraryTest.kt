package app.vee

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import org.json.JSONObject

class GuideLibraryTest {
    private val text get()=GuidePacks.local.first().markdown
    private fun expectFailure(block:()->Unit){assertTrue(runCatching(block).isFailure)}

    @Test fun inventory(){
        val file=listOf("docs","../docs").map{File(it,"tool-inventory.md")}.first{it.exists()}
        val ids=file.readLines().filter{it.matches(Regex("""\| \d+ \| .*"""))}.take(141).map{it.split('`')[1]}
        assertEquals(141,ids.distinct().size)
        assertEquals(140,ids.count{ToolCatalog.byId(it)?.id==it})
        ids.forEach{assertNotNull(it,ToolCatalog.byId(it))}
        assertTrue(MoreTools.labels.keys.containsAll(MoreTools.panels.keys))
        assertEquals(15,MoreTools.guides.size)
        assertEquals(146,ToolCatalog.live().size)
        assertEquals(25,ToolCatalog.live().count{it.status==ToolStatus.HANDOFF})
        for(id in MoreTools.labels.keys)assertEquals(id,ExtraRequests.match(id))
    }
    @Test fun protectedGuides(){
        val lib=GuideLibrary()
        assertEquals(9,lib.rows.size)
        for(r in lib.rows){
            assertTrue(r.builtIn)
            expectFailure{lib.save(r.guide.markdown,r.revision)}
            expectFailure{lib.remove(r)}
            expectFailure{lib.save(r.guide.markdown.replace(r.guide.name,r.guide.name.uppercase()))}
            assertFalse(GuideLibrary.decode(lib.toggle(r,false).encode()).find(r.guide.name)!!.enabled)
        }
    }
    @Test fun rejectInvalidImports(){
        for(bad in listOf(text.replace("travel_plan_read","bogus"),text.replace("# Workflow",""),
            text.replace("navigation","evil"),text.replace("1.0.0","latest"),text.replace("name:","name: ab\nname:"),text+"\u202e"))
            expectFailure{GuideFormat.parse(bad)}
    }
    @Test fun draftEditAndRollback(){
        val one=GuideLibrary().save(text)
        val draft=one.find("tripReview")!!
        assertFalse(draft.enabled)
        val active=one.toggle(draft,true)
        val revision=active.find("tripReview")!!.revision
        val next=active.save(text.replace("1.0.0","1.1.0"),revision)
        val row=next.find("tripReview")!!
        assertTrue(row.enabled)
        expectFailure{next.save(text,revision)}
        expectFailure{next.remove(draft)}
        val back=GuideLibrary.decode(next.encode()).rollback(row)
        assertEquals(text,back.find("tripReview")!!.guide.markdown)
        assertNull(back.remove(back.find("tripReview")!!).find("tripReview"))
    }
    @Test fun uniqueAllowedMatch(){
        val lib=GuideLibrary()
        val wifi=lib.match("افتح واي فاي","HOME"){true}!!
        assertEquals("wifi",wifi.guide.name)
        assertNull(lib.match("واي فاي","HOME"){it!="wifi_connect"})
        assertNull(lib.toggle(wifi,false).match("واي فاي","HOME"){true})
    }
    @Test fun growthAndStaleness(){
        var memory=MemoryBook()
        for(day in listOf(1L,1L,2L))memory=memory.verifiedTab("clock","Timer","HOME",day)
        assertTrue(memory.tabs("HOME").isEmpty())
        memory=memory.verifiedTab("clock","Timer","HOME",3)
        val item=memory.tabs("HOME").single()
        val first=GuideLibrary().suggest(item)
        val p=first.proposals.single()
        assertEquals(first,GuideLibrary.decode(first.encode()))
        assertTrue(first.decide(p,false).suggest(item).proposals.isEmpty())
        val accepted=first.decide(p,true)
        val base=accepted.find(p.target)!!
        assertFalse(base.enabled)
        for(day in 4L..6L)memory=memory.verifiedTab("clock","Timer","HOME",day,"down")
        val improved=accepted.suggest(memory.tabs("HOME").single{it.tabRequest()!!.direction=="down"})
        val next=improved.proposals.single()
        assertTrue("scroll" in next.added)
        expectFailure{improved.toggle(base,true).decide(next,true)}
        val saved=improved.decide(next,true)
        assertEquals(p.markdown,saved.rollback(saved.find(p.target)!!).find(p.target)!!.guide.markdown)
    }
    @Test fun reviewedStepsOnly(){
        assertEquals(listOf("travel_plan_list","calendar_local_events"),PlanAccess.forms("خطط السفر وبعدين أحداث التقويم المحلي"))
        assertTrue(PlanAccess.forms("خطط السفر ثم unknown").isEmpty())
        assertTrue(PlanAccess.forms(List(7){"travel_plan_list"}.joinToString(" then ")).isEmpty())
        assertTrue("tap_node" in PlanAccess.tools(PlanOp.UI_TAP_NAV))
        for(op in PlanOp.entries)for(id in PlanAccess.tools(op))assertNotNull(ToolCatalog.byId(id))
    }
    @Test fun learnOnlyVerifiedLocalTools(){
        var book=MemoryBook()
        for(day in listOf(1L,2L,1L,2L))book=book.verifiedTool("travel_plan_list","HOME",day)
        assertTrue(book.tools("HOME").isEmpty())
        book=MemoryBook.decode(book.verifiedTool("travel_plan_list","HOME",3).encode())
        val tool=book.tools("HOME").single()
        assertTrue(book.tools("WORK").isEmpty())
        assertEquals(book,book.verifiedTool("unknown_tool","HOME",3))
        val p=GuideLibrary().suggest(tool).proposals.single()
        assertEquals(listOf(tool.key),GuideFormat.parse(p.markdown).tools)
        assertTrue(book.forget(tool).tools("HOME").isEmpty())
        assertTrue(book.copy(enabled=false).tools("HOME").isEmpty())
    }
    @Test fun localForms(){
        val updated=MoreTools.append("""{"trip":"one"}""","trip","two")
        assertEquals("one\ntwo",JSONObject(updated).getString("trip"))
        expectFailure{MoreTools.append("{}","trip","day")}
        expectFailure{MoreTools.rotation("45")}
        assertEquals(3,MoreTools.rotation("270"))
    }
}
