package com.udai.agent

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ChatMsg(val fromUser: Boolean, val text: String, val action: String? = null)

val AccentOptions = linkedMapOf(
    "Blue" to Color(0xFF0B57D0),
    "Green" to Color(0xFF188038),
    "Purple" to Color(0xFF7C4DFF),
    "Orange" to Color(0xFFE8710A),
    "Tomato" to Color(0xFFFF6347)
)
private val GreenOk = Color(0xFF188038)

class MainActivity : ComponentActivity() {
    private var openMicTrigger by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.getBooleanExtra("open_mic", false) == true) openMicTrigger++
        setContent { UdaiAgentApp(openMicTrigger) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("open_mic", false)) openMicTrigger++
    }
}

fun isAccessibilityOn(ctx: Context): Boolean {
    val am = ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
    val list = am.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
    return list.any { it.resolveInfo.serviceInfo.packageName == ctx.packageName }
}

fun isAgentServiceRunning(ctx: Context): Boolean {
    return try {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        @Suppress("DEPRECATION")
        am.getRunningServices(50).any { it.service.className == AgentForegroundService::class.java.name }
    } catch (e: Exception) {
        Prefs.serviceOn(ctx)
    }
}

@Composable
fun UdaiAgentApp(openMicTrigger: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var screen by remember { mutableIntStateOf(0) } // 0 chat, 1 preferences
    var accentName by remember { mutableStateOf(Prefs.accent(ctx)) }
    var themeMode by remember { mutableStateOf(Prefs.themeMode(ctx)) }
    var ttsOn by remember { mutableStateOf(Prefs.ttsOn(ctx)) }
    var voiceLang by remember { mutableStateOf(Prefs.voiceLang(ctx)) }
    val accent = AccentOptions[accentName] ?: AccentOptions.getValue("Blue")

    // Pixel / Material You palette — teen theme modes: Light, Dark, AMOLED
    val bg = when (themeMode) {
        "Dark" -> Color(0xFF131314)
        "AMOLED" -> Color(0xFF000000)
        else -> Color(0xFFFFFFFF)
    }
    val surface = when (themeMode) {
        "Dark" -> Color(0xFF1E1F20)
        "AMOLED" -> Color(0xFF0B0B0B)
        else -> Color(0xFFF1F3F4)
    }
    val border = when (themeMode) {
        "Dark" -> Color(0xFF3C4043)
        "AMOLED" -> Color(0xFF262626)
        else -> Color(0xFFDADCE0)
    }
    val textMain = when (themeMode) {
        "Dark" -> Color(0xFFE3E3E3)
        "AMOLED" -> Color(0xFFF2F2F2)
        else -> Color(0xFF1F1F1F)
    }
    val textDim = when (themeMode) {
        "Dark", "AMOLED" -> Color(0xFF9AA0A6)
        else -> Color(0xFF5F6368)
    }
    val actionBg = when (themeMode) {
        "Dark" -> Color(0xFF1E3A2A)
        "AMOLED" -> Color(0xFF0E2A1A)
        else -> Color(0xFFE6F4EA)
    }
    val actionText = when (themeMode) {
        "Dark", "AMOLED" -> Color(0xFF7BD88F)
        else -> Color(0xFF137333)
    }

    var messages by remember {
        mutableStateOf(
            listOf(ChatMsg(false, "Namaste! Main Udai Agent hoon. Kaise madad kar sakta hoon?"))
        )
    }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var partial by remember { mutableStateOf("") }
    var serviceOn by remember { mutableStateOf(isAgentServiceRunning(ctx)) }
    var a11yOn by remember { mutableStateOf(isAccessibilityOn(ctx)) }
    var torchOn by remember { mutableStateOf(false) }

    // ---------- TTS ----------
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(ctx) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val r = engine?.setLanguage(Locale("hi", "IN"))
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    engine?.setLanguage(Locale.ENGLISH)
                }
            }
        }
        tts = engine
        onDispose { engine.shutdown() }
    }
    fun speak(text: String) {
        if (Prefs.ttsOn(ctx) && text.isNotBlank()) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "agent")
        }
    }
    fun addMsg(fromUser: Boolean, text: String, action: String? = null) {
        messages = messages + ChatMsg(fromUser, text, action)
    }

    // ---------- Command handling ----------
    fun startBubble() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx)) {
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, BubbleService::class.java))
            } catch (e: Exception) { }
        } else {
            AgentLog.step("Bubble ke liye overlay permission chahiye — chat ke Setup card se ON karo")
        }
    }

    fun stopBubble() {
        try { ctx.stopService(Intent(ctx, BubbleService::class.java)) } catch (e: Exception) { }
    }

    fun handleCommand(raw: String) {
        val command = raw.trim()
        if (command.isEmpty() || busy) return
        addMsg(true, command)
        busy = true
        val low = command.lowercase()

        // ---------- YouTube comment task (scripted multi-step flow) ----------
        if (low.contains("comment") && low.contains("youtube")) {
            val qMatch = Regex("par\\s+(.+?)\\s+search", RegexOption.IGNORE_CASE).find(command)
                ?: Regex("pe\\s+(.+?)\\s+search", RegexOption.IGNORE_CASE).find(command)
            val query = qMatch?.groupValues?.get(1)?.trim() ?: ""
            if (query.isBlank()) {
                busy = false
                addMsg(false, "Kis naam par search karke comment karun? Aise bolo: 'YouTube par Mister Indian Hacker search karke pehle video par comment kar do'")
                return
            }
            val quoted = Regex("[\"'“](.+?)[\"'”]").find(command)?.groupValues?.get(1)?.trim()
            val commentText = quoted?.ifBlank { null } ?: "Bahut badhiya video! 🔥 Keep it up!"
            startBubble()
            scope.launch {
                val reply = try {
                    StepExecutor.youtubeCommentFlow(ctx, query, commentText)
                } catch (e: Exception) {
                    AgentLog.fail("Error: ${e.message}")
                    "Task mein error aa gaya: ${e.message}"
                }
                if (AgentLog.running) AgentLog.done("Task khatam")
                stopBubble()
                busy = false
                addMsg(false, reply)
                speak(reply)
                a11yOn = isAccessibilityOn(ctx)
            }
            return
        }

        // ---------- Browser tasks ----------
        if (low.contains("browser") || low.contains("website")) {
            screen = 2
            busy = false
            val domain = Regex("([a-z0-9-]+\\.)+(com|in|co|org|net|io|dev)").find(low)?.value
            val reply = when {
                domain != null -> {
                    AgentWeb.loadUrl(domain)
                    "Browser khol diya — $domain load ho raha hai 🌐"
                }
                low.contains("search") -> {
                    val q = command.replace(Regex("(?i)browser|website|mein|par|search|karo|kholo|khol do"), "").trim()
                    if (q.isNotEmpty()) {
                        AgentWeb.search(q)
                        "Browser mein '$q' search kar raha hoon 🌐"
                    } else {
                        "Browser khol diya 🌐"
                    }
                }
                else -> "Browser khol diya 🌐 — address bar mein site likho, ya yahin command do."
            }
            addMsg(false, reply)
            speak(reply)
            return
        }

        scope.launch {
            val res = CommandEngine.execute(ctx, command)
            val multiStep = low.contains("karke") || low.contains("kholkar") ||
                low.contains("phir") || low.contains("uske baad")
            val final: AgentResult = if (!res.needsBrain) {
                res
            } else {
                val key = Prefs.geminiKey(ctx)
                if (key.isBlank()) {
                    AgentResult("Ye baat samajhne ke liye pehle App Preferences (gear icon) mein apna free Gemini API key daalo. Seedhe command abhi bhi chalenge — jaise 'YouTube kholo'.")
                } else if (multiStep) {
                    // Multi-step task → pehle PLAN banao, phir StepExecutor chalao
                    startBubble()
                    val out = when (val pr = GeminiBrain.plan(command, key, Prefs.model(ctx))) {
                        is PlanResult.Ok -> {
                            AgentLog.start("Plan: ${pr.reply}")
                            val okSteps = StepExecutor.runSteps(ctx, pr.steps)
                            AgentLog.done(if (okSteps) "Plan poora hua ✓" else "Plan adhoora raha")
                            AgentResult(
                                if (okSteps) "Ho gaya ✓ — ${pr.reply}"
                                else "Plan adhoora raha — neeche Live Log mein dekho kahan ruka."
                            )
                        }
                        is PlanResult.Error -> AgentResult("Plan nahi ban paya — ${pr.message}")
                    }
                    stopBubble()
                    out
                } else {
                    when (val br = GeminiBrain.decide(command, key, Prefs.model(ctx))) {
                        is BrainResult.Ok ->
                            if (br.decision.action == "answer") {
                                AgentResult(br.decision.reply.ifBlank { "Samajh nahi aaya." })
                            } else {
                                CommandEngine.executeAction(ctx, br.decision.action, br.decision.param)
                            }
                        is BrainResult.Error ->
                            AgentResult("API se jawab nahi aaya — ${br.message}")
                    }
                }
            }
            busy = false
            addMsg(false, final.reply, final.action)
            speak(final.reply)
            a11yOn = isAccessibilityOn(ctx)
        }
    }

    // ---------- In-app speech ----------
    val speech = remember {
        SpeechController(
            ctx,
            onPartial = { partial = it },
            onFinal = { text -> partial = ""; handleCommand(text) },
            onError = { msg -> addMsg(false, msg) },
            onListeningChange = { on -> listening = on; if (!on) partial = "" }
        )
    }
    DisposableEffect(Unit) { onDispose { speech.destroy() } }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }
    LaunchedEffect(Unit) {
        permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS))
    }
    LaunchedEffect(openMicTrigger) {
        if (openMicTrigger > 0) speech.start(Prefs.voiceLang(ctx))
    }

    // ---------- Updates ----------
    var updateInfo by remember { mutableStateOf<ReleaseInfo?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var updateProgress by remember { mutableStateOf<Int?>(null) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }
    var updateNote by remember { mutableStateOf("") }

    fun checkUpdates(manual: Boolean) {
        scope.launch {
            try {
                val info = UpdateManager.checkLatest()
                Prefs.setLastUpdateCheck(ctx, System.currentTimeMillis())
                if (info != null) {
                    updateInfo = info
                    showUpdateDialog = true
                } else if (manual) {
                    addMsg(false, "Tum latest version par ho ✓ (v${BuildConfig.VERSION_NAME})")
                }
            } catch (e: Exception) {
                if (manual) addMsg(false, "Update check nahi ho paya — internet check karo.")
            }
        }
    }
    LaunchedEffect(Unit) {
        if (Prefs.autoUpdate(ctx)) checkUpdates(false)
    }

    fun startUpdateDownload() {
        val info = updateInfo ?: return
        scope.launch {
            try {
                if (downloadedApk == null) {
                    updateProgress = 0
                    downloadedApk = UpdateManager.download(ctx, info) { p -> updateProgress = p }
                    updateProgress = null
                }
                val f = downloadedApk!!
                val started = UpdateManager.install(ctx, f)
                if (started) {
                    showUpdateDialog = false
                } else {
                    updateNote = "Pehle khule page par is app ko install ki permission 'Allow' karo, phir 'Install karo' dobara dabao."
                }
            } catch (e: Exception) {
                updateProgress = null
                updateNote = "Download fail ho gaya — internet check karke phir try karo."
            }
        }
    }

    MaterialTheme {
        Box(modifier = Modifier.fillMaxSize().background(bg)) {
            if (screen == 2) {
                BrowserScreen(
                    bg = bg, surface = surface, border = border,
                    textMain = textMain, textDim = textDim,
                    accent = accent,
                    onBack = { screen = 0 }
                )
            } else if (screen == 0) {
                ChatScreen(
                    ctx = ctx,
                    accent = accent, surface = surface, border = border,
                    textMain = textMain, textDim = textDim,
                    actionBg = actionBg, actionText = actionText,
                    messages = messages, input = input,
                    onInputChange = { input = it },
                    busy = busy, listening = listening, partial = partial,
                    serviceOn = serviceOn, a11yOn = a11yOn,
                    onOpenPrefs = { screen = 1 },
                    onSend = { val t = input; input = ""; handleCommand(t) },
                    onMic = { speech.start(Prefs.voiceLang(ctx)) },
                    onTool = { tool -> handleCommand(tool) },
                    onChip = { chip ->
                        when (chip) {
                            "youtube" -> handleCommand("YouTube kholo")
                            "whatsapp" -> handleCommand("WhatsApp kholo")
                            "call" -> { addMsg(false, "Kis ko call karun? Naam bolo."); speech.start(Prefs.voiceLang(ctx)) }
                            "alarm" -> { addMsg(false, "Alarm ka time bolo — jaise '7 baje ka alarm'."); speech.start(Prefs.voiceLang(ctx)) }
                            "torch" -> { torchOn = !torchOn; handleCommand(if (torchOn) "torch jalao" else "torch band karo") }
                        }
                    },
                    onSetupA11y = {
                        ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    },
                    onSetupService = {
                        ContextCompat.startForegroundService(ctx, Intent(ctx, AgentForegroundService::class.java))
                        Prefs.setServiceOn(ctx, true)
                        serviceOn = true
                    },
                    onSetupBubble = {
                        val uri = Uri.parse("package:" + ctx.packageName)
                        ctx.startActivity(
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, uri)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                )
            } else {
                PreferencesScreen(
                    ctx = ctx,
                    accent = accent, surface = surface, border = border,
                    textMain = textMain, textDim = textDim,
                    accentName = accentName,
                    onAccentChange = { name -> accentName = name; Prefs.setAccent(ctx, name) },
                    themeMode = themeMode,
                    onThemeChange = { m -> themeMode = m; Prefs.setThemeMode(ctx, m) },
                    ttsOn = ttsOn,
                    onTtsChange = { on -> ttsOn = on; Prefs.setTtsOn(ctx, on) },
                    voiceLang = voiceLang,
                    onVoiceLangChange = { l -> voiceLang = l; Prefs.setVoiceLang(ctx, l) },
                    serviceOn = serviceOn,
                    onServiceChange = { on ->
                        if (on) {
                            ContextCompat.startForegroundService(ctx, Intent(ctx, AgentForegroundService::class.java))
                        } else {
                            ctx.stopService(Intent(ctx, AgentForegroundService::class.java))
                        }
                        Prefs.setServiceOn(ctx, on)
                        serviceOn = on
                    },
                    a11yOn = a11yOn,
                    onOpenA11y = {
                        ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    },
                    onRefreshA11y = { a11yOn = isAccessibilityOn(ctx) },
                    onCheckUpdates = { checkUpdates(true) },
                    hasUpdate = updateInfo != null,
                    onShowUpdate = { showUpdateDialog = true },
                    onBack = { screen = 0; a11yOn = isAccessibilityOn(ctx) }
                )
            }
        }

        if (showUpdateDialog) {
            val info = updateInfo
            AlertDialog(
                onDismissRequest = { if (updateProgress == null) showUpdateDialog = false },
                title = { Text(if (info != null) "Naya update: v${info.version}" else "Update") },
                text = {
                    Column {
                        if (info != null && info.notes.isNotBlank()) {
                            Text(info.notes.take(400), fontSize = 13.sp)
                            Spacer(Modifier.height(8.dp))
                        }
                        if (updateProgress != null) {
                            Text("Download ho raha hai... $updateProgress%", fontSize = 13.sp)
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { (updateProgress ?: 0) / 100f },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else if (updateNote.isNotBlank()) {
                            Text(updateNote, fontSize = 13.sp)
                        } else {
                            Text("Size: ${((info?.sizeBytes ?: 0) / 1024)} KB — app ke andar hi download aur install hoga.", fontSize = 13.sp)
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { startUpdateDownload() },
                        enabled = updateProgress == null,
                        colors = ButtonDefaults.buttonColors(containerColor = accent)
                    ) { Text(if (downloadedApk != null) "Install karo" else "Update karo", color = Color.White) }
                },
                dismissButton = {
                    TextButton(onClick = { showUpdateDialog = false }, enabled = updateProgress == null) {
                        Text("Baad mein")
                    }
                }
            )
        }
    }
}

@Composable
fun ChatScreen(
    ctx: Context,
    accent: Color, surface: Color, border: Color, textMain: Color, textDim: Color,
    actionBg: Color, actionText: Color,
    messages: List<ChatMsg>,
    input: String, onInputChange: (String) -> Unit,
    busy: Boolean, listening: Boolean, partial: String,
    serviceOn: Boolean, a11yOn: Boolean,
    onOpenPrefs: () -> Unit, onSend: () -> Unit, onMic: () -> Unit,
    onTool: (String) -> Unit, onChip: (String) -> Unit,
    onSetupA11y: () -> Unit, onSetupService: () -> Unit, onSetupBubble: () -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }
    LaunchedEffect(AgentLog.entries.size) {
        if (AgentLog.entries.isNotEmpty()) {
            val idx = messages.size + (if (busy) 1 else 0) + (if (listening) 1 else 0)
            try { listState.animateScrollToItem(idx) } catch (e: Exception) { }
        }
    }
    val micGranted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    val bubbleGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx)
    val setupDone = micGranted && a11yOn && serviceOn && bubbleGranted
    var menuOpen by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        // Slim flat header (approved design)
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = "Udai Agent logo",
                modifier = Modifier.size(34.dp).clip(CircleShape).background(Color.Black)
            )
            Spacer(Modifier.width(9.dp))
            Text("Udai Agent", color = textMain, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text(
                if (serviceOn) "● ON" else "○ OFF",
                color = if (serviceOn) GreenOk else textDim,
                fontSize = 13.sp, fontWeight = FontWeight.Bold
            )
            IconButton(onClick = onOpenPrefs) {
                Icon(Icons.Filled.Settings, contentDescription = "App Preferences", tint = textDim)
            }
        }

        // Compact setup card (sirf jab setup baaki ho)
        if (!setupDone) {
            Surface(color = surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    SetupRow("Mic permission", micGranted, textMain, textDim, accent, null)
                    SetupRow("Screen Control (YouTube auto-play)", a11yOn, textMain, textDim, accent) { onSetupA11y() }
                    SetupRow("Hamesha ON mode", serviceOn, textMain, textDim, accent) { onSetupService() }
                    SetupRow("Floating bubble (doosri app par live status)", bubbleGranted, textMain, textDim, accent) { onSetupBubble() }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        // Conversation — poori screen bharti hai, koi khali gap nahi
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(9.dp),
            contentPadding = PaddingValues(vertical = 4.dp)
        ) {
            items(messages) { m ->
                if (m.fromUser) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Surface(
                            color = accent,
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.widthIn(max = 300.dp)
                        ) {
                            Text(
                                m.text, color = Color.White, fontSize = 15.sp,
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)
                            )
                        }
                    }
                } else {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Image(
                            painter = painterResource(R.drawable.ic_launcher_foreground),
                            contentDescription = null,
                            modifier = Modifier.size(27.dp).clip(CircleShape).background(Color.Black)
                        )
                        Spacer(Modifier.width(7.dp))
                        Column(modifier = Modifier.widthIn(max = 300.dp)) {
                            Surface(color = surface, shape = RoundedCornerShape(20.dp)) {
                                Text(
                                    m.text, color = textMain, fontSize = 15.sp,
                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)
                                )
                            }
                            if (m.action != null) {
                                Spacer(Modifier.height(5.dp))
                                Surface(color = actionBg, shape = RoundedCornerShape(50)) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = actionText, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text(m.action, color = actionText, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (busy) {
                item { Text("Kaam kar raha hoon...", color = accent, fontSize = 13.sp) }
            }
            if (listening) {
                item {
                    Text(
                        "🎤 Sun raha hoon... $partial",
                        color = accent, fontSize = 13.sp, fontWeight = FontWeight.Medium
                    )
                }
            }
            if (AgentLog.entries.isNotEmpty()) {
                item {
                    Surface(color = surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (AgentLog.running) "🔴 LIVE LOG — agent kya kar raha hai" else "📋 Activity Log",
                                    color = textMain, fontSize = 12.sp, fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    "Saaf karo", color = accent, fontSize = 11.5.sp,
                                    modifier = Modifier.clickable { AgentLog.clear() }
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            AgentLog.entries.takeLast(9).forEach { line ->
                                Text(line, color = textDim, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        // Shortcut chips — input ke seedha upar
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ShortcutChip("YouTube", Icons.Filled.SmartDisplay, surface, border, textMain) { onChip("youtube") }
            ShortcutChip("WhatsApp", Icons.Filled.Chat, surface, border, textMain) { onChip("whatsapp") }
            ShortcutChip("Call", Icons.Filled.Call, surface, border, textMain) { onChip("call") }
            ShortcutChip("Alarm", Icons.Filled.Alarm, surface, border, textMain) { onChip("alarm") }
            ShortcutChip("Torch", Icons.Filled.FlashlightOn, surface, border, textMain) { onChip("torch") }
        }

        // Pill input bar (Gemini style) + blue voice button
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(bottom = 12.dp)
        ) {
            Surface(color = surface, shape = RoundedCornerShape(50), modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.Add, contentDescription = "Tools", tint = textDim)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Screenshot lo") },
                                onClick = { menuOpen = false; onTool("screenshot lo") }
                            )
                            DropdownMenuItem(
                                text = { Text("Screen par kya hai padho") },
                                onClick = { menuOpen = false; onTool("screen par kya hai") }
                            )
                            DropdownMenuItem(
                                text = { Text("Neeche scroll karo") },
                                onClick = { menuOpen = false; onTool("scroll karo") }
                            )
                        }
                    }
                    TextField(
                        value = input,
                        onValueChange = onInputChange,
                        placeholder = { Text("Command likho ya bolo...", color = textDim, fontSize = 14.sp) },
                        modifier = Modifier.weight(1f),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            focusedTextColor = textMain,
                            unfocusedTextColor = textMain,
                            cursorColor = accent
                        ),
                        singleLine = true
                    )
                    if (input.isNotBlank()) {
                        IconButton(onClick = onSend) {
                            Icon(Icons.Filled.Send, contentDescription = "Send", tint = accent)
                        }
                    } else {
                        IconButton(onClick = onMic) {
                            Icon(Icons.Filled.Mic, contentDescription = "Voice", tint = textDim)
                        }
                    }
                }
            }
            Spacer(Modifier.width(9.dp))
            Surface(
                color = if (listening) Color(0xFFD93025) else accent,
                shape = CircleShape,
                modifier = Modifier.size(52.dp).clickable { onMic() }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Mic, contentDescription = "Bolkar command do", tint = Color.White, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}

@Composable
fun SetupRow(label: String, done: Boolean, textMain: Color, textDim: Color, accent: Color, onAction: (() -> Unit)?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
    ) {
        Icon(
            if (done) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (done) GreenOk else textDim,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(7.dp))
        Text(label, color = textMain, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
        if (!done && onAction != null) {
            TextButton(onClick = onAction) { Text("ON karo", fontSize = 12.sp, color = accent) }
        }
    }
}

@Composable
fun ShortcutChip(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, surface: Color, border: Color, textMain: Color, onClick: () -> Unit) {
    Surface(
        color = surface,
        shape = RoundedCornerShape(50),
        modifier = Modifier.border(1.dp, border, RoundedCornerShape(50)).clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = label, tint = textMain, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, color = textMain, fontSize = 13.sp)
        }
    }
}

