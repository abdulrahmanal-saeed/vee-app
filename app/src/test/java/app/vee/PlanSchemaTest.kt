package app.vee

import org.junit.Assert.*
import org.junit.Test

class PlanSchemaTest {
    private val installed = listOf(
        Installed("WhatsApp", "com.whatsapp"),
        Installed("WhatsApp Business", "com.whatsapp.w4b"),
        Installed("Netflix", "com.netflix.mediaclient"),
        Installed("Bitwarden", "com.x8bit.bitwarden"),
        Installed("Secure Folder", "com.samsung.securefolder"),
    )

    private val book = MemoryBook(
        enabled = true,
        excluded = setOf("com.whatsapp.w4b"),
        items = listOf(
            MemoryItem(MemoryType.ALIAS, "واتس", "*", "com.whatsapp", Origin.USER),
            MemoryItem(MemoryType.ALIAS, "نتفلكس", "*", "com.netflix.mediaclient", Origin.USER),
        )
    )

    @Test fun sanitizeAppsExcludesProtectedAndUserExcludedPackages() {
        val apps = PlanSchema.sanitizeApps(installed, book)
        assertEquals(listOf("com.whatsapp", "com.netflix.mediaclient"), apps.map { it.pkg })
        assertEquals(listOf("واتس"), apps.first { it.pkg == "com.whatsapp" }.aliases)
        assertEquals(listOf("نتفلكس"), apps.first { it.pkg == "com.netflix.mediaclient" }.aliases)
    }

    @Test fun buildContextBlocksPhonesEmailsSecretsAndBidi() {
        listOf(
            "ابعت رسالة ل 01012345678",
            "اتصل على +971585829128",
            "ابعت ايميل test@example.org",
            "رمز التحقق 123456",
            "sk-1234567890abcdef",
            "افتح\u202Eواتساب",
            "password test",
        ).forEach {
            assertNull(it, PlanSchema.buildContext(it, installed, book, true))
        }
        val ok = PlanSchema.buildContext("افتح واتساب وبعدين شغل نتفلكس", installed, book, true)
        assertNotNull(ok)
        assertTrue(ok!!.unlocked)
        assertEquals(2, ok.apps.size)
        assertNotNull(PlanSchema.buildContext("اعمل موعد 2026-01-01 وبعدين افتح واتساب", installed, book, true))
    }

    @Test fun parsesValidPlanAndEnforcesSensitiveRiskAndLocalContactFlag() {
        val raw = """
            {
              "schema": "vee.plan/v1",
              "intent": "draft message and open netflix",
              "reply": "هجهز مسودة واتساب وبعدين أفتح نتفلكس",
              "steps": [
                {"id":"s1","op":"DRAFT_MESSAGE","app":"com.whatsapp","label":"WhatsApp","target":"أحمد","value":"هتأخر","risk":"SAFE"},
                {"id":"s2","op":"OPEN_APP","app":"com.netflix.mediaclient","label":"Netflix","risk":"SAFE"}
              ]
            }
        """.trimIndent()
        val allowed = setOf("com.whatsapp", "com.netflix.mediaclient")
        val res = PlanSchema.parse(raw, allowed, book.excluded)
        assertTrue(res is PlanValidation.Valid)
        val plan = (res as PlanValidation.Valid).plan
        assertEquals(PlanRisk.SENSITIVE, plan.risk)
        assertTrue(plan.needsLocalContact)
        assertEquals(PlanRisk.SENSITIVE, plan.steps[0].risk)
        assertEquals(PlanRisk.SAFE, plan.steps[1].risk)
    }

    @Test fun rejectsMalformedDisallowedProtectedUnknownAndUnsafePlans() {
        val allowed = setOf("com.whatsapp", "com.netflix.mediaclient")
        val cases = listOf(
            "not json",
            """{"schema":"wrong","steps":[]}""",
            """{"schema":"vee.plan/v1","steps":[]}""",
            """{"schema":"vee.plan/v1","steps":[{"op":"WIPE_DEVICE"}]}""",
            """{"schema":"vee.plan/v1","steps":[{"op":"OPEN_APP","app":"com.x8bit.bitwarden"}]}""",
            """{"schema":"vee.plan/v1","steps":[{"op":"OPEN_APP","app":"com.whatsapp.w4b"}]}""",
            """{"schema":"vee.plan/v1","steps":[{"op":"OPEN_APP","app":"com.unknown.app"}]}""",
            """{"schema":"vee.plan/v1","steps":[{"op":"DEEP_LINK","value":"javascript:alert(1)"}]}""",
            """{"schema":"vee.plan/v1","steps":[{"op":"DRAFT_MESSAGE","target":"01012345678","value":"hi"}]}""",
            """{"schema":"vee.plan/v1","steps":[{"op":"OPEN_APP","app":"com.whatsapp","risk":"BLOCKED"}]}""",
        )
        for (raw in cases) {
            assertTrue(raw, PlanSchema.parse(raw, allowed, book.excluded) is PlanValidation.Invalid)
        }
        val sevenSteps = (1..7).joinToString(",") { """{"id":"s$it","op":"OPEN_APP","app":"com.whatsapp"}""" }
        assertTrue(PlanSchema.parse("""{"schema":"vee.plan/v1","steps":[$sevenSteps]}""", allowed, book.excluded) is PlanValidation.Invalid)
    }

    @Test fun toJsonOnlyIncludesSanitizedFields() {
        val ctx = PlanSchema.buildContext("افتح واتساب وبعدين نتفلكس", installed, book, true)!!
        val json = PlanSchema.toJson(ctx, "11111111-1111-1111-1111-111111111111", Tier.NORMAL, fast = true)
        assertEquals("افتح واتساب وبعدين نتفلكس", json.getString("text"))
        assertTrue(json.getBoolean("unlocked"))
        assertEquals(2, json.getJSONArray("apps").length())
        assertFalse(json.toString().contains("bitwarden"))
        assertFalse(json.toString().contains("com.whatsapp.w4b"))
        assertFalse(json.has("contacts"))
    }
}
