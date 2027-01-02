package app.vee

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * User-initiated Accessibility handoff.
 * Class name intentionally kept as ChatAccess so users do not need to re-enable the service.
 * Strictly gated at runtime: reads/acts ONLY for the exact armed non-blocked package while unlocked.
 */
class ChatAccess : AccessibilityService() {
    companion object {
        @Volatile
        var current: ChatAccess? = null
            private set

        fun disarmAll() {
            current?.cancel()
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val frames=FrameBatch()
    private val frameHandler=Handler(Looper.getMainLooper())
    private data class Request(val d: Dictation, val person: Person, val until: Long, val callback: (Boolean) -> Unit)
    private var request: Request? = null

    override fun onServiceConnected() {
        current = this
    }

    override fun onInterrupt() {
        TripVisit.clear()
        TripDraft.cancel()
        ScreenVisit.cancel()
        cancel()
        PlanRunner.cancel("انقطعت خدمة إمكانية الوصول")
    }

    override fun onDestroy() {
        CanvasGuide.clear()
        TripVisit.clear()
        TripDraft.cancel()
        ScreenVisit.cancel()
        if (current === this) current = null
        cancel()
        super.onDestroy()
    }

    fun busy()=request!=null

    fun cancel() {
        request = null
        frames.clear()
        frameHandler.removeCallbacksAndMessages(null)
        main.removeCallbacksAndMessages(null)
    }

    fun arm(d: Dictation, p: Person, done: (Boolean) -> Unit) {
        cancel()
        val r = Request(d, p, SystemClock.elapsedRealtime() + 12000, done)
        request = r
        main.postDelayed({
            if (request === r) {
                cancel()
                done(false)
            }
        }, 12000)
    }

    fun captureCurrent(targetPkg: String): UiDriver.CollectedTree? {
        if (targetPkg.isBlank() || PlanSchema.isBlockedPackage(targetPkg)) return null
        if (!PlanRunner.isDeviceUnlocked(this)) return null
        if (PlanRunner.armedPackage() != targetPkg) return null
        val root = rootInActiveWindow ?: return null
        if (root.packageName?.toString() != targetPkg) return null
        return runCatching { UiDriver.collectTree(root, targetPkg) }.getOrNull()
    }

    /** قراءة الشاشة الحالية لأي تطبيق، بأمان: مفتوح + غير محظور + غير مستبعد. */
    fun captureForeground(): Pair<String, UiDriver.CollectedTree>? {
        if (!PlanRunner.isDeviceUnlocked(this)) return null
        val root = rootInActiveWindow ?: return null
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg.isEmpty() || PlanSchema.isBlockedPackage(pkg)) return null
        if (pkg in book().excluded) return null
        val tree = runCatching { UiDriver.collectTree(root, pkg) }.getOrNull() ?: return null
        if(tree.hasPassword || pkg==packageName || pkg=="android" || pkg=="com.android.systemui" ||
            pkg=="com.android.settings" || pkg.contains("permissioncontroller") || pkg.contains("packageinstaller"))return null
        return pkg to tree
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val eventPkg = event?.packageName?.toString().orEmpty()
        if(event!=null && event.eventType in listOf(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,AccessibilityEvent.TYPE_VIEW_SCROLLED))
            ScreenVisit.observe(this,eventPkg,event)
        if (eventPkg.isEmpty() || event?.eventType==AccessibilityEvent.TYPE_VIEW_SCROLLED) return
        if(event?.eventType==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || event?.eventType==AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED){
            runCatching { TripDraft.observe(this,eventPkg,event.eventType==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) }
                .onFailure { TripDraft.cancel() }
            runCatching { TripVisit.observe(this,eventPkg,event.eventType==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) }
                .onFailure { TripVisit.clear() }
        }
        if(event?.eventType==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || event?.eventType==AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
            IntentKnowledge.observed(this,eventPkg)

        // 1. Legacy directSend WhatsApp dictation flow (preserved with hardened verification)
        val r = request
        if (r != null) {
            if (eventPkg != r.d.app) return
            if (!TaskClock.unlocked(this) || !prefs.getBoolean("directSend", false) || SystemClock.elapsedRealtime() >= r.until) {
                cancel()
                r.callback(false)
                return
            }
            runCatching {
                val root = rootInActiveWindow ?: return
                if (root.packageName?.toString() != r.d.app) return
                fun one(id: String): AccessibilityNodeInfo? = root.findAccessibilityNodeInfosByViewId(r.d.app + ":id/" + id)
                    .singleOrNull { it.isVisibleToUser && it.packageName?.toString() == r.d.app }
                val entry = one("entry") ?: return
                val title = one("conversation_contact_name") ?: return
                val send = one("send") ?: return
                if (!entry.isEditable || !send.isEnabled || !send.isClickable || entry.windowId != send.windowId || title.windowId != send.windowId) return
                val verified = UiLookup.verifyWhatsappHeaderAndComposer(
                    expectedName = r.person.name,
                    expectedPhone = r.person.number,
                    expectedMessage = r.d.text,
                    headerText = title.text?.toString().orEmpty(),
                    composerText = entry.text?.toString().orEmpty()
                )
                if (verified !is WhatsappVerifyResult.Ok || entry.text?.toString()!=r.d.text) return
                cancel()
                r.callback(runCatching { send.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false))
            }
            return
        }

        // 2. PlanRunner strict programmatic lock: ignore EVERY package unless explicitly armed
        val armedPkg = PlanRunner.armedPackage() ?: return
        if (eventPkg != armedPkg) return
        val token=PlanRunner.frameToken(armedPkg) ?: return
        if(!frames.offer(token))return
        frameHandler.postDelayed({
            if(frames.consume(token) && current===this && PlanRunner.frameToken(armedPkg)===token)
                processFrame(armedPkg)
        },80)
    }

    private fun processFrame(armedPkg:String) {
        if (PlanSchema.isBlockedPackage(armedPkg) || !PlanRunner.isDeviceUnlocked(this)) {
            PlanRunner.cancel("اتقفل الجهاز أو التطبيق محظور")
            return
        }

        if(armedPkg in book().excluded){
            PlanRunner.cancel("التطبيق مستبعد")
            return
        }
        runCatching {
            val root = rootInActiveWindow ?: return
            if (root.packageName?.toString() != armedPkg) return
            if(PlanRunner.acceptPackageOnly(armedPkg))return
            if(!ToolCatalog.available(this,"get_screen_info")){PlanRunner.cancel("قراءة الشاشة مقفولة");return}
            val tree = UiDriver.collectTree(root, armedPkg)
            if(tree.hasPassword){PlanRunner.cancel("شاشة خاصة");return}
            val snapshot = UiLookup.buildRedactedSnapshot(
                pkg = armedPkg,
                screenHint = tree.headerText,
                rawNodes = tree.rawNodes,
                excludedPackages = book().excluded
            ) ?: return
            val hash = UiLookup.screenHash(snapshot)
            PlanRunner.onAccessibilityFrame(armedPkg, snapshot, tree.composerText, hash)
        }
    }
}

fun Context.openDictation(d: Dictation, p: Person, callback: (Boolean) -> Unit): Boolean {
    val phone = Actions.international(p.number) ?: return false
    if (!TaskClock.unlocked(this) || !QuickChat.allowed(d)) return false
    val link = Uri.Builder().scheme("whatsapp").authority("send").appendQueryParameter("phone", phone)
        .appendQueryParameter("text", d.text).build()
    val access = ChatAccess.current?.takeIf { prefs.getBoolean("directSend", false) }
    if(access?.busy()==true || d.app in book().excluded)return false
    return try {
        startActivity(Intent(Intent.ACTION_VIEW, link).setPackage(d.app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        if (access != null) access.arm(d, p, callback) else callback(false)
        true
    } catch (_: Exception) {
        false
    }
}

/** Main-thread, leading-edge scheduling with one fresh read per wait token. */
internal class FrameBatch {
    private var pending:Any?=null
    fun offer(token:Any):Boolean{
        if(pending===token)return false
        pending=token
        return true
    }
    fun consume(token:Any):Boolean{
        if(pending!==token)return false
        clear()
        return true
    }
    fun clear(){pending=null}
}