@Composable
fun PreferencesScreen(
    ctx: Context,
    accent: Color, surface: Color, border: Color, textMain: Color, textDim: Color,
    accentName: String, onAccentChange: (String) -> Unit,
    themeMode: String, onThemeChange: (String) -> Unit,
    ttsOn: Boolean, onTtsChange: (Boolean) -> Unit,
    voiceLang: String, onVoiceLangChange: (String) -> Unit,
    serviceOn: Boolean, onServiceChange: (Boolean) -> Unit,
    a11yOn: Boolean, onOpenA11y: () -> Unit, onRefreshA11y: () -> Unit,
    onCheckUpdates: () -> Unit, hasUpdate: Boolean, onShowUpdate: () -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var keyText by remember { mutableStateOf(Prefs.geminiKey(ctx)) }
    var modelPref by remember { mutableStateOf(Prefs.model(ctx)) }
    var apiStatus by remember { mutableStateOf("") }
    var apiOk by remember { mutableStateOf<Boolean?>(null) }
    var testing by remember { mutableStateOf(false) }
    var fetchedRaw by remember { mutableStateOf(Prefs.fetchedModels(ctx)) }
    var loadingModels by remember { mutableStateOf(false) }
    val fetchedList = fetchedRaw.lines().filter { it.isNotBlank() }.map { line ->
        val p = line.split("\t"); p[0] to p.getOrElse(1) { p[0] }
    }
    val modelChoices = if (fetchedList.isNotEmpty()) listOf("Auto" to "Auto") + fetchedList else ModelOptions
    var autoUpdate by remember { mutableStateOf(Prefs.autoUpdate(ctx)) }
    val lastCheck = Prefs.lastUpdateCheck(ctx)

    LaunchedEffect(Unit) { onRefreshA11y() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 6.dp)
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = textMain)
                }
                Text("App Preferences", color = textMain, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        item {
            PrefCard("Appearance", surface, textMain) {
                Text("Accent color", color = textDim, fontSize = 13.sp)
                Spacer(Modifier.height(9.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AccentOptions.forEach { (name, color) ->
                        Box(
                            modifier = Modifier.size(36.dp).clip(CircleShape).background(color)
                                .clickable { onAccentChange(name) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (name == accentName) {
                                Icon(Icons.Filled.Check, contentDescription = name, tint = Color.White, modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("Theme mode", color = textDim, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                ThemeOptionRow("Light", "Halka safed theme — din ke liye", themeMode == "Light", accent, textMain, textDim) { onThemeChange("Light") }
                ThemeOptionRow("Dark", "Gehra gray theme — raat ke liye", themeMode == "Dark", accent, textMain, textDim) { onThemeChange("Dark") }
                ThemeOptionRow("AMOLED", "Pure black theme — battery bachata hai", themeMode == "AMOLED", accent, textMain, textDim) { onThemeChange("AMOLED") }
            }
        }

        item {
            PrefCard("Voice", surface, textMain) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Bolne ki bhasha", color = textMain, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    LangChip("Hindi", voiceLang == "hi", accent, surface, textMain) { onVoiceLangChange("hi") }
                    Spacer(Modifier.width(8.dp))
                    LangChip("English", voiceLang == "en", accent, surface, textMain) { onVoiceLangChange("en") }
                }
                PrefSwitchRow("Jawab bolkar sunao (TTS)", ttsOn, accent, textMain) { onTtsChange(it) }
            }
        }

        item {
            PrefCard("Agent", surface, textMain) {
                PrefSwitchRow("Hamesha ON mode", serviceOn, accent, textMain) { onServiceChange(it) }
                Text("Notification se agent hamesha ek tap door rahega", color = textDim, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Screen Control", color = textMain, fontSize = 14.sp)
                        Text("YouTube auto-play, screenshot, scroll ke liye", color = textDim, fontSize = 12.sp)
                    }
                    Surface(color = if (a11yOn) actionBgLight() else surface, shape = RoundedCornerShape(50)) {
                        Text(
                            if (a11yOn) "Enabled ●" else "OFF",
                            color = if (a11yOn) Color(0xFF137333) else textDim,
                            fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = onOpenA11y,
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        shape = RoundedCornerShape(20.dp)
                    ) { Text("Settings", color = Color.White, fontSize = 12.sp) }
                }
                PrefSwitchRow("Auto update check (app khulne par)", autoUpdate, accent, textMain) {
                    autoUpdate = it; Prefs.setAutoUpdate(ctx, it)
                }
            }
        }

        item {
            PrefCard("Gemini API", surface, textMain) {
                Text("API Key", color = textDim, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = keyText,
                    onValueChange = { keyText = it },
                    placeholder = { Text("AIza...") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = textMain, unfocusedTextColor = textMain,
                        focusedBorderColor = accent, unfocusedBorderColor = border
                    ),
                    shape = RoundedCornerShape(50)
                )
                Spacer(Modifier.height(10.dp))
                Text("Model select karo", color = textDim, fontSize = 13.sp)
                Spacer(Modifier.height(7.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    modelChoices.forEach { (id, label) ->
                        LangChip(label, modelPref == id, accent, surface, textMain) {
                            modelPref = id
                            Prefs.setModel(ctx, id)
                            apiStatus = ""
                            apiOk = null
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        fetchedList.isNotEmpty() ->
                            "Ye ${fetchedList.size} models tumhari API key se live aaye hain." +
                                if (modelPref == "Auto") " Auto: jo model pehle jawab de, wahi chalega."
                                else " Sirf yahi model chalega — Test API se check kar lo."
                        modelPref == "Auto" ->
                            "Auto: jo model pehle jawab de, wahi chalega. Apni key ke asli models dekhne ke liye neeche 'Models load karo' dabao."
                        else -> "Sirf yahi model chalega — Test API se pehle check kar lo."
                    },
                    color = textDim, fontSize = 11.sp
                )
                Spacer(Modifier.height(9.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            Prefs.setGeminiKey(ctx, keyText)
                            apiStatus = "Key save ho gayi ✓"
                            apiOk = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        shape = RoundedCornerShape(50)
                    ) { Text("Save", color = Color.White) }
                    OutlinedButton(
                        onClick = {
                            Prefs.setGeminiKey(ctx, keyText)
                            testing = true
                            apiStatus = "Test ho raha hai..."
                            apiOk = null
                            scope.launch {
                                when (val r = GeminiBrain.test(keyText, modelPref)) {
                                    is BrainResult.Ok -> {
                                        apiStatus = "● Connected — ${r.model} jawab de raha hai"
                                        apiOk = true
                                    }
                                    is BrainResult.Error -> {
                                        apiStatus = r.message
                                        apiOk = false
                                    }
                                }
                                testing = false
                            }
                        },
                        enabled = !testing,
                        shape = RoundedCornerShape(50)
                    ) { Text("Test API", color = accent) }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        Prefs.setGeminiKey(ctx, keyText)
                        loadingModels = true
                        apiStatus = "Models load ho rahe hain..."
                        apiOk = null
                        scope.launch {
                            when (val r = GeminiBrain.listModels(keyText)) {
                                is ModelsResult.Ok -> {
                                    val raw = r.models.joinToString("\n") { "${it.first}\t${it.second}" }
                                    Prefs.setFetchedModels(ctx, raw)
                                    fetchedRaw = raw
                                    if (modelPref != "Auto" && r.models.none { it.first == modelPref }) {
                                        modelPref = "Auto"
                                        Prefs.setModel(ctx, "Auto")
                                    }
                                    apiStatus = "✓ ${r.models.size} models mil gaye — upar se select karo"
                                    apiOk = true
                                }
                                is ModelsResult.Error -> {
                                    apiStatus = r.message
                                    apiOk = false
                                }
                            }
                            loadingModels = false
                        }
                    },
                    enabled = !loadingModels,
                    shape = RoundedCornerShape(50)
                ) { Text(if (loadingModels) "Load ho raha hai..." else "🔄 Is key ke models load karo", color = accent) }
                if (apiStatus.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        apiStatus,
                        color = when (apiOk) { true -> GreenOk; false -> Color(0xFFD93025); null -> textDim },
                        fontSize = 12.sp
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text("Free key: aistudio.google.com — key sirf tumhare phone mein rehti hai.", color = textDim, fontSize = 11.sp)
            }
        }

        item {
            PrefCard("Updates", surface, textMain) {
                Text("Version ${BuildConfig.VERSION_NAME}", color = textMain, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(
                    if (lastCheck > 0) "Last checked: " + SimpleDateFormat("dd MMM, hh:mm a", Locale.ENGLISH).format(Date(lastCheck))
                    else "Abhi tak check nahi hua",
                    color = textDim, fontSize = 12.sp
                )
                Spacer(Modifier.height(9.dp))
                Button(
                    onClick = if (hasUpdate) onShowUpdate else onCheckUpdates,
                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (hasUpdate) "Naya update uplabdh hai — Update karo" else "Check for updates",
                        color = Color.White
                    )
                }
            }
        }

        item {
            Text(
                "App Preferences • v${BuildConfig.VERSION_NAME} • AI Assistant",
                color = textDim, fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

private fun actionBgLight() = Color(0xFFE6F4EA)

val ModelOptions = listOf(
    "Auto" to "Auto",
    "gemini-2.5-flash" to "2.5 Flash",
    "gemini-2.5-pro" to "2.5 Pro",
    "gemini-2.0-flash" to "2.0 Flash",
    "gemini-1.5-flash" to "1.5 Flash"
)

@Composable
fun ThemeOptionRow(
    label: String, desc: String, selected: Boolean,
    accent: Color, textMain: Color, textDim: Color, onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 6.dp)
    ) {
        Icon(
            if (selected) Icons.Filled.RadioButtonChecked else Icons.Filled.RadioButtonUnchecked,
            contentDescription = label,
            tint = if (selected) accent else textDim,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column {
            Text(label, color = textMain, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            Text(desc, color = textDim, fontSize = 11.5.sp)
        }
    }
}

@Composable
fun PrefCard(title: String, surface: Color, textMain: Color, content: @Composable ColumnScope.() -> Unit) {
    Surface(color = surface, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, color = textMain, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(9.dp))
            content()
        }
    }
}

@Composable
fun PrefSwitchRow(label: String, checked: Boolean, accent: Color, textMain: Color, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
    ) {
        Text(label, color = textMain, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = accent,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color(0xFF80868B)
            )
        )
    }
}

@Composable
fun LangChip(label: String, selected: Boolean, accent: Color, surface: Color, textMain: Color, onClick: () -> Unit) {
    Surface(
        color = if (selected) accent else surface,
        shape = RoundedCornerShape(50),
        modifier = Modifier.clickable { onClick() }
    ) {
        Text(
            label,
            color = if (selected) Color.White else textMain,
            fontSize = 12.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}
