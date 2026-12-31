package app.vee
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class RouterTest {
    private var time=0L
    private var policy=Policy(false,5,Provider.entries.toSet())
    private var units=0
    private val meter=object:Meter {
        override fun used()=units
        override fun reserve(units:Int,limit:Int):Boolean {
            if(used()+units>limit)return false
            this@RouterTest.units+=units
            return true
        }
    }
    private val offers=Provider.entries.mapIndexed {i,p->
        Offer(p,"demo",i+1,if(i==0)setOf(Purpose.SUMMARY) else Purpose.entries.toSet())
    }
    private var offline=false
    private val calls=mutableListOf<Envelope>()
    private val router=Router(offers,{policy},meter,Transport { req->
        calls+=req
        if(offline)throw IOException()
        when(req.provider){
            Provider.OpenAI -> """{"choices":[{"message":{"content":"open settings"}}]}"""
            Provider.Gemini -> """{"candidates":[{"content":{"parts":[{"text":"ok"}]}}]}"""
            Provider.Claude -> """{"content":[{"text":"ok"}]}"""
        }
    },{time})
    private val message=Payload(Purpose.SUMMARY,"رسالة وهمية",Privacy.PERSONAL)
    private fun review()=router.start(message) as Route.Review
    @Test fun rejectionAndReplay(){
        val r=review()
        assertEquals(message,r.payload)
        router.decide(r.id,false)
        router.decide(r.id,true)
        assertEquals(0,calls.size)
        assertEquals(0,units)
    }
    @Test fun timeout(){
        val r=review()
        time=30000
        assertTrue(router.decide(r.id,true) is Route.Closed)
        assertTrue(calls.isEmpty())
    }
    @Test fun localAndProtected(){
        assertTrue(router.start(message.copy(privacy=Privacy.PROTECTED)) is Route.Closed)
        val id=review().id
        policy=policy.copy(localOnly=true)
        router.decide(id,true)
        assertTrue(router.start(message) is Route.Closed)
        assertTrue(calls.isEmpty())
    }
    @Test fun fallbackRequiresNewConsent(){
        offline=true
        val first=review()
        val second=router.decide(first.id,true) as Route.Review
        assertEquals(Provider.Gemini,second.offer.provider)
        assertEquals(1,calls.size)
        offline=false
        assertEquals(Route.Answer("ok"),router.decide(second.id,true))
        assertEquals(2,calls.size)
        assertEquals(3,units)
    }
    @Test fun noUnauthorizedFallback(){
        policy=policy.copy(allowed=setOf(Provider.OpenAI))
        offline=true
        assertTrue(router.decide(review().id,true) is Route.Closed)
        assertEquals(1,calls.size)
    }
    @Test fun strictBudget(){
        policy=policy.copy(limit=1)
        val id=review().id
        assertEquals(Route.Answer("open settings"),router.decide(id,true))
        router.decide(id,true)
        assertTrue(router.start(message) is Route.Closed)
        assertEquals(1,calls.size)
        assertTrue(calls.single().json.contains(message.text))
    }
    @Test fun changedLimit(){
        val id=review().id
        policy=policy.copy(limit=0)
        assertTrue(router.decide(id,true) is Route.Closed)
        assertTrue(calls.isEmpty())
    }
    @Test fun taskAndAvailability(){
        val r=router.start(message.copy(purpose=Purpose.TRANSLATION)) as Route.Review
        assertEquals(Provider.Gemini,r.offer.provider)
        policy=policy.copy(allowed=setOf(Provider.Claude))
        assertTrue(router.decide(r.id,true) is Route.Closed)
        assertEquals(Route.Answer("ok"),router.decide(review().id,true))
        assertEquals(Provider.Claude,calls.single().provider)
    }
}
