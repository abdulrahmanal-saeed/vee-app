package app.vee

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Minimal floating progress pill shown ONLY while a plan is active.
 * Completely removed from WindowManager when IDLE / DONE / CANCELLED / PARTIAL (zero idle overhead).
 */
object PlanHud {
    private var root: LinearLayout? = null
    private var labelView: TextView? = null
    private var primaryBtn: TextView? = null
    private var skipBtn: TextView? = null
    private var stopBtn: TextView? = null
    private var attached: Boolean = false

    fun update(context: Context, status: PlanStatus) {
        val visible = status.state in setOf(
            PlanState.AWAITING_APPROVAL,
            PlanState.EXECUTING,
            PlanState.STEP_WAIT,
            PlanState.VERIFYING,
            PlanState.RECOVERING,
            PlanState.PAUSED_ERROR
        )
        if (!visible) {
            hide(context)
            return
        }
        if (!Settings.canDrawOverlays(context)) return

        ensureAttached(context)
        val lbl = labelView ?: return
        val approve = primaryBtn ?: return
        val skip = skipBtn ?: return
        val stop = stopBtn ?: return

        val stepNum = (status.stepIndex + 1).coerceAtMost(status.totalSteps.coerceAtLeast(1))
        val total = status.totalSteps.coerceAtLeast(1)

        when (status.state) {
            PlanState.AWAITING_APPROVAL -> {
                lbl.text = status.messageAr.ifBlank { "موافقة لتنفيذ $total خطوات" }
                approve.text = "موافق"
                approve.visibility = View.VISIBLE
                approve.setOnClickListener { PlanRunner.approve() }
                skip.visibility = View.GONE
                stop.text = "إيقاف"
                stop.setOnClickListener { PlanRunner.cancel("اتلغت الخطة") }
            }
            PlanState.PAUSED_ERROR -> {
                lbl.text = status.messageAr.ifBlank { "وقفت الخطة" }
                approve.visibility = View.GONE
                skip.text = "تخطّي"
                skip.visibility = if (status.stepIndex + 1 < status.totalSteps) View.VISIBLE else View.GONE
                skip.setOnClickListener { PlanRunner.skipCurrentStep() }
                stop.text = "إيقاف"
                stop.setOnClickListener { PlanRunner.cancel("اتلغت الخطة") }
            }
            else -> {
                lbl.text = "خطوة $stepNum/$total: ${status.messageAr}…"
                approve.visibility = View.GONE
                skip.text = "تخطّي"
                skip.visibility = View.VISIBLE
                skip.setOnClickListener { PlanRunner.skipCurrentStep() }
                stop.text = "إيقاف"
                stop.setOnClickListener { PlanRunner.cancel("المستخدم وقف الخطة") }
            }
        }
    }

    fun hide(context: Context) {
        if (!attached) return
        val view = root ?: return
        runCatching {
            val wm = context.getSystemService(WindowManager::class.java)
            wm.removeViewImmediate(view)
        }
        attached = false
        root = null
        labelView = null
        primaryBtn = null
        skipBtn = null
        stopBtn = null
    }

    private fun ensureAttached(context: Context) {
        if (attached && root != null) return
        val d = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).roundToInt()

        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.argb(232, 28, 28, 36))
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.argb(90, 255, 255, 255))
            }
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        val lbl = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }

        fun chip(color: Int) = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(16).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(4)
            }
        }

        val approve = chip(context.accent)
        val skip = chip(Color.argb(200, 78, 82, 98))
        val stop = chip(Color.argb(220, 178, 52, 62))

        pill.addView(lbl)
        pill.addView(approve)
        pill.addView(skip)
        pill.addView(stop)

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
            labelView = lbl
            primaryBtn = approve
            skipBtn = skip
            stopBtn = stop
            attached = true
        }
    }
}
