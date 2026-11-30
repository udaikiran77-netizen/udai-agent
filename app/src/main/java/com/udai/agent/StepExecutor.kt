package com.udai.agent

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import kotlinx.coroutines.delay
import java.util.Locale

/** Ek plan step. action: open_app / youtube_search / tap_text / tap_first_video / type / scroll / back / wait / open_url */
data class AgentStep(
    val action: String,
    val app: String = "",
    val query: String = "",
    val text: String = ""
)

/**
 * Multi-step task engine (v1.3.0) — agent sirf ek action nahi, poori chain chalata hai:
 * app kholo → search → pehla result → scroll → type → tap.
 * Har step AgentLog mein live likha jata hai aur floating bubble par dikhta hai.
 */
object StepExecutor {

    @Volatile var stopRequested = false

    /** UI reporter (chat ExecutionProcess block) — MainActivity set karta hai. */
    @Volatile var reporter: StepReporter? = null

    /** Aakhri successful run ke steps — workflow save ke liye. */
    @Volatile var lastRunSteps: List<AgentStep> = emptyList()
        private set

    private fun svc(): AgentAccessibilityService? = AgentAccessibilityService.instance

    suspend fun runSteps(
        ctx: Context,
        steps: List<AgentStep>,
        origin: ActionOrigin = ActionOrigin.PLAN
    ): Boolean {
        stopRequested = false
        val executed = mutableListOf<AgentStep>()
        for ((index, step) in steps.withIndex()) {
            if (stopRequested) {
                AgentLog.fail("Task roka gaya")
                return false
            }
            // Approval gate (FoneClaw policy) — AUTO steps seedha chalte hain.
            val level = Policy.levelOfStep(step)
            reporter?.onStepStart(index, step, describe(step))
            if (level != RiskLevel.AUTO) {
                val (title, fields) = Policy.describeStep(step)
                val decision = Policy.decide(level, origin, Prefs.approvalMode(ctx))
                if (decision == GateDecision.ASK) reporter?.onStepApprovalNeeded(index, step)
                val allowed = Policy.gate(ctx, title, level, origin, fields)
                if (decision == GateDecision.ASK) reporter?.onStepApprovalResult(index, step, allowed)
                if (!allowed) {
                    reporter?.onStepEnd(index, step, false)
                    AgentLog.fail("Approval nahi mila — step roka: ${describe(step)}")
                    return false
                }
            }
            val ok = runOne(ctx, step)
            reporter?.onStepEnd(index, step, ok)
            if (!ok) {
                AgentLog.fail("Step fail: ${describe(step)} — aage nahi badh raha")
                return false
            }
            executed += step
            delay(900)
        }
        lastRunSteps = executed
        return true
    }

    private fun describe(s: AgentStep): String = when (s.action) {
        "open_app" -> "${s.app} khol raha hoon"
        "youtube_search" -> "YouTube par '${s.query}' search kar raha hoon"
        "tap_text" -> "'${s.text}' par tap kar raha hoon"
        "tap_first_video" -> "Pehla video khol raha hoon"
        "type" -> "Likh raha hoon: ${s.text}"
        "scroll" -> "Scroll kar raha hoon"
        "back" -> "Peeche ja raha hoon"
        "wait" -> "Ruk raha hoon"
        "open_url" -> "${s.text} khol raha hoon"
        "youtube_comment" -> "YouTube par '${s.query}' ke pehle video par comment kar raha hoon"
        else -> s.action
    }

