package app.vee

import java.net.InetAddress
import org.junit.Test
import org.junit.Assert.*

class RouteEvidenceTest {
    private val pkg="org.demo.app"
    @Test fun oneSpecificStep(){
        val search=ScreenFind("Demo","البحث",true)
        assertTrue(CanvasAction.eligible(search))
        assertTrue(CanvasAction.eligible(search.copy(term="Home")))
        assertFalse(CanvasAction.eligible(search.copy(term="Saved")))
        assertFalse(CanvasAction.eligible(search.copy(navigate=false)))
        assertFalse(CanvasAction.eligible(search.copy(followUp="Something")))
        assertFalse(CanvasAction.eligible(search.copy(direction="down")))
    }
    @Test fun gestureIsNotCompletion(){
        val field=RawUiNode(nodeId="Q",pkg=pkg,editable=true,focused=true,hint="بحث")
        fun verified(vararg rows:RawUiNode)=CanvasAction.verified(pkg,"Search",rows.toList())
        assertTrue(verified(field))
        assertFalse(verified())
        assertFalse(verified(field.copy(focused=false)))
        assertFalse(verified(field.copy(hint="Email")))
        assertFalse(verified(field.copy(password=true)))
        assertFalse(verified(field.copy(text="private")))
        assertFalse(verified(field.copy(pkg="org.other.app")))
        assertFalse(verified(field,field.copy(nodeId="B")))
        assertFalse(CanvasAction.verified(pkg,"Home",listOf(field)))
    }
    @Test fun publicHttpsOnly(){
        val url=WebRead.location("web_fetch","example.org/ReadMe")
        assertEquals("https://example.org/ReadMe",url.toString())
        for(bad in listOf("http://example.org","file:///data","https://user@example.org",
            "localhost","internal.lan","https://example.org:8080/a","https://example.org/?token=x",
            "https://[::1]","127.0.0.1","192.168.1.1")){
            assertTrue(bad,runCatching{WebRead.location("web_fetch",bad)}.isFailure)
        }
        for(ip in listOf("127.0.0.1","169.254.169.254","::1","10.0.0.1","192.168.0.1","fd00::1","100.64.0.1")){
            assertFalse(WebRead.publicAddress(InetAddress.getByName(ip)))
        }
        assertTrue(WebRead.publicAddress(InetAddress.getByName("8.8.8.8")))
    }
    @Test fun queriesCannotOverrideOrigin(){
        val url=WebRead.location("web_search","كتب & news")
        assertEquals("html.duckduckgo.com",url.host)
        assertTrue(url.rawQuery.contains("%26"))
        assertTrue(runCatching{WebRead.location("web_search","01234567890")}.isFailure)
        assertEquals(listOf("One","Two"),WebRead.titles("""<a class="result__a">One</a>
            <a href="x">Ignore</a><a class='result__a' href='y'>Two</a>"""))
    }
    @Test fun boundedResponse(){
        assertEquals(512*1024,WebRead.bytes(ByteArray(512*1024).inputStream()).size)
        assertTrue(runCatching{WebRead.bytes(ByteArray(512*1024+1).inputStream())}.isFailure)
    }
}
