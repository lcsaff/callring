package com.greatwall.callring.platform.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.text.TextUtils
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** Main-thread owner of a wrap-content window. Touches outside the card go to the dialer. */
internal class IncomingOverlayWindow(context: Context) {
    private val windowContext = if (Build.VERSION.SDK_INT >= 30) {
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        context.createDisplayContext(display).createWindowContext(LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    } else context
    private val manager = windowContext.getSystemService(WindowManager::class.java)
    private var card: CompactCard? = null
    private val layout = LayoutParams(
        WRAP_CONTENT, WRAP_CONTENT, LayoutParams.TYPE_APPLICATION_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.RIGHT; title = "Callring incoming overlay" }

    fun show(identity: String, points: Int?) {
        val existing = card
        val view = existing ?: CompactCard(windowContext)
        view.bind(identity, points)
        if (existing == null) {
            val size = availableSize()
            layout.x = dp(12)
            layout.y = size.y / 3
            view.configure = { if (card === view) position(view) }
            attachDrag(view)
            position(view)
            manager.addView(view, layout)
            card = view
        } else position(view)
    }

    fun dismiss() {
        val view = card ?: return
        card = null
        view.configure = {}
        manager.removeViewImmediate(view)
    }

    private fun dp(value: Int) = (windowContext.resources.displayMetrics.density * value).roundToInt()

    @Suppress("DEPRECATION")
    private fun availableSize(): Point {
        if (Build.VERSION.SDK_INT < 30) return Point().also { manager.defaultDisplay.getSize(it) }
        val metrics = manager.currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        return Point(metrics.bounds.width() - insets.left - insets.right,
            metrics.bounds.height() - insets.top - insets.bottom)
    }

    private fun position(view: CompactCard) {
        val size = availableSize()
        val limit = (size.x * 2 / 3).coerceAtLeast(1)
        view.measure(View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        layout.width = view.measuredWidth
        layout.x = layout.x.coerceIn(0, (size.x - layout.width).coerceAtLeast(0))
        layout.y = layout.y.coerceIn(0, (size.y - view.measuredHeight).coerceAtLeast(0))
        if (view === card) manager.updateViewLayout(view, layout)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDrag(view: CompactCard) {
        var lastX = 0f
        var lastY = 0f
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastX = event.rawX; lastY = event.rawY }
                MotionEvent.ACTION_MOVE -> {
                    layout.x -= (event.rawX - lastX).roundToInt()
                    layout.y += (event.rawY - lastY).roundToInt()
                    lastX = event.rawX
                    lastY = event.rawY
                    position(view)
                }
                else -> Unit
            }
            true
        }
    }
}

internal class CompactCard(context: Context) : LinearLayout(context) {
    var configure: () -> Unit = {}
    private fun dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()
    private fun label() = TextView(context).apply {
        setSingleLine()
        ellipsize = TextUtils.TruncateAt.END
        textSize = 14f
        setTextColor(Color.WHITE)
        includeFontPadding = false
    }
    private val identity = label()
    private val score = label()

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(7), dp(12), dp(7))
        background = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(Color.rgb(48, 43, 38))
        }
        addView(identity)
        addView(score)
    }

    fun bind(nameOrNumber: String, points: Int?) {
        identity.text = nameOrNumber
        score.text = points?.let { " · $it 分" }.orEmpty()
        score.visibility = if (points == null) View.GONE else View.VISIBLE
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        score.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        val suffixWidth = if (score.visibility == View.GONE) 0 else score.measuredWidth
        identity.maxWidth = (width - paddingLeft - paddingRight - suffixWidth).coerceAtLeast(0)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        post { configure() }
    }
}
