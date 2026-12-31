package app.vee

import org.junit.Assert.*
import org.junit.Test

class PlanSchemaTest {
    private val installed = listOf(
        Installed("WhatsApp", "com.whatsapp"),
        Installed("WhatsApp Business", "com.whatsapp.w4b"),
        Installed("Netflix", "com.netflix.mediaclient"),
        Installed("Spotify", "com.spotify.music"),
        Installed("Bitwarden", "com.x8bit.bitwarden"),
        Installed("Secure Folder", "com.samsung.securefolder"),
        Installed("InstaPay", "com.egypt.instapay"),
        Installed("Google Wallet", "com.google.android.apps.walletnfcrel"),
        Installed("CIB Bank", "com.cib.mobile"),
        Installed("Package Installer", "com.android.packageinstaller"),
    )

    private val book = MemoryBook(
        enabled = true,
        excluded = setOf("com.whatsapp.w4b"),
        items = listOf(
            MemoryItem(MemoryType.ALIAS, "واتس", "*", "com.whatsapp", Origin.USER),
            MemoryItem(MemoryType.ALIAS, "نتفلكس", "*", "com.netflix.mediaclient", Origin.USER),
        )
    )

    private val allowed = setOf("com.whatsapp", "com.netflix.mediaclient", "com.spotify.music")

    private fun whatsappNetflixJson(): String = """
        {
          "version": "vee.plan/v1",
          "plan_id": "plan_wa_nf_1",
          "summary_ar": "هجهز رسالة لأحمد على واتساب وبعدين هفتح نتفلكس وأدور على Dark وأشغله",
          "risk": "SENSITIVE",
          "requires_unlock": true,
          "steps": [
            {
              "id": "s1",
              "op": "chat_prepare",
              "app_hint": "com.whatsapp",
              "risk": "SENSITIVE",
              "depends_on": [],
              "params": {"contact_alias": "أحمد", "message": "أنا وصلت"},
              "expect": {"type": "package_any", "packages": ["com.whatsapp"]},
              "on_fail": "pause_ask",
              "timeout_ms": 10000
            },
            {
              "id": "s2",
              "op": "chat_send",
              "app_hint": "com.whatsapp",
              "risk": "SENSITIVE",
              "depends_on": ["s1"],
              "params": {"contact_alias": "أحمد"},
              "expect": {"type": "composer_cleared"},
              "on_fail": "pause_ask",
              "timeout_ms": 10000
            },
            {
              "id": "s3",
              "op": "app_open",
              "app_hint": "com.netflix.mediaclient",
              "risk": "SAFE",
              "depends_on": ["s2"],
              "params": {},
              "expect": {"type": "package_any", "packages": ["com.netflix.mediaclient"]},
              "on_fail": "pause_ask",
              "timeout_ms": 8000
            },
            {
              "id": "s4",
              "op": "ui_find_and_act",
              "app_hint": "com.netflix.mediaclient",
              "risk": "SAFE",
              "depends_on": ["s3"],
              "params": {"query": "Dark", "action": "play_first"},
              "expect": {"type": "screen_changed"},
              "on_fail": "fallback_ui",
              "timeout_ms": 12000
            }
          ]
        }
    """.trimIndent()

    @Test fun sanitizeAppsExcludesProtectedBankingWalletAndUserExcludedPackages() {
        val apps = PlanSchema.sanitizeApps(installed, book)
        assertEquals(listOf("com.whatsapp", "com.netflix.mediaclient", "com.spotify.music"), apps.map { it.pkg })
        assertEquals(listOf("واتس"), apps.first { it.pkg == "com.whatsapp" }.aliases)
        assertEquals(listOf("نتفلكس"), apps.first { it.pkg == "com.netflix.mediaclient" }.aliases)
    }

    @Test fun buildContextBlocksSensitiveAndBlockedCommands() {
        listOf(
            "ابعت رسالة ل 01012345678",
            "اتصل على +971585829128",
            "ابعت ايميل test@example.org",
            "رمز التحقق 123456",
            "sk-1234567890abcdef",
            "افتح\u202Eواتساب",
            "password test",
            "delete account",
            "حذف الحساب",
            "uninstall app",
            "تغيير القفل",
            "تحويل فلوس",
            "cvv 123",
            "otp 9999",
        ).forEach {
            assertNull(it, PlanSchema.buildContext(it, installed, book, true))
        }
        val ok = PlanSchema.buildContext(
            "افتحي الواتساب وابعتي لأحمد أنا وصلت وبعدين افتحي نتفلكس ودوري على Dark",
            installed, book, true
        )
        assertNotNull(ok)
        assertTrue(ok!!.unlocked)
        assertEquals(3, ok.apps.size)
        assertNotNull(PlanSchema.buildContext("اعمل موعد 2026-01-01 وبعدين افتح واتساب", installed, book, true))
    }

