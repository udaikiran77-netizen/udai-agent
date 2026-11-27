package com.udai.agent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class BrainDecision(val action: String, val param: String, val reply: String)

/**
 * Free-form command brain — the agent loop from the 'Coding Agent From Scratch'
 * pattern: the LLM picks ONE tool (action) + param, the app executes it.
 * Uses the user's own free Google AI Studio (Gemini) API key.
 */
object GeminiBrain {

    private const val MODEL = "gemini-2.0-flash"

    private val SYSTEM = """
You are the brain of a Hindi/English phone assistant agent. The user gives a command.
Reply with ONLY a JSON object, no markdown, no extra text:
{"action": "...", "param": "...", "reply": "..."}
Allowed actions:
- open_app (param = app name, e.g. "WhatsApp")
- youtube_search (param = search query)
- web_search (param = search query)
- dial (param = contact name)
- alarm (param = like "7 pm" or "6:30 am")
- timer (param = like "5 minute")
- torch_on, torch_off, volume_up, volume_down, time, date, battery (param = "")
- answer (param = "", reply = your short answer to the user's question, in Hindi mixed with English, max 2 lines)
For tool actions, reply = a short Hindi confirmation line.
""".trimIndent()

    suspend fun decide(command: String, apiKey: String): BrainDecision? = withContext(Dispatchers.IO) {
        try {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent?key=$apiKey")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json")
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.doOutput = true

            val part = JSONObject().put("text", SYSTEM + "\n\nUser command: " + command)
            val parts = JSONArray().put(part)
            val content = JSONObject().put("parts", parts)
            val body = JSONObject().put("contents", JSONArray().put(content))

            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return@withContext null
            val text = conn.inputStream.bufferedReader().readText()
            val root = JSONObject(text)
            val out = root.getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
            val start = out.indexOf('{'); val end = out.lastIndexOf('}')
            if (start < 0 || end <= start) return@withContext null
            val j = JSONObject(out.substring(start, end + 1))
            BrainDecision(
                action = j.optString("action", "answer"),
                param = j.optString("param", ""),
                reply = j.optString("reply", "")
            )
        } catch (e: Exception) {
            null
        }
    }
}
