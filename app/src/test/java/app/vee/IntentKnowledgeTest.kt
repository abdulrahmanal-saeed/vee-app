package app.vee

import org.junit.Test
import org.junit.Assert.*

class IntentKnowledgeTest {
    private val camera=Installed("Camera","com.sec.android.app.camera")
    private val apps=listOf(camera)
    @Test fun privacy(){
        assertEquals("عايز اخد سيلفي",IntentKnowledge.publicKey("عايز آخد سيلفي"))
        listOf("ابعت لأحمد رسالة","عايز افتح تطبيق مريم","عايز 1234","ملاحظة عنواني","اتصل بزيكو","اسم مستخدم","افتح الكاميرا وبعدين افتح كروم").forEach{
            assertNull(it,IntentKnowledge.publicKey(it))
        }
    }
    @Test fun onlyInstalledActions(){
        val b=MemoryBook()
        assertEquals(Decision.Run(Task(Skill.OPEN,camera.pkg)),IntentKnowledge.localResult("camera",apps,b,"*"))
        for(code in listOf("send","call","unknown","calculator","google.com","com.sec.android.app.camera"))
            assertNull(IntentKnowledge.localResult(code,apps,b,"*"))
        assertNull(IntentKnowledge.localResult("camera",apps,b.exclude(camera.pkg,true),"*"))
    }
    @Test fun verifiedAliasIsReusableAndForgettable(){
        val key="عايز اخد سيلفي"
        val b=MemoryBook.decode(MemoryBook().alias(key,camera.pkg,Origin.VERIFIED).encode())
        assertEquals(camera.pkg,IntentKnowledge.learned(key,apps,b,"*")?.task?.value)
        assertNull(IntentKnowledge.learned(key,emptyList(),b,"*"))
        assertNull(IntentKnowledge.learned(key,apps,b.forget(b.items.single()),"*"))
        assertNull(IntentKnowledge.learned(key,apps,b.exclude(camera.pkg,true),"*"))
    }
}
