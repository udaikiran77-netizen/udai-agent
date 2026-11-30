package com.udai.agent

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.view.View
import android.view.WindowManager
import android.accessibilityservice.AccessibilityService

/**
 * Numbered labels mode (Voice Access signature feature, v2.0).
 *
 * When ON, every tappable element on the current screen gets a number chip
 * drawn over it in an accessibility-overlay window. "tap 5" / "5 dabao"
 * clicks the mapped element. Assignment follows Voice Access's tricks:
 *  - a number already printed on the element (dial-pad "5", badge "3") is
 *    RESERVED for that element;
 *  - numbers stay STABLE across relabels while the screen doesn't change
 *    (same bounds+label keeps its old number);
 *  - remaining elements are numbered in traversal (reading) order.
 */
object NumberLabels {

    @Volatile
    var enabled: Boolean = false
        private set

    private var wm: WindowManager? = null
    private var view: LabelOverlayView? = null
    private var hostService: AccessibilityService? = null

    /** number -> action, current assignment (snapshot order). */
    @Volatile
    var assignments: Map<Int, UiAction> = emptyMap()
        private set

    private var lastKeyToNumber: Map<String, Int> = emptyMap()

    private fun keyOf(a: UiAction): String =
        "${a.bounds.left},${a.bounds.top},${a.bounds.right},${a.bounds.bottom}|${a.label}|${a.kind}"

    fun setEnabled(svc: AgentAccessibilityService, on: Boolean) {
        if (on) {
            enabled = true
            hostService = svc
            attach(svc)
            refresh(svc)
            AgentLog.step("Number labels ON — screen par numbers dikh rahe hain")
        } else {
            enabled = false
            detach()
            assignments = emptyMap()
            lastKeyToNumber = emptyMap()
            AgentLog.step("Number labels OFF")
        }
    }

    fun isEnabled(): Boolean = enabled

    private fun attach(svc: AccessibilityService) {
        if (view != null) return
        try {
            wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val v = LabelOverlayView(svc)
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            wm?.addView(v, params)
            view = v
        } catch (e: Exception) {
            view = null
        }
    }

    private fun detach() {
        try { view?.let { wm?.removeView(it) } } catch (e: Exception) { }
        view = null
        wm = null
        hostService = null
    }

    /** Rebuilds the assignment from the current screen and redraws the chips. */
    fun refresh(svc: AgentAccessibilityService) {
        if (!enabled) return
        if (hostService == null) hostService = svc
        val actions = ScreenActions.refresh(svc)
        val used = mutableSetOf<Int>()
        val result = mutableMapOf<Int, UiAction>()

        // 1) Printed numbers are reserved for their own element.
        for (a in actions) {
            val p = a.printedNumber
            if (p != null && p >= 1 && p !in used) {
                result[p] = a
                used += p
            }
        }
        // 2) Stability: same element keeps its previous number.
        for (a in actions) {
            if (result.containsValue(a)) continue
            val prev = lastKeyToNumber[keyOf(a)]
            if (prev != null && prev !in used) {
                result[prev] = a
                used += prev
            }
        }
        // 3) Everyone else: smallest free numbers in traversal order.
        var next = 1
        for (a in actions) {
            if (result.containsValue(a)) continue
            while (next in used) next++
            result[next] = a
            used += next
        }

        assignments = result
        lastKeyToNumber = result.entries.associate { (n, a) -> keyOf(a) to n }
        view?.post { view?.invalidate() }
    }

    fun tapNumber(svc: AgentAccessibilityService, number: Int): Boolean {
        val action = assignments[number] ?: run {
            refresh(svc)
            assignments[number]
        } ?: return false
        return ScreenActions.execute(svc, action)
    }

    fun currentAssignments(): Map<Int, UiAction> = assignments
}

/** Full-screen transparent view that draws the number chips. */
class LabelOverlayView(context: Context) : View(context) {

    private val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(235, 1, 95, 170) // FoneClaw brand blue
        style = Paint.Style.FILL
    }
    private val chipBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 34f
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val items = NumberLabels.currentAssignments()
        if (items.isEmpty()) return
        val fm = textPaint.fontMetrics
        for ((num, action) in items) {
            val b = action.bounds
            val label = num.toString()
            val tw = textPaint.measureText(label)
            val chipW = tw + 22f
            val chipH = 44f
            // Chip at the element's top-left, clamped inside the screen.
            var x = b.left.toFloat().coerceIn(0f, (width - chipW).coerceAtLeast(0f))
            var y = (b.top - 6).toFloat().coerceIn(0f, (height - chipH).coerceAtLeast(0f))
            if (b.width() > chipW && b.height() > chipH) {
                x = b.left + 4f
                y = b.top + 4f
            }
            val rect = RectF(x, y, x + chipW, y + chipH)
            canvas.drawRoundRect(rect, 12f, 12f, chipPaint)
            canvas.drawRoundRect(rect, 12f, 12f, chipBorder)
            val baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(label, rect.centerX(), baseline, textPaint)
        }
    }
}
