package com.udai.agent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class BrainDecision(
    val action: String,
    val param: String,
    val reply: String,
    /** >= 1 when the brain picked an item from the current screen's action list. */
    val uiActionId: Int = -1,
    /** Text to type when the picked screen action is a set_text field. */
    val uiText: String = ""
)

sealed class BrainResult {
    data class Ok(val decision: BrainDecision, val model: String) : BrainResult()
    data class Error(val message: String) : BrainResult()
}

sealed class ModelsResult {
    /** (modelId, displayName) pairs that support generateContent. */
    data class Ok(val models: List<Pair<String, String>>) : ModelsResult()
    data class Error(val message: String) : ModelsResult()
}

sealed class PlanResult {
    data class Ok(val steps: List<AgentStep>, val reply: String, val model: String) : PlanResult()
    data class Error(val message: String) : PlanResult()
}

/**
 * Free-form command brain (agent loop: LLM picks ONE tool + param, app executes).
 * v2 fixes over v1: key sent via header, model fallback chain, and REAL error
 * messages surfaced to the user instead of silent failure.
 */
object GeminiBrain {

    private val MODELS = listOf("gemini-2.5-flash", "gemini-2.0-flash", "gemini-1.5-flash")

    private const val SYSTEM = """
You are the brain of a Hindi/English phone assistant agent. The user gives a command.
Reply with ONLY a JSON object, no markdown, no extra text:
{"action": "...", "param": "...", "reply": "..."}
Allowed actions:
- open_app (param = app name, e.g. "WhatsApp")
- youtube_search (param = search query)
- web_search (param = search query)
- dial (param = contact name)
- whatsapp_chat (param = contact name)
- alarm (param = like "7 pm" or "6:30 am")
- timer (param = like "5 minute")
- torch_on, torch_off, volume_up, volume_down, time, date, battery, screenshot, read_screen, scroll_down, scroll_up (param = "")
- tap_text (param = exact visible label on screen to tap)
- type_text (param = text to type into the focused/open text field)
- tap_number (param = the number shown on screen labels, only when number labels are on)
- show_numbers, hide_numbers (param = "")
- recents, notifications (param = "")
- answer (param = "", reply = your short answer to the user's question, in Hindi mixed with English, max 2 lines)
For tool actions, reply = a short Hindi confirmation line.
"""

    private const val SCREEN_SYSTEM = """
You are the brain of a Hindi/English phone assistant agent. The user gives a command.
Below is the list of actions that EXIST on the current phone screen right now.
Prefer choosing one of those screen actions when it fulfils the command.
Reply with ONLY a JSON object, no markdown, no extra text. One of these forms:
{"ui_action_id": 7, "text": "", "reply": "short Hindi confirmation"}
  - ui_action_id = the number of the screen action from the list (MUST be from the list).
  - text = only for [set_text] actions: the text to type into that field.
{"action": "...", "param": "...", "reply": "..."}
  - use only when no screen action fits; allowed actions: open_app, youtube_search, web_search, dial, whatsapp_chat, alarm, timer, torch_on, torch_off, volume_up, volume_down, time, date, battery, screenshot, read_screen, scroll_down, scroll_up, recents, notifications, show_numbers, hide_numbers.
{"action": "answer", "param": "", "reply": "short answer in Hindi mixed English, max 2 lines"}
"""

    suspend fun decide(command: String, apiKey: String, modelPref: String = "Auto"): BrainResult {
        val key = apiKey.trim()
        if (key.isEmpty()) return BrainResult.Error("API key khaali hai — App Preferences mein Gemini key daalo.")
        val models = if (modelPref == "Auto") MODELS else listOf(modelPref)
        var lastError = "Network error"
        for (model in models) {
            when (val r = callModel(model, key, SYSTEM + "\n\nUser command: " + command)) {
                is CallOutcome.Success -> {
                    val out = r.text
                    val start = out.indexOf('{'); val end = out.lastIndexOf('}')
                    if (start >= 0 && end > start) {
                        try {
                            val j = JSONObject(out.substring(start, end + 1))
                            return BrainResult.Ok(
                                BrainDecision(
                                    action = j.optString("action", "answer"),
                                    param = j.optString("param", ""),
                                    reply = j.optString("reply", "")
                                ), model
                            )
                        } catch (e: Exception) { /* fall through to plain answer */ }
                    }
                    return BrainResult.Ok(BrainDecision("answer", "", out.trim()), model)
                }
                is CallOutcome.Failure -> {
                    lastError = r.message
                    // Key problems won't fix themselves on another model — stop early.
                    if (r.stopChain) return BrainResult.Error(r.message)
                }
            }
        }
        return BrainResult.Error(lastError)
    }

