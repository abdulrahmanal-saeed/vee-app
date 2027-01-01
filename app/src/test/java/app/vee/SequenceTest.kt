package app.vee

import org.junit.Assert.*
import org.junit.Test

class SequenceTest {
    private val first="com.example.books"
    private val second="com.example.reader"
    private val scope="WORK"
    private fun seen():MemoryBook = (1L..3L).fold(MemoryBook()){ b,day ->
        b.verifiedSequence(first,second,scope,day).verifiedSequence(first,second,scope,day)
    }
    @Test fun distinctDaysAndScope(){
        val b=MemoryBook.decode(seen().encode())
        assertTrue(b.sequences("HOME").isEmpty())
        assertEquals(3,b.sequences(scope).single().count)
        assertEquals(first,b.sequences(scope).single().firstApp)
        assertTrue(b.copy(enabled=false).sequences(scope).isEmpty())
        assertTrue(b.forget(b.sequences(scope).single()).sequences(scope).isEmpty())
    }
    @Test fun exclusionsAndNoAutoActivation(){
        val b=seen()
        assertTrue(b.exclude(first,true).items.isEmpty())
        assertTrue(b.exclude(second,true).items.isEmpty())
        assertEquals(b,b.verifiedSequence(first,"com.example.bank",scope,6))
        assertEquals(b,b.verifiedSequence(first,first,scope,7))
        val r=Routine("day",listOf(SkillStep(Move.APP,Domain.WORK,"$first/.Main")),StartRule.MORNING)
        assertTrue(r.automatic("test",emptySet(),true){ error("no automatic launch") }.done.isEmpty())
    }
}