    @Test fun parsesExactFourStepWhatsappNetflixPlan() {
        val res = PlanSchema.parse(whatsappNetflixJson(), allowed, book.excluded)
        assertTrue(res is PlanValidation.Valid)
        val plan = (res as PlanValidation.Valid).plan
        assertEquals("vee.plan/v1", plan.version)
        assertEquals("plan_wa_nf_1", plan.planId)
        assertEquals(PlanRisk.SENSITIVE, plan.risk)
        assertTrue(plan.requiresUnlock)
        assertEquals(4, plan.steps.size)
        assertEquals(
            listOf(PlanOp.CHAT_PREPARE, PlanOp.CHAT_SEND, PlanOp.APP_OPEN, PlanOp.UI_FIND_AND_ACT),
            plan.steps.map { it.op }
        )
        assertEquals(
            listOf(PlanRisk.SENSITIVE, PlanRisk.SENSITIVE, PlanRisk.SAFE, PlanRisk.SAFE),
            plan.steps.map { it.risk }
        )
        assertEquals(ExpectType.COMPOSER_CLEARED, plan.steps[1].expect.type)
        assertEquals(ExpectType.SCREEN_CHANGED, plan.steps[3].expect.type)
        assertEquals(OnFailPolicy.FALLBACK_UI, plan.steps[3].onFail)
    }

    @Test fun supportsAllSafeAndSensitiveOpsAndEscalatesRisk() {
        val safeOps = PlanOp.entries.filter { it.risk == PlanRisk.SAFE }
        val sensitiveOps = PlanOp.entries.filter { it.risk == PlanRisk.SENSITIVE }
        assertEquals(13, safeOps.size)
        assertEquals(9, sensitiveOps.size)
        for (op in safeOps) {
            val params = when (op) {
                PlanOp.OPEN_DEEPLINK -> """{"url":"https://netflix.com/title/1"}"""
                PlanOp.UI_SCROLL -> """{"direction":"down"}"""
                else -> "{}"
            }
            val raw = """
                {"version":"vee.plan/v1","plan_id":"safe_${op.wire}","summary_ar":"تجربة آمنة","risk":"SAFE","requires_unlock":false,
                 "steps":[{"id":"s1","op":"${op.wire}","app_hint":"com.whatsapp","risk":"SAFE","depends_on":[],"params":$params,"expect":{"type":"none"},"on_fail":"pause_ask","timeout_ms":8000}]}
            """.trimIndent()
            val res = PlanSchema.parse(raw, allowed, book.excluded)
            assertTrue(op.wire, res is PlanValidation.Valid)
            assertEquals(PlanRisk.SAFE, (res as PlanValidation.Valid).plan.steps[0].risk)
        }
        for (op in sensitiveOps) {
            val raw = """
                {"version":"vee.plan/v1","plan_id":"sens_${op.wire}","summary_ar":"تجربة حساسة","risk":"SAFE","requires_unlock":false,
                 "steps":[{"id":"s1","op":"${op.wire}","app_hint":"com.whatsapp","risk":"SAFE","depends_on":[],"params":{},"expect":{"type":"screen_changed"},"on_fail":"stop_handover","timeout_ms":10000}]}
            """.trimIndent()
            val res = PlanSchema.parse(raw, allowed, book.excluded)
            assertTrue(op.wire, res is PlanValidation.Valid)
            val plan = (res as PlanValidation.Valid).plan
            assertEquals(PlanRisk.SENSITIVE, plan.risk)
            assertEquals(PlanRisk.SENSITIVE, plan.steps[0].risk)
            assertTrue(plan.requiresUnlock)
        }
    }