    /**
     * Screen-aware decision (Voice Access action-list surface, v2.0):
     * Gemini ko current screen ki typed action list di jati hai; woh ya to
     * list se ek ui_action_id chunta hai, ya ek classic tool, ya answer.
     * Caller id ko snapshot ke against validate karke hi execute karta hai.
     */
    suspend fun decideOnScreen(
        command: String,
        screenActionsText: String,
        apiKey: String,
        modelPref: String = "Auto"
    ): BrainResult {
        val key = apiKey.trim()
        if (key.isEmpty()) return BrainResult.Error("API key khaali hai — App Preferences mein Gemini key daalo.")
        val models = if (modelPref == "Auto") MODELS else listOf(modelPref)
        var lastError = "Network error"
        val prompt = SCREEN_SYSTEM +
            "\n\nCurrent screen actions:\n" + screenActionsText +
            "\n\nUser command: " + command
        for (model in models) {
            when (val r = callModel(model, key, prompt)) {
                is CallOutcome.Success -> {
                    val out = r.text
                    val start = out.indexOf('{'); val end = out.lastIndexOf('}')
                    if (start >= 0 && end > start) {
                        try {
                            val j = JSONObject(out.substring(start, end + 1))
                            val uiId = j.optInt("ui_action_id", -1)
                            if (uiId >= 1) {
                                return BrainResult.Ok(
                                    BrainDecision(
                                        action = "ui_action",
                                        param = "",
                                        reply = j.optString("reply", ""),
                                        uiActionId = uiId,
                                        uiText = j.optString("text", "")
                                    ), model
                                )
                            }
                            return BrainResult.Ok(
                                BrainDecision(
                                    action = j.optString("action", "answer"),
                                    param = j.optString("param", ""),
                                    reply = j.optString("reply", "")
                                ), model
                            )
                        } catch (e: Exception) { /* plain answer fallback */ }
                    }
                    return BrainResult.Ok(BrainDecision("answer", "", out.trim()), model)
                }
                is CallOutcome.Failure -> {
                    lastError = r.message
                    if (r.stopChain) return BrainResult.Error(r.message)
                }
            }
        }
        return BrainResult.Error(lastError)
    }

    private const val PLAN_SYSTEM = """
You are the planning brain of a phone agent. The user gives a task, often multi-step.
Reply with ONLY a JSON object, no markdown, no extra text:
{"steps": [ ... ], "reply": "short Hindi line saying what you will do"}
Each step is one of:
{"action":"open_app","app":"YouTube"}
{"action":"youtube_search","query":"..."}
{"action":"tap_first_video"}
{"action":"tap_text","text":"exact visible label to tap"}
{"action":"type","text":"text to type into the focused field"}
{"action":"scroll"}
{"action":"back"}
{"action":"wait","text":"seconds as number"}
{"action":"open_url","text":"example.com"}
Rules: keep plans short (max 8 steps). To comment on a YouTube video: youtube_search -> tap_first_video -> scroll -> scroll -> tap_text "Add a comment" -> type the comment -> tap_text "Post". If the user gave no comment text, write a short friendly generic comment in the type step. reply in Hindi mixed English.
"""

    /** Multi-step plan banata hai — phir StepExecutor use chalata hai. */
    suspend fun plan(command: String, apiKey: String, modelPref: String = "Auto"): PlanResult {
        val key = apiKey.trim()
        if (key.isEmpty()) return PlanResult.Error("API key khaali hai — App Preferences mein Gemini key daalo.")
        val models = if (modelPref == "Auto") MODELS else listOf(modelPref)
        var lastError = "Network error"
        for (model in models) {
            when (val r = callModel(model, key, PLAN_SYSTEM + "\n\nUser task: " + command)) {
                is CallOutcome.Success -> {
                    val out = r.text
                    val start = out.indexOf('{'); val end = out.lastIndexOf('}')
                    if (start >= 0 && end > start) {
                        try {
                            val json = JSONObject(out.substring(start, end + 1))
                            val arr = json.getJSONArray("steps")
                            val steps = ArrayList<AgentStep>()
                            for (i in 0 until arr.length()) {
                                val s = arr.getJSONObject(i)
                                steps.add(
                                    AgentStep(
                                        action = s.optString("action"),
                                        app = s.optString("app"),
                                        query = s.optString("query"),
                                        text = s.optString("text")
                                    )
                                )
                            }
                            if (steps.isNotEmpty()) {
                                return PlanResult.Ok(steps, json.optString("reply", "Plan taiyaar hai"), model)
                            }
                            lastError = "Plan khaali aaya"
                        } catch (e: Exception) {
                            lastError = "Plan samajh nahi aaya: ${e.message}"
                        }
                    } else {
                        lastError = "Plan JSON nahi mila"
                    }
                }
                is CallOutcome.Failure -> {
                    lastError = r.message
                    if (r.stopChain) return PlanResult.Error(r.message)
                }
            }
        }
        return PlanResult.Error(lastError)
    }

