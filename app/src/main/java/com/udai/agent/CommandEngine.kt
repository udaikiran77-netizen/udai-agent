package com.udai.agent

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Shared one-shot tasks for the accessibility service. */
object AgentTasks {
    @Volatile var youtubePlayPending: Boolean = false
    @Volatile var youtubePlayDeadline: Long = 0L
}

data class AgentResult(val reply: String, val needsBrain: Boolean = false)

object CommandEngine {

    private val aliases = mapOf(
        "youtube" to "com.google.android.youtube",
        "whatsapp" to "com.whatsapp",
        "instagram" to "com.instagram.android",
        "chrome" to "com.android.chrome",
        "gmail" to "com.google.android.gm",
        "maps" to "com.google.android.apps.maps",
        "spotify" to "com.spotify.music",
        "play store" to "com.android.vending",
        "playstore" to "com.android.vending",
        "photos" to "com.google.android.apps.photos",
        "gallery" to "com.google.android.apps.photos",
        "clock" to "com.google.android.deskclock",
        "ghadi" to "com.google.android.deskclock"
    )

    private val fillers = listOf(
        "youtube", "par", "pe", "mein", "search", "karo", "kar", "do", "chalao", "chala",
        "play", "video", "dikhao", "lagao", "kholo", "open", "please", "app", "ko", "ka",
        "ki", "mera", "mere", "bhai", "zara", "ek", "aur", "bhi", "gaana", "gana", "song"
    )

