package com.udai.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.Executors

/**
 * Screen-control hands of the agent (FoneClaw-style):
 * YouTube first-video tap, screen text reading, scroll gestures, screenshots.
 */
class AgentAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile var instance: AgentAccessibilityService? = null
    }

    private val handler = Handler(Looper.getMainLooper())
    private var attempts = 0
    private var labelRefreshPosted = false

    private val labelRefreshRunnable = Runnable {
        labelRefreshPosted = false
        if (NumberLabels.isEnabled()) {
            try { NumberLabels.refresh(this) } catch (e: Exception) { }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Number labels mode: screen badle to chips refresh karo (debounced).
        if (NumberLabels.isEnabled() && event != null &&
            (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED)
        ) {
            if (!labelRefreshPosted) {
                labelRefreshPosted = true
                handler.postDelayed(labelRefreshRunnable, 300)
            }
        }
        if (!AgentTasks.youtubePlayPending) return
        if (System.currentTimeMillis() > AgentTasks.youtubePlayDeadline) {
            AgentTasks.youtubePlayPending = false
            return
        }
        val pkg = event?.packageName?.toString() ?: return
        if (pkg != "com.google.android.youtube") return
        attempts = 0
        handler.postDelayed({ tryTapFirstVideo() }, 1200)
    }

    private fun tryTapFirstVideo() {
        if (!AgentTasks.youtubePlayPending) return
        val root = rootInActiveWindow
        if (root == null) { retry(); return }
        val metrics = resources.displayMetrics
        val screenW = metrics.widthPixels
        val nodes = mutableListOf<AccessibilityNodeInfo>()
        collectClickable(root, nodes)

        fun bounds(n: AccessibilityNodeInfo): Rect {
            val r = Rect(); n.getBoundsInScreen(r); return r
        }
        // Prefer nodes that look like video results (long title text/description).
        val byTitle = nodes.firstOrNull { n ->
            val label = (n.contentDescription?.toString() ?: n.text?.toString() ?: "")
            val r = bounds(n)
            label.length >= 18 && r.top > metrics.heightPixels * 0.15 && r.width() > screenW * 0.5
        }
        val target = byTitle ?: nodes.firstOrNull { n ->
            val r = bounds(n)
            r.top > metrics.heightPixels * 0.18 && r.width() > screenW * 0.55 && r.height() in 120..700
        }
        if (target != null) {
            target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            AgentTasks.youtubePlayPending = false
        } else {
            retry()
        }
    }

    private fun retry() {
        attempts++
        if (attempts <= 6 && AgentTasks.youtubePlayPending) {
            handler.postDelayed({ tryTapFirstVideo() }, 1000)
        } else {
            AgentTasks.youtubePlayPending = false
        }
    }

    private fun collectClickable(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) {
        if (node.isClickable && node.isEnabled) out.add(node)
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collectClickable(it, out) }
        }
    }

    /** All readable text on the current screen (deduped, capped). */
    fun screenText(): String {
        val root = rootInActiveWindow ?: return ""
        val parts = mutableListOf<String>()
        collectText(root, parts)
        val joined = parts.distinct().joinToString("\n").trim()
        return if (joined.length > 900) joined.substring(0, 900) + "..." else joined
    }

    private fun collectText(node: AccessibilityNodeInfo, out: MutableList<String>) {
        val t = node.text?.toString()?.trim()
        if (!t.isNullOrEmpty()) out.add(t)
        else {
            val d = node.contentDescription?.toString()?.trim()
            if (!d.isNullOrEmpty()) out.add(d)
        }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collectText(it, out) }
        }
    }

    /** Scrolls the current screen via the scrollable node, else a swipe gesture. */
    fun scrollScreen(down: Boolean): Boolean {
        val root = rootInActiveWindow
        if (root != null) {
            val scrollable = findScrollable(root)
            if (scrollable != null) {
                val action = if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                if (scrollable.performAction(action)) return true
            }
        }
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels / 2f
        val yFrom = if (down) metrics.heightPixels * 0.72f else metrics.heightPixels * 0.28f
        val yTo = if (down) metrics.heightPixels * 0.28f else metrics.heightPixels * 0.72f
        val path = Path().apply { moveTo(x, yFrom); lineTo(x, yTo) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 350))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun findScrollable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { findScrollable(it)?.let { found -> return found } }
        }
        return null
    }

    /** Takes a screenshot (Android 11+) and saves it to Pictures/PhoneAgent. */
    fun takeScreenshot() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            Executors.newSingleThreadExecutor(),
            object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    try {
                        val bitmap = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                        if (bitmap != null) {
                            val values = ContentValues().apply {
                                put(MediaStore.Images.Media.DISPLAY_NAME, "agent_${System.currentTimeMillis()}.png")
                                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/PhoneAgent")
                            }
                            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                            if (uri != null) {
                                contentResolver.openOutputStream(uri)?.use { out ->
                                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                                }
                            }
                            bitmap.recycle()
                        }
                        result.hardwareBuffer.close()
                    } catch (e: Exception) { }
                }
                override fun onFailure(errorCode: Int) {}
            }
        )
    }

    // ---------- Generic agent primitives (v1.3.0: multi-step task engine) ----------

    /** Current window root for the action-list / labels layers (v2.0). */
    fun activeRoot(): AccessibilityNodeInfo? =
        try { rootInActiveWindow } catch (e: Exception) { null }

    fun currentPackage(): String =
        try { rootInActiveWindow?.packageName?.toString() ?: "" } catch (e: Exception) { "" }

    fun pressBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun pressHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    /**
     * Screen par dikhne wale kisi text ko tap karta hai (text ya contentDescription match).
     * Clickable khud na ho to uske clickable parent ko tap karta hai.
     */
    fun tapByText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val needle = text.trim().lowercase()
        if (needle.isEmpty()) return false
        val matches = mutableListOf<AccessibilityNodeInfo>()
        collectByText(root, needle, matches)
        for (node in matches) {
            var n: AccessibilityNodeInfo? = node
            var hops = 0
            while (n != null && hops < 6) {
                if (n.isClickable && n.isEnabled) {
                    if (n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                }
                n = n.parent
                hops++
            }
            if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        }
        return false
    }

    private fun collectByText(node: AccessibilityNodeInfo, needle: String, out: MutableList<AccessibilityNodeInfo>) {
        val label = (node.text?.toString() ?: node.contentDescription?.toString() ?: "")
        if (label.lowercase().contains(needle)) out.add(node)
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collectByText(it, needle, out) }
        }
    }

    /** Results list mein pehla video result tap karta hai (title-heuristic). */
    fun tapFirstVideoResult(): Boolean {
        val root = rootInActiveWindow ?: return false
        val metrics = resources.displayMetrics
        val screenW = metrics.widthPixels
        val nodes = mutableListOf<AccessibilityNodeInfo>()
        collectClickable(root, nodes)
        fun bounds(n: AccessibilityNodeInfo): Rect {
            val r = Rect(); n.getBoundsInScreen(r); return r
        }
        val byTitle = nodes.firstOrNull { n ->
            val label = (n.contentDescription?.toString() ?: n.text?.toString() ?: "")
            val r = bounds(n)
            label.length >= 18 && r.top > metrics.heightPixels * 0.12 && r.width() > screenW * 0.5
        }
        val target = byTitle ?: nodes.firstOrNull { n ->
            val r = bounds(n)
            r.top > metrics.heightPixels * 0.15 && r.width() > screenW * 0.55 && r.height() in 120..700
        }
        return target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    /**
     * Focused editable field mein text likhta hai; focus na ho to pehle editable
     * field ko focus karke likhta hai. (Comment box, search box, form fields.)
     */
    fun typeText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        var target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (target == null || !target.isEditable) {
            val editables = mutableListOf<AccessibilityNodeInfo>()
            collectEditable(root, editables)
            target = editables.firstOrNull { it.isVisibleToUser } ?: editables.firstOrNull()
        }
        if (target == null) return false
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val args = android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun collectEditable(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) {
        if (node.isEditable && node.isEnabled) out.add(node)
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collectEditable(it, out) }
        }
    }
}
