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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val AccentOptions = linkedMapOf(
    "Blue" to Color(0xFF015FAA),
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
        setContent { PhoneAgentApp(openMicTrigger) }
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
fun PhoneAgentApp(openMicTrigger: Int) {
    val ctx = LocalContext.current
    var accentName by remember { mutableStateOf(Prefs.accent(ctx)) }
    var themeMode by remember { mutableStateOf(Prefs.themeMode(ctx)) }
    var dynamicColor by remember { mutableStateOf(Prefs.dynamicColor(ctx)) }
    val accent = AccentOptions[accentName] ?: AccentOptions.getValue("Blue")

    PhoneAgentTheme(themeMode = themeMode, accent = accent, dynamicColor = dynamicColor) {
        val scheme = MaterialTheme.colorScheme
        AgentContent(
            openMicTrigger = openMicTrigger,
            bg = scheme.background,
            surface = scheme.surfaceVariant,
            innerSurface = scheme.surface,
            border = scheme.outlineVariant,
            textMain = scheme.onBackground,
            textDim = scheme.onSurfaceVariant,
            accent = scheme.primary,
            dark = themeMode != "Light",
            accentName = accentName,
            onAccentChange = { name -> accentName = name; Prefs.setAccent(ctx, name) },
            themeMode = themeMode,
            onThemeChange = { m -> themeMode = m; Prefs.setThemeMode(ctx, m) },
            dynamicColor = dynamicColor,
            onDynamicColorChange = { on -> dynamicColor = on; Prefs.setDynamicColor(ctx, on) }
        )
    }
}

@Composable
fun AgentContent(
    openMicTrigger: Int,
    bg: Color, surface: Color, innerSurface: Color, border: Color,
    textMain: Color, textDim: Color, accent: Color, dark: Boolean,
    accentName: String, onAccentChange: (String) -> Unit,
    themeMode: String, onThemeChange: (String) -> Unit,
    dynamicColor: Boolean, onDynamicColorChange: (Boolean) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var screen by remember { mutableIntStateOf(0) } // 0 chat, 1 preferences, 2 browser, 3 workflows
    var ttsOn by remember { mutableStateOf(Prefs.ttsOn(ctx)) }
    var voiceLang by remember { mutableStateOf(Prefs.voiceLang(ctx)) }
    var appLang by remember { mutableStateOf(Prefs.appLang(ctx)) }
    val S = Strings.of(appLang)

    val actionBg = if (dark) Color(0xFF1E3A2A) else Color(0xFFE6F4EA)
    val actionText = if (dark) Color(0xFF7BD88F) else Color(0xFF137333)

    val greeting = if (appLang == "en") "Hello! I'm Phone Agent. Tell me — what should I do?"
        else "Namaste! Main Phone Agent hoon. Bolo, kya karna hai?"
    val items = remember {
        mutableStateListOf<ChatItem>(ChatItem.AssistantText(ChatIds.next(), greeting))
    }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var partial by remember { mutableStateOf("") }
    var serviceOn by remember { mutableStateOf(isAgentServiceRunning(ctx)) }
    var a11yOn by remember { mutableStateOf(isAccessibilityOn(ctx)) }
    var torchOn by remember { mutableStateOf(false) }
    var runJob by remember { mutableStateOf<Job?>(null) }
    val pendingApproval by ApprovalGate.pending

    // ---------- TTS (v3.0: realistic awaaz — phone ki sabse achhi voice khud chunti hai) ----------
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    var ttsVoices by remember { mutableStateOf<List<String>>(emptyList()) }
    var ttsVoice by remember { mutableStateOf(Prefs.ttsVoice(ctx)) }

    fun applyTtsVoice(engine: TextToSpeech) {
        val langCode = Prefs.voiceLang(ctx)
        val locale = if (langCode == "en") Locale("en", "IN") else Locale("hi", "IN")
        val r = engine.setLanguage(locale)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.ENGLISH)
        }
        try {
            val lang = if (langCode == "en") "en" else "hi"
            val candidates = engine.voices.filter { v ->
                v.locale.language == lang && !(v.features?.contains("notInstalled") ?: false)
            }
            ttsVoices = candidates.sortedByDescending { it.quality }.map { it.name }
            val chosen = candidates.firstOrNull { it.name == Prefs.ttsVoice(ctx) }
                ?: candidates.sortedWith(
                    compareBy(
                        { v: android.speech.tts.Voice -> if (v.locale.country == "IN") 1 else 0 },
                        { v: android.speech.tts.Voice -> v.quality }
                    )
                ).lastOrNull()
            if (chosen != null) engine.voice = chosen
        } catch (e: Exception) { }
        engine.setPitch(1.0f)
        engine.setSpeechRate(0.97f)
    }

    DisposableEffect(Unit) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(ctx) { status ->
            if (status == TextToSpeech.SUCCESS) engine?.let { applyTtsVoice(it) }
        }
        tts = engine
        onDispose { engine.shutdown() }
    }
    fun speak(text: String) {
        if (!Prefs.ttsOn(ctx) || text.isBlank()) return
        val e = tts ?: return
        // Emoji/symbols hatao aur lambe jawab sentences mein todkar chhote
        // pauses ke saath bolo — awaaz zyada natural lagti hai.
        val clean = text.replace(Regex("[\\p{So}]"), "").replace(Regex("\\s+"), " ").trim()
        if (clean.isBlank()) return
        val parts = clean.split(Regex("(?<=[.!?।])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size <= 1 || clean.length <= 140) {
            e.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "agent")
        } else {
            e.speak(parts.first(), TextToSpeech.QUEUE_FLUSH, null, "agent0")
            parts.drop(1).forEachIndexed { i, p ->
                e.playSilentUtterance(140, TextToSpeech.QUEUE_ADD, "pause$i")
                e.speak(p, TextToSpeech.QUEUE_ADD, null, "agent${i + 1}")
            }
        }
    }
    fun addAssistant(text: String, action: String? = null) {
        items += ChatItem.AssistantText(ChatIds.next(), text, action)
    }
    fun newRunBlock(heading: String, thinking: String = ""): ChatItem.RunBlock {
        val b = ChatItem.RunBlock(ChatIds.next(), heading, thinking)
        items += b
        return b
    }
    fun reporterFor(block: ChatItem.RunBlock): StepReporter = object : StepReporter {
        override fun onStepStart(index: Int, step: AgentStep, title: String) {
            block.startTool("step-$index", title)
        }
        override fun onStepApprovalNeeded(index: Int, step: AgentStep) {
            block.tool("step-$index")?.status = ToolStatus.APPROVAL_NEEDED
        }
        override fun onStepApprovalResult(index: Int, step: AgentStep, approved: Boolean) {
            block.tool("step-$index")?.status = if (approved) ToolStatus.APPROVED else ToolStatus.REJECTED
        }
        override fun onStepEnd(index: Int, step: AgentStep, ok: Boolean) {
            block.finishTool("step-$index", ok)
        }
    }

    // ---------- Bubble ----------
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

    // ---------- Workflow replay (bina LLM) ----------
    fun replayWorkflow(wf: Workflow) {
        if (busy) return
        busy = true
        val block = newRunBlock(
            "Saved workflow",
            "Pehle se save workflow mila: '${wf.name}' — bina AI ke replay kar raha hoon."
        )
        startBubble()
        runJob = scope.launch {
            StepExecutor.reporter = reporterFor(block)
            val ok = try {
                StepExecutor.runSteps(ctx, wf.steps, ActionOrigin.REPLAY)
            } catch (e: Exception) {
                AgentLog.fail("Error: ${e.message}")
                false
            }
            StepExecutor.reporter = null
            block.overall = if (ok) ToolStatus.DONE else ToolStatus.FAILED
            if (AgentLog.running) AgentLog.done(if (ok) "Workflow replay poora" else "Workflow replay adhoora")
            stopBubble()
            busy = false
            val reply = if (ok) {
                "Ho gaya ✓ — saved workflow '${wf.name}' replay kar diya (bina AI kharch ke)."
            } else {
                "Workflow replay adhoora raha — Live Log mein dekho kahan ruka."
            }
            addAssistant(reply)
            speak(reply)
            a11yOn = isAccessibilityOn(ctx)
        }
    }

    // ---------- Command handling ----------
    fun handleCommand(raw: String) {
        val command = raw.trim()
        if (command.isEmpty() || busy) return
        items += ChatItem.UserText(ChatIds.next(), command)
        val low = command.lowercase()

        // 1) Saved workflow? (FoneClaw: WorkflowAgent pehle try karta hai)
        WorkflowStore.match(ctx, command)?.let { wf ->
            replayWorkflow(wf)
            return
        }

        busy = true

        // 2) YouTube comment task (scripted multi-step flow)
        if (low.contains("comment") && low.contains("youtube")) {
            val qMatch = Regex("par\\s+(.+?)\\s+search", RegexOption.IGNORE_CASE).find(command)
                ?: Regex("pe\\s+(.+?)\\s+search", RegexOption.IGNORE_CASE).find(command)
            val query = qMatch?.groupValues?.get(1)?.trim() ?: ""
            if (query.isBlank()) {
                busy = false
                addAssistant("Kis naam par search karke comment karun? Aise bolo: 'YouTube par Mister Indian Hacker search karke pehle video par comment kar do'")
                return
            }
            val quoted = Regex("[\"'“](.+?)[\"'”]").find(command)?.groupValues?.get(1)?.trim()
            val commentText = quoted?.ifBlank { null } ?: "Bahut badhiya video! 🔥 Keep it up!"
            val block = newRunBlock("YouTube comment", "Scripted flow chal raha hai — koi AI kharch nahi.")
            val tool = block.startTool("comment", "YouTube comment: '$query'")
            startBubble()
            runJob = scope.launch {
                val reply = try {
                    StepExecutor.youtubeCommentFlow(ctx, query, commentText)
                } catch (e: Exception) {
                    AgentLog.fail("Error: ${e.message}")
                    "Task mein error aa gaya: ${e.message}"
                }
                val posted = reply.contains("post kar diya")
                tool.status = if (posted) ToolStatus.DONE else ToolStatus.FAILED
                block.overall = if (posted) ToolStatus.DONE else ToolStatus.FAILED
                if (AgentLog.running) AgentLog.done("Task khatam")
                stopBubble()
                busy = false
                addAssistant(reply)
                if (posted) {
                    items += ChatItem.WorkflowSavePrompt(
                        ChatIds.next(), command,
                        listOf(AgentStep(action = "youtube_comment", query = query, text = commentText))
                    )
                }
                speak(reply)
                a11yOn = isAccessibilityOn(ctx)
            }
            return
        }

        // 3) Browser tasks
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
            addAssistant(reply)
            speak(reply)
            return
        }

        // 4) Local deterministic layer -> brain (screen-aware) -> planner
        runJob = scope.launch {
            val res = CommandEngine.execute(ctx, command)
            if (!res.needsBrain) {
                busy = false
                addAssistant(res.reply, res.action)
                speak(res.reply)
                a11yOn = isAccessibilityOn(ctx)
                return@launch
            }
            val key = Prefs.geminiKey(ctx)
            if (key.isBlank()) {
                busy = false
                addAssistant("Ye baat samajhne ke liye pehle App Preferences (gear icon) mein apna free Gemini API key daalo. Seedhe command abhi bhi chalenge — jaise 'YouTube kholo'.")
                return@launch
            }
            val multiStep = low.contains("karke") || low.contains("kholkar") ||
                low.contains("phir") || low.contains("uske baad")

            if (multiStep) {
                val block = newRunBlock("Plan", "Plan bana raha hoon…")
                startBubble()
                val out = when (val pr = GeminiBrain.plan(command, key, Prefs.model(ctx), Prefs.autoModel(ctx), appLang)) {
                    is PlanResult.Ok -> {
                        block.thinking = pr.reply
                        StepExecutor.reporter = reporterFor(block)
                        val okSteps = try {
                            StepExecutor.runSteps(ctx, pr.steps, ActionOrigin.PLAN)
                        } catch (e: Exception) {
                            AgentLog.fail("Error: ${e.message}")
                            false
                        }
                        StepExecutor.reporter = null
                        block.overall = if (okSteps) ToolStatus.DONE else ToolStatus.FAILED
                        AgentLog.done(if (okSteps) "Plan poora hua ✓" else "Plan adhoora raha")
                        if (okSteps) {
                            val executed = StepExecutor.lastRunSteps.ifEmpty { pr.steps }
                            items += ChatItem.WorkflowSavePrompt(ChatIds.next(), command, executed)
                        }
                        AgentResult(
                            if (okSteps) "Ho gaya ✓ — ${pr.reply}"
                            else "Plan adhoora raha — neeche Live Log mein dekho kahan ruka."
                        )
                    }
                    is PlanResult.Error -> {
                        block.overall = ToolStatus.FAILED
                        items += ChatItem.ErrorCard(ChatIds.next(), "Plan nahi ban paya", pr.message)
                        AgentResult("Plan nahi ban paya — ${pr.message}")
                    }
                }
                stopBubble()
                busy = false
                addAssistant(out.reply, out.action)
                speak(out.reply)
            } else {
                // Single-step: pehle screen-aware decision (action list surface), phir classic decide.
                val block = newRunBlock("Agent", "Soch raha hoon…")
                val svc = AgentAccessibilityService.instance
                var decision: BrainDecision? = null
                var brainError: String? = null
                if (svc != null) {
                    val actions = try { ScreenActions.refresh(svc) } catch (e: Exception) { emptyList() }
                    if (actions.isNotEmpty()) {
                        when (val br = GeminiBrain.decideOnScreen(
                            command, ScreenActions.formatForPrompt(actions), key, Prefs.model(ctx), Prefs.autoModel(ctx), appLang
                        )) {
                            is BrainResult.Ok -> decision = br.decision
                            is BrainResult.Error -> brainError = br.message
                        }
                    }
                }
                if (decision == null && brainError == null) {
                    when (val br = GeminiBrain.decide(command, key, Prefs.model(ctx), Prefs.autoModel(ctx), appLang)) {
                        is BrainResult.Ok -> decision = br.decision
                        is BrainResult.Error -> brainError = br.message
                    }
                }
                val dec = decision
                if (dec == null) {
                    block.overall = ToolStatus.FAILED
                    items += ChatItem.ErrorCard(
                        ChatIds.next(), "API se jawab nahi aaya", brainError ?: "Network error"
                    )
                    busy = false
                    addAssistant("API se jawab nahi aaya — ${brainError ?: "network check karo"}")
                    return@launch
                }
                block.thinking = ""
                when {
                    dec.action == "answer" -> {
                        block.overall = ToolStatus.DONE
                        busy = false
                        val reply = dec.reply.ifBlank { "Samajh nahi aaya." }
                        addAssistant(reply)
                        speak(reply)
                    }
                    dec.action == "ui_action" -> {
                        val ua = ScreenActions.actionById(dec.uiActionId)
                        if (ua == null || svc == null) {
                            block.overall = ToolStatus.FAILED
                            items += ChatItem.ErrorCard(
                                ChatIds.next(), "Screen action nahi mila",
                                "Brain ne jo number chuna (#${dec.uiActionId}) woh is screen par nahi hai — screen badal gayi hogi. Dobara try karo."
                            )
                            busy = false
                            addAssistant("Screen badal gayi lagti hai — dobara try karo.")
                        } else {
                            val title = "${ua.label} par ${ua.kind.replace('_', ' ')}"
                            val tool = block.startTool("ui", title)
                            val level = Policy.levelOfUiAction(ua.kind)
                            val allowed = if (level == RiskLevel.AUTO) {
                                true
                            } else {
                                val decision2 = Policy.decide(level, ActionOrigin.BRAIN, Prefs.approvalMode(ctx))
                                if (decision2 == GateDecision.ASK) tool.status = ToolStatus.APPROVAL_NEEDED
                                val okGate = Policy.gate(
                                    ctx, title, level, ActionOrigin.BRAIN,
                                    listOf("Item" to ua.label, "Action" to ua.kind, "Risk" to level.name.lowercase().replace('_', ' '))
                                )
                                tool.status = if (okGate) ToolStatus.APPROVED else ToolStatus.REJECTED
                                okGate
                            }
                            if (!allowed) {
                                block.overall = ToolStatus.FAILED
                                busy = false
                                addAssistant("Theek hai, ye action rok diya.")
                            } else {
                                val ok = ScreenActions.execute(svc, ua, dec.uiText)
                                tool.status = if (ok) ToolStatus.DONE else ToolStatus.FAILED
                                block.overall = if (ok) ToolStatus.DONE else ToolStatus.FAILED
                                busy = false
                                val reply = dec.reply.ifBlank {
                                    if (ok) "'${ua.label}' par kaam ho gaya ✓" else "'${ua.label}' par action nahi ho paya"
                                }
                                addAssistant(reply)
                                speak(reply)
                            }
                        }
                    }
                    else -> {
                        val tool = block.startTool("brain", dec.action.replace('_', ' '))
                        val level = Policy.levelOfBrainAction(dec.action)
                        val allowed = if (level == RiskLevel.AUTO) {
                            true
                        } else {
                            val (title, fields) = Policy.describeBrainAction(dec.action, dec.param)
                            val decision2 = Policy.decide(level, ActionOrigin.BRAIN, Prefs.approvalMode(ctx))
                            if (decision2 == GateDecision.ASK) tool.status = ToolStatus.APPROVAL_NEEDED
                            val okGate = Policy.gate(ctx, title, level, ActionOrigin.BRAIN, fields)
                            tool.status = if (okGate) ToolStatus.APPROVED else ToolStatus.REJECTED
                            okGate
                        }
                        if (!allowed) {
                            block.overall = ToolStatus.FAILED
                            busy = false
                            addAssistant("Theek hai, ye kaam rok diya.")
                        } else {
                            val r = CommandEngine.executeAction(ctx, dec.action, dec.param)
                            tool.title = r.action ?: dec.action.replace('_', ' ')
                            tool.status = if (!r.reply.contains("nahi")) ToolStatus.DONE else ToolStatus.FAILED
                            block.overall = tool.status
                            busy = false
                            addAssistant(r.reply, r.action)
                            speak(r.reply)
                        }
                    }
                }
            }
            a11yOn = isAccessibilityOn(ctx)
        }
    }

    fun stopCurrentRun() {
        StepExecutor.stopRequested = true
        ApprovalGate.resolve(false)
        runJob?.cancel()
        runJob = null
        busy = false
        AgentLog.fail("User ne task roka")
    }

    fun newConversation() {
        items.clear()
        items += ChatItem.AssistantText(ChatIds.next(), greeting)
    }

    // ---------- In-app speech ----------
    val speech = remember {
        SpeechController(
            ctx,
            onPartial = { partial = it },
            onFinal = { text -> partial = ""; handleCommand(text) },
            onError = { msg -> addAssistant(msg) },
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
                    addAssistant("Tum latest version par ho ✓ (v${BuildConfig.VERSION_NAME})")
                }
            } catch (e: Exception) {
                if (manual) addAssistant("Update check nahi ho paya — internet check karo.")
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

    // ---------- Shell: drawer + screens ----------
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Spacer(Modifier.height(14.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_foreground),
                        contentDescription = "Phone Agent logo",
                        modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Phone Agent", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = textMain)
                        Text("Bolo. Ho jata hai.", fontSize = 12.sp, color = textDim)
                    }
                }
                Spacer(Modifier.height(14.dp))
                NavigationDrawerItem(
                    icon = { Icon(Icons.Filled.AddComment, contentDescription = null) },
                    label = { Text("New conversation") },
                    selected = false,
                    onClick = { scope.launch { drawerState.close() }; newConversation(); screen = 0 }
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Filled.Chat, contentDescription = null) },
                    label = { Text("Chat") },
                    selected = screen == 0,
                    onClick = { scope.launch { drawerState.close() }; screen = 0 }
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Filled.Replay, contentDescription = null) },
                    label = { Text("Workflows") },
                    selected = screen == 3,
                    onClick = { scope.launch { drawerState.close() }; screen = 3 }
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Filled.Language, contentDescription = null) },
                    label = { Text("Browser") },
                    selected = screen == 2,
                    onClick = { scope.launch { drawerState.close() }; screen = 2 }
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                    label = { Text("App Preferences") },
                    selected = screen == 1,
                    onClick = { scope.launch { drawerState.close() }; screen = 1 }
                )
            }
        }
    ) {
        Box(modifier = Modifier.fillMaxSize().background(bg)) {
            when (screen) {
                2 -> BrowserScreen(
                    bg = bg, surface = surface, border = border,
                    textMain = textMain, textDim = textDim,
                    accent = accent,
                    onBack = { screen = 0 }
                )
                1 -> PreferencesScreen(
                    ctx = ctx,
                    accent = accent, surface = surface, border = border,
                    textMain = textMain, textDim = textDim,
                    accentName = accentName,
                    onAccentChange = onAccentChange,
                    themeMode = themeMode,
                    onThemeChange = onThemeChange,
                    dynamicColor = dynamicColor,
                    onDynamicColorChange = onDynamicColorChange,
                    ttsOn = ttsOn,
                    onTtsChange = { on -> ttsOn = on; Prefs.setTtsOn(ctx, on) },
                    voiceLang = voiceLang,
                    onVoiceLangChange = { l -> voiceLang = l; Prefs.setVoiceLang(ctx, l) },
                    S = S,
                    appLang = appLang,
                    onAppLangChange = { l ->
                        appLang = l; Prefs.setAppLang(ctx, l)
                        voiceLang = l; Prefs.setVoiceLang(ctx, l)
                        tts?.let { applyTtsVoice(it) }
                    },
                    ttsVoices = ttsVoices,
                    ttsVoice = ttsVoice,
                    onTtsVoiceChange = { name ->
                        ttsVoice = name; Prefs.setTtsVoice(ctx, name)
                        tts?.let { applyTtsVoice(it) }
                    },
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
                    onOpenWorkflows = { screen = 3 },
                    onBack = { screen = 0; a11yOn = isAccessibilityOn(ctx) }
                )
                3 -> WorkflowsScreen(
                    ctx = ctx,
                    surface = surface, border = border,
                    textMain = textMain, textDim = textDim, accent = accent,
                    onBack = { screen = 0 },
                    onReplay = { wf -> screen = 0; items += ChatItem.UserText(ChatIds.next(), wf.trigger); replayWorkflow(wf) }
                )
                else -> ChatScreen(
                    ctx = ctx,
                    S = S,
                    accent = accent, surface = surface, innerSurface = innerSurface, border = border,
                    textMain = textMain, textDim = textDim,
                    actionBg = actionBg, actionText = actionText,
                    chatItems = items, input = input,
                    onInputChange = { input = it },                    busy = busy, listening = listening, partial = partial,
                    serviceOn = serviceOn, a11yOn = a11yOn,
                    pendingApproval = pendingApproval,
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    onOpenPrefs = { screen = 1 },
                    onSend = { val t = input; input = ""; handleCommand(t) },
                    onMic = { speech.start(Prefs.voiceLang(ctx)) },
                    onMicHoldStart = { if (!listening) speech.start(Prefs.voiceLang(ctx)) },
                    onMicHoldStop = { if (listening) speech.stop() },
                    onStop = { stopCurrentRun() },
                    onTool = { tool -> handleCommand(tool) },
                    onChip = { chip ->
                        when (chip) {
                            "youtube" -> handleCommand("YouTube kholo")
                            "whatsapp" -> handleCommand("WhatsApp kholo")
                            "call" -> { addAssistant("Kis ko call karun? Naam bolo."); speech.start(Prefs.voiceLang(ctx)) }
                            "alarm" -> { addAssistant("Alarm ka time bolo — jaise '7 baje ka alarm'."); speech.start(Prefs.voiceLang(ctx)) }
                            "torch" -> { torchOn = !torchOn; handleCommand(if (torchOn) "torch jalao" else "torch band karo") }
                        }
                    },
                    onSlashCommand = { cmd ->
                        input = ""
                        when (cmd) {
                            "new", "clear" -> newConversation()
                            "numbers" -> handleCommand(
                                if (NumberLabels.isEnabled()) "numbers band karo" else "numbers dikhao"
                            )
                            "screen" -> handleCommand("screen par kya hai")
                            "workflows" -> screen = 3
                        }
                    },
                    onWorkflowSave = { item ->
                        WorkflowStore.save(
                            ctx,
                            Workflow(
                                name = WorkflowStore.defaultName(item.trigger),
                                trigger = item.trigger,
                                steps = item.steps,
                                createdAt = System.currentTimeMillis()
                            )
                        )
                        item.saved = true
                        item.decided = true
                    },
                    onWorkflowSkip = { item -> item.decided = true },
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
                    },
                    onOpenNotifications = {
                        AgentAccessibilityService.instance?.performGlobalAction(
                            android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
                        )
                    },
                    onToggleNumbers = {
                        handleCommand(if (NumberLabels.isEnabled()) "numbers band karo" else "numbers dikhao")
                    },
                    onOpenWorkflows = { screen = 3 }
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
                        if (info != null) {
                            val bullets = remember(info.version) {
                                WhatsNew.bulletsFromNotes(info.notes).ifEmpty { WhatsNew.currentBullets }
                            }
                            Text("What's new in v${info.version}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(4.dp))
                            Column(
                                Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState())
                            ) {
                                bullets.forEach { b ->
                                    Text("•  $b", fontSize = 13.sp)
                                    Spacer(Modifier.height(3.dp))
                                }
                            }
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
    S: UiStrings,
    accent: Color, surface: Color, innerSurface: Color, border: Color,
    textMain: Color, textDim: Color,
    actionBg: Color, actionText: Color,
    chatItems: List<ChatItem>,
    input: String, onInputChange: (String) -> Unit,
    busy: Boolean, listening: Boolean, partial: String,
    serviceOn: Boolean, a11yOn: Boolean,
    pendingApproval: ApprovalRequest?,
    onOpenDrawer: () -> Unit, onOpenPrefs: () -> Unit,
    onSend: () -> Unit, onMic: () -> Unit,
    onMicHoldStart: () -> Unit, onMicHoldStop: () -> Unit,
    onStop: () -> Unit,
    onTool: (String) -> Unit, onChip: (String) -> Unit,
    onSlashCommand: (String) -> Unit,
    onWorkflowSave: (ChatItem.WorkflowSavePrompt) -> Unit,
    onWorkflowSkip: (ChatItem.WorkflowSavePrompt) -> Unit,
    onSetupA11y: () -> Unit, onSetupService: () -> Unit, onSetupBubble: () -> Unit,
    onOpenNotifications: () -> Unit, onToggleNumbers: () -> Unit,
    onOpenWorkflows: () -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(chatItems.size) {
        if (chatItems.isNotEmpty()) listState.animateScrollToItem(chatItems.size - 1)
    }
    LaunchedEffect(AgentLog.entries.size) {
        if (AgentLog.entries.isNotEmpty() && chatItems.isNotEmpty()) {
            try { listState.animateScrollToItem(chatItems.size - 1) } catch (e: Exception) { }
        }
    }
    val micGranted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    val bubbleGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx)
    val setupDone = micGranted && a11yOn && serviceOn && bubbleGranted
    var menuOpen by remember { mutableStateOf(false) }
    var overflowOpen by remember { mutableStateOf(false) }

    val slashCommands = listOf(
        "new" to "New conversation",
        "clear" to "Conversation saaf karo",
        "numbers" to "Number labels ON/OFF",
        "screen" to "Screen par kya hai padho",
        "workflows" to "Saved workflows"
    )
    val showSlash = input.startsWith("/")
    val slashFiltered = if (showSlash) {
        val q = input.removePrefix("/").lowercase()
        slashCommands.filter { it.first.contains(q) }
    } else emptyList()

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        // Slim flat header
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onOpenDrawer) {
                Icon(Icons.Filled.Menu, contentDescription = "Menu", tint = textMain)
            }
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = "Phone Agent logo",
                modifier = Modifier.size(32.dp).clip(CircleShape).background(Color.Black)
            )
            Spacer(Modifier.width(8.dp))
            Text("Phone Agent", color = textMain, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text(
                if (serviceOn) S.on else S.off,
                color = if (serviceOn) GreenOk else textDim,
                fontSize = 12.5.sp, fontWeight = FontWeight.Bold
            )
            IconButton(onClick = onOpenNotifications) {
                Icon(Icons.Filled.Notifications, contentDescription = "Notifications", tint = textDim)
            }
            Box {
                IconButton(onClick = { overflowOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = textDim)
                }
                DropdownMenu(expanded = overflowOpen, onDismissRequest = { overflowOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(if (NumberLabels.isEnabled()) S.menuNumbersOn else S.menuNumbersOff) },
                        onClick = { overflowOpen = false; onToggleNumbers() }
                    )
                    DropdownMenuItem(
                        text = { Text(S.menuWorkflows) },
                        onClick = { overflowOpen = false; onOpenWorkflows() }
                    )
                    DropdownMenuItem(
                        text = { Text(S.menuPrefs) },
                        onClick = { overflowOpen = false; onOpenPrefs() }
                    )
                }
            }
        }

        // Compact setup card (sirf jab setup baaki ho)
        if (!setupDone) {
            Surface(color = surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    SetupRow(S.setupMic, micGranted, textMain, textDim, accent, null)
                    SetupRow(S.setupScreen, a11yOn, textMain, textDim, accent) { onSetupA11y() }
                    SetupRow(S.setupAlwaysOn, serviceOn, textMain, textDim, accent) { onSetupService() }
                    SetupRow(S.setupBubble, bubbleGranted, textMain, textDim, accent) { onSetupBubble() }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        if (chatItems.size <= 1) {
            // Empty state — FoneClaw-style brand block + starter prompts
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(30.dp))
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = "Phone Agent",
                    modifier = Modifier.size(74.dp).clip(CircleShape).background(Color.Black)
                )
                Spacer(Modifier.height(14.dp))
                Text(S.emptyTitle, color = textMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(5.dp))
                Text(
                    S.emptySub,
                    color = textDim, fontSize = 13.5.sp
                )
                Spacer(Modifier.height(20.dp))
                StarterPromptCard(S.starter1, surface, border, textMain) {
                    onTool("YouTube par Hanuman Chalisa search karke chalao")
                }
                Spacer(Modifier.height(8.dp))
                StarterPromptCard(S.starter2, surface, border, textMain) {
                    onTool("screen par kya hai")
                }
                Spacer(Modifier.height(8.dp))
                StarterPromptCard(S.starter3, surface, border, textMain) {
                    onTool("numbers dikhao")
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(9.dp),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                items(chatItems, key = { it.id }) { item ->
                    when (item) {
                        is ChatItem.UserText -> {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                Surface(
                                    color = accent,
                                    shape = RoundedCornerShape(20.dp),
                                    modifier = Modifier.widthIn(max = 300.dp)
                                ) {
                                    Text(
                                        item.text, color = Color.White, fontSize = 15.sp,
                                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)
                                    )
                                }
                            }
                        }
                        is ChatItem.AssistantText -> {
                            Row(modifier = Modifier.fillMaxWidth()) {
                                Image(
                                    painter = painterResource(R.drawable.ic_launcher_foreground),
                                    contentDescription = null,
                                    modifier = Modifier.size(27.dp).clip(CircleShape).background(Color.Black)
                                )
                                Spacer(Modifier.width(7.dp))
                                Column(modifier = Modifier.widthIn(max = 310.dp)) {
                                    Surface(color = surface, shape = RoundedCornerShape(20.dp)) {
                                        Text(
                                            item.text, color = textMain, fontSize = 15.sp,
                                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)
                                        )
                                    }
                                    if (item.actionLabel != null) {
                                        Spacer(Modifier.height(5.dp))
                                        Surface(color = actionBg, shape = RoundedCornerShape(50)) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = actionText, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(5.dp))
                                                Text(item.actionLabel, color = actionText, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        is ChatItem.RunBlock -> RunBlockView(item, surface, innerSurface, textMain, textDim)
                        is ChatItem.ErrorCard -> ErrorCardView(item, textMain, textDim)
                        is ChatItem.WorkflowSavePrompt -> WorkflowSavePromptView(
                            item, surface, textMain, textDim, accent,
                            onSave = { onWorkflowSave(item) },
                            onSkip = { onWorkflowSkip(item) }
                        )
                    }
                }
                if (busy) {
                    item { Text("Kaam kar raha hoon...", color = accent, fontSize = 13.sp) }
                }
                if (listening) {
                    item {
                        Text(
                            S.listening + " " + partial,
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
        }

        // Pinned approval card — composer ke seedha upar, hamesha dikhta hai
        if (pendingApproval != null) {
            ApprovalCardView(
                req = pendingApproval,
                surface = surface, textMain = textMain, textDim = textDim, accent = accent,
                onConfirm = { ApprovalGate.resolve(true) },
                onCancel = { ApprovalGate.resolve(false) }
            )
            Spacer(Modifier.height(8.dp))
        }

        // Slash command menu
        if (showSlash && slashFiltered.isNotEmpty()) {
            Surface(color = surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    slashFiltered.forEach { (cmd, desc) ->
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clickable { onSlashCommand(cmd) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("/$cmd", color = accent, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(10.dp))
                            Text(desc, color = textMain, fontSize = 13.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        // Shortcut chips — input ke seedha upar
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ShortcutChip("YouTube", Icons.Filled.SmartDisplay, surface, border, textMain) { onChip("youtube") }
            ShortcutChip("WhatsApp", Icons.Filled.Chat, surface, border, textMain) { onChip("whatsapp") }
            ShortcutChip(S.chipCall, Icons.Filled.Call, surface, border, textMain) { onChip("call") }
            ShortcutChip(S.chipAlarm, Icons.Filled.Alarm, surface, border, textMain) { onChip("alarm") }
            ShortcutChip(S.chipTorch, Icons.Filled.FlashlightOn, surface, border, textMain) { onChip("torch") }
        }

        // Pill composer (FoneClaw/Gemini style) + hold-to-talk voice button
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
                                text = { Text(S.toolScreenshot) },
                                onClick = { menuOpen = false; onTool("screenshot lo") }
                            )
                            DropdownMenuItem(
                                text = { Text(S.toolReadScreen) },
                                onClick = { menuOpen = false; onTool("screen par kya hai") }
                            )
                            DropdownMenuItem(
                                text = { Text(S.toolScroll) },
                                onClick = { menuOpen = false; onTool("scroll karo") }
                            )
                            DropdownMenuItem(
                                text = { Text(S.toolNumbers) },
                                onClick = { menuOpen = false; onSlashCommand("numbers") }
                            )
                            DropdownMenuItem(
                                text = { Text(S.toolWorkflows) },
                                onClick = { menuOpen = false; onSlashCommand("workflows") }
                            )
                        }
                    }
                    TextField(
                        value = input,
                        onValueChange = onInputChange,
                        placeholder = { Text(S.inputHint, color = textDim, fontSize = 14.sp) },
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
                    if (busy) {
                        IconButton(onClick = onStop) {
                            Icon(Icons.Filled.Stop, contentDescription = "Stop", tint = Color(0xFFD93025))
                        }
                    } else if (input.isNotBlank() && !showSlash) {
                        IconButton(onClick = onSend) {
                            Icon(Icons.Filled.Send, contentDescription = "Send", tint = accent)
                        }
                    } else if (listening) {
                        IconButton(onClick = onMicHoldStop) {
                            Icon(Icons.Filled.Stop, contentDescription = "Stop listening", tint = Color(0xFFD93025))
                        }
                    }
                    // v3.0 fix: pill ke andar wala duplicate mic hata diya —
                    // mic sirf ek hai: bagal wala neela round button.
                }
            }
            Spacer(Modifier.width(9.dp))
            // Ek hi mic button: ek tap = sunna shuru, dusra tap = band karke bhej do
            Surface(
                color = if (listening) Color(0xFFD93025) else accent,
                shape = CircleShape,
                modifier = Modifier.size(52.dp)
                    .clickable { if (listening) onMicHoldStop() else onMicHoldStart() }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Mic, contentDescription = "Voice", tint = Color.White, modifier = Modifier.size(24.dp))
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
fun SectionHeader(text: String, textDim: Color) {
    Text(
        text.uppercase(),
        color = textDim, fontSize = 11.5.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 4.dp, top = 2.dp)
    )
}

@Composable
fun ModelRow(
    label: String, sublabel: String, selected: Boolean,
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
            if (sublabel.isNotBlank()) {
                Text(sublabel, color = textDim, fontSize = 11.5.sp)
            }
        }
    }
}

@Composable
fun PreferencesScreen(
    ctx: Context,
    accent: Color, surface: Color, border: Color, textMain: Color, textDim: Color,
    accentName: String, onAccentChange: (String) -> Unit,
    themeMode: String, onThemeChange: (String) -> Unit,
    dynamicColor: Boolean, onDynamicColorChange: (Boolean) -> Unit,
    ttsOn: Boolean, onTtsChange: (Boolean) -> Unit,
    voiceLang: String, onVoiceLangChange: (String) -> Unit,
    S: UiStrings,
    appLang: String, onAppLangChange: (String) -> Unit,
    ttsVoices: List<String>, ttsVoice: String, onTtsVoiceChange: (String) -> Unit,
    serviceOn: Boolean, onServiceChange: (Boolean) -> Unit,
    a11yOn: Boolean, onOpenA11y: () -> Unit, onRefreshA11y: () -> Unit,
    onCheckUpdates: () -> Unit, hasUpdate: Boolean, onShowUpdate: () -> Unit,
    onOpenWorkflows: () -> Unit,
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
    var autoUpdate by remember { mutableStateOf(Prefs.autoUpdate(ctx)) }
    var autoModel by remember { mutableStateOf(Prefs.autoModel(ctx)) }
    var picking by remember { mutableStateOf(false) }
    var approvalMode by remember { mutableStateOf(Prefs.approvalMode(ctx)) }
    var numbersOn by remember { mutableStateOf(NumberLabels.isEnabled()) }
    var showWhatsNew by remember { mutableStateOf(false) }
    val workflowCount = remember { WorkflowStore.count(ctx) }
    val lastCheck = Prefs.lastUpdateCheck(ctx)
    val micGranted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    val overlayGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx)

    LaunchedEffect(Unit) { onRefreshA11y() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 6.dp)
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = textMain)
                }
                Text(S.prefsTitle, color = textMain, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        item { SectionHeader(S.secAppearance, textDim) }
        item {
            PrefCard("Appearance", surface, textMain) {
                Text(S.accentLabel, color = textDim, fontSize = 13.sp)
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
                Text(S.themeLabel, color = textDim, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                ThemeOptionRow(S.themeLight, S.themeLightDesc, themeMode == "Light", accent, textMain, textDim) { onThemeChange("Light") }
                ThemeOptionRow(S.themeDark, S.themeDarkDesc, themeMode == "Dark", accent, textMain, textDim) { onThemeChange("Dark") }
                ThemeOptionRow(S.themeAmoled, S.themeAmoledDesc, themeMode == "AMOLED", accent, textMain, textDim) { onThemeChange("AMOLED") }
                PrefSwitchRow(S.dynamicColor, dynamicColor, accent, textMain) { onDynamicColorChange(it) }
                Text(S.dynamicColorNote, color = textDim, fontSize = 11.sp)
            }
        }

        item { SectionHeader(S.secLanguage, textDim) }
        item {
            PrefCard(S.secLanguage, surface, textMain) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(S.appLanguage, color = textMain, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    LangChip("English", appLang == "en", accent, surface, textMain) { onAppLangChange("en") }
                    Spacer(Modifier.width(8.dp))
                    LangChip("हिंदी", appLang == "hi", accent, surface, textMain) { onAppLangChange("hi") }
                }
                Spacer(Modifier.height(4.dp))
                Text(S.appLanguageNote, color = textDim, fontSize = 11.5.sp)
            }
        }

        item { SectionHeader(S.secVoice, textDim) }
        item {
            PrefCard(S.secVoice, surface, textMain) {
                Text(S.voiceLabel, color = textMain, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                ModelRow(S.voiceAuto, "", ttsVoice.isBlank(), accent, textMain, textDim) { onTtsVoiceChange("") }
                ttsVoices.take(6).forEach { name ->
                    ModelRow(name, "", ttsVoice == name, accent, textMain, textDim) { onTtsVoiceChange(name) }
                }
                PrefSwitchRow(S.ttsSpeak, ttsOn, accent, textMain) { onTtsChange(it) }
            }
        }

        item { SectionHeader(S.secAgent, textDim) }
        item {
            PrefCard("Approvals aur tools", surface, textMain) {
                Text("Tool Approval Mode", color = textMain, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(
                    "Agent khud se koi bada kaam (app kholna, tap, comment post) kare to pehle tumse poochhe ya nahi — FoneClaw wali safety.",
                    color = textDim, fontSize = 12.sp
                )
                Spacer(Modifier.height(6.dp))
                val modes = listOf(
                    "policy" to ("Policy (recommended)" to "Bade kaam se pehle approval card aayega; tumhare seedhe command bina roke chalenge"),
                    "strict" to ("Strict" to "Screen padhne/screenshot par bhi approval; har bade kaam par poochhega"),
                    "auto" to ("Auto approve" to "Sab auto chalega — sirf data delete jaisi cheezon par poochhega"),
                    "deny" to ("Deny all" to "Approval wale saare kaam roke jayenge")
                )
                modes.forEach { (mode, labelDesc) ->
                    ThemeOptionRow(
                        labelDesc.first, labelDesc.second, approvalMode == mode,
                        accent, textMain, textDim
                    ) {
                        approvalMode = mode
                        Prefs.setApprovalMode(ctx, mode)
                    }
                }
                Spacer(Modifier.height(6.dp))
                PrefSwitchRow("Number labels (screen par numbers)", numbersOn, accent, textMain) { on ->
                    val svc = AgentAccessibilityService.instance
                    if (svc != null) {
                        NumberLabels.setEnabled(svc, on)
                        numbersOn = on
                    } else {
                        numbersOn = false
                    }
                }
                Text(
                    if (AgentAccessibilityService.instance == null)
                        "Pehle Screen Control ON karo, phir numbers chalenge"
                    else
                        "'Numbers dikhao' bolkar bhi ON/OFF kar sakte ho",
                    color = textDim, fontSize = 11.sp
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Saved workflows", color = textMain, fontSize = 14.sp)
                        Text("$workflowCount workflows — bina AI ke replay hote hain", color = textDim, fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = onOpenWorkflows, shape = RoundedCornerShape(50)) {
                        Text("Dekho", color = accent, fontSize = 12.sp)
                    }
                }
            }
        }

        item { SectionHeader(S.secPermissions, textDim) }
        item {
            PrefCard("Permissions", surface, textMain) {
                SetupRow(S.setupMic, micGranted, textMain, textDim, accent, null)
                SetupRow(S.permScreen, a11yOn, textMain, textDim, accent) { onOpenA11y() }
                SetupRow(S.permBubble, overlayGranted, textMain, textDim, accent, null)
                PrefSwitchRow(S.alwaysOn, serviceOn, accent, textMain) { onServiceChange(it) }
                Text(S.alwaysOnNote, color = textDim, fontSize = 12.sp)
                PrefSwitchRow(S.autoUpdate, autoUpdate, accent, textMain) {
                    autoUpdate = it; Prefs.setAutoUpdate(ctx, it)
                }
            }
        }

        item { SectionHeader(S.secApi, textDim) }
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
                Spacer(Modifier.height(12.dp))
                Text(S.chooseModel, color = textMain, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                Text("Online Models", color = textDim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                ModelRow(
                    S.modelAuto,
                    if (autoModel.isNotBlank()) S.autoPickedFmt.format(autoModel) else S.modelAutoDesc,
                    modelPref == "Auto", accent, textMain, textDim
                ) {
                    modelPref = "Auto"; Prefs.setModel(ctx, "Auto"); apiStatus = ""; apiOk = null
                }
                if (fetchedList.isNotEmpty()) {
                    Text(S.yourModels, color = textDim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    fetchedList.forEach { (id, label) ->
                        ModelRow(label, id, modelPref == id, accent, textMain, textDim) {
                            modelPref = id; Prefs.setModel(ctx, id); apiStatus = ""; apiOk = null
                        }
                    }
                } else {
                    Text("Built-in models", color = textDim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    ModelOptions.filter { it.first != "Auto" }.forEach { (id, label) ->
                        ModelRow(label, id, modelPref == id, accent, textMain, textDim) {
                            modelPref = id; Prefs.setModel(ctx, id); apiStatus = ""; apiOk = null
                        }
                    }
                }
                Text(
                    if (fetchedList.isNotEmpty())
                        "Ye ${fetchedList.size} models tumhari API key se live aaye hain."
                    else
                        "Apni key ke asli models dekhne ke liye neeche 'Models load karo' dabao.",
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
                                when (val r = GeminiBrain.test(keyText, modelPref, Prefs.autoModel(ctx))) {
                                    is BrainResult.Ok -> {
                                        apiStatus = "● Connected — ${r.model} jawab de raha hai"
                                        apiOk = true
                                        // Pehli baar connect hote hi best model khud pick kar lo
                                        if (Prefs.autoModel(ctx).isBlank()) {
                                            when (val p = GeminiBrain.autoPick(keyText)) {
                                                is PickResult.Ok -> {
                                                    autoModel = p.id
                                                    Prefs.setAutoModel(ctx, p.id)
                                                    apiStatus = "● Connected — " + S.autoPickedFmt.format(p.display)
                                                }
                                                is PickResult.Error -> { }
                                            }
                                        }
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
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        Prefs.setGeminiKey(ctx, keyText)
                        picking = true
                        apiStatus = S.autoPicking
                        apiOk = null
                        scope.launch {
                            when (val p = GeminiBrain.autoPick(keyText)) {
                                is PickResult.Ok -> {
                                    autoModel = p.id
                                    Prefs.setAutoModel(ctx, p.id)
                                    modelPref = "Auto"; Prefs.setModel(ctx, "Auto")
                                    apiStatus = "✓ " + S.autoPickedFmt.format(p.display + " (" + p.id + ")")
                                    apiOk = true
                                }
                                is PickResult.Error -> {
                                    apiStatus = p.message
                                    apiOk = false
                                }
                            }
                            picking = false
                        }
                    },
                    enabled = !picking,
                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (picking) S.autoPicking else S.autoPick, color = Color.White) }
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

        item { SectionHeader("About", textDim) }
        item {
            PrefCard("Updates", surface, textMain) {
                Text("Phone Agent v${BuildConfig.VERSION_NAME}", color = textMain, fontSize = 14.sp, fontWeight = FontWeight.Medium)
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
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = { showWhatsNew = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("What's new — is version mein kya badla", color = accent)
                }
            }
        }

        item {
            Text(
                "Phone Agent • v${BuildConfig.VERSION_NAME} • AI Assistant",
                color = textDim, fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }

    if (showWhatsNew) {
        AlertDialog(
            onDismissRequest = { showWhatsNew = false },
            title = { Text("What's new / Version history") },
            text = {
                Column(
                    Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())
                ) {
                    WhatsNew.history.forEach { (version, bullets) ->
                        Text(
                            if (version == BuildConfig.VERSION_NAME) "v$version (ye wala version)"
                            else "v$version",
                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(4.dp))
                        bullets.forEach { b ->
                            Text("•  $b", fontSize = 13.sp)
                            Spacer(Modifier.height(3.dp))
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showWhatsNew = false }) { Text("Band karo") }
            }
        )
    }
}

@Composable
fun WorkflowsScreen(
    ctx: Context,
    surface: Color, border: Color, textMain: Color, textDim: Color, accent: Color,
    onBack: () -> Unit,
    onReplay: (Workflow) -> Unit
) {
    var workflows by remember { mutableStateOf(WorkflowStore.load(ctx)) }
    val dateFmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.ENGLISH) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 6.dp)
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = textMain)
                }
                Text("Saved Workflows", color = textMain, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        item {
            Text(
                "Ye kaam pehle successfully ho chuke hain. Wahi command dobara doge to bina AI ke, seedha replay ho jayega.",
                color = textDim, fontSize = 12.5.sp
            )
        }
        if (workflows.isEmpty()) {
            item {
                Surface(color = surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Abhi koi workflow save nahi hai", color = textMain, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "Koi multi-step kaam (jaise 'YouTube kholkar gana chalao') successfully hone ke baad agent save karne ko poochhega.",
                            color = textDim, fontSize = 12.5.sp
                        )
                    }
                }
            }
        }
        items(workflows, key = { it.createdAt }) { wf ->
            Surface(color = surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Replay, contentDescription = null, tint = accent, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(wf.name, color = textMain, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(3.dp))
                    Text("\"${wf.trigger}\"", color = textDim, fontSize = 12.sp)
                    Text(
                        "${wf.steps.size} steps • " + (if (wf.createdAt > 0) dateFmt.format(Date(wf.createdAt)) else ""),
                        color = textDim, fontSize = 11.5.sp
                    )
                    Spacer(Modifier.height(9.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onReplay(wf) },
                            colors = ButtonDefaults.buttonColors(containerColor = accent),
                            shape = RoundedCornerShape(50)
                        ) { Text("Chalao", color = Color.White, fontSize = 13.sp) }
                        OutlinedButton(
                            onClick = {
                                WorkflowStore.delete(ctx, wf)
                                workflows = WorkflowStore.load(ctx)
                            },
                            shape = RoundedCornerShape(50)
                        ) { Text("Delete", fontSize = 13.sp) }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(10.dp)) }
    }
}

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
