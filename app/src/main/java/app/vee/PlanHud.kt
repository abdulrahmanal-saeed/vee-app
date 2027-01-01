package app.vee

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Floating progress pill shown ONLY while a plan is active.
 * Completely removed from WindowManager when IDLE / DONE / CANCELLED / PARTIAL (zero idle overhead).
 * Styled adaptively for Light/Dark system theme and preserves Stage 4 numbered SENSITIVE approval + ACTION_CANCEL_PLAN.
 */
object PlanHud {
    private var root: LinearLayout? = null
    private var headerRow: LinearLayout? = null
    private var statusBadge: TextView? = null
    private var stepBadge: TextView? = null
    private var progressBar: ProgressBar? = null
    private var actionRow: LinearLayout? = null
    private var labelView: TextView? = null
    private var primaryBtn: TextView? = null
    private var skipBtn: TextView? = null
    private var stopBtn: TextView? = null
    private var attached: Boolean = false
    private var attachedDark: Boolean = false

    fun update(context: Context, status: PlanStatus) {
        val visible = status.state in setOf(
            PlanState.AWAITING_APPROVAL,
            PlanState.EXECUTING,
            PlanState.STEP_WAIT,
            PlanState.VERIFYING,
            PlanState.RECOVERING,
            PlanState.PAUSED_ERROR, PlanState.OUTCOME_UNKNOWN
        )
        if (!visible) {
            hide(context)
            return
        }
        postPlanNotification(context, status)
        if (!Settings.canDrawOverlays(context)) return

        val isDark = context.isDarkUi()
        if (attached && attachedDark != isDark) hide(context)
        ensureAttached(context, isDark)

        val pill = root ?: return
        val lbl = labelView ?: return
        val badge = statusBadge ?: return
        val counter = stepBadge ?: return
        val bar = progressBar ?: return
        val approve = primaryBtn ?: return
        val skip = skipBtn ?: return
        val stop = stopBtn ?: return

        val d = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).roundToInt()

        val total = status.totalSteps.coerceAtLeast(1)
        val stepNum = (status.stepIndex + 1).coerceIn(1, total)
        counter.text = "$stepNum / $total"
        bar.max = total
        bar.progress = if (status.state == PlanState.AWAITING_APPROVAL) status.stepIndex.coerceIn(0, total) else stepNum

        val surfaceColor = if (isDark) Color.argb(244, 30, 26, 22) else Color.argb(248, 255, 255, 255)
        val accentInt = context.accent
        val semanticColor = when (status.state) {
            PlanState.AWAITING_APPROVAL -> if (isDark) Color.rgb(251, 191, 36) else Color.rgb(180, 83, 9)
            PlanState.PAUSED_ERROR -> if (isDark) Color.rgb(248, 113, 113) else Color.rgb(185, 28, 28)
            else -> accentInt
        }
        val semanticSoft = when (status.state) {
            PlanState.AWAITING_APPROVAL -> if (isDark) Color.rgb(51, 38, 15) else Color.rgb(254, 243, 214)
            PlanState.PAUSED_ERROR -> if (isDark) Color.rgb(54, 26, 26) else Color.rgb(253, 236, 236)
            else -> if (isDark) Color.argb(90, Color.red(accentInt), Color.green(accentInt), Color.blue(accentInt))
                else Color.argb(36, Color.red(accentInt), Color.green(accentInt), Color.blue(accentInt))
        }
        val trackColor = if (isDark) Color.rgb(51, 44, 38) else Color.rgb(232, 225, 216)

        pill.background = GradientDrawable().apply {
            setColor(surfaceColor)
            cornerRadius = dp(24).toFloat()
            setStroke(dp(1), Color.argb(if (isDark) 130 else 95, Color.red(semanticColor), Color.green(semanticColor), Color.blue(semanticColor)))
        }
        badge.setTextColor(semanticColor)
        badge.background = GradientDrawable().apply {
            setColor(semanticSoft)
            cornerRadius = dp(12).toFloat()
        }
        bar.progressDrawable = LayerDrawable(arrayOf(
            GradientDrawable().apply { setColor(trackColor); cornerRadius = dp(4).toFloat() },
            ClipDrawable(
                GradientDrawable().apply { setColor(semanticColor); cornerRadius = dp(4).toFloat() },
                Gravity.START,
                ClipDrawable.HORIZONTAL
            )
        ))

