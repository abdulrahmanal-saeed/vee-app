package app.vee

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import java.security.MessageDigest

data class RawUiNode(
    val nodeId: String = "",
    val role: String = "",
    val text: String = "",
    val desc: String = "",
    val hint: String = "",
    val viewId: String = "",
    val className: String = "",
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val password: Boolean = false,
    val enabled: Boolean = true,
    val visible: Boolean = true,
    val pkg: String = "",
    val selected: Boolean = false,
    val pairId: Int = 0,
    val leftEdge:Int = 0,
    val rightEdge:Int = 0,
    val parentGroup:Int=0,
    val toggle:Boolean=false,
    val parentId:String="",
    val forward:Boolean=false,
    val horizontalOnly:Boolean=false,
    val canLeft:Boolean=false,
    val canRight:Boolean=false,
    val backward:Boolean=false,
    val box:PixelBox?=null,
    val visualLabel:String="",
    val focused:Boolean=false
)

sealed interface WhatsappVerifyResult {
    data object Ok : WhatsappVerifyResult
    data class Failed(val reason: String) : WhatsappVerifyResult
}

object UiLookup {
    private val diacriticsRx = Regex("""[\u064B-\u065F\u0670\u0640]""")
    private val emojiAndSymbolsRx = Regex("""[\u200D\uFE0E\uFE0F\p{So}\p{Cs}]""")
    private val multiSpaceRx = Regex("""\s+""")
    private val untrustedControlRx = Regex("""[\u0000-\u001F\u007F-\u009F\u200B-\u200F\u061C\u202A-\u202E\u2066-\u2069\uFEFF]""")
    private val delimiterBreakRx = Regex("""<<<|>>>""")
    private val secretHintRx = Regex(
        """(?:password|passcode|passwd|otp|cvv|cvc|card[_ ]?number|credit[_ ]?card|pin[_ ]?code|2fa|mfa|كلمة\s+(?:ال)?(?:مرور|سر)|كلمه\s+(?:ال)?(?:مرور|سر)|باسورد|رمز\s+(?:ال)?(?:تحقق|مرور|دخول)|كود\s+(?:ال)?تحقق|رقم\s+(?:ال)?(?:بطاق[هة]|كارت))""",
        RegexOption.IGNORE_CASE
    )
    private val bidiRx = Regex("""[\u202A-\u202E\u2066-\u2069\u200E\u200F\u061C]""")
    private val phoneRx = Regex("""(?:^|[^\p{Nd}])(?!\d{4}-\d{2}-\d{2}(?:[^\p{Nd}]|$))(?:\+?\p{Nd}[\p{Nd}\s\-()]{6,16}\p{Nd}|01[0125]\p{Nd}{8})(?=$|[^\p{Nd}])""")
    private val emailRx = Regex("""[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}""", RegexOption.IGNORE_CASE)

    fun normalizeText(raw: String): String {
        val noDiacritics = diacriticsRx.replace(raw, "")
        val noBidi = bidiRx.replace(noDiacritics, "")
        val noEmoji = emojiAndSymbolsRx.replace(noBidi, " ")
        val unified = Normalizer.normalize(noEmoji).lowercase()
        return multiSpaceRx.replace(unified, " ").trim()
    }

    fun stripUntrustedControl(raw: String, maxLen: Int): String =
        delimiterBreakRx.replace(untrustedControlRx.replace(raw, ""), "").trim().take(maxLen)

    fun hasSensitiveOrBidi(raw: String): Boolean {
        if (raw.isEmpty()) return false
        if (bidiRx.containsMatchIn(raw)) return true
        val digits = Normalizer.digits(raw)
        if (phoneRx.containsMatchIn(digits) || emailRx.containsMatchIn(raw)) return true
        if (secretHintRx.containsMatchIn(raw)) return true
        if (VisionText.sensitive(raw) || CloudPlan.containsSecret(raw)) return true
        return false
    }

    /** Semantic lookup priority: contentDescription -> text -> hintText -> viewIdResourceName -> className */
    fun findBest(nodes: List<RawUiNode>, query: String): RawUiNode? {
        val q = normalizeText(query)
        if (q.isEmpty()) return null
        val candidates = nodes.filter { it.visible && it.enabled && !it.password }
        if (candidates.isEmpty()) return null

        val accessors: List<(RawUiNode) -> String> = listOf(
            { it.desc },
            { it.text },
            { it.hint },
            { it.viewId.substringAfter(":id/", it.viewId) },
            { it.className.substringAfterLast('.') }
        )

        for (get in accessors) {
            val exact = candidates.firstOrNull { normalizeText(get(it)) == q }
            if (exact != null) return exact
            val contains = candidates.firstOrNull {
                val value = normalizeText(get(it))
                value.isNotEmpty() && value.contains(q)
            }
            if (contains != null) return contains
        }
        return null
    }