    @Test fun rejectsMalformedDisallowedBlockedBankingAndInvalidDagPlans() {
        fun step(body: String) = """{"version":"vee.plan/v1","plan_id":"p1","summary_ar":"ملخص","risk":"SAFE","requires_unlock":true,"steps":[$body]}"""
        val cases = listOf(
            "not json",
            """{"schema":"vee.plan/v1","steps":[]}""",
            step("""{"id":"s1","op":"delete_account","app_hint":"com.whatsapp","risk":"SAFE","depends_on":[],"params":{},"expect":{"type":"none"},"on_fail":"pause_ask","timeout_ms":5000}"""),
            step("""{"id":"s1","op":"app_open","app_hint":"com.x8bit.bitwarden","risk":"SAFE","depends_on":[],"params":{},"expect":{"type":"none"},"on_fail":"pause_ask","timeout_ms":5000}"""),
            step("""{"id":"s1","op":"app_open","app_hint":"com.egypt.instapay","risk":"SAFE","depends_on":[],"params":{},"expect":{"type":"none"},"on_fail":"pause_ask","timeout_ms":5000}"""),
            step("""{"id":"s1","op":"app_open","app_hint":"com.whatsapp.w4b","risk":"SAFE","depends_on":[],"params":{},"expect":{"type":"none"},"on_fail":"pause_ask","timeout_ms":5000}"""),
            step("""{"id":"s1","op":"app_open","app_hint":"com.unknown.app","risk":"SAFE","depends_on":[],"params":{},"expect":{"type":"none"},"on_fail":"pause_ask","timeout_ms":5000}"""),
            step("""{"id":"s1","op":"open_deeplink","app_hint":"com.whatsapp","risk":"SAFE","depends_on":[],"params":{"url":"javascript:alert(1)"},"expect":{"type":"none"},"on_fail":"pause_ask","timeout_ms":5000}"""),
            step("""{"id":"s1","op":"ui_type_text","app_hint":"com.whatsapp","risk":"SENSITIVE","depends_on":[],"params":{"password":"abc"},"expect":{"type":"none"},"on_fail":"pause_ask","timeout_ms":5000}"""),
            step("""{"id":"s1","op":"ui_type_text","app_hint":"com.whatsapp","risk":"SENSITIVE","depends_on":[],"params":{"otp":"1234"},"expect":{"type":"none"},"on_fail":"pause_ask","timeout_ms":5000}"""),
            step("""{"id":"s1","op":"ui_type_text","app_hint":"com.whatsapp","risk":"SENSITIVE","depends_on":[],"params":{"cvv":"123"},"expect":{"type":"none"},"on_fail":"pause_ask","timeout_ms":5000}"""),
            step("""{"id":"s1","op":"app_open","app_hint":"com.whatsapp","risk":"BLOCKED","depends_on":[],"params":{},"expect":{"type":"none"},"on_fail":"pause_ask","timeout_ms":5000}"""),
            step("""{"id":"s1","op":"app_open","app_hint":"com.whatsapp","risk":"SAFE","depends_on":["s2"],"params":{},"expect":{"type":"none"},"on_fail":"pause_ask","timeout_ms":5000}"""),
            step("""{"id":"s1","op":"app_open","app_hint":"com.whatsapp","risk":"SAFE","depends_on":[],"params":{},"expect":{"type":"package_any","packages":["com.cib.mobile"]},"on_fail":"pause_ask","timeout_ms":5000}"""),
            step("""{"id":"s1","op":"app_open","app_hint":"com.whatsapp","risk":"SAFE","depends_on":[],"params":{},"expect":{"type":"none"},"on_fail":"loop_forever","timeout_ms":5000}"""),
            step("""{"id":"s1","op":"app_open","app_hint":"com.whatsapp","risk":"SAFE","depends_on":[],"params":{},"expect":{"type":"none"},"on_fail":"pause_ask","timeout_ms":500}"""),
            step("""{"id":"s1","op":"app_open","app_hint":"com.whatsapp","risk":"SAFE","depends_on":[],"params":{},"expect":{"type":"none"},"on_fail":"pause_ask","timeout_ms":65000}"""),
        )
        for (raw in cases) {
            assertTrue(raw, PlanSchema.parse(raw, allowed, book.excluded) is PlanValidation.Invalid)
        }
        val seven = (1..7).joinToString(",") {
            """{"id":"s$it","op":"app_open","app_hint":"com.whatsapp","risk":"SAFE","depends_on":[],"params":{},"expect":{"type":"none"},"on_fail":"pause_ask","timeout_ms":5000}"""
        }
        assertTrue(PlanSchema.parse("""{"version":"vee.plan/v1","plan_id":"p7","summary_ar":"ملخص","risk":"SAFE","requires_unlock":true,"steps":[$seven]}""", allowed, book.excluded) is PlanValidation.Invalid)
    }

