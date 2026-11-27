package com.udai.agent

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Screen-control hands of the agent. Used for scripted flows that plain
 * intents cannot do — v1: after a YouTube search opens, tap the first video.
 */
class AgentAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile var instance: AgentAccessibilityService? = null
    }

    private val handler = Handler(Looper.getMainLooper())
    private var attempts = 0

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
        if (root == null) {
            retry()
            return
        }
        val metrics = resources.displayMetrics
        val screenW = metrics.widthPixels
        val candidates = mutableListOf<AccessibilityNodeInfo>()
        collectClickable(root, candidates)
        val target = candidates.firstOrNull { node ->
            val r = Rect(); node.getBoundsInScreen(r)
            r.top > (metrics.heightPixels * 0.18) &&
                r.width() > screenW * 0.55 &&
                r.height() in 120..700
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
}
