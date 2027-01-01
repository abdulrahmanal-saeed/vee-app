package app.vee

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class Caption(private val context: Context, private val interrupt: () -> Unit, private val end: () -> Unit) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val d = context.resources.displayMetrics.density
    private fun px(v: Int) = (v * d).toInt()

    private val line = TextView(context).apply {
        textSize = 15f
        gravity = Gravity.CENTER
        maxLines = 3
        setPadding(px(14), px(12), px(8), px(12))
        setOnClickListener { interrupt() }
    }

    private val closeBtn = ImageView(context).apply {
        setImageResource(R.drawable.ic_close)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(px(13), px(13), px(13), px(13))
        contentDescription = "إنهاء المحادثة"
        setOnClickListener { end() }
    }

    private val root = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = if (Lang.english) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
        elevation = px(6).toFloat()
        addView(line, LinearLayout.LayoutParams(0, -2, 1f))
        addView(closeBtn, LinearLayout.LayoutParams(px(46), px(46)))
    }

    private val params = WindowManager.LayoutParams(
        minOf(px(336), context.resources.displayMetrics.widthPixels - px(32)),
        -2,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_SECURE,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        y = px(32)
        title = "Vee session"
    }

    private var attached = false

    private fun applyTheme() {
        val isDark = context.isDarkUi()
        val bg = if (isDark) Color.argb(242, 30, 26, 22) else Color.argb(246, 255, 255, 255)
        val fg = if (isDark) Color.rgb(245, 239, 232) else Color.rgb(28, 24, 20)
        val stroke = if (isDark) Color.rgb(51, 44, 38) else Color.rgb(232, 225, 216)
        root.background = GradientDrawable().apply {
            cornerRadius = px(26).toFloat()
            setColor(bg)
            setStroke(px(1), stroke)
        }
        line.setTextColor(fg)
        closeBtn.setColorFilter(fg)
    }

    fun show(text: String) {
        if (!Settings.canDrawOverlays(context) || !context.prefs.getBoolean("float", false)) {
            clear(); return
        }
        applyTheme()
        line.text = text
        if (!attached) {
            try { wm.addView(root, params); attached = true }
            catch (_: WindowManager.BadTokenException) {}
            catch (_: SecurityException) {}
        }
    }

    fun clear() {
        if (attached) { wm.removeViewImmediate(root); attached = false }
        line.text = ""
    }
}
