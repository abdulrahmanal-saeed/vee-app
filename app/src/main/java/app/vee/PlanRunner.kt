package app.vee

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

enum class PlanState {
    IDLE,
    PLANNING,
    VALIDATING,
    AWAITING_APPROVAL,
    EXECUTING,
    STEP_WAIT,
    VERIFYING,
    RECOVERING,
    PAUSED_ERROR,
    PARTIAL,
    DONE,
    CANCELLED
}

enum class ApprovalMode {
    UPFRONT_BATCH,
    JUST_IN_TIME
}

class PlanTicket(val planId: String, val stepId: String, now: Long) {
    val expires: Long = now + 30_000L
    private var consumed: Boolean = false

    @Synchronized
    fun take(now: Long): Boolean {
        if (consumed || now >= expires) return false
        consumed = true
        return true
    }

    @Synchronized
    fun isValid(now: Long): Boolean = !consumed && now < expires

    @Synchronized
    fun invalidate() {
        consumed = true
    }
}

sealed interface UiExecResult {
    data object Ok : UiExecResult
    data class Failed(val reason: String) : UiExecResult
}

data class PlanStatus(
    val state: PlanState,
    val planId: String = "",
    val summaryAr: String = "",
    val stepIndex: Int = 0,
    val totalSteps: Int = 0,
    val currentOp: PlanOp? = null,
    val messageAr: String = "",
    val approvalMode: ApprovalMode = ApprovalMode.UPFRONT_BATCH,
    val sensitiveCount: Int = 0,
    val recoveryCallsUsed: Int = 0,
    val completedStepIds: Set<String> = emptySet(),
    val irreversibleSucceededIds: Set<String> = emptySet(),
    val ambiguousCandidates: List<String> = emptyList()
)

interface PlanEnvironment {
    fun nowMs(): Long
    fun isUnlocked(): Boolean
    fun resolveApp(hint: String): AppMatch
    fun resolveContactLocal(query: String): List<Person>
    fun executeRecipe(step: PlanStep, resolvedPkg: String, localPhone: String?, localEmail: String?): RecipeOutcome
    fun captureSnapshot(pkg: String): Pair<UiSnapshot?, String>
    fun performUiStep(step: PlanStep, pkg: String, localPerson: Person?): UiExecResult
    fun performRecoveryAction(action: StepAction, pkg: String): UiExecResult
    fun requestPlanStep(step: PlanStep, goal: String, snapshot: UiSnapshot): StepActionReply
    fun onArmPackage(pkg: String)
    fun onDisarm()
    fun onAudit(kind: String, status: String)
    fun onStatus(status: PlanStatus)
    fun schedule(delayMs: Long, task: () -> Unit)
}

