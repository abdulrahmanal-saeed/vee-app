package app.vee

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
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
    private var actionRow: LinearLayout? = null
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
        postPlanNotification(context, status)
        if (!Settings.canDrawOverlays(context)) return

        ensureAttached(context)
        val pill = root ?: return
        val lbl = labelView ?: return
        val approve = primaryBtn ?: return
        val skip = skipBtn ?: return
        val stop = stopBtn ?: return

        val stepNum = (status.stepIndex + 1).coerceAtMost(status.totalSteps.coerceAtLeast(1))
        val total = status.totalSteps.coerceAtLeast(1)

        when (status.state) {
            PlanState.AWAITING_APPROVAL -> {
                pill.orientation = LinearLayout.VERTICAL
                lbl.maxLines = 10
                val numbered = if (status.sensitiveSummaryLines.isNotEmpty()) {
                    buildString {
                        append("موافقة واحدة لتنفيذ $total خطوات (الحسّاسة: ${status.sensitiveSummaryLines.size}):")
                        for (line in status.sensitiveSummaryLines) {
                            append('\n').append(line)
                        }
                    }
                } else {
                    status.messageAr.ifBlank { "موافقة لتنفيذ $total خطوات" }
                }
                lbl.text = numbered
                lbl.setOnClickListener(null)
                pill.setOnClickListener(null)
                approve.text = "موافق"
                approve.visibility = View.VISIBLE
                approve.setOnClickListener { PlanRunner.approve() }
                skip.visibility = View.GONE
                stop.text = "إيقاف"
                stop.setOnClickListener { PlanRunner.cancel("اتلغت الخطة") }
            }
            PlanState.PAUSED_ERROR -> {
                pill.orientation = LinearLayout.VERTICAL
                lbl.maxLines = 3
                lbl.text = status.messageAr.ifBlank { "وقفت الخطة" }
                val tapCancel = View.OnClickListener { PlanRunner.cancel("اتلغت الخطة") }
                lbl.setOnClickListener(tapCancel)
                pill.setOnClickListener(tapCancel)
                approve.visibility = View.GONE
                skip.text = "تخطّي"
                skip.visibility = if (status.stepIndex + 1 < status.totalSteps) View.VISIBLE else View.GONE
                skip.setOnClickListener { PlanRunner.skipCurrentStep() }
                stop.text = "إيقاف"
                stop.setOnClickListener { PlanRunner.cancel("اتلغت الخطة") }
            }
            else -> {
                pill.orientation = LinearLayout.VERTICAL
                lbl.maxLines = 2
                lbl.text = "خطوة $stepNum/$total: ${status.messageAr}…"
                val tapCancel = View.OnClickListener { PlanRunner.cancel("المستخدم وقف الخطة من الـ HUD") }
                lbl.setOnClickListener(tapCancel)
                pill.setOnClickListener(tapCancel)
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
                    "Vee • تنفيذ الخطط",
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
            val stepNum = (status.stepIndex + 1).coerceAtMost(status.totalSteps.coerceAtLeast(1))
            val total = status.totalSteps.coerceAtLeast(1)
            val body = if (status.state == PlanState.AWAITING_APPROVAL) {
                "بانتظار موافقتك لتنفيذ $total خطوات"
            } else {
                "خطوة $stepNum/$total • المس إيقاف للإلغاء الفوري"
            }
            val notification = Notification.Builder(context, PlanRunner.PLAN_NOTIFICATION_CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_pause)
                .setContentTitle("Vee • تنفيذ خطة")
                .setContentText(body)
                .setOngoing(true)
                .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, "إيقاف", stopPi).build())
                .build()
            nm.notify(PlanRunner.PLAN_NOTIFICATION_ID, notification)
        }
    }

    private fun ensureAttached(context: Context) {
        if (attached && root != null) return
        val d = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).roundToInt()

        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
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
            maxLines = 10
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(8)
                bottomMargin = dp(4)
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
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            addView(approve)
            addView(skip)
            addView(stop)
        }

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
            actionRow = row
            labelView = lbl
            primaryBtn = approve
            skipBtn = skip
            stopBtn = stop
            attached = true
        }
    }
}
