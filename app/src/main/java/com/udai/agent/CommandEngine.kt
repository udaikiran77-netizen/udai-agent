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

/** action = short label shown as a confirmation card inside the chat bubble. */
data class AgentResult(
    val reply: String,
    val needsBrain: Boolean = false,
    val action: String? = null
)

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
        "ki", "mera", "mere", "bhai", "zara", "ek", "aur", "bhi", "wala", "wali"
    )

    fun execute(ctx: Context, raw: String): AgentResult {
        val cmd = raw.trim()
        val low = cmd.lowercase(Locale.ROOT)

        // --- Number labels (Voice Access layer, v2.0) ---
        if (low.contains("numbers dikhao") || low.contains("show numbers") || low.contains("number dikhao") ||
            low.contains("numbers on") || low == "numbers"
        ) {
            return numbers(true)
        }
        if (low.contains("numbers band") || low.contains("hide numbers") || low.contains("numbers off") ||
            low.contains("number band")
        ) {
            return numbers(false)
        }
        tapNumberFromCommand(low)?.let { return tapNumber(it) }

        // --- Screen tools (FoneClaw-style) ---
        if (low.contains("screenshot") || low.contains("screen shot") || low.contains("photo kheench") && low.contains("screen")) {
            return screenshot()
        }
        if (low.contains("screen par kya hai") || low.contains("screen padho") || low.contains("screen par kya dikh")) {
            return readScreen()
        }
        if (low.contains("scroll") || low.contains("neeche karo") || low.contains("niche karo")) {
            return scroll(down = true)
        }
        if (low.contains("upar karo") || low.contains("upar scroll")) {
            return scroll(down = false)
        }

        // --- Wi-Fi / Bluetooth settings ---
        if (low.contains("wi-fi") || low.contains("wifi")) {
            ctx.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return AgentResult("Wi-Fi settings khol di", action = "Wi-Fi settings khuli")
        }
        if (low.contains("bluetooth")) {
            ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return AgentResult("Bluetooth settings khol di", action = "Bluetooth settings khuli")
        }

        // --- YouTube ---
        if (low.contains("youtube")) {
            val wantsPlay = listOf("chalao", "chala", "play", "search", "dhoond", "dhund", "dikhao", "lagao", "bajao")
                .any { low.contains(it) }
            if (wantsPlay) {
                val q = extractQuery(low)
                if (q.isNotBlank()) {
                    val r = youtubeSearch(ctx, q)
                    return AgentResult(r, action = "YouTube • $q")
                }
            }
            return AgentResult(openApp(ctx, "YouTube", "com.google.android.youtube"), action = "YouTube khula")
        }

        // --- WhatsApp chat with a contact ---
        if (low.contains("whatsapp") && (low.contains("message") || low.contains("msg") || low.contains("chat") || low.contains("bhejo"))) {
            val name = cmd.replace(Regex("(?i)whatsapp|par|pe|ko|message|msg|chat|karo|bhejo|bhej"), "").trim()
            val r = whatsappChat(ctx, name)
            return AgentResult(r, action = if (r.contains("khol")) "WhatsApp chat khuli" else null)
        }

        // --- Torch ---
        if (low.contains("torch") || low.contains("flashlight") || (low.contains("light") && low.contains("jala"))) {
            val off = low.contains("band") || low.contains("off") || low.contains("bujha")
            val r = torch(ctx, !off)
            return AgentResult(r, action = if (off) "Torch band" else "Torch ON")
        }

        // --- Volume ---
        if (low.contains("volume") || low.contains("awaaz") || low.contains("awaz")) {
            val down = low.contains("kam") || low.contains("down") || low.contains("ghat")
            val r = volume(ctx, !down)
            return AgentResult(r, action = if (down) "Volume kam" else "Volume zyada")
        }

        // --- Alarm ---
        if (low.contains("alarm")) {
            val r = setAlarm(ctx, low)
            return AgentResult(r, action = "Alarm set")
        }

        // --- Timer ---
        if (low.contains("timer")) {
            val r = setTimer(ctx, low)
            return AgentResult(r, action = "Timer set")
        }

        // --- Call ---
        if (low.contains("call") || low.contains("phone karo") || low.contains("ko phone")) {
            val name = cmd.replace(Regex("(?i)call|phone|karo|kar|ko|lagao|milao"), "").trim()
            val r = dialContact(ctx, name)
            return AgentResult(r, action = if (r.contains("dialer")) "Call • $name" else null)
        }

        // --- Time / date / battery ---
        if (low.contains("time") || low.contains("samay") || low.contains("kitne baje")) {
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
        // --- Device info / settings peek (v3.0): phone ke andar ki jaankari, bina AI ke turant ---
        if (low.contains("device info") || low.contains("phone ki jaankari") || low.contains("phone ki jankari") ||
            low.contains("phone ke baare mein") || low.contains("settings batao") || low.contains("mera phone kaisa") ||
            low.contains("phone info") || low.contains("device ki jaankari")
        ) {
            return AgentResult(deviceInfo(ctx), action = "Device info")
        }

        // --- Back / home / recents / notifications via accessibility ---
        if (low == "back" || low.contains("peeche jao") || low.contains("wapas jao")) {
            return AgentResult(globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK, "Back kar diya"))
        }
        if (low == "home" || low.contains("home jao") || low.contains("ghar jao")) {
            return AgentResult(globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME, "Home par aa gaye"))
        }
        if (low.contains("recent")) {
            return AgentResult(globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS, "Recent apps khol diye"), action = "Recents")
        }
        if (low.contains("notification")) {
            return AgentResult(globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS, "Notifications khol di"), action = "Notifications")
        }
        if (low.contains("quick setting")) {
            return AgentResult(globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS, "Quick settings khol di"), action = "Quick Settings")
        }

        // --- Tap a visible label / type text (deterministic screen layer) ---
        tapLabelFromCommand(low)?.let { return tapLabel(it) }
        typeTextFromCommand(cmd)?.let { return typeInto(it) }

        // --- Website ---
        val urlMatch = Regex("([a-z0-9-]+\\.(com|in|org|net|io|co)(\\.[a-z]{2})?)").find(low)
        if (urlMatch != null && (low.contains("kholo") || low.contains("open") || low.contains("website"))) {
            return AgentResult(openUrl(ctx, urlMatch.value), action = urlMatch.value)
        }

        // --- Google search ---
        if (low.contains("google") || low.startsWith("search ")) {
            val q = extractQuery(low.replace("google", ""))
            if (q.isNotBlank()) return AgentResult(webSearch(ctx, q), action = "Google • $q")
        }

        // --- Open any app ---
        if (low.contains("kholo") || low.contains("open") || low.contains("chalao")) {
            val name = extractQuery(low)
            if (name.isNotBlank()) {
                aliases[name]?.let { return AgentResult(openApp(ctx, name, it), action = "$name khula") }
                findAndOpenApp(ctx, name)?.let { return AgentResult(it, action = "$name khula") }
            }
            return AgentResult("$name naam ka app phone mein nahi mila")
        }

        return AgentResult("", needsBrain = true)
    }

    /** Executes an action chosen by the Gemini brain. */
    /** Phone ke andar jhaank kar asal settings/state padhta hai — sab local, koi AI call nahi. */
    private fun deviceInfo(ctx: Context): String {
        val sb = StringBuilder()
        sb.append("📱 ").append(android.os.Build.MANUFACTURER).append(" ").append(android.os.Build.MODEL)
            .append(" • Android ").append(android.os.Build.VERSION.RELEASE)
            .append(" (SDK ").append(android.os.Build.VERSION.SDK_INT).append(")\n")
        try {
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val charging = bm.isCharging
            sb.append("🔋 Battery: ").append(level).append("%")
                .append(if (charging) " (charging)" else "").append("\n")
        } catch (e: Exception) { }
        try {
            val stat = android.os.StatFs(android.os.Environment.getDataDirectory().path)
            val freeGb = stat.availableBytes / (1024.0 * 1024 * 1024)
            val totalGb = stat.totalBytes / (1024.0 * 1024 * 1024)
            sb.append("💾 Storage: ").append(String.format(Locale.ENGLISH, "%.1f GB free / %.0f GB", freeGb, totalGb)).append("\n")
        } catch (e: Exception) { }
        try {
            val bright = Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, -1)
            if (bright >= 0) sb.append("🔆 Brightness: ").append(bright).append("/255\n")
        } catch (e: Exception) { }
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val vol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            sb.append("🔊 Media volume: ").append(vol).append("/").append(max).append("\n")
        } catch (e: Exception) { }
        try {
            @Suppress("DEPRECATION")
            val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
            sb.append("📶 Wi-Fi: ").append(if (wm.isWifiEnabled) "ON" else "OFF").append("\n")
        } catch (e: Exception) { }
        val pkg = try { AgentAccessibilityService.instance?.currentPackage() } catch (e: Exception) { null }
        if (!pkg.isNullOrBlank() && pkg != ctx.packageName) {
            sb.append("🪟 Abhi khuli app: ").append(pkg.substringAfterLast('.')).append("\n")
        }
        return sb.toString().trim()
    }

    fun executeAction(ctx: Context, action: String, param: String): AgentResult {
        return when (action) {
            "open_app" -> {
                val pkg = aliases[param.lowercase(Locale.ROOT)]
                val r = if (pkg != null) openApp(ctx, param, pkg)
                    else findAndOpenApp(ctx, param.lowercase(Locale.ROOT)) ?: "$param naam ka app nahi mila"
                AgentResult(r, action = "$param khula")
            }
            "youtube_search" -> AgentResult(youtubeSearch(ctx, param), action = "YouTube • $param")
            "web_search" -> AgentResult(webSearch(ctx, param), action = "Google • $param")
            "dial" -> AgentResult(dialContact(ctx, param), action = "Call • $param")
            "whatsapp_chat" -> AgentResult(whatsappChat(ctx, param), action = "WhatsApp • $param")
            "alarm" -> AgentResult(setAlarm(ctx, param.lowercase(Locale.ROOT)), action = "Alarm set")
            "timer" -> AgentResult(setTimer(ctx, param.lowercase(Locale.ROOT)), action = "Timer set")
            "torch_on" -> AgentResult(torch(ctx, true), action = "Torch ON")
            "torch_off" -> AgentResult(torch(ctx, false), action = "Torch band")
            "volume_up" -> AgentResult(volume(ctx, true), action = "Volume zyada")
            "volume_down" -> AgentResult(volume(ctx, false), action = "Volume kam")
            "screenshot" -> screenshot()
            "read_screen" -> readScreen()
            "scroll_down" -> scroll(true)
            "scroll_up" -> scroll(false)
            "tap_text" -> tapLabel(param)
            "type_text" -> typeInto(param)
            "tap_number" -> param.toIntOrNull()?.let { tapNumber(it) }
                ?: AgentResult("Number samajh nahi aaya")
            "show_numbers" -> numbers(true)
            "hide_numbers" -> numbers(false)
            "recents" -> AgentResult(globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS, "Recent apps khol diye"), action = "Recents")
            "notifications" -> AgentResult(globalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS, "Notifications khol di"), action = "Notifications")
            "time" -> AgentResult("Abhi time hai " + SimpleDateFormat("hh:mm a", Locale.ENGLISH).format(Date()))
            "date" -> AgentResult("Aaj hai " + SimpleDateFormat("EEEE, dd MMMM yyyy", Locale.ENGLISH).format(Date()))
            "battery" -> {
                val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
                AgentResult("Battery hai " + bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + " percent")
            }
            "device_info" -> AgentResult(deviceInfo(ctx), action = "Device info")
            else -> AgentResult("Ye kaam abhi main nahi kar sakta")
        }
    }

    // ---------- tools ----------

    private fun screenshot(): AgentResult {
        val svc = AgentAccessibilityService.instance
            ?: return AgentResult("Screenshot ke liye Screen Control (Accessibility) ON karo — App Preferences se.")
        svc.takeScreenshot()
        return AgentResult("Screenshot le liya — Gallery ke 'PhoneAgent' folder mein milega", action = "Screenshot liya")
    }

    private fun readScreen(): AgentResult {
        val svc = AgentAccessibilityService.instance
            ?: return AgentResult("Screen padhne ke liye Screen Control (Accessibility) ON karo — App Preferences se.")
        val text = svc.screenText()
        return if (text.isBlank()) AgentResult("Screen par koi text nahi mila")
        else AgentResult("Screen par ye hai:\n$text")
    }

    private fun scroll(down: Boolean): AgentResult {
        val svc = AgentAccessibilityService.instance
            ?: return AgentResult("Scroll ke liye Screen Control (Accessibility) ON karo — App Preferences se.")
        val ok = svc.scrollScreen(down)
        return AgentResult(
            if (ok) (if (down) "Neeche scroll kar diya" else "Upar scroll kar diya") else "Scroll nahi ho paya",
            action = if (ok) "Scroll" else null
        )
    }

    // ---------- Voice Access layer helpers (v2.0) ----------

    /** Anchored number-tap patterns: "tap 5", "5 dabao", "number 5 dabao". */
    private fun tapNumberFromCommand(low: String): Int? {
        Regex("^(?:tap|press|click|dabao)\\s+(?:number\\s+)?(\\d{1,3})$").find(low)
            ?.let { return it.groupValues[1].toIntOrNull() }
        Regex("^(?:number|no\\.?|num)\\s*(\\d{1,3})(?:\\s*(?:dabao|tap|press))?$").find(low)
            ?.let { return it.groupValues[1].toIntOrNull() }
        Regex("^(\\d{1,3})\\s*(?:dabao|tap karo|press karo)$").find(low)
            ?.let { return it.groupValues[1].toIntOrNull() }
        return null
    }

    /** "tap Settings" / "Settings dabao" / "Settings par tap karo" -> "Settings" */
    private fun tapLabelFromCommand(low: String): String? {
        Regex("^(?:tap|press|click)\\s+(.+)$").find(low)?.let {
            return it.groupValues[1]
                .removePrefix("karo ")
                .removeSuffix(" karo").removeSuffix(" kar").trim()
        }
        Regex("^(.+?)\\s+(?:dabao|par tap karo|ko dabao|tap karo)$").find(low)?.let {
            return it.groupValues[1].trim()
        }
        return null
    }

    /** "likho Hello" / "type Hello" -> "Hello" (original case preserved). */
    private fun typeTextFromCommand(cmd: String): String? {
        val m = Regex("(?i)^(likho|type karo|type)\\s+(.+)$").find(cmd.trim()) ?: return null
        return m.groupValues[2].trim().ifBlank { null }
    }

    private fun numbers(on: Boolean): AgentResult {
        val svc = AgentAccessibilityService.instance
            ?: return AgentResult("Number labels ke liye Screen Control (Accessibility) ON karo — App Preferences se.")
        NumberLabels.setEnabled(svc, on)
        return AgentResult(
            if (on) "Number labels ON — screen ke har tappable item par number dikh raha hai. Ab bolo: '5 dabao'"
            else "Number labels band kar diye",
            action = if (on) "Numbers ON" else "Numbers OFF"
        )
    }

    private fun tapNumber(n: Int): AgentResult {
        val svc = AgentAccessibilityService.instance
            ?: return AgentResult("Number dabane ke liye Screen Control (Accessibility) ON karo — App Preferences se.")
        if (!NumberLabels.isEnabled()) NumberLabels.setEnabled(svc, true)
        val ok = NumberLabels.tapNumber(svc, n)
        return AgentResult(
            if (ok) "Number $n daba diya" else "Number $n wala item is screen par nahi mila",
            action = if (ok) "Tap #$n" else null
        )
    }

    private fun tapLabel(label: String): AgentResult {
        val svc = AgentAccessibilityService.instance
            ?: return AgentResult("Tap karne ke liye Screen Control (Accessibility) ON karo — App Preferences se.")
        val clean = label.trim()
        if (clean.isBlank()) return AgentResult("Kis par tap karun? Label bolo, jaise: 'Settings dabao'")
        val ok = svc.tapByText(clean)
        return AgentResult(
            if (ok) "'$clean' daba diya" else "Screen par '$clean' nahi mila",
            action = if (ok) "Tap • $clean" else null
        )
    }

    private fun typeInto(text: String): AgentResult {
        val svc = AgentAccessibilityService.instance
            ?: return AgentResult("Likhne ke liye Screen Control (Accessibility) ON karo — App Preferences se.")
        if (text.isBlank()) return AgentResult("Kya likhun? Text bolo, jaise: 'likho Hello'")
        val ok = svc.typeText(text)
        return AgentResult(
            if (ok) "Likh diya: $text" else "Koi text field nahi mila — pehle field par tap karo",
            action = if (ok) "Type • ${text.take(18)}" else null
        )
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

    /** Finds a contact's number; returns (displayName, rawNumber) or null. */
    private fun findContact(ctx: Context, name: String): Pair<String, String>? {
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
                        return dn to (c.getString(pi) ?: "")
                    }
                }
            }
        } catch (e: SecurityException) {
            return null
        }
        return null
    }

    private fun dialContact(ctx: Context, name: String): String {
        if (name.isBlank()) return "Kis ko call karun? Naam bolo, jaise: Mummy ko call karo"
        val found = findContact(ctx, name)
            ?: return "$name naam ka contact nahi mila (ya contacts permission nahi hai)"
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${found.second}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
        return "${found.first} ko call laga raha hoon — dialer khul gaya hai, call button dabao"
    }

    private fun whatsappChat(ctx: Context, name: String): String {
        if (name.isBlank()) return "Kis ko WhatsApp karun? Naam bolo, jaise: Rahul ko WhatsApp message karo"
        val found = findContact(ctx, name)
            ?: return "$name naam ka contact nahi mila (ya contacts permission nahi hai)"
        var digits = found.second.filter { it.isDigit() }
        if (digits.length == 10) digits = "91$digits"
        if (digits.length < 11) return "${found.first} ka number sahi nahi mila"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(intent)
            "${found.first} ki WhatsApp chat khol di — message likh kar bhej do"
        } catch (e: Exception) {
            "WhatsApp nahi khula"
        }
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
            val id = cm.cameraIdList.firstOrNull { cid ->
                cm.getCameraCharacteristics(cid).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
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
            "Iske liye Screen Control (Accessibility) ON karo — App Preferences se"
        }
    }
}