    fun buildRedactedSnapshot(
        pkg: String,
        screenHint: String,
        rawNodes: List<RawUiNode>,
        excludedPackages: Set<String> = emptySet()
    ): UiSnapshot? {
        val cleanPkg = pkg.trim()
        if (cleanPkg.isEmpty() || PlanSchema.isBlockedPackage(cleanPkg) || cleanPkg in excludedPackages) {
            return null
        }
        val cleanNodes = mutableListOf<UiNode>()
        var nextIdx = 1
        for (raw in rawNodes) {
            if (cleanNodes.size >= PlanSchema.MAX_UI_NODES) break
            if (!raw.visible || raw.password) continue
            if (raw.pkg.isNotEmpty() && raw.pkg != cleanPkg) continue

            val combined = "${raw.nodeId} ${raw.viewId} ${raw.role} ${raw.text} ${raw.desc} ${raw.hint}"
            if (secretHintRx.containsMatchIn(combined)) continue
            if (hasSensitiveOrBidi(raw.text) || hasSensitiveOrBidi(raw.desc) || hasSensitiveOrBidi(raw.hint)) continue

            val hasMeaning = raw.text.isNotBlank() || raw.desc.isNotBlank() || raw.hint.isNotBlank() ||
                raw.clickable || raw.editable || raw.scrollable
            if (!hasMeaning) continue

            val id = raw.nodeId.trim().takeIf { it.isNotEmpty() && it.length <= 32 } ?: "n${nextIdx++}"
            val role = raw.role.ifBlank { raw.className.substringAfterLast('.') }.trim().take(32)
            cleanNodes.add(
                UiNode(
                    nodeId = id,
                    role = stripUntrustedControl(role, 32),
                    text = stripUntrustedControl(raw.text, 80),
                    desc = stripUntrustedControl(raw.desc, 80),
                    hint = stripUntrustedControl(raw.hint, 64),
                    clickable = raw.clickable,
                    editable = raw.editable,
                    scrollable = raw.scrollable,
                    password = false
                )
            )
        }
        val rawSnapshot = UiSnapshot(
            pkg = cleanPkg,
            screenHint = stripUntrustedControl(screenHint, 80),
            nodes = cleanNodes
        )
        return PlanSchema.sanitizeUiSnapshot(rawSnapshot, excludedPackages)
    }

    fun screenHash(snapshot: UiSnapshot): String {
        val payload = buildString {
            append(snapshot.pkg).append('|').append(snapshot.screenHint)
            for (n in snapshot.nodes) {
                append(';').append(n.role).append(':').append(n.text).append(':').append(n.desc)
            }
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray())
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    fun verifyWhatsappHeaderAndComposer(
        expectedName: String,
        expectedPhone: String,
        expectedMessage: String,
        headerText: String,
        composerText: String
    ): WhatsappVerifyResult {
        if (expectedMessage.isBlank() || expectedMessage.length > 500) {
            return WhatsappVerifyResult.Failed("invalid_message")
        }
        if (hasSensitiveOrBidi(expectedMessage)) {
            return WhatsappVerifyResult.Failed("sensitive_message")
        }
        val normHeader = normalizeText(headerText)
        val normExpectedName = normalizeText(expectedName)
        val expectedDigits = Actions.international(expectedPhone)
        val headerDigits = Actions.international(headerText)

        val nameOk = normExpectedName.isNotEmpty() &&
            !normExpectedName.all { it.isDigit() } &&
            normHeader == normExpectedName
        val phoneOk = expectedDigits != null && headerDigits == expectedDigits

        if (!nameOk && !phoneOk) {
            return WhatsappVerifyResult.Failed("header_mismatch")
        }
        if (composerText.isBlank()) {
            return WhatsappVerifyResult.Failed("empty_composer")
        }
        if (normalizeText(composerText) != normalizeText(expectedMessage)) {
            return WhatsappVerifyResult.Failed("composer_mismatch")
        }
        return WhatsappVerifyResult.Ok
    }

    fun verifyExpect(
        expect: PlanExpect,
        currentPkg: String,
        composerTextBefore: String,
        composerTextAfter: String,
        screenHashBefore: String,
        screenHashAfter: String
    ): Boolean = when (expect.type) {
        ExpectType.NONE -> true
        ExpectType.PACKAGE_ANY -> currentPkg.isNotEmpty() && currentPkg in expect.packages
        ExpectType.COMPOSER_CLEARED -> composerTextBefore.isNotBlank() && composerTextAfter.isBlank()
        ExpectType.SCREEN_CHANGED -> screenHashAfter.isNotEmpty() && screenHashAfter != screenHashBefore
    }
}

object UiDriver {
    data class CollectedTree(
        val rawNodes: List<RawUiNode>,
        val nodeMap: Map<String, AccessibilityNodeInfo>,
        val composerText: String,
        val headerText: String,
        val hasPassword:Boolean=false,
        val incomplete:Boolean=false
    )