class PlanStateMachine(
    private val env: PlanEnvironment,
    val approvalMode: ApprovalMode = ApprovalMode.UPFRONT_BATCH
) {
    companion object {
        const val MAX_RETRIES = 2
        const val MAX_PLAN_STEP_CALLS = 2
        val RETRY_BACKOFF_MS = longArrayOf(300L, 800L)
        val IRREVERSIBLE_OPS = setOf(
            PlanOp.CHAT_SEND,
            PlanOp.UI_TAP_SUBMIT,
            PlanOp.CALENDAR_INSERT,
            PlanOp.ALARM_SET
        )
    }

    var state: PlanState = PlanState.IDLE
        private set
    private var activePlan: StructuredPlan? = null
    private var stepIndex: Int = 0
    private var retriesForStep: Int = 0
    private var recoveryCallsUsed: Int = 0
    private var activeTicket: PlanTicket? = null
    private var approvedUpfront: Boolean = false
    private var armedPkg: String? = null
    private var generation: Long = 0L

    private var waitingSinceMs: Long = 0L
    private var waitTimeoutMs: Long = 0L
    private var screenHashBefore: String = ""
    private var composerBefore: String = ""
    private var currentResolvedPkg: String = ""
    private var currentLocalPerson: Person? = null

    private val completedSteps = linkedSetOf<String>()
    private val irreversibleSucceeded = linkedSetOf<String>()
    private val stepRetries = mutableMapOf<String, Int>()

    fun armedPackage(): String? = armedPkg

    fun isActive(): Boolean = state in setOf(
        PlanState.PLANNING,
        PlanState.VALIDATING,
        PlanState.AWAITING_APPROVAL,
        PlanState.EXECUTING,
        PlanState.STEP_WAIT,
        PlanState.VERIFYING,
        PlanState.RECOVERING
    )

    fun start(plan: StructuredPlan) {
        generation++
        resetRuntime()
        activePlan = plan
        transition(PlanState.VALIDATING, "بتأكد من أمان الخطة…")

        if (plan.steps.isEmpty()) {
            finish(PlanState.PAUSED_ERROR, "الخطة فاضية")
            return
        }
        if (plan.requiresUnlock && !env.isUnlocked()) {
            finish(PlanState.PAUSED_ERROR, "افتح القفل الأول لتنفيذ الخطة")
            return
        }

        // Pre-validate packages against blocklist
        for (step in plan.steps) {
            if (step.appHint.isNotEmpty() && PlanSchema.isBlockedPackage(step.appHint)) {
                env.onAudit("plan_blocked", "step=${step.id}")
                finish(PlanState.PAUSED_ERROR, "الخطة بتحاول تفتح تطبيق محظور")
                return
            }
        }

        val hasSensitive = plan.steps.any { it.risk == PlanRisk.SENSITIVE }
        if (hasSensitive && approvalMode == ApprovalMode.UPFRONT_BATCH) {
            val ticket = PlanTicket(plan.planId, "*", env.nowMs())
            activeTicket = ticket
            env.onAudit("plan_await", "steps=${plan.steps.size} sensitive=${plan.steps.count { it.risk == PlanRisk.SENSITIVE }}")
            transition(
                PlanState.AWAITING_APPROVAL,
                "موافقة واحدة لتنفيذ ${plan.steps.size} خطوات (${plan.steps.count { it.risk == PlanRisk.SENSITIVE }} حسّاسة)"
            )
            return
        }

        executeCurrentStep()
    }

    fun approve(): Boolean {
        val plan = activePlan ?: return false
        if (state != PlanState.AWAITING_APPROVAL) return false
        if (!env.isUnlocked()) {
            finish(PlanState.PAUSED_ERROR, "افتح القفل الأول")
            return false
        }
        val ticket = activeTicket ?: return false
        if (!ticket.take(env.nowMs())) {
            finish(PlanState.PAUSED_ERROR, "انتهت صلاحية الموافقة، جرب تاني")
            return false
        }
        activeTicket = null
        if (approvalMode == ApprovalMode.UPFRONT_BATCH) {
            approvedUpfront = true
        }
        env.onAudit("plan_approved", "mode=${approvalMode.name} step=${ticket.stepId}")
        executeCurrentStep(bypassJitGate = approvalMode == ApprovalMode.JUST_IN_TIME)
        return true
    }

    fun skipCurrentStep() {
        val plan = activePlan ?: return
        if (!isActive() && state != PlanState.PAUSED_ERROR) return
        val step = plan.steps.getOrNull(stepIndex) ?: return
        disarm()
        env.onAudit("plan_skip", "op=${step.op.wire}")
        retriesForStep = 0
        stepIndex++
        if (stepIndex >= plan.steps.size) {
            finish(if (completedSteps.isNotEmpty()) PlanState.PARTIAL else PlanState.CANCELLED, "اتخطينا آخر خطوة")
        } else {
            executeCurrentStep()
        }
    }

    fun cancel(reason: String = "اتوقفت الخطة") {
        if (state == PlanState.IDLE || state == PlanState.CANCELLED) return
        generation++
        activeTicket?.invalidate()
        activeTicket = null
        disarm()
        val hasCompleted = completedSteps.isNotEmpty()
        env.onAudit("plan_cancel", "done=${completedSteps.size} total=${activePlan?.steps?.size ?: 0}")
        finish(if (hasCompleted && irreversibleSucceeded.isNotEmpty()) PlanState.PARTIAL else PlanState.CANCELLED, reason)
    }

    fun onAccessibilityFrame(pkg: String, snapshot: UiSnapshot, composerText: String, screenHash: String) {
        if (state != PlanState.STEP_WAIT) return
        if (armedPkg == null || pkg != armedPkg) return
        val plan = activePlan ?: return
        val step = plan.steps.getOrNull(stepIndex) ?: return
        if (!env.isUnlocked()) {
            cancel("اتقفل الجهاز أثناء التنفيذ")
            return
        }
        if (PlanSchema.isBlockedPackage(pkg)) {
            cancel("تطبيق محظور")
            return
        }

        transition(PlanState.VERIFYING, stepLabel(step))
        val ok = UiLookup.verifyExpect(
            expect = step.expect,
            currentPkg = pkg,
            composerTextBefore = composerBefore,
            composerTextAfter = composerText,
            screenHashBefore = screenHashBefore,
            screenHashAfter = screenHash
        )
        if (ok) {
            onStepSucceeded(step)
        } else if (env.nowMs() - waitingSinceMs >= waitTimeoutMs) {
            handleStepFailure(step, "timeout_expect")
        } else {
            transition(PlanState.STEP_WAIT, stepLabel(step))
        }
    }

    fun onTimeoutTick(gen: Long) {
        if (gen != generation) return
        if (state != PlanState.STEP_WAIT) return
        val plan = activePlan ?: return
        val step = plan.steps.getOrNull(stepIndex) ?: return
        if (!env.isUnlocked()) {
            cancel("اتقفل الجهاز أثناء التنفيذ")
            return
        }
        if (env.nowMs() - waitingSinceMs >= waitTimeoutMs) {
            handleStepFailure(step, "step_timeout")
        }
    }

    fun currentStatus(): PlanStatus {
        val plan = activePlan
        return PlanStatus(
            state = state,
            planId = plan?.planId.orEmpty(),
            summaryAr = plan?.summaryAr.orEmpty(),
            stepIndex = stepIndex,
            totalSteps = plan?.steps?.size ?: 0,
            currentOp = plan?.steps?.getOrNull(stepIndex)?.op,
            messageAr = lastMessage,
            approvalMode = approvalMode,
            sensitiveCount = plan?.steps?.count { it.risk == PlanRisk.SENSITIVE } ?: 0,
            recoveryCallsUsed = recoveryCallsUsed,
            completedStepIds = completedSteps.toSet(),
            irreversibleSucceededIds = irreversibleSucceeded.toSet(),
            ambiguousCandidates = lastAmbiguous
        )
    }

    private var lastMessage: String = ""
    private var lastAmbiguous: List<String> = emptyList()

    private fun resetRuntime() {
        disarm()
        activeTicket?.invalidate()
        activeTicket = null
        approvedUpfront = false
        stepIndex = 0
        retriesForStep = 0
        recoveryCallsUsed = 0
        completedSteps.clear()
        irreversibleSucceeded.clear()
        stepRetries.clear()
        currentResolvedPkg = ""
        currentLocalPerson = null
        lastAmbiguous = emptyList()
        screenHashBefore = ""
        composerBefore = ""
    }

    private fun arm(pkg: String) {
        if (pkg.isBlank() || PlanSchema.isBlockedPackage(pkg)) return
        armedPkg = pkg
        env.onArmPackage(pkg)
    }

    private fun disarm() {
        armedPkg = null
        env.onDisarm()
    }

    private fun executeCurrentStep(bypassJitGate: Boolean = false) {
        val plan = activePlan ?: return
        if (stepIndex >= plan.steps.size) {
            disarm()
            finish(PlanState.DONE, "خلصت الخطة بنجاح")
            return
        }
        if (!env.isUnlocked()) {
            cancel("افتح القفل الأول لتكملة الخطة")
            return
        }
        val step = plan.steps[stepIndex]

        // Never re-execute an already-succeeded irreversible step!
        if (step.id in irreversibleSucceeded || step.id in completedSteps) {
            stepIndex++
            executeCurrentStep()
            return
        }

        // Check dependencies
        if (step.dependsOn.any { it !in completedSteps }) {
            handleStepFailure(step, "unmet_dependency")
            return
        }

        // JIT security gate before sensitive steps when enabled
        if (step.risk == PlanRisk.SENSITIVE && approvalMode == ApprovalMode.JUST_IN_TIME && !bypassJitGate) {
            val ticket = PlanTicket(plan.planId, step.id, env.nowMs())
            activeTicket = ticket
            env.onAudit("plan_jit_wait", "op=${step.op.wire}")
            transition(PlanState.AWAITING_APPROVAL, "تأكيد قبل ${stepLabel(step)}")
            return
        }

        // Upfront batch requires valid prior approval for sensitive steps
        if (step.risk == PlanRisk.SENSITIVE && approvalMode == ApprovalMode.UPFRONT_BATCH && !approvedUpfront) {
            val ticket = PlanTicket(plan.planId, "*", env.nowMs())
            activeTicket = ticket
            transition(PlanState.AWAITING_APPROVAL, "موافقة مطلوبة قبل ${stepLabel(step)}")
            return
        }

        transition(PlanState.EXECUTING, stepLabel(step))

        // Resolve target app dynamically if needed
        val resolvedPkg = if (step.appHint.isNotEmpty()) {
            when (val m = env.resolveApp(step.appHint)) {
                is AppMatch.Exact -> m.app.pkg
                is AppMatch.Blocked -> {
                    env.onAudit("plan_blocked", "reason=${m.reason}")
                    finish(if (completedSteps.isNotEmpty()) PlanState.PARTIAL else PlanState.PAUSED_ERROR, "التطبيق محظور لأمانك")
                    return
                }
                is AppMatch.Ambiguous -> {
                    lastAmbiguous = m.candidates.map { it.label }
                    disarm()
                    finish(
                        if (completedSteps.isNotEmpty()) PlanState.PARTIAL else PlanState.PAUSED_ERROR,
                        "أكتر من تطبيق مطابق: ${lastAmbiguous.joinToString(" / ")}"
                    )
                    return
                }
                is AppMatch.NotFound -> {
                    handleStepFailure(step, "app_not_found")
                    return
                }
            }
        } else ""

        // Double-check blocklist on resolved package
        if (resolvedPkg.isNotEmpty() && PlanSchema.isBlockedPackage(resolvedPkg)) {
            finish(if (completedSteps.isNotEmpty()) PlanState.PARTIAL else PlanState.PAUSED_ERROR, "التطبيق محظور")
            return
        }
        currentResolvedPkg = resolvedPkg

        // Resolve contact LOCALLY only (never sent to cloud!)
        var localPhone: String? = null
        var localEmail: String? = null
        currentLocalPerson = null
        if (step.op.requiresLocalContact) {
            val contactQuery = listOf("contact", "target", "recipient", "to", "person")
                .firstNotNullOfOrNull { (step.params[it] as? String)?.trim()?.takeIf(String::isNotEmpty) }
            if (contactQuery != null) {
                val hits = env.resolveContactLocal(contactQuery)
                if (hits.isEmpty()) {
                    handleStepFailure(step, "contact_not_found")
                    return
                }
                if (hits.size > 1) {
                    lastAmbiguous = hits.map { it.name }.distinct().take(4)
                    disarm()
                    finish(
                        if (completedSteps.isNotEmpty()) PlanState.PARTIAL else PlanState.PAUSED_ERROR,
                        "أكتر من جهة اتصال مطابقة: ${lastAmbiguous.joinToString(" / ")}"
                    )
                    return
                }
                currentLocalPerson = hits[0]
                localPhone = hits[0].number
            }
            if (step.op == PlanOp.EMAIL_DRAFT) {
                localEmail = (step.params["email"] as? String)?.trim()
                    ?: (step.params["to"] as? String)?.trim()?.takeIf { '@' in it }
            }
        }

        // Capture pre-step baseline when armed
        if (resolvedPkg.isNotEmpty()) {
            arm(resolvedPkg)
            val (snap, composer) = env.captureSnapshot(resolvedPkg)
            screenHashBefore = snap?.let { UiLookup.screenHash(it) }.orEmpty()
            composerBefore = composer
        } else {
            screenHashBefore = ""
            composerBefore = ""
        }

        // 1. Try Intent / Deep Link recipe first
        when (val outcome = env.executeRecipe(step, resolvedPkg, localPhone, localEmail)) {
            is RecipeOutcome.Completed -> {
                onStepSucceeded(step, outcome.message)
                return
            }
            is RecipeOutcome.Launched -> {
                if (outcome.needsUiFollowup || step.expect.type != ExpectType.NONE) {
                    if (outcome.pkg.isNotEmpty()) arm(outcome.pkg)
                    if (step.expect.type == ExpectType.NONE && outcome.needsUiFollowup && step.op == PlanOp.UI_FIND_AND_ACT) {
                        val uiRes = env.performUiStep(step, outcome.pkg.ifBlank { resolvedPkg }, currentLocalPerson)
                        if (uiRes is UiExecResult.Ok) onStepSucceeded(step)
                        else handleStepFailure(step, (uiRes as UiExecResult.Failed).reason)
                    } else {
                        enterWait(step)
                    }
                } else {
                    onStepSucceeded(step)
                }
                return
            }
            is RecipeOutcome.Failed -> {
                handleStepFailure(step, outcome.reason)
                return
            }
            is RecipeOutcome.FallbackToUi -> {
                // Fall through to UI driver
            }
        }

        // 2. Fallback to UI driver
        val targetPkg = resolvedPkg
        if (targetPkg.isEmpty() && step.op != PlanOp.UI_BACK && step.op != PlanOp.UI_HOME && step.op != PlanOp.WAIT_FOR) {
            handleStepFailure(step, "missing_target_app")
            return
        }
        if (step.op == PlanOp.WAIT_FOR) {
            enterWait(step)
            return
        }
        if (targetPkg.isNotEmpty()) arm(targetPkg)
        when (val uiRes = env.performUiStep(step, targetPkg, currentLocalPerson)) {
            is UiExecResult.Ok -> {
                if (step.expect.type != ExpectType.NONE) {
                    enterWait(step)
                } else {
                    onStepSucceeded(step)
                }
            }
            is UiExecResult.Failed -> handleStepFailure(step, uiRes.reason)
        }
    }

    private fun enterWait(step: PlanStep) {
        waitingSinceMs = env.nowMs()
        waitTimeoutMs = step.timeoutMs.coerceIn(PlanSchema.MIN_TIMEOUT_MS, PlanSchema.MAX_TIMEOUT_MS).toLong()
        val gen = generation
        transition(PlanState.STEP_WAIT, stepLabel(step))
        env.schedule(waitTimeoutMs) { onTimeoutTick(gen) }
    }

    private fun onStepSucceeded(step: PlanStep, detail: String = "") {
        completedSteps.add(step.id)
        if (step.op in IRREVERSIBLE_OPS) {
            irreversibleSucceeded.add(step.id)
        }
        retriesForStep = 0
        env.onAudit("plan_step_ok", "op=${step.op.wire}")
        stepIndex++
        if (stepIndex >= (activePlan?.steps?.size ?: 0)) {
            disarm()
            finish(PlanState.DONE, detail.ifBlank { activePlan?.summaryAr ?: "تم تنفيذ الخطة" })
        } else {
            executeCurrentStep()
        }
    }

    private fun handleStepFailure(step: PlanStep, reason: String) {
        // NEVER retry an already-succeeded irreversible step
        if (step.id in irreversibleSucceeded) {
            disarm()
            finish(PlanState.PARTIAL, "اتوقفت الخطة بعد خطوة اتنفذت بالفعل")
            return
        }

        // Retry with bounded backoff (300ms -> 800ms)
        val attempts = stepRetries.getOrDefault(step.id, 0)
        if (attempts < MAX_RETRIES && reason !in setOf("blocked_package", "app_not_found", "contact_not_found")) {
            val delay = RETRY_BACKOFF_MS.getOrElse(attempts) { 800L }
            stepRetries[step.id] = attempts + 1
            retriesForStep = attempts + 1
            val gen = generation
            transition(PlanState.RECOVERING, "بجرّب تاني ${stepLabel(step)}")
            env.schedule(delay) {
                if (gen == generation && state == PlanState.RECOVERING) {
                    executeCurrentStep(bypassJitGate = true)
                }
            }
            return
        }

        // Fallback to /plan-step recovery (STRICT cap of 2 calls per plan!)
        if (
            step.onFail == OnFailPolicy.FALLBACK_UI &&
            recoveryCallsUsed < MAX_PLAN_STEP_CALLS &&
            currentResolvedPkg.isNotEmpty() &&
            !PlanSchema.isBlockedPackage(currentResolvedPkg) &&
            env.isUnlocked()
        ) {
            val (snap, _) = env.captureSnapshot(currentResolvedPkg)
            if (snap != null && snap.nodes.isNotEmpty()) {
                recoveryCallsUsed++
                transition(PlanState.RECOVERING, "بسترجع ${stepLabel(step)}")
                val reply = env.requestPlanStep(step, stepLabel(step), snap)
                val action = reply.action
                if (action != null && isSafeRecoveryAction(action, snap)) {
                    when (action.action) {
                        StepActionType.DONE -> {
                            onStepSucceeded(step)
                            return
                        }
                        StepActionType.ASK_USER -> {
                            disarm()
                            finish(
                                if (completedSteps.isNotEmpty()) PlanState.PARTIAL else PlanState.PAUSED_ERROR,
                                action.reasonAr.ifBlank { "محتاج تدخل منك" }
                            )
                            return
                        }
                        StepActionType.TAP, StepActionType.TYPE, StepActionType.SCROLL, StepActionType.BACK -> {
                            val exec = env.performRecoveryAction(action, currentResolvedPkg)
                            if (exec is UiExecResult.Ok) {
                                enterWait(step)
                                return
                            }
                        }
                    }
                }
            }
        }

        disarm()
        env.onAudit("plan_step_fail", "op=${step.op.wire} reason=$reason")
        val finalState = if (completedSteps.isNotEmpty()) PlanState.PARTIAL else PlanState.PAUSED_ERROR
        finish(finalState, "وقفت عند ${stepLabel(step)} ($reason)")
    }

    private fun isSafeRecoveryAction(action: StepAction, snap: UiSnapshot): Boolean {
        val validIds = snap.nodes.map { it.nodeId }.toSet()
        return when (action.action) {
            StepActionType.TAP, StepActionType.TYPE -> action.nodeId in validIds
            StepActionType.SCROLL -> action.nodeId.isEmpty() || action.nodeId in validIds
            StepActionType.BACK, StepActionType.DONE, StepActionType.ASK_USER -> action.nodeId.isEmpty()
        }
    }

    private fun transition(next: PlanState, message: String) {
        state = next
        lastMessage = message
        env.onStatus(currentStatus())
    }

    private fun finish(next: PlanState, message: String) {
        disarm()
        activeTicket?.invalidate()
        activeTicket = null
        state = next
        lastMessage = message
        env.onAudit("plan_end", "state=${next.name} ok=${completedSteps.size}/${activePlan?.steps?.size ?: 0}")
        env.onStatus(currentStatus())
    }

    fun stepLabel(step: PlanStep): String = when (step.op) {
        PlanOp.APP_OPEN -> "فتح ${step.appHint.substringAfterLast('.').ifBlank { "التطبيق" }}"
        PlanOp.OPEN_DEEPLINK -> "فتح رابط"
        PlanOp.UI_SEARCH -> "بحث في ${step.appHint.substringAfterLast('.').ifBlank { "التطبيق" }}"
        PlanOp.UI_FIND_AND_ACT -> "بحث وتشغيل"
        PlanOp.UI_TAP_NAV -> "ضغط زرار"
        PlanOp.UI_SCROLL -> "تمرير الشاشة"
        PlanOp.UI_BACK -> "رجوع"
        PlanOp.UI_HOME -> "الشاشة الرئيسية"
        PlanOp.MEDIA_CONTROL -> "تحكم ميديا"
        PlanOp.WAIT_FOR -> "انتظار"
        PlanOp.NOTE_SAVE -> "حفظ ملاحظة"
        PlanOp.TIME_READ -> "قراءة الوقت"
        PlanOp.MAP_OPEN -> "فتح الخرائط"
        PlanOp.CHAT_PREPARE -> "تجهيز رسالة"
        PlanOp.CHAT_SEND -> "إرسال رسالة"
        PlanOp.EMAIL_DRAFT -> "تجهيز إيميل"
        PlanOp.DIAL_PREPARE -> "تجهيز اتصال"
        PlanOp.CALENDAR_INSERT -> "إضافة موعد"
        PlanOp.ALARM_SET -> "ضبط منبه"
        PlanOp.REMINDER_CREATE -> "إنشاء تذكير"
        PlanOp.UI_TYPE_TEXT -> "كتابة نص"
        PlanOp.UI_TAP_SUBMIT -> "إرسال النموذج"
    }
}