        when (status.state) {
            PlanState.AWAITING_APPROVAL -> {
                badge.text = if (status.sensitiveCount > 0) tr("SENSITIVE • موافقة", "Sensitive • approval") else tr("بانتظار الموافقة", "Waiting for approval")
                lbl.maxLines = 10
                val numbered = if (status.sensitiveSummaryLines.isNotEmpty()) {
                    buildString {
                        append(tr("موافقة واحدة لتنفيذ $total خطوات (الحسّاسة: ${status.sensitiveSummaryLines.size}):", "One approval to run $total steps (sensitive: ${status.sensitiveSummaryLines.size}):"))
                        for (line in status.sensitiveSummaryLines) {
                            append('\n').append(line)
                        }
                    }
                } else {
                    status.messageAr.ifBlank { tr("موافقة لتنفيذ $total خطوات", "Approve running $total steps") }
                }
                lbl.text = numbered
                lbl.setOnClickListener(null)
                pill.setOnClickListener(null)
                approve.text = tr("موافق", "Approve")
                approve.visibility = View.VISIBLE
                approve.setOnClickListener { PlanRunner.approve() }
                skip.visibility = View.GONE
                stop.text = tr("إيقاف", "Stop")
                stop.setOnClickListener { PlanRunner.cancel(tr("اتلغت الخطة", "Plan cancelled")) }
            }
            PlanState.PAUSED_ERROR, PlanState.OUTCOME_UNKNOWN -> {
                badge.text = if(status.state==PlanState.OUTCOME_UNKNOWN)tr("غير مؤكدة", "Not confirmed") else tr("متوقفة", "Stopped")
                lbl.maxLines = 3
                lbl.text = status.messageAr.ifBlank { tr("وقفت الخطة", "Plan stopped") }
                val tapCancel = View.OnClickListener { PlanRunner.cancel(tr("اتلغت الخطة", "Plan cancelled")) }
                lbl.setOnClickListener(tapCancel)
                pill.setOnClickListener(tapCancel)
                approve.visibility = View.GONE
                skip.text = tr("تخطّي", "Skip")
                skip.visibility = if (status.state == PlanState.PAUSED_ERROR && status.stepIndex + 1 < status.totalSteps) View.VISIBLE else View.GONE
                skip.setOnClickListener { PlanRunner.skipCurrentStep() }
                stop.text = tr("إيقاف", "Stop")
                stop.setOnClickListener { PlanRunner.cancel(tr("اتلغت الخطة", "Plan cancelled")) }
            }
            else -> {
                badge.text = when (status.state) {
                    PlanState.VERIFYING -> tr("تحقق", "Check")
                    PlanState.RECOVERING -> tr("إعادة محاولة", "Retry")
                    else -> tr("قيد التنفيذ", "Running")
                }
                lbl.maxLines = 2
                lbl.text = status.messageAr.ifBlank { tr("جاري تنفيذ الخطوة", "Running the step") } + "…"
                val tapCancel = View.OnClickListener { PlanRunner.cancel("المستخدم وقف الخطة من الـ HUD") }
                lbl.setOnClickListener(tapCancel)
                pill.setOnClickListener(tapCancel)
                approve.visibility = View.GONE
                skip.text = tr("تخطّي", "Skip")
                skip.visibility = if (status.currentOp in PlanStateMachine.IRREVERSIBLE_OPS) View.GONE else View.VISIBLE
                skip.setOnClickListener { PlanRunner.skipCurrentStep() }
                stop.text = tr("إيقاف", "Stop")
                stop.setOnClickListener { PlanRunner.cancel("المستخدم وقف الخطة") }
            }
        }
    }

    fun hide(context: Context) {
        runCatching {
            context.getSystemService(NotificationManager::class.java)?.cancel(PlanRunner.PLAN_NOTIFICATION_ID)
        }
        if (!attached) return
        val view = root ?: return
        runCatching {
            val wm = context.getSystemService(WindowManager::class.java)
            wm.removeViewImmediate(view)
        }
        attached = false
        root = null
        headerRow = null
        statusBadge = null
        stepBadge = null
        progressBar = null
        actionRow = null
        labelView = null
        primaryBtn = null
        skipBtn = null
        stopBtn = null
    }

    private fun postPlanNotification(context: Context, status: PlanStatus) {
        runCatching {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(
                    PlanRunner.PLAN_NOTIFICATION_CHANNEL,
                    tr("Vee • تنفيذ الخطط", "Vee • running plans"),
                    NotificationManager.IMPORTANCE_LOW
                )
            )
            val stopIntent = Intent(context, WakeService::class.java).setAction(PlanRunner.ACTION_CANCEL_PLAN)
            val stopPi = PendingIntent.getService(
                context,
                PlanRunner.PLAN_NOTIFICATION_ID,
                stopIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val total = status.totalSteps.coerceAtLeast(1)
            val stepNum = (status.stepIndex + 1).coerceIn(1, total)
            val body = if (status.state == PlanState.OUTCOME_UNKNOWN) {
                tr("النتيجة مش مؤكدة • راجع الخطوة قبل تكرارها", "Result not confirmed • check the step before repeating it")
            } else if (status.state == PlanState.AWAITING_APPROVAL) {
                tr("بانتظار موافقتك لتنفيذ $total خطوات", "Waiting for your approval to run $total steps")
            } else {
                tr("خطوة $stepNum/$total • المس إيقاف للإلغاء الفوري", "Step $stepNum/$total • tap Stop to cancel at once")
            }
            val notification = Notification.Builder(context, PlanRunner.PLAN_NOTIFICATION_CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_pause)
                .setContentTitle(tr("Vee • تنفيذ خطة", "Vee • running a plan"))
                .setContentText(body)
                .setOngoing(true)
                .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, tr("إيقاف", "Stop"), stopPi).build())
                .build()
            nm.notify(PlanRunner.PLAN_NOTIFICATION_ID, notification)
        }
    }

    private fun ensureAttached(context: Context, isDark: Boolean) {
        if (attached && root != null) return
        val d = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).roundToInt()

        val textColor = if (isDark) Color.rgb(245, 239, 232) else Color.rgb(28, 24, 20)
        val mutedColor = if (isDark) Color.rgb(168, 158, 147) else Color.rgb(110, 100, 90)
        val subtleBg = if (isDark) Color.rgb(40, 35, 30) else Color.rgb(241, 236, 229)

        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            elevation = dp(8).toFloat()
            layoutDirection = if (Lang.english) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
        }

        val badge = TextView(context).apply {
            textSize = 11f
            setPadding(dp(8), dp(3), dp(8), dp(3))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val counter = TextView(context).apply {
            textSize = 11f
            setTextColor(mutedColor)
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = GradientDrawable().apply {
                setColor(subtleBg)
                cornerRadius = dp(10).toFloat()
            }
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = if (Lang.english) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            addView(badge)
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(counter)
        }

        val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(5)
            ).apply { bottomMargin = dp(8) }
        }

        val lbl = TextView(context).apply {
            setTextColor(textColor)
            textSize = 13f
            maxLines = 10
            setLineSpacing(dp(2).toFloat(), 1f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }

        fun chip(bgColor: Int, fgColor: Int = Color.WHITE) = TextView(context).apply {
            setTextColor(fgColor)
            textSize = 12f
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(18).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
        }

        val approve = chip(context.accent, Color.WHITE)
        val skip = chip(subtleBg, textColor)
        val stop = chip(if (isDark) Color.rgb(185, 58, 66) else Color.rgb(185, 28, 28), Color.WHITE)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = if (Lang.english) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            addView(approve)
            addView(skip)
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(stop)
        }

        pill.addView(header)
        pill.addView(bar)
        pill.addView(lbl)
        pill.addView(row)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(48)
            horizontalMargin = 0.04f
            title = "VeePlanHud"
        }

        runCatching {
            val wm = context.getSystemService(WindowManager::class.java)
            wm.addView(pill, params)
            root = pill
            headerRow = header
            statusBadge = badge
            stepBadge = counter
            progressBar = bar
            actionRow = row
            labelView = lbl
            primaryBtn = approve
            skipBtn = skip
            stopBtn = stop
            attached = true
            attachedDark = isDark
        }
    }
}
