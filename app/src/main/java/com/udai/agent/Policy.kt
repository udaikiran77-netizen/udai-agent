package com.udai.agent

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CompletableDeferred

/**
 * Risk-graded approval policy (FoneClaw mechanic, v2.0).
 *
 * Every executable action carries a risk level:
 *   AUTO             - read-only info, no private data (time, battery, scroll)
 *   READ             - reads private/screen data (read_screen, screenshot)
 *   DEVICE_CONTROL   - changes device state or drives the UI (open app, tap, type)
 *   EXTERNAL_EFFECT  - leaves the device / visible to others (dial, WhatsApp, post)
 *   DESTRUCTIVE      - deletes data
 *
 * Whether a level actually stops for approval depends on WHERE the action came
 * from (origin) and the user's approval mode (Preferences):
 *   - LOCAL  = the user typed/spoke this exact command -> their words are the
 *              approval; never gated in "policy" mode.
 *   - BRAIN  = Gemini picked the action -> gated from DEVICE_CONTROL up.
 *   - PLAN   = a Gemini multi-step plan -> gated from DEVICE_CONTROL up.
 *   - REPLAY = a saved workflow replaying -> gated from EXTERNAL_EFFECT up
 *              (the user recorded it AND asked for it again).
 *   - SCRIPTED = built-in scripted flow (YouTube comment) -> its external
 *              effect (the Post tap) is gated.
 * Modes: "policy" (above), "strict" (gate from READ up, incl. local external),
 *        "auto" (only DESTRUCTIVE is gated), "deny" (gated actions are refused).
 */
enum class RiskLevel { AUTO, READ, DEVICE_CONTROL, EXTERNAL_EFFECT, DESTRUCTIVE }

enum class ActionOrigin { LOCAL, BRAIN, PLAN, REPLAY, SCRIPTED }

enum class GateDecision { ALLOW, ASK, DENY }

data class ApprovalRequest(
    val id: Long,
    val title: String,
    val level: RiskLevel,
    val fields: List<Pair<String, String>>,
    val deferred: CompletableDeferred<Boolean> = CompletableDeferred()
)

/** Bridge between executors (coroutines) and the approval UI (chat card + bubble panel). */
object ApprovalGate {
    val pending = mutableStateOf<ApprovalRequest?>(null)
    private var nextId = 1L

    suspend fun request(title: String, level: RiskLevel, fields: List<Pair<String, String>>): Boolean {
        // Ek samay par ek hi approval — purana pending ho to use reject maano.
        pending.value?.let { if (!it.deferred.isCompleted) it.deferred.complete(false) }
        val req = ApprovalRequest(nextId++, title, level, fields)
        pending.value = req
        AgentLog.step("⏸ Approval chahiye: $title")
        val ok = req.deferred.await()
        if (pending.value === req) pending.value = null
        AgentLog.step(if (ok) "✓ Approved: $title" else "✗ Rejected: $title")
        return ok
    }

    fun resolve(approved: Boolean) {
        val req = pending.value ?: return
        pending.value = null
        if (!req.deferred.isCompleted) req.deferred.complete(approved)
    }

    fun hasPending(): Boolean = pending.value != null
}

object Policy {

    fun levelOfStep(step: AgentStep): RiskLevel = when (step.action) {
        "wait", "scroll", "back" -> RiskLevel.AUTO
        "open_app", "youtube_search", "tap_first_video", "tap_text", "type", "open_url" ->
            RiskLevel.DEVICE_CONTROL
        "youtube_comment" -> RiskLevel.EXTERNAL_EFFECT
        else -> RiskLevel.DEVICE_CONTROL
    }

    fun levelOfBrainAction(action: String): RiskLevel = when (action) {
        "time", "date", "battery", "answer", "web_search" -> RiskLevel.AUTO
        "read_screen", "screenshot" -> RiskLevel.READ
        "scroll_down", "scroll_up" -> RiskLevel.AUTO
        "dial", "whatsapp_chat" -> RiskLevel.EXTERNAL_EFFECT
        else -> RiskLevel.DEVICE_CONTROL // open_app, youtube_search, alarm, timer, torch, volume, tap_*, type_text...
    }