object PlanRunner {
    private val main = Handler(Looper.getMainLooper())
    private val cancelRx = Regex(
        """^(?:وقفي|وقف|خلاص|الغي|إلغاء|الغاء|ستوب|stop|cancel)(?:\s+(?:الخطة|الخطه|التنفيذ|plan))?$""",
        RegexOption.IGNORE_CASE
    )

    @Volatile
    private var appContext: Context? = null
    @Volatile
    private var machine: PlanStateMachine? = null

    fun isVoiceCancel(text: String): Boolean {
        val norm = Normalizer.normalize(text).trim()
        return Spoken.stop(text) || cancelRx.matches(norm)
    }

    fun isActive(): Boolean = machine?.isActive() == true

    fun armedPackage(): String? = machine?.armedPackage()

    fun start(
        context: Context,
        plan: StructuredPlan,
        approvalMode: ApprovalMode = ApprovalMode.UPFRONT_BATCH
    ) {
        val ctx = context.applicationContext
        appContext = ctx
        val env = object : PlanEnvironment {
            override fun nowMs(): Long = SystemClock.elapsedRealtime()
            override fun isUnlocked(): Boolean = TaskClock.unlocked(ctx)
            override fun resolveApp(hint: String): AppMatch = ctx.resolveApp(hint)
            override fun resolveContactLocal(query: String): List<Person> =
                runCatching { ctx.searchPeople(query) }.getOrDefault(emptyList())

            override fun executeRecipe(
                step: PlanStep,
                resolvedPkg: String,
                localPhone: String?,
                localEmail: String?
            ): RecipeOutcome {
                val spec = AppRecipes.build(step, resolvedPkg, localPhone, localEmail)
                return AppRecipes.execute(ctx, spec)
            }

            override fun captureSnapshot(pkg: String): Pair<UiSnapshot?, String> {
                val tree = ChatAccess.current?.captureCurrent(pkg) ?: return null to ""
                val snap = UiLookup.buildRedactedSnapshot(
                    pkg = pkg,
                    screenHint = tree.headerText,
                    rawNodes = tree.rawNodes,
                    excludedPackages = ctx.book().excluded
                )
                return snap to tree.composerText
            }

            override fun performUiStep(step: PlanStep, pkg: String, localPerson: Person?): UiExecResult {
                val svc = ChatAccess.current ?: return UiExecResult.Failed("accessibility_disabled")
                if (step.op == PlanOp.UI_BACK) return if (UiDriver.back(svc)) UiExecResult.Ok else UiExecResult.Failed("back_failed")
                if (step.op == PlanOp.UI_HOME) return if (UiDriver.home(svc)) UiExecResult.Ok else UiExecResult.Failed("home_failed")
                val tree = svc.captureCurrent(pkg) ?: return UiExecResult.Failed("no_window")

                return when (step.op) {
                    PlanOp.CHAT_SEND -> {
                        val expectedMsg = (step.params["message"] as? String)
                            ?: (step.params["text"] as? String)
                            ?: tree.composerText
                        val person = localPerson ?: return UiExecResult.Failed("missing_local_contact")
                        val verify = UiLookup.verifyWhatsappHeaderAndComposer(
                            expectedName = person.name,
                            expectedPhone = person.number,
                            expectedMessage = expectedMsg,
                            headerText = tree.headerText,
                            composerText = tree.composerText
                        )
                        if (verify !is WhatsappVerifyResult.Ok) {
                            return UiExecResult.Failed((verify as WhatsappVerifyResult.Failed).reason)
                        }
                        if (UiDriver.submit(tree, pkg)) UiExecResult.Ok else UiExecResult.Failed("send_button_failed")
                    }
                    PlanOp.UI_TAP_NAV, PlanOp.UI_FIND_AND_ACT -> {
                        val q = (step.params["label"] as? String)
                            ?: (step.params["query"] as? String)
                            ?: (step.params["target"] as? String)
                            .orEmpty()
                        val node = UiLookup.findBest(tree.rawNodes, q) ?: return UiExecResult.Failed("node_not_found")
                        if (UiDriver.tap(tree.nodeMap[node.nodeId])) UiExecResult.Ok else UiExecResult.Failed("tap_failed")
                    }
                    PlanOp.UI_TYPE_TEXT -> {
                        val q = (step.params["field"] as? String) ?: (step.params["target"] as? String).orEmpty()
                        val value = (step.params["text"] as? String).orEmpty()
                        val target = if (q.isNotEmpty()) UiLookup.findBest(tree.rawNodes, q)
                        else tree.rawNodes.firstOrNull { it.editable && it.enabled && it.visible }
                        val info = target?.let { tree.nodeMap[it.nodeId] } ?: return UiExecResult.Failed("input_not_found")
                        if (UiDriver.typeText(ctx, info, value)) UiExecResult.Ok else UiExecResult.Failed("type_failed")
                    }
                    PlanOp.UI_SCROLL -> {
                        val dir = (step.params["direction"] as? String) ?: "down"
                        val scrollable = tree.rawNodes.firstOrNull { it.scrollable && it.visible }
                        val info = scrollable?.let { tree.nodeMap[it.nodeId] }
                        if (UiDriver.scroll(info, dir)) UiExecResult.Ok else UiExecResult.Failed("scroll_failed")
                    }
                    PlanOp.UI_TAP_SUBMIT -> {
                        if (UiDriver.submit(tree, pkg)) UiExecResult.Ok else UiExecResult.Failed("submit_failed")
                    }
                    else -> UiExecResult.Failed("unsupported_ui_op")
                }
            }

            override fun performRecoveryAction(action: StepAction, pkg: String): UiExecResult {
                val svc = ChatAccess.current ?: return UiExecResult.Failed("accessibility_disabled")
                if (action.action == StepActionType.BACK) {
                    return if (UiDriver.back(svc)) UiExecResult.Ok else UiExecResult.Failed("back_failed")
                }
                val tree = svc.captureCurrent(pkg) ?: return UiExecResult.Failed("no_window")
                return when (action.action) {
                    StepActionType.TAP -> {
                        val info = tree.nodeMap[action.nodeId] ?: return UiExecResult.Failed("node_gone")
                        if (UiDriver.tap(info)) UiExecResult.Ok else UiExecResult.Failed("tap_failed")
                    }
                    StepActionType.TYPE -> {
                        val info = tree.nodeMap[action.nodeId] ?: return UiExecResult.Failed("node_gone")
                        if (UiDriver.typeText(ctx, info, action.text)) UiExecResult.Ok else UiExecResult.Failed("type_failed")
                    }
                    StepActionType.SCROLL -> {
                        val info = if (action.nodeId.isNotEmpty()) tree.nodeMap[action.nodeId]
                        else tree.rawNodes.firstOrNull { it.scrollable }?.let { tree.nodeMap[it.nodeId] }
                        if (UiDriver.scroll(info, action.direction)) UiExecResult.Ok else UiExecResult.Failed("scroll_failed")
                    }
                    else -> UiExecResult.Ok
                }
            }

            override fun requestPlanStep(step: PlanStep, goal: String, snapshot: UiSnapshot): StepActionReply =
                Cloud.requestPlanStep(ctx, step, goal, snapshot, TaskClock.unlocked(ctx))

            override fun onArmPackage(pkg: String) {
                // Strict gate is read via PlanRunner.armedPackage() inside ChatAccess.onAccessibilityEvent()
            }

            override fun onDisarm() {
                ChatAccess.disarmAll()
            }

            override fun onAudit(kind: String, status: String) {
                // Never log message bodies, phone numbers, or emails
                val sanitized = status.replace(Regex("""\d{6,}"""), "***").take(120)
                ctx.recordAction(kind, sanitized)
            }

            override fun onStatus(status: PlanStatus) {
                main.post { PlanHud.update(ctx, status) }
            }

            override fun schedule(delayMs: Long, task: () -> Unit) {
                main.postDelayed(task, delayMs.coerceAtLeast(0L))
            }
        }
        val m = PlanStateMachine(env, approvalMode)
        machine = m
        m.start(plan)
    }

    fun approve() {
        machine?.approve()
    }

    fun skipCurrentStep() {
        machine?.skipCurrentStep()
    }

    fun cancel(reason: String = "المستخدم وقف الخطة") {
        machine?.cancel(reason)
        ChatAccess.disarmAll()
        appContext?.let { ctx -> main.post { PlanHud.hide(ctx) } }
    }

    fun onAccessibilityFrame(pkg: String, snapshot: UiSnapshot, composerText: String, screenHash: String) {
        machine?.onAccessibilityFrame(pkg, snapshot, composerText, screenHash)
    }
}
