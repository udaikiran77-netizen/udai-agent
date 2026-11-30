package com.udai.agent

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** Ek saved workflow — ek successful multi-step run ka recorded step sequence. */
data class Workflow(
    val name: String,
    val trigger: String,
    val steps: List<AgentStep>,
    val createdAt: Long
)

/**
 * Workflow replay (FoneClaw mechanic, v2.0).
 *
 * Jab koi multi-step kaam successfully poora hota hai, user ke confirm karne
 * par uske steps yahan save ho jate hain (filesDir/workflows.json). Agli baar
 * milta-julta command aaye to WorkflowAgent-style phrase-similarity match se
 * wahi steps BINA LLM call ke replay ho jate hain. Match na mile to normal
 * brain flow chalta hai.
 */
object WorkflowStore {

    private const val FILE_NAME = "workflows.json"
    private const val MATCH_THRESHOLD = 0.55

    private val fillers = setOf(
        "karo", "kar", "do", "please", "zara", "ek", "the", "a", "an", "ko", "ka", "ki",
        "mein", "par", "pe", "se", "aur", "bhi", "wala", "wali", "mera", "mere", "tum",
        "aap", "hai", "ho", "karke", "kholkar", "phir", "uske", "baad"
    )

    private fun file(ctx: Context): File = File(ctx.filesDir, FILE_NAME)

    fun load(ctx: Context): List<Workflow> {
        val f = file(ctx)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            val out = mutableListOf<Workflow>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val stepsArr = o.optJSONArray("steps") ?: JSONArray()
                val steps = mutableListOf<AgentStep>()
                for (j in 0 until stepsArr.length()) {
                    val s = stepsArr.getJSONObject(j)
                    steps += AgentStep(
                        action = s.optString("action"),
                        app = s.optString("app"),
                        query = s.optString("query"),
                        text = s.optString("text")
                    )
                }
                out += Workflow(
                    name = o.optString("name"),
                    trigger = o.optString("trigger"),
                    steps = steps,
                    createdAt = o.optLong("createdAt", 0L)
                )
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun persist(ctx: Context, list: List<Workflow>) {
        try {
            val arr = JSONArray()
            for (w in list) {
                val stepsArr = JSONArray()
                for (s in w.steps) {
                    stepsArr.put(
                        JSONObject()
                            .put("action", s.action)
                            .put("app", s.app)
                            .put("query", s.query)
                            .put("text", s.text)
                    )
                }
                arr.put(
                    JSONObject()
                        .put("name", w.name)
                        .put("trigger", w.trigger)
                        .put("steps", stepsArr)
                        .put("createdAt", w.createdAt)
                )
            }
            file(ctx).writeText(arr.toString())
        } catch (e: Exception) { /* storage fail — replay bas nahi chalega */ }
    }

    /** Same trigger wala purana workflow replace ho jata hai. */
    fun save(ctx: Context, workflow: Workflow) {
        val list = load(ctx).filterNot {
            normalize(it.trigger) == normalize(workflow.trigger)
        } + workflow
        persist(ctx, list)
    }

    fun delete(ctx: Context, workflow: Workflow) {
        persist(ctx, load(ctx).filterNot { it.createdAt == workflow.createdAt && it.trigger == workflow.trigger })
    }

    fun count(ctx: Context): Int = load(ctx).size

    /** Phrase-similarity match: token Jaccard + containment bonus. Best match ya null. */
    fun match(ctx: Context, command: String): Workflow? {
        val cmdTokens = tokens(command)
        if (cmdTokens.isEmpty()) return null
        var best: Workflow? = null
        var bestScore = 0.0
        for (w in load(ctx)) {
            val t = tokens(w.trigger)
            if (t.isEmpty()) continue
            val inter = cmdTokens.intersect(t).size.toDouble()
            val union = cmdTokens.union(t).size.toDouble()
            var score = if (union > 0) inter / union else 0.0
            // Ek taraf ke saare tokens doosri taraf maujud = strong signal.
            if (t.all { it in cmdTokens } || cmdTokens.all { it in t }) score += 0.25
            if (score > bestScore) {
                bestScore = score
                best = w
            }
        }
        return if (bestScore >= MATCH_THRESHOLD) best else null
    }

    fun normalize(s: String): String =
        s.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun tokens(s: String): Set<String> =
        normalize(s).split(" ").filter { it.isNotBlank() && it !in fillers }.toSet()

    /** Default display name for a workflow saved from a raw command. */
    fun defaultName(trigger: String): String {
        val t = trigger.trim()
        return if (t.length <= 42) t else t.substring(0, 42) + "…"
    }
}