    fun collectTree(root: AccessibilityNodeInfo?, targetPkg: String, limit:Int=160, visual:Boolean=false): CollectedTree {
        if (root == null || targetPkg.isBlank() || PlanSchema.isBlockedPackage(targetPkg)) {
            return CollectedTree(emptyList(), emptyMap(), "", "")
        }
        val rootPkg = root.packageName?.toString().orEmpty()
        if (rootPkg != targetPkg) {
            return CollectedTree(emptyList(), emptyMap(), "", "")
        }
        val rawNodes = mutableListOf<RawUiNode>()
        val nodeMap = linkedMapOf<String, AccessibilityNodeInfo>()
        var composerText = ""
        var headerText = ""
        var hasPassword=false
        var incomplete=false
        var traversed=0
        var idx = 1

        var group = 0
        fun walk(node: AccessibilityNodeInfo?, depth: Int, pair: Int = 0, parentGroup:Int=0,parentId:String="") {
            if(node==null)return
            if(depth>32 || rawNodes.size>=limit || ++traversed>limit*3){incomplete=true;return}
            val pkg = node.packageName?.toString().orEmpty()
            val visible = runCatching { node.isVisibleToUser }.getOrDefault(false)
            val password = runCatching { node.isPassword }.getOrDefault(false)
            if(visible && password){hasPassword=true;return}
            var ownId=""
            if (visible && !password && (pkg.isEmpty() || pkg == targetPkg)) {
                val id = "n${idx++}"
                ownId=id
                val viewId = node.viewIdResourceName.orEmpty()
                val text = node.text?.toString().orEmpty()
                val desc = node.contentDescription?.toString().orEmpty()
                val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    node.hintText?.toString().orEmpty()
                } else ""
                val cls = node.className?.toString().orEmpty()
                val editable = node.isEditable
                val directions=if(node.isScrollable)node.actionList.map{it.id}.toSet() else emptySet()
                val horizontal=AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT.id in directions ||
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.id in directions
                val vertical=AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.id in directions ||
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id in directions
                if (viewId.endsWith(":id/entry") && editable) composerText = text
                if (viewId.endsWith(":id/conversation_contact_name")) headerText = text

                val bounds = android.graphics.Rect()
                if (pair != 0 || visual) node.getBoundsInScreen(bounds)
                rawNodes.add(
                    RawUiNode(
                        nodeId = id,
                        role = cls.substringAfterLast('.'),
                        text = text,
                        desc = desc,
                        hint = hint,
                        viewId = viewId,
                        className = cls,
                        clickable = node.isClickable,
                        editable = editable,
                        focused = editable && node.isFocused,
                        scrollable = node.isScrollable,
                        horizontalOnly=horizontal && !vertical,
                        canLeft=AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT.id in directions,
                        canRight=AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.id in directions,
                        forward = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD in directions,
                        backward = AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD in directions,
                        password = false,
                        enabled = node.isEnabled,
                        visible = true,
                        selected = node.isSelected,
                        pairId = pair, parentGroup=parentGroup, toggle=node.isCheckable,parentId=parentId,
                        leftEdge = bounds.left, rightEdge = bounds.right,
                        box=if(visual)PixelBox(bounds.left,bounds.top,bounds.right,bounds.bottom) else null,
                        pkg = targetPkg
                    )
                )
                nodeMap[id] = node
            }
            // Compressed accessibility trees flatten the summary row into a larger card.
            val card = targetPkg == AppRecipes.MAPS && visible && !password && pkg == targetPkg
            val count = node.childCount
            val pairGroup = if (card && count == 2) ++group else 0
            val siblings=if(visible && !password && pkg==targetPkg && count in 2..10) ++group else 0
            val rows = if(card && count in 3..40)mutableMapOf<Pair<Int,Int>,Int>() else null
            for (i in 0 until count) {
                if(rawNodes.size>=limit || traversed>=limit*3 || i>=limit*3){incomplete=true;break}
                val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
                val row = if (rows!=null && child.isVisibleToUser) {
                    val rect = android.graphics.Rect()
                    child.getBoundsInScreen(rect)
                    if (rect.isEmpty) 0 else rows.getOrPut(rect.top to rect.bottom) { ++group }
                } else pairGroup
                walk(child, depth + 1, row, siblings,ownId)
            }
        }
        walk(root, 0)
        return CollectedTree(rawNodes, nodeMap, composerText, headerText, hasPassword,incomplete)
    }

