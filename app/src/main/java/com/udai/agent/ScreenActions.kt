package com.udai.agent

import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Screen -> typed action list (Voice Access mechanic, v2.0).
 *
 * The current screen is converted into a numbered list of actions that
 * ACTUALLY exist right now (click / long-click / toggle / set-text / scroll).
 * Gemini is given this list as its tool surface for the screen and may only
 * pick an id from it; the pick is validated against the snapshot before it
 * runs. Node handles are child-index paths from the root, re-resolved on a
 * fresh tree at execution time (no stale node references are kept).
 */
data class UiAction(
    val id: Int,
    val kind: String, // click | long_click | toggle | set_text | scroll_forward | scroll_backward | custom
    val label: String,
    val path: List<Int>,
    val bounds: Rect,
    val printedNumber: Int? = null,
    val customActionId: Int = -1
)

object ScreenActions {

    private const val MAX_ACTIONS = 60

    @Volatile
    var snapshot: List<UiAction> = emptyList()
        private set

    @Volatile
    var snapshotPackage: String = ""
        private set

    fun refresh(svc: AgentAccessibilityService): List<UiAction> {
        val root = svc.activeRoot()
        if (root == null) {
            snapshot = emptyList()
            snapshotPackage = ""
            return snapshot
        }
        val raw = mutableListOf<UiAction>()
        walk(root, emptyList(), raw)
        snapshot = raw.take(MAX_ACTIONS).mapIndexed { i, a -> a.copy(id = i + 1) }
        snapshotPackage = try { root.packageName?.toString() ?: "" } catch (e: Exception) { "" }
        return snapshot
    }

    private fun walk(node: AccessibilityNodeInfo, path: List<Int>, out: MutableList<UiAction>) {
        if (out.size >= MAX_ACTIONS) return
        try {
            if (node.isVisibleToUser && node.isEnabled) {
                out.addAll(classify(node, path))
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                walk(child, path + i, out)
            }
        } catch (e: Exception) { /* tree changed mid-walk — partial list is fine */ }
    }

    private fun classify(node: AccessibilityNodeInfo, path: List<Int>): List<UiAction> {
        val bounds = Rect()
        try { node.getBoundsInScreen(bounds) } catch (e: Exception) { return emptyList() }
        if (bounds.width() <= 0 || bounds.height() <= 0) return emptyList()
        val label = labelOf(node)
        val printed = label.takeIf { it.matches(Regex("^\\d{1,2}$")) }?.toIntOrNull()
        fun mk(kind: String, lbl: String, customId: Int = -1) =
            UiAction(0, kind, lbl, path, Rect(bounds), printed, customId)
        return when {
            node.isEditable ->
                listOf(mk("set_text", label.ifBlank { "Text field" }))
            node.isCheckable ->
                listOf(mk("toggle", label.ifBlank { "Switch" }))
            node.isClickable ->
                listOf(mk("click", label.ifBlank { "Button" }))
            node.isLongClickable ->
                listOf(mk("long_click", label.ifBlank { "Item" }))
            node.isScrollable -> {
                val list = mutableListOf(mk("scroll_forward", label.ifBlank { "List" }))
                if (node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD }) {
                    list += mk("scroll_backward", label.ifBlank { "List" })
                }
                list
            }
            else -> {
                val custom = node.actionList.firstOrNull {
                    it.id != AccessibilityNodeInfo.ACTION_CLICK &&
                        it.id != AccessibilityNodeInfo.ACTION_SELECT
                }
                if (custom != null) {
                    listOf(mk("custom",
                        (custom.label?.toString()?.ifBlank { label } ?: label).ifBlank { "Action" },
                        custom.id))
                } else emptyList()
            }
        }
    }

    private fun labelOf(node: AccessibilityNodeInfo): String {
        val t = node.text?.toString()?.trim()
        if (!t.isNullOrEmpty()) return t.take(60)
        val d = node.contentDescription?.toString()?.trim()
        if (!d.isNullOrEmpty()) return d.take(60)
        val h = try { node.hintText?.toString()?.trim() } catch (e: Exception) { null }
        if (!h.isNullOrEmpty()) return h.take(60)
        val vid = node.viewIdResourceName
        if (!vid.isNullOrEmpty()) return vid.substringAfterLast('/').replace('_', ' ')
        val cls = node.className?.toString()?.substringAfterLast('.') ?: ""
        return cls
    }

    /** Compact list for the Gemini prompt: `7. [click] "Send"` */
    fun formatForPrompt(actions: List<UiAction>): String {
        if (actions.isEmpty()) return "(screen par koi tappable item nahi mila)"
        return actions.mapIndexed { i, a ->
            "${i + 1}. [${a.kind}] \"${a.label}\""
        }.joinToString("\n")
    }

    fun actionById(id: Int): UiAction? = snapshot.getOrNull(id - 1)

    /** Re-resolves the node on a fresh tree and performs the action. */
    fun execute(svc: AgentAccessibilityService, action: UiAction, text: String = ""): Boolean {
        val root = svc.activeRoot() ?: return false
        var node: AccessibilityNodeInfo? = root
        for (idx in action.path) {
            node = node?.getChild(idx) ?: return false
        }
        val target = node ?: return false
        return try {
            when (action.kind) {
                "click", "toggle" -> {
                    if (target.isClickable) {
                        target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    } else {
                        var n: AccessibilityNodeInfo? = target.parent
                        var hops = 0
                        var done = false
                        while (n != null && hops < 5 && !done) {
                            if (n.isClickable && n.isEnabled) {
                                done = n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                            }
                            n = n.parent; hops++
                        }
                        done
                    }
                }
                "long_click" -> target.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
                "set_text" -> {
                    target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
                    }
                    target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                }
                "scroll_forward" -> target.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                "scroll_backward" -> target.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                "custom" -> if (action.customActionId >= 0) target.performAction(action.customActionId) else false
                else -> false
            }
        } catch (e: Exception) {
            false
        }
    }
}