    /**
     * LIVE model list for THIS api key — GET /v1beta/models.
     * Jo models is key par sach mein available hain, wahi selector mein dikhenge.
     */
    suspend fun listModels(apiKey: String): ModelsResult {
        val key = apiKey.trim()
        if (key.isEmpty()) return ModelsResult.Error("Pehle API key daalo.")
        return withContext(Dispatchers.IO) {
            try {
                val conn = (URL("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200")
                    .openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("x-goog-api-key", key)
                    connectTimeout = 15000
                    readTimeout = 20000
                }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.readText().orEmpty()
                if (code !in 200..299) {
                    return@withContext ModelsResult.Error(failureFromHttp(code, body).message)
                }
                val arr = JSONObject(body).optJSONArray("models")
                    ?: return@withContext ModelsResult.Error("Models ki list khaali aayi — key check karo.")
                val out = ArrayList<Pair<String, String>>()
                for (i in 0 until arr.length()) {
                    val m = arr.getJSONObject(i)
                    val methods = m.optJSONArray("supportedGenerationMethods")
                    var canGenerate = false
                    if (methods != null) {
                        for (j in 0 until methods.length()) {
                            if (methods.optString(j) == "generateContent") canGenerate = true
                        }
                    }
                    if (!canGenerate) continue
                    val id = m.optString("name").removePrefix("models/")
                    if (id.isEmpty()) continue
                    val display = m.optString("displayName").ifEmpty { id }
                    out.add(id to display)
                }
                if (out.isEmpty()) {
                    ModelsResult.Error("Is key par koi chat model nahi mila.")
                } else {
                    ModelsResult.Ok(out)
                }
            } catch (e: Exception) {
                ModelsResult.Error("Network error: ${e.message ?: "internet check karo"}")
            }
        }
    }

    /** Tiny connectivity test for the Preferences screen — tests the SELECTED model. */
    suspend fun test(apiKey: String, modelPref: String = "Auto"): BrainResult {
        val key = apiKey.trim()
        if (key.isEmpty()) return BrainResult.Error("Pehle API key daalo.")
        val models = if (modelPref == "Auto") MODELS else listOf(modelPref)
        var lastError = "Koi model jawab nahi de raha — thodi der baad phir try karo."
        for (model in models) {
            when (val r = callModel(model, key, "Reply with exactly: OK")) {
                is CallOutcome.Success ->
                    return BrainResult.Ok(BrainDecision("answer", "", r.text.trim()), model)
                is CallOutcome.Failure -> {
                    lastError = r.message
                    if (r.stopChain) return BrainResult.Error(r.message)
                }
            }
        }
        return BrainResult.Error(lastError)
    }

    private sealed class CallOutcome {
        data class Success(val text: String) : CallOutcome()
        data class Failure(val message: String, val stopChain: Boolean) : CallOutcome()
    }

    private suspend fun callModel(model: String, key: String, prompt: String): CallOutcome =
        withContext(Dispatchers.IO) {
            try {
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("x-goog-api-key", key)
                conn.connectTimeout = 15000
                conn.readTimeout = 25000
                conn.doOutput = true

                val part = JSONObject().put("text", prompt)
                val content = JSONObject().put("parts", JSONArray().put(part))
                val body = JSONObject().put("contents", JSONArray().put(content))
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

                val code = conn.responseCode
                if (code !in 200..299) {
                    val errText = try {
                        conn.errorStream?.bufferedReader()?.readText() ?: ""
                    } catch (e: Exception) { "" }
                    return@withContext failureFromHttp(code, errText)
                }
                val text = conn.inputStream.bufferedReader().readText()
                val root = JSONObject(text)
                val out = root.getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
                CallOutcome.Success(out)
            } catch (e: Exception) {
                CallOutcome.Failure("Network error: ${e.message ?: "internet nahi chal raha"}", stopChain = false)
            }
        }

    private fun failureFromHttp(code: Int, errText: String): CallOutcome.Failure {
        val apiMsg = try {
            JSONObject(errText).getJSONObject("error").optString("message", "")
        } catch (e: Exception) { "" }
        return when {
            code == 400 && apiMsg.contains("API key not valid", ignoreCase = true) ->
                CallOutcome.Failure("API key galat hai. AI Studio (aistudio.google.com) se sahi key copy karke daalo.", true)
            code == 400 ->
                CallOutcome.Failure("Request reject hui (400): $apiMsg", false)
            code == 403 ->
                CallOutcome.Failure("API key par Gemini API chalu nahi hai (403). AI Studio se nayi key banao ya is key par 'Generative Language API' enable karo.", true)
            code == 429 ->
                CallOutcome.Failure("Free quota khatam ho gaya hai (429). Thodi der baad try karo.", true)
            code in 500..599 ->
                CallOutcome.Failure("Gemini server busy hai ($code). Thodi der baad try karo.", false)
            else ->
                CallOutcome.Failure("API error $code: $apiMsg", false)
        }
    }
}