    fun tap(node: AccessibilityNodeInfo?): Boolean {
        if (node == null || node.isPassword || !node.isVisibleToUser || !node.isEnabled) return false
        var target: AccessibilityNodeInfo? = node
        var hops = 0
        while (target != null && !target.isClickable && hops < 4) {
            target = target.parent
            hops++
        }
        return runCatching { (target ?: node).performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
    }

    fun typeText(context: Context, node: AccessibilityNodeInfo?, text: String): Boolean {
        if (node == null || node.isPassword || !node.isVisibleToUser || !node.isEnabled || !node.isEditable) return false
        if (text.length > 400 || UiLookup.hasSensitiveOrBidi(text)) return false

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val direct = runCatching { node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) }.getOrDefault(false)
        if (direct) return true

        // Safe clipboard fallback with immediate restore/clear
        return runCatching {
            val cm = context.getSystemService(ClipboardManager::class.java) ?: return false
            val previous: ClipData? = cm.primaryClip
            try {
                cm.setPrimaryClip(ClipData.newPlainText("vee", text))
                node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            } finally {
                if (previous != null) cm.setPrimaryClip(previous)
                else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) cm.clearPrimaryClip()
                else cm.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }.getOrDefault(false)
    }

    fun searchScroll(node:AccessibilityNodeInfo,direction:String):Boolean{
        if(direction=="up" || direction=="down")return scroll(node,direction)
        val action=when(direction){
            "left" -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT
            "right" -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT
            else -> return false
        }
        return node.actionList.any{it.id==action.id} && node.performAction(action.id)
    }

    fun scroll(node: AccessibilityNodeInfo?, direction: String): Boolean {
        val action = when (direction.lowercase()) {
            "up", "left" -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            else -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        }
        var target: AccessibilityNodeInfo? = node
        var hops = 0
        while (target != null && !target.isScrollable && hops < 6) {
            target = target.parent
            hops++
        }
        val scrollable = target ?: return false
        return runCatching { scrollable.performAction(action) }.getOrDefault(false)
    }

    fun back(service: AccessibilityService): Boolean =
        runCatching { service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) }.getOrDefault(false)

    fun home(service: AccessibilityService): Boolean =
        runCatching { service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }.getOrDefault(false)

    fun submit(tree: CollectedTree, targetPkg: String): Boolean {
        // 1. Prefer exact WhatsApp send button if present
        if (targetPkg == AppRecipes.WHATSAPP || targetPkg == AppRecipes.WHATSAPP_BUSINESS) {
            val waSend = tree.rawNodes.firstOrNull {
                it.viewId == "$targetPkg:id/send" && it.enabled && it.clickable && it.visible
            }
            if (waSend != null) return tap(tree.nodeMap[waSend.nodeId])
        }
        // 2. Semantic submit/send/search action lookup
        val labels = listOf("send", "إرسال", "ارسال", "submit", "search", "بحث", "done", "تم")
        for (label in labels) {
            val hit = UiLookup.findBest(tree.rawNodes, label)
            if (hit != null && (hit.clickable || hit.desc.isNotBlank())) {
                if (tap(tree.nodeMap[hit.nodeId])) return true
            }
        }
        // 3. IME action on focused editable node on API 30+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val editable = tree.rawNodes.firstOrNull { it.editable && it.enabled && it.visible }
            val info = editable?.let { tree.nodeMap[it.nodeId] }
            if (info != null) {
                return runCatching {
                    info.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                }.getOrDefault(false)
            }
        }
        return false
    }
}