    fun levelOfUiAction(kind: String): RiskLevel = when (kind) {
        "scroll_forward", "scroll_backward" -> RiskLevel.AUTO
        else -> RiskLevel.DEVICE_CONTROL
    }

    /** Human title + label->value fields for the ApprovalCard, for a plan step. */
    fun describeStep(step: AgentStep): Pair<String, List<Pair<String, String>>> {
        val fields = mutableListOf<Pair<String, String>>()
        val title = when (step.action) {
            "open_app" -> { fields += "App" to step.app; "Open ${step.app}" }
            "youtube_search" -> { fields += "Search" to step.query; "YouTube par search karein?" }
            "tap_first_video" -> "Pehla video kholein?"
            "tap_text" -> { fields += "Label" to step.text; "'${step.text}' par tap karein?" }
            "type" -> { fields += "Text" to step.text; "Ye text likhein?" }
            "open_url" -> { fields += "Website" to step.text; "Website kholein?" }
            "youtube_comment" -> {
                fields += "Search" to step.query
                fields += "Comment" to step.text
                "YouTube par comment post karein?"
            }
            else -> step.action
        }
        fields += "Risk" to levelOfStep(step).name.lowercase().replace('_', ' ')
        return title to fields
    }

    fun describeBrainAction(action: String, param: String): Pair<String, List<Pair<String, String>>> {
        val title = when (action) {
            "open_app" -> "Open $param"
            "dial" -> "$param ko call (dialer) kholein?"
            "whatsapp_chat" -> "$param ki WhatsApp chat kholein?"
            "youtube_search" -> "YouTube par '$param' search karein?"
            "alarm" -> "Alarm lagayein?"
            "timer" -> "Timer lagayein?"
            "tap_text" -> "'$param' par tap karein?"
            "type_text" -> "Ye text likhein?"
            "tap_number" -> "Number $param dabayein?"
            else -> action
        }
        val fields = mutableListOf<Pair<String, String>>()
        if (param.isNotBlank()) fields += "Detail" to param
        fields += "Risk" to levelOfBrainAction(action).name.lowercase().replace('_', ' ')
        return title to fields
    }

    fun decide(level: RiskLevel, origin: ActionOrigin, mode: String): GateDecision {
        if (level == RiskLevel.AUTO) return GateDecision.ALLOW
        return when (mode) {
            "auto" -> if (level == RiskLevel.DESTRUCTIVE) GateDecision.ASK else GateDecision.ALLOW
            "deny" -> {
                val gated = when (origin) {
                    ActionOrigin.LOCAL -> level >= RiskLevel.EXTERNAL_EFFECT
                    ActionOrigin.REPLAY -> level >= RiskLevel.EXTERNAL_EFFECT
                    else -> level >= RiskLevel.DEVICE_CONTROL
                }
                if (gated) GateDecision.DENY else GateDecision.ALLOW
            }
            "strict" -> {
                val gated = when (origin) {
                    ActionOrigin.LOCAL -> level >= RiskLevel.EXTERNAL_EFFECT
                    else -> level >= RiskLevel.READ
                }
                if (gated) GateDecision.ASK else GateDecision.ALLOW
            }
            else -> { // "policy" (default)
                val gated = when (origin) {
                    ActionOrigin.LOCAL -> false
                    ActionOrigin.REPLAY -> level >= RiskLevel.EXTERNAL_EFFECT
                    else -> level >= RiskLevel.DEVICE_CONTROL
                }
                if (gated) GateDecision.ASK else GateDecision.ALLOW
            }
        }
    }

    /** Central gate: returns true if the action may run. Suspends while the user decides. */
    suspend fun gate(
        ctx: Context,
        title: String,
        level: RiskLevel,
        origin: ActionOrigin,
        fields: List<Pair<String, String>>
    ): Boolean {
        val mode = Prefs.approvalMode(ctx)
        return when (decide(level, origin, mode)) {
            GateDecision.ALLOW -> true
            GateDecision.DENY -> {
                AgentLog.fail("Policy ne roka: $title")
                false
            }
            GateDecision.ASK -> ApprovalGate.request(title, level, fields)
        }
    }
}
