package app.vee

import org.junit.Assert.*
import org.junit.Test

class MemoryBookTest {
    val personal="com.whatsapp"
    val business="com.whatsapp.w4b"
    val label="واتس الشغل"
    private fun restart(b:MemoryBook)=MemoryBook.decode(b.encode())
    @Test fun undoOnlyTheCurrentAliasAndEraseHistory(){
        val a=MemoryBook().alias(label,business)
        val b=restart(a.alias(label,personal,Origin.CHANGE))
        val row=b.items.single()
        assertEquals(business,row.previousPkg)
        assertEquals(business,restart(b.undoAlias(row)).resolve(label,"HOME"))
        assertEquals("",b.undoAlias(row).items.single().previousPkg)
        assertEquals(b,b.undoAlias(a.items.single()))
        assertFalse(b.forget(row).encode().contains(business))
        assertTrue(restart(b.exclude(business,true)).items.single().previousPkg.isEmpty())
        assertEquals(personal,b.copy(enabled=false).undoAlias(row).resolve(label,"HOME"))
    }
    @Test fun correctionAndForget(){
        val first=MemoryBook().alias(label,business)
        val next=restart(first.alias(label,personal,Origin.CHANGE))
        assertEquals(personal,next.resolve(label,"WORK"))
        assertEquals(Origin.CHANGE,next.items.single().origin)
        assertNull(restart(next.forget(next.items.single())).resolve(label,"WORK"))
    }
    @Test fun scopedPriority(){
        val book=MemoryBook().alias(label,personal).alias(label,business,Origin.PICK,"WORK")
        assertEquals(business,book.resolve(label,"WORK"))
        assertEquals(personal,book.resolve(label,"HOME"))
    }
    @Test fun noLearningWhilePaused(){
        val paused=restart(MemoryBook().alias(label,business).copy(enabled=false))
        val updated=paused.opened(personal,"HOME",1).alias(label,personal)
            .prefer(Operation.CHAT,"WORK",business,Origin.CHANGE)
            .learnTone(Audience.CLIENT,Tone.default(Audience.FRIEND),Origin.SAMPLE)
        assertEquals(paused,updated)
        assertTrue(restart(paused.wipe()).items.isEmpty())
    }
    @Test fun excludeIsRetroactive(){
        val saved=MemoryBook().alias(label,business).prefer(Operation.CHAT,"WORK",business,Origin.PICK)
            .opened(business,"WORK",100).opened(personal,"HOME",12)
        val blocked=restart(saved.exclude(business,true))
        assertEquals(personal,blocked.items.single().value)
        assertFalse(blocked.canLearn(business))
        assertNull(blocked.alias(label,business).resolve(label,"WORK"))
        assertNull(restart(blocked.exclude(business,false)).resolve(label,"WORK"))
    }
    @Test fun routineNeedsThreeDifferentDays(){
        val twice=MemoryBook().opened(personal,"HOME",100).opened(personal,"HOME",100).opened(personal,"HOME",101)
        assertTrue(twice.suggestions("HOME").isEmpty())
        val three=restart(twice.opened(personal,"HOME",104))
        assertEquals(3,three.suggestions("HOME").single().count)
        assertTrue(three.suggestions("WORK").isEmpty())
        assertTrue(restart(three.wipe()).suggestions("HOME").isEmpty())
    }
    @Test fun roleFollowsUserChange(){
        val saved=MemoryBook().prefer(Operation.CHAT,"WORK",business,Origin.PICK)
            .prefer(Operation.CHAT,"HOME",personal,Origin.PICK)
        assertEquals(business,saved.preferred(Operation.CHAT,"WORK"))
        assertEquals(personal,saved.preferred(Operation.CHAT,"HOME"))
        assertNull(saved.preferred(Operation.CHAT,"NIGHT"))
    }
    @Test fun noSecretExamples(){
        listOf("رمز التحقق 123456","password is abc","خزنة الملفات","كلمة السر الخاصة بي","abc@example.org","sk-abcdefghijk","نص محمي").forEach {
            assertNull(Tone.learn(Audience.CLIENT,it))
            assertTrue(MemoryBook().alias(it,personal).items.isEmpty())
        }
    }
    @Test fun noSampleTextPersisted(){
        val sample="مساء الخير أستاذ سمير، أتمنى لحضرتك رحلة جميلة"
        val t=Tone.learn(Audience.CLIENT,sample)!!
        val b=MemoryBook().learnTone(Audience.CLIENT,t,Origin.SAMPLE)
        assertFalse(b.encode().contains("سمير"))
        assertFalse(b.encode().contains("رحلة"))
        assertEquals(t,restart(b).tone(Audience.CLIENT))
        assertEquals(Greeting.EVENING,t.greeting)
        assertFalse(t.describe().contains("سمير"))
    }
    @Test fun audienceSpecificApology(){
        val friend=Tone.learn(Audience.FRIEND,"معلش يا صاحبي مش هقدر أجي ❤️")!!
        val client=Tone.learn(Audience.CLIENT,"مساء الخير أستاذ أحمد أعتذر لحضرتك عن عدم الحضور")!!
        assertTrue(friend.apology().contains("❤️"))
        assertTrue(client.apology().startsWith("مساء الخير"))
        assertFalse(client.apology().contains("أحمد"))
        assertNotEquals(friend.apology(),client.apology())
    }
    @Test fun deletionPreservesControls(){
        val clean=restart(MemoryBook().alias(label,business).exclude(personal,true).copy(enabled=false).wipe())
        assertFalse(clean.enabled)
        assertTrue(clean.excluded.contains(personal))
        assertTrue(clean.items.isEmpty())
    }
    @Test fun malformedStoreFailsClosed(){
        assertFalse(MemoryBook.decode("{").enabled)
    }
    @Test fun shortTeachingCommandWinsOverChat(){
        val b=MemoryBook()
        assertTrue(MemoryWords.handles("واتس الشغل يعني واتساب بيزنس",b))
        assertTrue(MemoryWords.handles("لا، واتس الشغل يعني واتساب العادي",b))
        assertTrue(MemoryWords.handles("انسي واتس الشغل",b))
        assertFalse(MemoryWords.handles("واتس الشغل لأحمد: هتأخر",b))
        assertFalse(MemoryWords.handles("إيه يعني واتساب",b))
        assertTrue(MemoryWords.handles("افتكري كلمة السر 123",b))
    }
    @Test fun attendanceApologyNeedsReview(){
        val s=(Understanding().interpret("اعتذري لأحمد إني مش هقدر أحضر النهارده",0) as Decision.Prepare).spec
        assertTrue(s.apology)
        assertEquals("أحمد",s.target)
        assertTrue(s.body.isEmpty())
        assertNull(Actions.parse("اعتذري لأحمد إني مش هقدر أحضر بكرة"))
    }
    @Test fun deletedAliasRequiresFreshChoiceEvenWithHistory(){
        val chat=Actions.parse("واتس الشغل لأحمد: أهلاً")!!
        val book=MemoryBook().prefer(Operation.CHAT,"WORK",business,Origin.PICK).alias(label,personal)
        assertEquals(personal,book.prepare(chat,"WORK").app)
        val cleared=restart(book.forget(book.items.single{it.type==MemoryType.ALIAS}))
        assertTrue(cleared.prepare(chat,"WORK").app.isBlank())
        assertEquals(business,cleared.prepare(ActionSpec(Operation.CHAT),"WORK").app)
        assertEquals(personal,cleared.prepare(ActionSpec(Operation.CHAT,app=personal),"WORK").app)
    }
    @Test fun protectedPackagesAreNeverLearned(){
        val p="com.example.vault"
        assertTrue(MemoryBook().alias("ملفاتي",p).opened(p,"HOME",1).items.isEmpty())
    }
    @Test fun outgoingRequestContainsTraitsNotSample(){
        val t=Tone.learn(Audience.CLIENT,"مساء الخير يا سمير وحضرتك بصحة وخير")!!
        val request=CloudPlan.create(t.writingRequest(Audience.CLIENT,"تأكيد الاجتماع"),false,10)!!
        assertTrue(request.text.contains("تأكيد الاجتماع"))
        assertTrue(request.text.contains("مساء الخير"))
        assertFalse(request.text.contains("سمير"))
        assertFalse(request.text.contains("بصحة"))
        assertFalse(request.audio)
    }
}
