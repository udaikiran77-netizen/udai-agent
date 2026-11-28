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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
    "Tomato" to Color(0xFFFF6347),
    "Blue" to Color(0xFF2F7BFF),
    "Green" to Color(0xFF35C759),
    "Purple" to Color(0xFF9B5BFF),
    "Orange" to Color(0xFFFF9F2E)
)
private val GreenOk = Color(0xFF2FBF71)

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
    var dark by remember { mutableStateOf(Prefs.darkTheme(ctx)) }
    var ttsOn by remember { mutableStateOf(Prefs.ttsOn(ctx)) }
    var voiceLang by remember { mutableStateOf(Prefs.voiceLang(ctx)) }
    val accent = AccentOptions[accentName] ?: AccentOptions.getValue("Tomato")
    val bg = if (dark) Color(0xFF000000) else Color(0xFFF2F2F5)
    val card = if (dark) Color(0xFF171717) else Color(0xFFFFFFFF)
    val cardInner = if (dark) Color(0xFF232323) else Color(0xFFECECF0)
    val textMain = if (dark) Color(0xFFF2F2F2) else Color(0xFF16161A)
    val textDim = if (dark) Color(0xFF9A9AA3) else Color(0xFF6B6B74)

    var messages by remember {
        mutableStateOf(
            listOf(ChatMsg(false, "Namaste Udai! Main tumhara agent hoon. Bolo ya likho — YouTube kholoon, video chalaoon, call lagaoon?"))
        )
    }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var partial by remember { mutableStateOf("") }
    var serviceOn by remember { mutableStateOf(isAgentServiceRunning(ctx)) }
    var a11yOn by remember { mutableStateOf(isAccessibilityOn(ctx)) }
    var torchOn by remember { mutableStateOf(false) }

    // ---------- TTS (fixed init: the callback uses the created engine itself) ----------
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
    fun handleCommand(raw: String) {
        val command = raw.trim()
        if (command.isEmpty() || busy) return
        addMsg(true, command)
        busy = true
        scope.launch {
            val res = CommandEngine.execute(ctx, command)
            val final: AgentResult = if (!res.needsBrain) {
                res
            } else {
                val key = Prefs.geminiKey(ctx)
                if (key.isBlank()) {
                    AgentResult("Ye baat samajhne ke liye pehle App Preferences (gear icon) mein apna free Gemini API key daalo. Seedhe command abhi bhi chalenge — jaise 'YouTube kholo'.")
                } else {
                    when (val br = GeminiBrain.decide(command, key)) {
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
            if (screen == 0) {
                ChatScreen(
                    ctx = ctx,
                    accent = accent, card = card, cardInner = cardInner,
                    textMain = textMain, textDim = textDim,
                    messages = messages, input = input,
                    onInputChange = { input = it },
                    busy = busy, listening = listening, partial = partial,
                    serviceOn = serviceOn, a11yOn = a11yOn,
                    onOpenPrefs = { screen = 1 },
                    onSend = { val t = input; input = ""; handleCommand(t) },
                    onMic = { speech.start(Prefs.voiceLang(ctx)) },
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
                    }
                )
            } else {
                PreferencesScreen(
                    ctx = ctx,
                    accent = accent, card = card, cardInner = cardInner,
                    textMain = textMain, textDim = textDim,
                    accentName = accentName,
                    onAccentChange = { name -> accentName = name; Prefs.setAccent(ctx, name) },
                    dark = dark,
                    onDarkChange = { d -> dark = d; Prefs.setDarkTheme(ctx, d) },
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
    accent: Color, card: Color, cardInner: Color, textMain: Color, textDim: Color,
    messages: List<ChatMsg>,
    input: String, onInputChange: (String) -> Unit,
    busy: Boolean, listening: Boolean, partial: String,
    serviceOn: Boolean, a11yOn: Boolean,
    onOpenPrefs: () -> Unit, onSend: () -> Unit, onMic: () -> Unit,
    onChip: (String) -> Unit, onSetupA11y: () -> Unit, onSetupService: () -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }
    val micGranted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    val setupDone = micGranted && a11yOn && serviceOn

    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        // Header
        Surface(color = card, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = "Udai Agent logo",
                    modifier = Modifier.size(44.dp).clip(CircleShape).background(Color.Black)
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("Udai Agent", color = textMain, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("Tumhara personal agent", color = textDim, fontSize = 11.sp)
                }
                Spacer(Modifier.weight(1f))
                Surface(
                    color = if (serviceOn) GreenOk else Color(0xFF55555E),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        if (serviceOn) "● Agent ON" else "○ Agent OFF",
                        color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
                IconButton(onClick = onOpenPrefs) {
                    Icon(Icons.Filled.Settings, contentDescription = "App Preferences", tint = accent)
                }
            }
        }

        // Setup checklist (FoneClaw-style onboarding)
        if (!setupDone) {
            Spacer(Modifier.height(10.dp))
            Surface(color = card, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Setup pura karo", color = textMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Spacer(Modifier.height(6.dp))
                    SetupRow("Mic permission", micGranted, textMain, textDim, null)
                    SetupRow("Screen Control (YouTube auto-play ke liye)", a11yOn, textMain, textDim) { onSetupA11y() }
                    SetupRow("Hamesha ON mode", serviceOn, textMain, textDim) { onSetupService() }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Messages
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(messages) { m ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start
                ) {
                    Surface(
                        color = if (m.fromUser) accent else card,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.widthIn(max = 310.dp)
                    ) {
                        Column(modifier = Modifier.padding(11.dp)) {
                            Text(m.text, color = if (m.fromUser) Color.White else textMain, fontSize = 15.sp)
                            if (m.action != null) {
                                Spacer(Modifier.height(7.dp))
                                Surface(color = cardInner, shape = RoundedCornerShape(12.dp)) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = GreenOk, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(m.action, color = textMain, fontSize = 12.sp, fontWeight = FontWeight.Medium)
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
        }

        Spacer(Modifier.height(8.dp))

        // Quick action chips
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            QuickChip("YouTube", Icons.Filled.SmartDisplay, card, textMain, Modifier.weight(1f)) { onChip("youtube") }
            QuickChip("WhatsApp", Icons.Filled.Chat, card, textMain, Modifier.weight(1f)) { onChip("whatsapp") }
            QuickChip("Call", Icons.Filled.Call, card, textMain, Modifier.weight(1f)) { onChip("call") }
            QuickChip("Alarm", Icons.Filled.Alarm, card, textMain, Modifier.weight(1f)) { onChip("alarm") }
            QuickChip("Torch", Icons.Filled.FlashlightOn, card, textMain, Modifier.weight(1f)) { onChip("torch") }
        }

        Spacer(Modifier.height(10.dp))

        // Input bar
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(color = card, shape = RoundedCornerShape(28.dp), modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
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
                    IconButton(onClick = onSend) {
                        Icon(Icons.Filled.Send, contentDescription = "Send", tint = accent)
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Surface(
                color = if (listening) Color(0xFFE23A1E) else accent,
                shape = CircleShape,
                modifier = Modifier.size(56.dp).clickable { onMic() }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Mic, contentDescription = "Bolkar command do", tint = Color.White, modifier = Modifier.size(26.dp))
                }
            }
        }
    }
}

@Composable
fun SetupRow(label: String, done: Boolean, textMain: Color, textDim: Color, onAction: (() -> Unit)?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
    ) {
        Icon(
            if (done) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (done) GreenOk else textDim,
            modifier = Modifier.size(17.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(label, color = textMain, fontSize = 13.sp, modifier = Modifier.weight(1f))
        if (!done && onAction != null) {
            TextButton(onClick = onAction) { Text("ON karo", fontSize = 12.sp) }
        }
    }
}

@Composable
fun QuickChip(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, card: Color, textMain: Color, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        color = card,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.clickable { onClick() }
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = 9.dp)
        ) {
            Icon(icon, contentDescription = label, tint = textMain, modifier = Modifier.size(21.dp))
            Spacer(Modifier.height(3.dp))
            Text(label, color = textMain, fontSize = 11.sp)
        }
    }
}

@Composable
fun PreferencesScreen(
    ctx: Context,
    accent: Color, card: Color, cardInner: Color, textMain: Color, textDim: Color,
    accentName: String, onAccentChange: (String) -> Unit,
    dark: Boolean, onDarkChange: (Boolean) -> Unit,
    ttsOn: Boolean, onTtsChange: (Boolean) -> Unit,
    voiceLang: String, onVoiceLangChange: (String) -> Unit,
    serviceOn: Boolean, onServiceChange: (Boolean) -> Unit,
    a11yOn: Boolean, onOpenA11y: () -> Unit, onRefreshA11y: () -> Unit,
    onCheckUpdates: () -> Unit, hasUpdate: Boolean, onShowUpdate: () -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var keyText by remember { mutableStateOf(Prefs.geminiKey(ctx)) }
    var apiStatus by remember { mutableStateOf("") }
    var apiOk by remember { mutableStateOf<Boolean?>(null) }
    var testing by remember { mutableStateOf(false) }
    var autoUpdate by remember { mutableStateOf(Prefs.autoUpdate(ctx)) }
    val lastCheck = Prefs.lastUpdateCheck(ctx)

    LaunchedEffect(Unit) { onRefreshA11y() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = textMain)
                }
                Text("App Preferences", color = textMain, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Appearance
        item {
            PrefCard("🎨 Appearance", card, textMain) {
                Text("Accent color", color = textDim, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AccentOptions.forEach { (name, color) ->
                        Box(
                            modifier = Modifier.size(38.dp).clip(CircleShape).background(color)
                                .clickable { onAccentChange(name) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (name == accentName) {
                                Icon(Icons.Filled.Check, contentDescription = name, tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                PrefSwitchRow("Dark theme", dark, accent, textMain) { onDarkChange(it) }
            }
        }

        // Voice
        item {
            PrefCard("🎤 Voice", card, textMain) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Bolne ki bhasha", color = textMain, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    LangChip("Hindi", voiceLang == "hi", accent) { onVoiceLangChange("hi") }
                    Spacer(Modifier.width(8.dp))
                    LangChip("English", voiceLang == "en", accent) { onVoiceLangChange("en") }
                }
                Spacer(Modifier.height(6.dp))
                PrefSwitchRow("Jawab bolkar sunao (TTS)", ttsOn, accent, textMain) { onTtsChange(it) }
            }
        }

        // Agent
        item {
            PrefCard("🤖 Agent", card, textMain) {
                PrefSwitchRow("Hamesha ON mode", serviceOn, accent, textMain) { onServiceChange(it) }
                Text("Notification se agent hamesha ek tap door rahega", color = textDim, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Screen Control", color = textMain, fontSize = 14.sp)
                        Text("YouTube auto-play, screenshot, scroll ke liye", color = textDim, fontSize = 12.sp)
                    }
                    Surface(color = if (a11yOn) GreenOk else Color(0xFF55555E), shape = RoundedCornerShape(50)) {
                        Text(
                            if (a11yOn) "Enabled ●" else "OFF",
                            color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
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
                Spacer(Modifier.height(6.dp))
                PrefSwitchRow("Auto update check (app khulne par)", autoUpdate, accent, textMain) {
                    autoUpdate = it; Prefs.setAutoUpdate(ctx, it)
                }
            }
        }

        // Gemini API
        item {
            PrefCard("✨ Gemini API", card, textMain) {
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
                        focusedBorderColor = accent, unfocusedBorderColor = Color.Gray
                    ),
                    shape = RoundedCornerShape(14.dp)
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            Prefs.setGeminiKey(ctx, keyText)
                            apiStatus = "Key save ho gayi ✓"
                            apiOk = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        shape = RoundedCornerShape(20.dp)
                    ) { Text("Save", color = Color.White) }
                    OutlinedButton(
                        onClick = {
                            Prefs.setGeminiKey(ctx, keyText)
                            testing = true
                            apiStatus = "Test ho raha hai..."
                            apiOk = null
                            scope.launch {
                                when (val r = GeminiBrain.test(keyText)) {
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
                        shape = RoundedCornerShape(20.dp)
                    ) { Text("Test API", color = accent) }
                }
                if (apiStatus.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        apiStatus,
                        color = when (apiOk) { true -> GreenOk; false -> Color(0xFFFF5252); null -> textDim },
                        fontSize = 12.sp
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text("Free key: aistudio.google.com — key sirf tumhare phone mein rehti hai.", color = textDim, fontSize = 11.sp)
            }
        }

        // Updates
        item {
            PrefCard("⬇️ Updates", card, textMain) {
                Text("Version ${BuildConfig.VERSION_NAME}", color = textMain, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(
                    if (lastCheck > 0) "Last checked: " + SimpleDateFormat("dd MMM, hh:mm a", Locale.ENGLISH).format(Date(lastCheck))
                    else "Abhi tak check nahi hua",
                    color = textDim, fontSize = 12.sp
                )
                Spacer(Modifier.height(8.dp))
                if (hasUpdate) {
                    Button(
                        onClick = onShowUpdate,
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Naya update uplabdh hai — Update karo", color = Color.White) }
                } else {
                    Button(
                        onClick = onCheckUpdates,
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Check for updates", color = Color.White) }
                }
            }
        }

        item {
            Text(
                "App Preferences • v${BuildConfig.VERSION_NAME} • AI Assistant",
                color = textDim, fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

@Composable
fun PrefCard(title: String, card: Color, textMain: Color, content: @Composable ColumnScope.() -> Unit) {
    Surface(color = card, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, color = textMain, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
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
                uncheckedTrackColor = Color(0xFF55555E)
            )
        )
    }
}

@Composable
fun LangChip(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Surface(
        color = if (selected) accent else Color(0xFF55555E),
        shape = RoundedCornerShape(50),
        modifier = Modifier.clickable { onClick() }
    ) {
        Text(
            label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}
