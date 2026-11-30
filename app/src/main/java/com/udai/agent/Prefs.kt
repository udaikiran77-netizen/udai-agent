package com.udai.agent

import android.content.Context
import android.content.SharedPreferences

/** All user-customizable settings — the 'App Preferences' store. */
object Prefs {
    private const val FILE = "agent_prefs"

    fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun geminiKey(ctx: Context): String =
        (prefs(ctx).getString("gemini_key", "") ?: "").trim()

    fun setGeminiKey(ctx: Context, key: String) =
        prefs(ctx).edit().putString("gemini_key", key.trim()).apply()

    fun accent(ctx: Context): String =
        prefs(ctx).getString("accent", "Blue") ?: "Blue"

    fun setAccent(ctx: Context, name: String) =
        prefs(ctx).edit().putString("accent", name).apply()

    fun darkTheme(ctx: Context): Boolean =
        prefs(ctx).getBoolean("dark_theme", false)

    fun setDarkTheme(ctx: Context, dark: Boolean) =
        prefs(ctx).edit().putBoolean("dark_theme", dark).apply()

    /** "Light", "Dark" or "AMOLED" */
    fun themeMode(ctx: Context): String =
        prefs(ctx).getString("theme_mode", "Light") ?: "Light"

    fun setThemeMode(ctx: Context, mode: String) =
        prefs(ctx).edit().putString("theme_mode", mode).apply()

    /** Gemini model id, or "Auto" for the fallback chain. */
    fun model(ctx: Context): String =
        prefs(ctx).getString("gemini_model", "Auto") ?: "Auto"

    fun setModel(ctx: Context, model: String) =
        prefs(ctx).edit().putString("gemini_model", model).apply()

    /** Models fetched live from the user's own API key, stored as "id<TAB>displayName" lines. */
    fun fetchedModels(ctx: Context): String =
        prefs(ctx).getString("fetched_models", "") ?: ""

    fun setFetchedModels(ctx: Context, raw: String) =
        prefs(ctx).edit().putString("fetched_models", raw).apply()

    fun ttsOn(ctx: Context): Boolean =
        prefs(ctx).getBoolean("tts_on", true)

    fun setTtsOn(ctx: Context, on: Boolean) =
        prefs(ctx).edit().putBoolean("tts_on", on).apply()

    /** "hi" or "en" */
    fun voiceLang(ctx: Context): String =
        prefs(ctx).getString("voice_lang", "hi") ?: "hi"

    fun setVoiceLang(ctx: Context, lang: String) =
        prefs(ctx).edit().putString("voice_lang", lang).apply()

    /** App UI language: "en" or "hi" — v3.0: sach mein poora interface badalta hai. */
    fun appLang(ctx: Context): String =
        prefs(ctx).getString("app_lang", "en") ?: "en"

    fun setAppLang(ctx: Context, lang: String) =
        prefs(ctx).edit().putString("app_lang", lang).apply()

    /** Chosen TTS voice name, or "" = auto (best available). */
    fun ttsVoice(ctx: Context): String =
        prefs(ctx).getString("tts_voice", "") ?: ""

    fun setTtsVoice(ctx: Context, name: String) =
        prefs(ctx).edit().putString("tts_voice", name).apply()

    /** Auto-picked best model id for the saved key ("" = abhi pick nahi hua). */
    fun autoModel(ctx: Context): String =
        prefs(ctx).getString("auto_model", "") ?: ""

    fun setAutoModel(ctx: Context, id: String) =
        prefs(ctx).edit().putString("auto_model", id).apply()

    fun autoUpdate(ctx: Context): Boolean =
        prefs(ctx).getBoolean("auto_update", true)

    fun setAutoUpdate(ctx: Context, on: Boolean) =
        prefs(ctx).edit().putBoolean("auto_update", on).apply()

    fun serviceOn(ctx: Context): Boolean =
        prefs(ctx).getBoolean("service_on", false)

    fun setServiceOn(ctx: Context, on: Boolean) =
        prefs(ctx).edit().putBoolean("service_on", on).apply()

    fun lastUpdateCheck(ctx: Context): Long =
        prefs(ctx).getLong("last_update_check", 0L)

    fun setLastUpdateCheck(ctx: Context, t: Long) =
        prefs(ctx).edit().putLong("last_update_check", t).apply()

    /** Approval mode: "policy" (default) | "strict" | "auto" | "deny" — dekho Policy.kt */
    fun approvalMode(ctx: Context): String =
        prefs(ctx).getString("approval_mode", "policy") ?: "policy"

    fun setApprovalMode(ctx: Context, mode: String) =
        prefs(ctx).edit().putString("approval_mode", mode).apply()

    /** Android 12+ wallpaper-based dynamic color scheme. */
    fun dynamicColor(ctx: Context): Boolean =
        prefs(ctx).getBoolean("dynamic_color", false)

    fun setDynamicColor(ctx: Context, on: Boolean) =
        prefs(ctx).edit().putBoolean("dynamic_color", on).apply()
}