    fun execute(ctx: Context, raw: String): AgentResult {
        val cmd = raw.trim()
        val low = cmd.lowercase(Locale.ROOT)

        // --- YouTube ---
        if (low.contains("youtube")) {
            val wantsPlay = listOf("chalao", "chala", "play", "search", "dhoond", "dhund", "dikhao", "lagao", "bajao")
                .any { low.contains(it) }
            if (wantsPlay) {
                val q = extractQuery(low)
                if (q.isNotBlank()) return AgentResult(youtubeSearch(ctx, q))
            }
            return AgentResult(openApp(ctx, "YouTube", "com.google.android.youtube"))
        }

        // --- Torch ---
        if (low.contains("torch") || low.contains("flashlight") || (low.contains("light") && low.contains("jala"))) {
            val off = low.contains("band") || low.contains("off") || low.contains("bujha")
            return AgentResult(torch(ctx, !off))
        }

        // --- Volume ---
        if (low.contains("volume") || low.contains("awaaz") || low.contains("awaz")) {
            val down = low.contains("kam") || low.contains("down") || low.contains("ghat")
            return AgentResult(volume(ctx, !down))
        }

        // --- Alarm ---
        if (low.contains("alarm")) {
            return AgentResult(setAlarm(ctx, low))
        }

        // --- Timer ---
        if (low.contains("timer")) {
            return AgentResult(setTimer(ctx, low))
        }

        // --- Call ---
        if (low.contains("call") || low.contains("phone karo") || low.contains("ko phone")) {
            val name = cmd.replace(Regex("(?i)call|phone|karo|kar|ko|lagao|milao"), "").trim()
            return AgentResult(dialContact(ctx, name))
        }

        // --- Time / date / battery ---
        if (low.contains("time") || low.contains("samay") || low.contains("kitne baje") || low.contains("baj")) {
            val t = SimpleDateFormat("hh:mm a", Locale.ENGLISH).format(Date())
            return AgentResult("Abhi time hai $t")
        }
        if (low.contains("date") || low.contains("tarikh") || low.contains("aaj kya din")) {
            val d = SimpleDateFormat("EEEE, dd MMMM yyyy", Locale.ENGLISH).format(Date())
            return AgentResult("Aaj hai $d")
        }
        if (low.contains("battery")) {
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            return AgentResult("Battery hai $level percent")
        }

        // --- Back / home via accessibility ---
        if (low == "back" || low.contains("peeche jao") || low.contains("wapas jao")) {
            return AgentResult(globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK, "Back kar diya"))
        }
        if (low == "home" || low.contains("home jao") || low.contains("ghar jao")) {
            return AgentResult(globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME, "Home par aa gaye"))
        }

        // --- Website ---
        val urlMatch = Regex("([a-z0-9-]+\\.(com|in|org|net|io|co)(\\.[a-z]{2})?)").find(low)
        if (urlMatch != null && (low.contains("kholo") || low.contains("open") || low.contains("website"))) {
            return AgentResult(openUrl(ctx, urlMatch.value))
        }

        // --- Google search ---
        if (low.contains("google") || low.startsWith("search ")) {
            val q = extractQuery(low.replace("google", ""))
            if (q.isNotBlank()) return AgentResult(webSearch(ctx, q))
        }

        // --- Open any app ---
        if (low.contains("kholo") || low.contains("open") || low.contains("chalao")) {
            val name = extractQuery(low)
            if (name.isNotBlank()) {
                aliases[name]?.let { return AgentResult(openApp(ctx, name, it)) }
                findAndOpenApp(ctx, name)?.let { return AgentResult(it) }
            }
            return AgentResult("$name naam ka app phone mein nahi mila")
        }

        return AgentResult("", needsBrain = true)
    }

    /** Executes an action chosen by the Gemini brain. */
    fun executeAction(ctx: Context, action: String, param: String): String {
        return when (action) {
            "open_app" -> {
                val pkg = aliases[param.lowercase(Locale.ROOT)]
                if (pkg != null) openApp(ctx, param, pkg)
                else findAndOpenApp(ctx, param.lowercase(Locale.ROOT)) ?: "$param naam ka app nahi mila"
            }
            "youtube_search" -> youtubeSearch(ctx, param)
            "web_search" -> webSearch(ctx, param)
            "dial" -> dialContact(ctx, param)
            "alarm" -> setAlarm(ctx, param.lowercase(Locale.ROOT))
            "timer" -> setTimer(ctx, param.lowercase(Locale.ROOT))
            "torch_on" -> torch(ctx, true)
            "torch_off" -> torch(ctx, false)
            "volume_up" -> volume(ctx, true)
            "volume_down" -> volume(ctx, false)
            "time" -> "Abhi time hai " + SimpleDateFormat("hh:mm a", Locale.ENGLISH).format(Date())
            "date" -> "Aaj hai " + SimpleDateFormat("EEEE, dd MMMM yyyy", Locale.ENGLISH).format(Date())
            "battery" -> {
                val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
                "Battery hai " + bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + " percent"
            }
            else -> "Ye kaam abhi main nahi kar sakta"
        }
    }

    private fun extractQuery(low: String): String {
        var q = " $low "
        for (f in fillers) q = q.replace(" $f ", " ")
        return q.trim().replace(Regex("\\s+"), " ")
    }

    fun openApp(ctx: Context, label: String, pkg: String): String {
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg)
            ?: return "$label app phone mein nahi hai"
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
        return "$label khol diya"
    }

    private fun findAndOpenApp(ctx: Context, name: String): String? {
        val pm = ctx.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(main, PackageManager.MATCH_ALL)
        for (ri in apps) {
            val label = ri.loadLabel(pm).toString().lowercase(Locale.ROOT)
            if (label.contains(name) || name.contains(label)) {
                val intent = pm.getLaunchIntentForPackage(ri.activityInfo.packageName) ?: continue
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(intent)
                return "${ri.loadLabel(pm)} khol diya"
            }
        }
        return null
    }

    private fun youtubeSearch(ctx: Context, query: String): String {
        AgentTasks.youtubePlayPending = true
        AgentTasks.youtubePlayDeadline = System.currentTimeMillis() + 20_000
        val url = "https://www.youtube.com/results?search_query=" + Uri.encode(query)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            setPackage("com.google.android.youtube")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            ctx.startActivity(intent)
            "YouTube par '$query' search kar diya, pehla video chal raha hai"
        } catch (e: Exception) {
            AgentTasks.youtubePlayPending = false
            val web = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(web)
            "YouTube app nahi mila, browser mein search khol diya: $query"
        }
    }

    private fun webSearch(ctx: Context, query: String): String {
        val intent = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(intent)
            "Google par '$query' search kar diya"
        } catch (e: Exception) {
            openUrl(ctx, "www.google.com/search?q=" + Uri.encode(query))
        }
    }

    private fun openUrl(ctx: Context, host: String): String {
        val url = if (host.startsWith("http")) host else "https://$host"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
        return "$host khol diya"
    }

    private fun dialContact(ctx: Context, name: String): String {
        if (name.isBlank()) return "Kis ko call karun? Naam bolo, jaise: Mummy ko call karo"
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val proj = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        try {
            ctx.contentResolver.query(uri, proj, null, null, null)?.use { c ->
                val ni = c.getColumnIndex(proj[0]); val pi = c.getColumnIndex(proj[1])
                while (c.moveToNext()) {
                    val dn = c.getString(ni) ?: continue
                    if (dn.lowercase(Locale.ROOT).contains(name.lowercase(Locale.ROOT))) {
                        val num = c.getString(pi)
                        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$num"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        ctx.startActivity(intent)
                        return "$dn ko call laga raha hoon — dialer khul gaya hai, call button dabao"
                    }
                }
            }
        } catch (e: SecurityException) {
            return "Contacts ki permission chahiye — app ko permission de do"
        }
        return "$name naam ka contact nahi mila"
    }

    private fun setAlarm(ctx: Context, low: String): String {
        val m = Regex("(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm)?").find(low) ?: return "Alarm ka time samajh nahi aaya — bolo jaise: 7 baje ka alarm lagao"
        var hour = m.groupValues[1].toInt()
        val min = m.groupValues[2].toIntOrNull() ?: 0
        val ap = m.groupValues[3]
        if (ap == "pm" && hour < 12) hour += 12
        if (ap == "am" && hour == 12) hour = 0
        if (ap.isEmpty() && (low.contains("shaam") || low.contains("sham") || low.contains("raat")) && hour < 12) hour += 12
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, min)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            ctx.startActivity(intent)
            "Alarm laga diya: $hour:${"%02d".format(min)} baje"
        } catch (e: Exception) {
            "Alarm app nahi mila"
        }
    }

    private fun setTimer(ctx: Context, low: String): String {
        val m = Regex("(\\d{1,3})").find(low) ?: return "Timer kitne time ka lagau? Bolo jaise: 5 minute ka timer"
        val n = m.groupValues[1].toInt()
        val seconds = when {
            low.contains("second") || low.contains("sekand") -> n
            low.contains("ghant") || low.contains("hour") -> n * 3600
            else -> n * 60
        }
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            ctx.startActivity(intent)
            "Timer laga diya: $n ${if (seconds == n) "second" else "minute"}"
        } catch (e: Exception) {
            "Timer app nahi mila"
        }
    }

    private fun torch(ctx: Context, on: Boolean): String {
        return try {
            val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "Is phone mein torch nahi mila"
            cm.setTorchMode(id, on)
            if (on) "Torch jala diya" else "Torch band kar diya"
        } catch (e: Exception) {
            "Torch nahi chala: ${e.message}"
        }
    }

    private fun volume(ctx: Context, up: Boolean): String {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
            AudioManager.FLAG_SHOW_UI
        )
        return if (up) "Volume badha diya" else "Volume kam kar diya"
    }

    private fun globalAction(action: Int, okReply: String): String {
        val svc = AgentAccessibilityService.instance
        return if (svc != null) {
            svc.performGlobalAction(action)
            okReply
        } else {
            "Iske liye Accessibility permission chahiye — Settings > Accessibility > Udai Agent ON karo"
        }
    }
}