    @Test fun sanitizeUiSnapshotCapsAt40AndDropsPasswordAndSensitiveNodes() {
        val raw = UiSnapshot(
            pkg = "com.netflix.mediaclient",
            screenHint = "Search",
            nodes = listOf(
                UiNode("pw1", role = "input", text = "secret", desc = "Password", hint = "Enter password", editable = true, password = true),
                UiNode("otp1", role = "input", text = "1234", desc = "OTP", editable = true),
                UiNode("ph1", role = "text", text = "01012345678", clickable = true),
            ) + (1..55).map { UiNode("n$it", role = "button", text = "Item $it", clickable = true) }
        )
        val clean = PlanSchema.sanitizeUiSnapshot(raw, book.excluded)
        assertNotNull(clean)
        assertEquals(40, clean!!.nodes.size)
        val ids = clean.nodes.map { it.nodeId }.toSet()
        assertFalse("pw1" in ids)
        assertFalse("otp1" in ids)
        assertFalse("ph1" in ids)
        assertNull(PlanSchema.sanitizeUiSnapshot(raw.copy(pkg = "com.egypt.instapay")))
        assertNull(PlanSchema.sanitizeUiSnapshot(raw.copy(pkg = "com.x8bit.bitwarden")))
    }

    @Test fun parseStepActionValidatesNodeIdAndRejectsCoordinates() {
        val snap = PlanSchema.sanitizeUiSnapshot(
            UiSnapshot(
                pkg = "com.netflix.mediaclient",
                nodes = listOf(
                    UiNode("n_search", role = "button", text = "Search", clickable = true),
                    UiNode("n_input", role = "input", hint = "Search shows", editable = true),
                    UiNode("n_pw", role = "input", text = "secret", password = true),
                )
            )
        )!!
        val okTap = PlanSchema.parseStepAction("""{"version":"vee.step/v1","action":"tap","node_id":"n_search","text":"","direction":"","reason_ar":"هضغط بحث"}""", snap)
        assertTrue(okTap is StepActionValidation.Valid)
        val okType = PlanSchema.parseStepAction("""{"version":"vee.step/v1","action":"type","node_id":"n_input","text":"Dark","direction":"","reason_ar":"هكتب Dark"}""", snap)
        assertTrue(okType is StepActionValidation.Valid)
        val okScroll = PlanSchema.parseStepAction("""{"version":"vee.step/v1","action":"scroll","node_id":"","text":"","direction":"down","reason_ar":"هنزل"}""", snap)
        assertTrue(okScroll is StepActionValidation.Valid)
        val okBack = PlanSchema.parseStepAction("""{"version":"vee.step/v1","action":"back","node_id":"","text":"","direction":"","reason_ar":"رجوع"}""", snap)
        assertTrue(okBack is StepActionValidation.Valid)
        val okDone = PlanSchema.parseStepAction("""{"version":"vee.step/v1","action":"done","node_id":"","text":"","direction":"","reason_ar":"تم"}""", snap)
        assertTrue(okDone is StepActionValidation.Valid)
        val okAsk = PlanSchema.parseStepAction("""{"version":"vee.step/v1","action":"ask_user","node_id":"","text":"","direction":"","reason_ar":"محتاج تأكيد"}""", snap)
        assertTrue(okAsk is StepActionValidation.Valid)

        val badCoords = PlanSchema.parseStepAction("""{"version":"vee.step/v1","action":"tap","node_id":"n_search","x":120,"y":340}""", snap)
        assertEquals("coordinates_forbidden", (badCoords as StepActionValidation.Invalid).reason)

        val badNode = PlanSchema.parseStepAction("""{"version":"vee.step/v1","action":"type","node_id":"n_pw","text":"abc"}""", snap)
        assertEquals("invalid_node_id", (badNode as StepActionValidation.Invalid).reason)

        val missingText = PlanSchema.parseStepAction("""{"version":"vee.step/v1","action":"type","node_id":"n_input","text":""}""", snap)
        assertEquals("missing_text", (missingText as StepActionValidation.Invalid).reason)

        val badDir = PlanSchema.parseStepAction("""{"version":"vee.step/v1","action":"scroll","node_id":"","direction":"diagonal"}""", snap)
        assertEquals("invalid_direction", (badDir as StepActionValidation.Invalid).reason)
    }

    @Test fun toJsonOnlyIncludesSanitizedFields() {
        val ctx = PlanSchema.buildContext("افتح واتساب وبعدين نتفلكس", installed, book, true)!!
        val json = PlanSchema.toJson(ctx, "11111111-1111-1111-1111-111111111111", Tier.NORMAL, fast = true)
        assertEquals("افتح واتساب وبعدين نتفلكس", json.getString("text"))
        assertTrue(json.getBoolean("unlocked"))
        assertEquals(3, json.getJSONArray("apps").length())
        assertFalse(json.toString().contains("bitwarden"))
        assertFalse(json.toString().contains("instapay"))
        assertFalse(json.toString().contains("com.whatsapp.w4b"))
        assertFalse(json.has("contacts"))
    }
}