    private suspend fun runOne(ctx: Context, step: AgentStep): Boolean {
        AgentLog.step(describe(step))
        return when (step.action) {
            "open_app" -> {
                val r = openAppByName(ctx, step.app)
                delay(2200)
                r
            }
            "youtube_search" -> {
                openYoutubeResults(ctx, step.query)
                delay(3500)
                svc()?.currentPackage() == "com.google.android.youtube" || true
            }
            "tap_first_video" -> {
                var ok = false
                repeat(8) {
                    if (!ok) {
                        ok = svc()?.tapFirstVideoResult() == true
                        if (!ok) delay(1100)
                    }
                }
                if (ok) delay(3000)
                ok
            }
            "tap_text" -> {
                var ok = false
                repeat(5) {
                    if (!ok) {
                        ok = svc()?.tapByText(step.text) == true
                        if (!ok) delay(1000)
                    }
                }
                ok
            }
            "type" -> {
                delay(600)
                svc()?.typeText(step.text) == true
            }
            "scroll" -> {
                val ok = svc()?.scrollScreen(true) == true
                delay(1200)
                ok
            }
            "back" -> {
                svc()?.pressBack() == true
            }
            "wait" -> {
                delay(step.text.toLongOrNull()?.times(1000) ?: 2000)
                true
            }
            "open_url" -> {
                val url = if (step.text.startsWith("http")) step.text else "https://" + step.text
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    ctx.startActivity(intent)
                    delay(3000)
                    true
                } catch (e: Exception) {
                    false
                }
            }
            "youtube_comment" -> {
                val result = youtubeCommentFlow(ctx, step.query, step.text)
                !result.contains("nahi")
            }
            else -> false
        }
    }

    fun openAppByName(ctx: Context, name: String): Boolean {
        val pm = ctx.packageManager
        val known = mapOf(
            "youtube" to "com.google.android.youtube",
            "whatsapp" to "com.whatsapp",
            "chrome" to "com.android.chrome",
            "instagram" to "com.instagram.android",
            "facebook" to "com.facebook.katana"
        )
        known[name.lowercase(Locale.ROOT)]?.let { pkg ->
            pm.getLaunchIntentForPackage(pkg)?.let {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(it)
                return true
            }
        }
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(main, PackageManager.MATCH_ALL)
        for (ri in apps) {
            val label = ri.loadLabel(pm).toString().lowercase(Locale.ROOT)
            if (label.contains(name.lowercase(Locale.ROOT))) {
                val intent = pm.getLaunchIntentForPackage(ri.activityInfo.packageName) ?: continue
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(intent)
                return true
            }
        }
        return false
    }

    fun openYoutubeResults(ctx: Context, query: String) {
        val url = "https://www.youtube.com/results?search_query=" + Uri.encode(query)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            setPackage("com.google.android.youtube")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            ctx.startActivity(intent)
        } catch (e: Exception) {
            val web = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(web)
        }
    }

    /**
     * Scripted YouTube comment flow (bina API key ke bhi chalta hai):
     * search → pehla video → comments → comment likho → (3s ruk kar) post.
     * Return: final status message (Hindi).
     */
    suspend fun youtubeCommentFlow(ctx: Context, query: String, comment: String): String {
        if (svc() == null) {
            return "Screen Control (Accessibility) ON nahi hai — App Preferences se ON karo, phir comment wala kaam chalega."
        }
        stopRequested = false
        AgentLog.start("YouTube comment: '$query' ke pehle video par")

        AgentLog.step("YouTube par '$query' search kar raha hoon")
        openYoutubeResults(ctx, query)
        delay(3800)
        if (stopRequested) return stoppedMsg()

        AgentLog.step("Pehla video khol raha hoon")
        var opened = false
        repeat(8) {
            if (!opened && !stopRequested) {
                opened = svc()?.tapFirstVideoResult() == true
                if (!opened) delay(1100)
            }
        }
        if (!opened) {
            AgentLog.fail("Pehla video nahi khula")
            return "Pehla video nahi khul paya — YouTube results screen par video tap nahi hua. Dobara try karo."
        }
        AgentLog.ok("Video khul gaya")
        delay(3200)
        if (stopRequested) return stoppedMsg()

        AgentLog.step("Comments tak scroll kar raha hoon")
        var boxFound = false
        repeat(4) {
            if (!boxFound && !stopRequested) {
                svc()?.scrollScreen(true)
                delay(1500)
                boxFound = svc()?.tapByText("Add a comment") == true
            }
        }
        if (!boxFound) {
            AgentLog.fail("Comment box nahi mila")
            return "Comment box nahi mila — is video par comments band ho sakte hain, ya YouTube ka layout alag hai."
        }
        AgentLog.ok("Comment box khul gaya")
        delay(1600)
        if (stopRequested) return stoppedMsg()

        AgentLog.step("Comment likh raha hoon: $comment")
        val typed = svc()?.typeText(comment) == true
        if (!typed) {
            AgentLog.fail("Comment type nahi hua")
            return "Comment box mein text nahi likh paya."
        }
        AgentLog.ok("Comment likh diya — post karne se pehle 3 second ruka hoon (rokna ho to bubble se stop karo)")
        delay(3000)
        if (stopRequested) return stoppedMsg()

        // Approval gate: comment POST karna ek external effect hai (SCRIPTED origin).
        val (gateTitle, gateFields) = Policy.describeStep(
            AgentStep(action = "youtube_comment", query = query, text = comment)
        )
        val postAllowed = Policy.gate(
            ctx, gateTitle, RiskLevel.EXTERNAL_EFFECT, ActionOrigin.SCRIPTED, gateFields
        )
        if (!postAllowed) {
            AgentLog.fail("Post ka approval nahi mila")
            return "Comment likh diya hai lekin post NAHI kiya — approval nahi mila. Comment screen par taiyaar hai, chaaho to khud Post daba do."
        }

        AgentLog.step("Post kar raha hoon")
        var posted = svc()?.tapByText("Post") == true
        if (!posted) posted = svc()?.tapByText("Comment") == true
        delay(1800)
        return if (posted) {
            AgentLog.done("Comment post ho gaya ✓")
            "'$query' ke pehle video par comment post kar diya: \"$comment\" ✓"
        } else {
            AgentLog.fail("Post button nahi mila")
            "Comment likh diya hai lekin Post button nahi mila — screen par comment taiyaar hai, chaaho to khud Post daba do."
        }
    }

    private fun stoppedMsg(): String {
        AgentLog.done("Task roka gaya")
        return "Task rok diya gaya."
    }
}
