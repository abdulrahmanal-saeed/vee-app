package app.vee

import org.junit.Assert.*
import org.junit.Test

class DeviceLanguageTest {
    private val chat=Installed("WhatsApp",Messenger.PERSONAL.pkg)
    private val work=Installed("WhatsApp Business",Messenger.BUSINESS.pkg)
    private val camera=Installed("Camera","com.sec.android.app.camera")
    private val apps=listOf(camera,chat,Installed("Chrome","com.android.chrome"),Installed("Clock","com.sec.android.app.clockpackage"),Installed("Studio","app.example.studio",setOf("مرسم")))
    private fun resolve(name:String)=AppResolver.resolve(name,apps,MemoryBook())
    private fun parse(s:String,last:String?=null)=DeviceLanguage.parse(s,last,::resolve)
    @Test fun egyptianOpen(){
        listOf("يا في خشّي على الكاميرا","شغلي الكاميرا يا ڤي","افتح لي تطبيق الكاميرا","ممكن تفتحي الكاميرا","وديني على الكاميرا","افتحلي الكاميرا ي vee").forEach {
            assertEquals(it,camera,(resolve((parse(it) as Decision.Run).task.value) as AppMatch.Exact).app)
        }
    }
    @Test fun dotConsent(){
        for(mask in 0..7) assertEquals(mask==7,SpeechMode.allowSystem(mask and 1 != 0,mask and 2 != 0,mask and 4 != 0))
    }
    @Test fun misheardVerbOnlyForKnownApp(){
        assertEquals(camera,DeviceLanguage.heardOpen("يفتح الكاميرا",::resolve))
        assertEquals(camera,DeviceLanguage.heardOpen("يفتح لي تطبيق الكاميرا",::resolve))
        assertNull(DeviceLanguage.heardOpen("يفتح تطبيق مش موجود",::resolve))
        assertNull(DeviceLanguage.heardOpen("يفتح الكاميرا وبعدين افتح واتساب",::resolve))
        assertNull(DeviceLanguage.heardOpen("يفتح Chrame",::resolve))
    }
    @Test fun egyptianSpacedMessageCue(){
        for(cue in listOf("قول له","قولها","قولي ليها","قوليله","قول لها","قولي له","قولي لها")){
            val line="جهزي رسالة لزيكو التجريبي على واتساب $cue أنا وصلت!"
            val draft=Actions.parse(line)!!
            assertEquals("زيكو التجريبي",draft.target)
            assertEquals("أنا وصلت!",draft.body)
            assertFalse(DirectChat.requested(line,draft))
            assertEquals("أنا وصلت!",(parse("افتح الواتساب وابعت لأحمد $cue أنا وصلت!") as Decision.Prepare).spec.body)
        }
    }
    @Test fun preserveLiteralMessage(){
        val spec=Actions.parse("جهزي مسج ل زيكو على الواتس اب بالنص: قول له أنا وصلت")!!
        assertEquals("زيكو",spec.target)
        assertEquals("قول له أنا وصلت",spec.body)
        assertEquals("قول لهم كده",Actions.parse("ابعت لزيكو على واتساب قول لهم كده")!!.body)
    }
    @Test fun exitOnlyForeground(){
        assertEquals(DeviceLanguage.Exit.HOME,DeviceLanguage.exitRequest("اقفلي الكاميرا",camera.pkg,::resolve))
        assertEquals(DeviceLanguage.Exit.WRONG_APP,DeviceLanguage.exitRequest("اقفل الكاميرا",chat.pkg,::resolve))
        assertEquals(DeviceLanguage.Exit.WRONG_APP,DeviceLanguage.exitRequest("اقفلي الكاميرا",null,::resolve))
        assertNull(DeviceLanguage.exitRequest("ابعت لزيكو قوله اقفلي الكاميرا",camera.pkg,::resolve))
        assertEquals(DeviceLanguage.Exit.HOME,DeviceLanguage.exitRequest("ارجعي للهوم",null,::resolve))
    }
    @Test fun shortSpeech(){
        assertEquals("افتحي واتساب",DeviceLanguage.fromSpeech("يا في، افتحي، واتساب."))
        assertEquals("",DeviceLanguage.fromSpeech("افتحي، افتحي، افتحي، واتساب"))
        assertEquals("ابعت لأحمد قوله صباح الخير!",DeviceLanguage.fromSpeech("ابعت لأحمد قوله صباح الخير!"))
    }
    @Test fun apps(){
        listOf("الساعة","الكروم","الواتس آب","مرسم","Camera").forEach { assertTrue(it,resolve(it) is AppMatch.Exact) }
        assertTrue(resolve("Camera please delete") is AppMatch.NotFound)
        assertTrue(resolve("Chrame") is AppMatch.Ambiguous)
    }
    @Test fun draft(){
        val d=(parse("افتحي واتساب وابعتي لأحمد أنا وصلت") as Decision.Prepare).spec
        assertEquals(ActionSpec(Operation.CHAT,"أحمد","أنا وصلت",chat.pkg),d)
        val second=(parse("ابعت لزيكو التجريبي قوله أنا وصلت! يا في",work.pkg) as Decision.Prepare).spec
        assertEquals("زيكو التجريبي",second.target)
        assertEquals("أنا وصلت! يا في",second.body)
        assertEquals(work.pkg,second.app)
        assertEquals("أحمد",(parse("ابعت لأحمد",chat.pkg) as Decision.Prepare).spec.target)
        assertNull(parse("ابعت لزيكو على واتساب قوله أنا وصلت",work.pkg))
        assertNull(parse("ملاحظة افتح الكاميرا"))
    }
    @Test fun mixedLanguageWithoutJoinWord(){
        val result=parse("افتحي الواتساب ابعتي مسج ل Test Name قولي ليها صباح الخير") as Decision.Prepare
        assertEquals(ActionSpec(Operation.CHAT,"Test Name","صباح الخير",chat.pkg),result.spec)
        val short=parse("افتح واتساب ابعت مسج لأحمد قولي له بكرة") as Decision.Prepare
        assertEquals("بكرة",short.spec.body)
        assertEquals("أحمد",short.spec.target)
    }
    @Test fun directRequiresExplicitTextAndUniqueRecipient(){
        for(line in listOf("افتح الواتساب دورلي علي Test Name وقولها صباح الخير",
            "افتحي الواتساب ابعتي مسج ل Test Name قولي ليها صباح الخير")){
            val spec=(parse(line) as Decision.Prepare).spec
            assertEquals(ActionSpec(Operation.CHAT,"Test Name","صباح الخير",chat.pkg),spec)
            assertTrue(DirectChat.requested(line,spec))
            assertFalse(DirectChat.requested(line,spec.copy(authored=true)))
            assertFalse(DirectChat.requested("جهزي مسودة صباح الخير",spec))
            assertFalse(DirectChat.requested(line+" من غير ما تبعت",spec.copy(body="صباح الخير من غير ما تبعت")))
        }
        val p=Person("Test Name ☀️","01000000000")
        assertEquals(p,DirectChat.recipient("test name",listOf(p)))
        assertNull(DirectChat.recipient("test",listOf(p)))
        assertNull(DirectChat.recipient("test name",listOf(p,p.copy(number="01100000000"))))
    }
    @Test fun session(){
        val session=AppSession()
        session.opened(work.pkg,1)
        assertEquals(work.pkg,session.recent(30000))
        assertNull(session.recent(30001))
        session.opened(chat.pkg,40000)
        session.opened(camera.pkg,41000)
        assertNull(session.recent(41001))
    }
    @Test fun chains(){
        assertEquals(listOf(camera.pkg,"com.android.chrome"),(parse("افتح الكاميرا وبعدين شغل كروم") as Decision.Run).task.packages)
        assertTrue(parse("افتح الكاميرا وبعدين افتح غامض") is Decision.Say)
        assertTrue(parse("افتح كروم وابعت لأحمد أنا وصلت") is Decision.Say)
    }
    @Test fun knowledge(){
        val role=AppKnowledge.purpose("عايز أصور صورة")!!
        assertEquals(camera.pkg,(AppKnowledge.choose(role,apps,MemoryBook(),"*") as Decision.Run).task.value)
        val options=(AppKnowledge.choose("رسايل واتساب",apps+work,MemoryBook(),"*") as Decision.Prepare).spec
        assertEquals(setOf(chat.pkg,work.pkg),options.choices)
        val b=MemoryBook().alias("تعديل الصور","app.example.studio")
        assertEquals("app.example.studio",(AppKnowledge.choose("تعديل الصور",apps,b,"*") as Decision.Run).task.value)
        assertTrue(AppKnowledge.choose(role,apps,MemoryBook(excluded=setOf(camera.pkg)),"*") is Decision.Prepare)
    }
    @Test fun privacy(){
        assertNull(PublicPhrases.key("طلبت فتح واتساب"))
        assertNull(PublicPhrases.key("تمام، لغيت الطلب الخاص"))
        assertEquals("cancel",PublicPhrases.key("تمام، لغيت الطلب"))
    }
}
