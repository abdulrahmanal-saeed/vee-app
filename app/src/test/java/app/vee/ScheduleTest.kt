package app.vee

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class ScheduleTest{
    val zone=ZoneId.of("UTC")
    val day=LocalDate.of(2027,1,1)
    val now=day.atStartOfDay(zone).toInstant().toEpochMilli()
    val min=60000L
    fun create(mode:Cycle=Cycle.DAILY,date:String="2027-01-01")=TaskDraft("اختبار",mode,date,"09:00").build(now,zone)!!
    fun watch(mode:Cycle=Cycle.MATCH,minutes:Int=0)=TaskDraft("متابعة",mode,pkg="test.mail",word="Vee",threshold="2000",cooldown=minutes).build(now,zone)!!
    fun signal(text:String="vee",at:Long=now+1000,key:String="one")=Signal("test.mail",text,at,key)
    fun restart(r:Reminder)=ReminderCodec.decode(ReminderCodec.encode(listOf(r))).single()
    fun Reminder.tick(at:Long)=check(at,zone,true,80,false)
    @Test fun onceAfterRestart(){
        val r=restart(create(Cycle.ONCE))
        assertNull(r.tick(r.due-1))
        val hit=r.tick(r.due)!!
        assertTrue(hit.alert)
        assertNull(restart(hit.item).tick(r.due+1))
    }
    @Test fun offlineMissedOccurrencesAreMerged(){
        val r=create()
        val late=r.due+86400000L*9
        val next=restart(r.tick(late)!!.item)
        assertEquals(late+86400000L,next.due)
        assertNull(next.tick(late))
    }
    @Test fun workDay(){
        val r=create(Cycle.WORK)
        assertEquals("2027-01-03T09:00",r.local)
        assertEquals("2027-01-04T09:00",r.advance(now,zone).local)
    }
    @Test fun skipOnce(){
        val r=create(Cycle.WEEKLY)
        val next=r.advance(now,zone)
        assertEquals("2027-01-08T09:00",next.local)
        assertNull(next.tick(r.due))
    }
    @Test fun monthlyRestores31(){
        val r=create(Cycle.MONTHLY,"2027-01-31")
        val feb=r.advance(r.due,zone)
        assertEquals("2027-02-28T09:00",feb.local)
        assertEquals("2027-03-31T09:00",restart(feb).advance(feb.due,zone).local)
    }
    @Test fun clockChange(){
        val r=create()
        assertEquals(r.due-3600000L,r.inZone(ZoneId.of("Europe/Berlin")).due)
        val relative=TaskDraft("شاي",minutes="10").build(now,zone)!!
        assertEquals(now+10*min,relative.inZone(ZoneId.of("Asia/Tokyo")).due)
    }
    @Test fun dstRecovery(){
        val z=ZoneId.of("Europe/Berlin")
        val r=TaskDraft("ماء",Cycle.DAILY,"2027-03-27","02:30").build(now,z)!!
        val gap=r.advance(r.due,z)
        val after=gap.advance(gap.due,z)
        assertEquals("2027-03-29T02:30",after.local)
    }
    @Test fun cancelAndPause(){
        for(state in listOf(Life.CANCELLED,Life.PAUSED,Life.DONE)){
            val r=restart(create().copy(state=state))
            assertNull(r.tick(r.due+2000))
        }
    }
    @Test fun chargeAndBattery(){
        val r=TaskDraft("اشحن",Cycle.LOW,threshold="20").build(now,zone)!!
        assertNull(r.check(now,zone,true,-1,false))
        assertTrue(r.check(now,zone,true,20,false)!!.alert)
        assertTrue(r.copy(cycle=Cycle.CHARGE).check(now,zone,true,90,true)!!.alert)
        assertFalse(r.tick(r.due)!!.alert)
    }
    @Test fun duplicateAndInterval(){
        val r=watch(minutes=15)
        val once=restart(r.match(signal())!!.item)
        assertNull(once.match(signal(at=now+16*min)))
        assertNull(once.match(signal(at=now+2*min,key="two")))
        assertTrue(once.match(signal(at=now+16*min,key="two"))!!.alert)
    }
    @Test fun scopeAndExpiry(){
        val r=watch()
        assertNull(r.match(signal().copy(pkg="other")))
        assertNull(r.match(signal("unrelated")))
        assertNull(r.match(signal(at=r.due)))
        assertFalse(r.tick(r.due)!!.alert)
        assertNull(r.match(signal(at=now-1)))
        assertNull(r.match(signal())!!.item.match(signal(key="two")))
    }
    @Test fun revocationAndNoReply(){
        val r=watch(Cycle.ABSENT)
        assertTrue(r.tick(r.due)!!.alert)
        assertNull(r.match(signal())!!.item.tick(r.due))
        val revoked=r.check(r.due,zone,false,50,false)!!
        assertFalse(revoked.alert)
        assertEquals(Life.PAUSED,revoked.item.state)
    }
    @Test fun priceAndDownload(){
        val r=watch(Cycle.PRICE)
        assertTrue(r.match(signal("Vee ١٬٩٩٩ جنيه"))!!.alert)
        assertNull(r.match(signal("Vee 2000 EGP")))
        assertNull(r.match(signal("Vee 99%")))
        assertNull(watch(Cycle.DOWNLOAD).match(signal("Vee 80%")))
        assertTrue(watch(Cycle.DOWNLOAD).match(signal("Vee تم التحميل"))!!.alert)
    }
    @Test fun redact(){
        val digest=Signals.digest("أحمد عنده ميعاد الساعة ٦")
        assertFalse(digest.contains("أحمد"))
        assertTrue(digest.contains("٦"))
        assertTrue(Signals.sensitive("رمز التحقق 1234"))
        assertTrue(Signals.sensitive("your OTP is xxxx"))
    }
    @Test fun commands(){
        val r=TaskDraft.parse("بعد نص ساعة فكريني أكلمه",day)!!
        assertEquals("30",r.minutes)
        assertEquals("اكلمه",r.title)
        assertEquals("10",TaskDraft.parse("فكريني بعد ١٠ دقايق أشرب مياه",day)!!.minutes)
        assertEquals(Cycle.WEEKLY,TaskDraft.parse("كل أحد فكريني بالتقرير الساعة خمسة",day)!!.cycle)
        assertEquals("17:00",TaskDraft.parse("فكريني بكرة الساعة خمسة بالليل أكلم الشركة",day)!!.time)
        assertNull(TaskDraft.parse("فكريني الساعة خمسة",day))
        assertNull(TaskDraft.parse("ملاحظة فكريني أروح",day))
    }
    @Test fun delayKeepsRecurrence(){
        val r=create()
        val later=r.snooze(now)
        assertEquals(r.due+10*min,later.next)
        assertNull(later.tick(r.due))
        assertEquals(r.due+86400000L,later.tick(later.next)!!.item.next)
    }
    @Test fun watchPhrasesAndCorrection(){
        assertEquals("48",TaskDraft.parse("لو العميل مردش خلال يومين فكريني",day)!!.duration)
        assertEquals(Cycle.DOWNLOAD,TaskDraft.parse("لما التحميل يخلص عرفيني",day)!!.cycle)
        assertNull(TaskDraft.parse("فكريني الساعة خمسة، لا خليها ستة",day))
        assertEquals(Cycle.WEEKLY,TaskDraft.parse("كل يوم الأحد فكريني بالتقرير",day)!!.cycle)
    }
    @Test fun editingFebruaryKeepsOriginalDay(){
        val r=create(Cycle.MONTHLY,"2027-01-31")
        val feb=r.advance(r.due,zone)
        val edited=TaskDraft.edit(feb,zone,now).copy(title="جديد").build(now,zone,feb)!!
        assertEquals(feb.id,edited.id)
        assertEquals("2027-03-31T09:00",edited.advance(edited.due,zone).local)
    }
    @Test fun messagesNeverBecomeTasks(){
        assertNull(TaskDraft.parse("send to Alex on WhatsApp: remind me in 5 minutes",day))
        assertNull(TaskDraft.parse("ابعتي لأحمد على واتساب فكريني بكرة",day))
    }
}
