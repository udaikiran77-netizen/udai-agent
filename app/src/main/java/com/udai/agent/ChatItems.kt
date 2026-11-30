package com.udai.agent

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Status of one tool call inside a run (FoneClaw status vocabulary). */
enum class ToolStatus {
    RUNNING, DONE, FAILED, APPROVAL_NEEDED, APPROVED, REJECTED, CANCELLED, UNKNOWN
}

object ChatIds {
    private var n = 0L
    fun next(): Long = ++n
}

/** One tool invocation inside an ExecutionProcess block. Compose-observable. */
class ToolCallState(
    val toolKey: String,
    title: String,
    detail: String = "",
    status: ToolStatus = ToolStatus.RUNNING
) {
    var title by mutableStateOf(title)
    var detail by mutableStateOf(detail)
    var status by mutableStateOf(status)
}

/**
 * Chat timeline model (v2.0) — replies are structured RUNS, not plain bubbles:
 * user text, assistant text, execution blocks (thinking + tool cards),
 * error cards, and workflow-save prompts.
 */
sealed interface ChatItem {
    val id: Long

    data class UserText(
        override val id: Long,
        val text: String
    ) : ChatItem

    data class AssistantText(
        override val id: Long,
        val text: String,
        val actionLabel: String? = null
    ) : ChatItem

    data class ErrorCard(
        override val id: Long,
        val title: String,
        val detail: String
    ) : ChatItem

    /** "Execution process" block: collapsible Thinking + live tool cards. */
    class RunBlock(
        override val id: Long,
        val heading: String,
        thinking: String = ""
    ) : ChatItem {
        var thinking by mutableStateOf(thinking)
        var overall by mutableStateOf(ToolStatus.RUNNING)
        val tools = mutableStateListOf<ToolCallState>()

        fun startTool(key: String, title: String, detail: String = ""): ToolCallState {
            val existing = tools.firstOrNull { it.toolKey == key }
            if (existing != null) {
                existing.title = title
                if (detail.isNotBlank()) existing.detail = detail
                existing.status = ToolStatus.RUNNING
                return existing
            }
            val t = ToolCallState(key, title, detail, ToolStatus.RUNNING)
            tools += t
            return t
        }

        fun tool(key: String): ToolCallState? = tools.firstOrNull { it.toolKey == key }

        fun finishTool(key: String, ok: Boolean, detail: String = "") {
            val t = tool(key) ?: return
            if (t.status == ToolStatus.APPROVED || t.status == ToolStatus.REJECTED) {
                // approval outcome already recorded; completion updates detail only
                if (detail.isNotBlank()) t.detail = detail
                if (ok && t.status == ToolStatus.APPROVED) t.status = ToolStatus.DONE
                return
            }
            t.status = if (ok) ToolStatus.DONE else ToolStatus.FAILED
            if (detail.isNotBlank()) t.detail = detail
        }
    }

    /** Successful run ke baad: "Ye kaam workflow ki tarah save karun?" */
    class WorkflowSavePrompt(
        override val id: Long,
        val trigger: String,
        val steps: List<AgentStep>
    ) : ChatItem {
        var decided by mutableStateOf(false)
        var saved by mutableStateOf(false)
    }
}

/** StepExecutor -> UI reporter bridge (set by MainActivity during a run). */
interface StepReporter {
    fun onStepStart(index: Int, step: AgentStep, title: String)
    fun onStepApprovalNeeded(index: Int, step: AgentStep)
    fun onStepApprovalResult(index: Int, step: AgentStep, approved: Boolean)
    fun onStepEnd(index: Int, step: AgentStep, ok: Boolean)
}
