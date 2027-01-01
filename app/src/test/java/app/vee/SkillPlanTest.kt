package app.vee

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class SkillPlanTest{
    private val zone=ZoneId.of("UTC")
    private val now=Instant.parse("2030-01-01T10:00:00Z")
    private val plan=Routine("اجتماع",Skills.meeting(),day="2030-01-02",time="11:00",place="الدقي",zone=zone.id)
    private val start=LocalDateTime.parse("2030-01-01T08:20")
    @Test fun meetingParts(){
        val text="اجتماع 2030-01-02 11:00 ومسار وتذكير ومنبه\nالعنوان: الدقي"
        assertTrue(Skills.requested(text))
        val r=Skills.proposal(text)!!
        assertEquals("الدقي",r.place)
        assertEquals("11:00",r.time)
        assertEquals(listOf(Move.MEET,Move.ROUTE,Move.REMIND,Move.ALARM),r.steps.map{it.move})
        assertNull(r.error(now,zone))
    }
    @Test fun egyptianMeeting(){
        val r=Skills.proposal("اجتماع بكرة الساعة ٥ مساء ومسار للدقي وفكريني قبله ب٢٠ دقيقة ومنبه")!!
        assertEquals("17:00",r.time)
        assertEquals("الدقي",r.place)
        assertEquals(20,r.lead)
    }
    @Test fun missingData(){
        assertNotNull(plan.copy(day="").error(now,zone))
        assertNotNull(plan.copy(place="").error(now,zone))
        assertNotNull(plan.copy(time="25:15").error(now,zone))
        assertNotNull(plan.copy(day="2030-01-01",time="10:15").error(now,zone))
        assertNotNull(plan.copy(rule=StartRule.MORNING).error(now,zone))
    }
    @Test fun resumeAfterFailure(){
        val first=plan.complete("ok")
        assertNotNull(first.block(setOf(Domain.MAP),true,zone))
        val restored=Skills.decode(Skills.encode(listOf(first))).single()
        assertEquals(first,restored)
        assertNull(restored.block(emptySet(),true,zone))
        assertEquals(Move.ROUTE,restored.next!!.move)
        val reminder=restored.complete("ok")
        assertNotNull(reminder.block(emptySet(),false,zone))
        assertEquals(reminder.reminderId,Skills.decode(Skills.encode(listOf(reminder))).single().reminderId)
        assertEquals(Move.ALARM,reminder.complete("ok").next!!.move)
    }
    @Test fun uncertainResult(){
        val pending=plan.copy(pending=true)
        val restored=Skills.decode(Skills.encode(listOf(pending))).single()
        assertNotNull(restored.block(emptySet(),true,zone))
        assertNotNull(plan.block(emptySet(),true,ZoneId.of("Asia/Tokyo")))
        assertNotNull(plan.copy(enabled=false).block(emptySet(),true,zone))
    }
    @Test fun secretFilter(){
        for(value in listOf("password","OTP","كلمة السر","رمز تحقق","٠١٢٣","pin ٢٣٤","API_KEY"))
            assertNotNull(plan.copy(name=value).error(now,zone))
    }
    @Test fun demoAndMorningPermissionLifecycle(){
        assertEquals(listOf("عندك مهمتين النهارده","البطارية ٧٢٪"),Skills.morningPreview())
        val pending=Skills.morning().copy(enabled=false)
        val token="2027-01-03"
        assertEquals(pending,pending.automatic(token,emptySet(),true){error("not approved")})
        val approved=pending.copy(enabled=true)
        assertEquals(approved,approved.automatic(token,setOf(Domain.WORK),true){error("disabled")})
        val first=approved.automatic(token,emptySet(),true){it.name}
        val restored=Skills.decode(Skills.encode(listOf(first))).single()
        assertEquals(listOf("REPORT","POWER"),restored.done)
        assertEquals(restored,restored.automatic(token,emptySet(),true){error("duplicate")})
        assertEquals(restored,restored.automatic("2027-01-04",emptySet(),false){error("revoked")})
        val stopped=restored.copy(enabled=false)
        assertEquals(stopped,stopped.automatic("2027-01-04",emptySet(),true){error("cancelled")})
    }
    @Test fun daily(){
        val r=Skills.morning()
        val key=r.trigger(start,false,88)
        assertEquals("2030-01-01",key)
        val done=r.automatic(key,emptySet(),true){it.name}
        assertEquals(listOf("REPORT","POWER"),done.done)
        assertEquals(done,done.automatic(key,emptySet(),true){error("duplicate")})
        assertNotEquals(done.run,done.automatic("2030-01-02",emptySet(),true){it.name}.run)
        assertEquals("",r.trigger(start.plusHours(1),false,88))
        assertEquals("",r.copy(rule=StartRule.WORK).trigger(start.with(DayOfWeek.FRIDAY),false,88))
    }
    @Test fun noExternalLaunch(){
        val r=Skills.morning().copy(steps=listOf(SkillStep(Move.REPORT),SkillStep(Move.READ),SkillStep(Move.POWER)))
        val partial=r.automatic("day",emptySet(),true){it.name}
        assertEquals(listOf("REPORT"),partial.done)
        assertEquals(partial,partial.automatic("later",emptySet(),true){error("repeated")})
        assertEquals(Move.READ,partial.next!!.move)
    }
    @Test fun revoked(){
        val r=Skills.morning()
        assertEquals(r,r.automatic("day",emptySet(),false){error("no permission")})
        assertEquals(r,r.automatic("day",setOf(Domain.AUTO),true){error("disabled")})
        val paused=r.automatic("day",setOf(Domain.WORK),true){error("no scope")}
        assertTrue(paused.done.isEmpty())
        assertNotNull(paused.block(setOf(Domain.WORK),true,zone))
    }
    @Test fun chargeCycle(){
        val r=Skills.morning().copy(rule=StartRule.POWER)
        val done=r.automatic(r.trigger(start,true,40),emptySet(),true){it.name}
        assertEquals(done,done.automatic("on",emptySet(),true){error("duplicate")})
        assertEquals("",done.automatic("",emptySet(),true){error("unplugged")}.fired)
        val low=r.copy(rule=StartRule.LOW)
        assertEquals("",low.trigger(start,false,-1))
        assertEquals("on",low.trigger(start,false,20))
        assertEquals("",low.trigger(start,true,10))
    }
    @Test fun scopedLaunch(){
        val r=Routine("الصلاة",listOf(SkillStep(Move.APP,Domain.PRAYER,"example.app/.Main")))
        assertEquals(r,Skills.decode(Skills.encode(listOf(r))).single())
        assertNotNull(r.block(setOf(Domain.PRAYER),true,zone))
        assertTrue(runCatching{SkillStep(Move.MEET,Domain.PRAYER)}.isFailure)
    }
}
