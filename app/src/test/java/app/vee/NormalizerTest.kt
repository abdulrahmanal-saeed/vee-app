package app.vee

import org.junit.Assert.*
import org.junit.Test

class NormalizerTest {
    @Test fun normalizesHamzasTashkeelAndHindiDigits() {
        assertEquals("افتح الساعة 6:30", Normalizer.normalize("اِفْتَحْ السَّاعَة ٦:٣٠"))
        assertEquals("ابعت الي احمد", Normalizer.normalize("أَبْعَـت إلى أحمد"))
        assertEquals("0123456789", Normalizer.digits("٠١٢٣٤٥٦٧٨٩"))
    }

    @Test fun normalizesArabiziAndAppSynonyms() {
        assertEquals("افتح whatsapp وبعدين netflix", Normalizer.normalize("efta7 wats w ba3dein netfliks"))
        assertEquals("ابعت رسالة 30", Normalizer.normalize("eb3at resala 30"))
        assertEquals("شغل youtube ودور على", Normalizer.normalize("shaghal yutub w dawar 3la"))
        assertEquals("افتح spotify", Normalizer.normalize("ifta7 spotfy"))
        assertEquals("افتح instagram", Normalizer.normalize("eftah instgram"))
        assertEquals("سجل note", Normalizer.normalize("sajel note"))
        assertEquals("قول عايز احجز علشان الصبح نص", Normalizer.normalize("2ol 3ayez ha7gez 3ashan sob7 nos"))
        assertEquals("ابعت telegram w careem", Normalizer.normalize("eb3t telgram w carim"))
        assertEquals("ابعت رسالة بالليل ربع", Normalizer.normalize("b3at resala bellel rob3"))
        assertEquals("افتح whatsapp w youtube w netflix w spotify", Normalizer.normalize("efta7 watsapp w yutube w netflx w spotif"))
    }

    @Test fun spokenNormalizedUsesNormalizerWithoutBreakingCommands() {
        assertEquals("افتح whatsapp وبعدين netflix", Spoken.normalized("efta7 wats w ba3dein netfliks"))
        assertEquals("الساعة كام", Spoken.afterCall("بقولك إيه يا في، الساعة كام؟"))
        assertEquals("منبه 6:30", Spoken.alarm("٦:٣٠"))
    }

    @Test fun detectsMultiStepArabicEnglishAndArabizi() {
        assertTrue(Normalizer.isMultiStep("افتح الواتساب وبعدين شغل نتفلكس"))
        assertTrue(Normalizer.isMultiStep("افتح واتساب وابعت لأحمد"))
        assertTrue(Normalizer.isMultiStep("افتح نتفلكس ثم دور على فيلم"))
        assertTrue(Normalizer.isMultiStep("ولما تفتح يوتيوب شغل أغنية"))
        assertTrue(Normalizer.isMultiStep("open whatsapp then open netflix"))
        assertTrue(Normalizer.isMultiStep("alarm 6 and open settings"))
        assertTrue(Normalizer.isMultiStep("efta7 wats w ba3dein netflix"))
        assertTrue(Normalizer.isMultiStep("efta7 wats w shaghal netflix"))
    }

    @Test fun avoidsFalsePositivesOnSimpleLocalCommands() {
        assertFalse(Normalizer.isMultiStep("الساعة كام؟"))
        assertFalse(Normalizer.isMultiStep("افتحي YouTube"))
        assertFalse(Normalizer.isMultiStep("ملاحظة اشتري لبن وعيش"))
        assertFalse(Normalizer.isMultiStep("سجل ملاحظة اشتري لبن وعيش"))
        assertFalse(Normalizer.isMultiStep("دوّن ملاحظة اجتماع ومكالمة"))
        assertFalse(Normalizer.isMultiStep("فكريني الساعة خمسة ونص"))
        assertFalse(Normalizer.isArabizi("open chrome"))
        assertFalse(Normalizer.isArabizi("what time is it"))
        assertTrue(Normalizer.isArabizi("eb3at masg en ana gai"))
        assertTrue(Normalizer.isArabizi("sajel note bellel"))
    }

    @Test fun twoTierRoutingPreservesFastLocalPathAndEscalatesComplexCommands() {
        val engine = Understanding()
        assertFalse(Normalizer.needsCloudPlan("الساعة كام؟", engine.interpret("الساعة كام؟", 0)))
        assertFalse(Normalizer.needsCloudPlan("افتحي YouTube", engine.interpret("افتحي YouTube", 0)))
        assertFalse(Normalizer.needsCloudPlan("ملاحظة اشتري لبن وعيش", engine.interpret("ملاحظة اشتري لبن وعيش", 0)))
        assertFalse(Normalizer.needsCloudPlan("فكريني الساعة خمسة", engine.interpret("فكريني الساعة خمسة", 0)))

        // Multi-step escalates even when local parser matches the first clause
        val multi = "افتح الواتساب وبعدين افتح نتفلكس"
        assertTrue(Normalizer.needsCloudPlan(multi, engine.interpret(multi, 0)))

        // Arabizi and mixed AR-EN unknown commands escalate to /plan
        val arabizi = "efta7 netflix w dawar 3la film"
        assertTrue(Normalizer.needsCloudPlan(arabizi, engine.interpret(arabizi, 0)))

        val mixed = "شغل movie على netflix"
        assertTrue(Normalizer.needsCloudPlan(mixed, engine.interpret(mixed, 0)))

        // Plain Q&A stays on normal chat fallback, not /plan
        val qa = "مين اخترع التليفون"
        assertFalse(Normalizer.needsCloudPlan(qa, engine.interpret(qa, 0)))

        // Local chat/email drafts never escalate to /plan even if body mentions "وبعدين"
        val draft = "ابعتي لأحمد على واتساب بالنص: تعالي وبعدين نخرج"
        val draftDecision = engine.interpret(draft, 0)
        assertTrue(draftDecision is Decision.Prepare)
        assertFalse(Normalizer.needsCloudPlan(draft, draftDecision))
    }
}
