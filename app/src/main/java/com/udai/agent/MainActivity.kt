package com.udai.agent

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import java.util.Locale

private val Tomato = Color(0xFFFF6347)
private val Bg = Color(0xFF000000)
private val Card = Color(0xFF171717)
private val TextMain = Color(0xFFF2F2F2)

data class ChatMsg(val fromUser: Boolean, val text: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val openMic = intent?.getBooleanExtra("open_mic", false) ?: false
        setContent { AgentScreen(openMic) }
    }
}

@Composable
fun AgentScreen(openMic: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { ctx.getSharedPreferences("agent_prefs", Context.MODE_PRIVATE) }

    var messages by remember { mutableStateOf(listOf(ChatMsg(false, "Namaste Udai! Main tumhara agent hoon. Bolo ya likho — YouTube kholoon, video chalaoon, call lagaoon?"))) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var serviceOn by remember { mutableStateOf(prefs.getBoolean("service_on", false)) }
    var showKeyDialog by remember { mutableStateOf(false) }
    var keyText by remember { mutableStateOf(prefs.getString("gemini_key", "") ?: "") }

    // ---- TTS ----
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) {
        val t = TextToSpeech(ctx) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val r = tts?.setLanguage(Locale("hi", "IN"))
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts?.setLanguage(Locale.ENGLISH)
                }
            }
        }
        tts = t
        onDispose { t.stop(); t.shutdown() }
    }
    fun speak(text: String) {
        if (text.isNotBlank()) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "agent")
    }

    fun addMsg(fromUser: Boolean, text: String) {
        messages = messages + ChatMsg(fromUser, text)
    }

    fun handleCommand(raw: String) {
        val command = raw.trim()
        if (command.isEmpty() || busy) return
        addMsg(true, command)
        busy = true
        scope.launch {
            val res = CommandEngine.execute(ctx, command)
            val reply: String = if (!res.needsBrain) {
                res.reply
            } else {
                val key = prefs.getString("gemini_key", "") ?: ""
                if (key.isBlank()) {
                    "Ye command seedha samajh nahi aaya. Settings (gear) mein apna free Gemini API key daal do, phir main koi bhi baat samajh lunga. Abhi seedhe command bolo — jaise 'YouTube kholo' ya 'YouTube par hanuman chalisa chalao'."
                } else {
                    val d = GeminiBrain.decide(command, key)
                    when {
                        d == null -> "Brain se jawab nahi aaya — internet ya API key check karo."
                        d.action == "answer" -> d.reply.ifBlank { "Samajh nahi aaya." }
                        else -> {
                            val out = CommandEngine.executeAction(ctx, d.action, d.param)
                            out
                        }
                    }
                }
            }
            busy = false
            addMsg(false, reply)
            speak(reply)
        }
    }

    // ---- Speech input ----
    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        val results = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        val spoken = results?.firstOrNull()
        if (!spoken.isNullOrBlank()) handleCommand(spoken)
    }
    fun startListening() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Bolo, main sun raha hoon...")
        }
        try { speechLauncher.launch(intent) } catch (e: Exception) { addMsg(false, "Is phone par voice input nahi chala — text likh do.") }
    }

    // ---- Permissions ----
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }
    LaunchedEffect(Unit) {
        permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS))
        if (openMic) startListening()
    }

    MaterialTheme {
        Column(
            modifier = Modifier.fillMaxSize().background(Bg).padding(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🤖 Udai Agent", color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { showKeyDialog = true }) {
                    Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = Tomato)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val svc = Intent(ctx, AgentForegroundService::class.java)
                        if (serviceOn) {
                            ctx.stopService(svc)
                            serviceOn = false
                            prefs.edit().putBoolean("service_on", false).apply()
                        } else {
                            ContextCompat.startForegroundService(ctx, svc)
                            serviceOn = true
                            prefs.edit().putBoolean("service_on", true).apply()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = if (serviceOn) Tomato else Card),
                    shape = RoundedCornerShape(24.dp)
                ) { Text(if (serviceOn) "Hamesha ON ✓" else "Hamesha ON karo", color = TextMain, fontSize = 13.sp) }

                Button(
                    onClick = {
                        ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Card),
                    shape = RoundedCornerShape(24.dp)
                ) { Text("Screen Control ON karo", color = TextMain, fontSize = 13.sp) }
            }

            Spacer(Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages) { m ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start
                    ) {
                        Surface(
                            color = if (m.fromUser) Tomato else Card,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.widthIn(max = 300.dp)
                        ) {
                            Text(
                                m.text,
                                color = TextMain,
                                modifier = Modifier.padding(10.dp),
                                fontSize = 15.sp
                            )
                        }
                    }
                }
                if (busy) {
                    item { Text("Kaam kar raha hoon...", color = Tomato, fontSize = 13.sp) }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Command likho...", color = Color.Gray) },
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextMain,
                        unfocusedTextColor = TextMain,
                        focusedBorderColor = Tomato,
                        unfocusedBorderColor = Color.DarkGray
                    ),
                    shape = RoundedCornerShape(24.dp),
                    singleLine = true
                )
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = {
                        val t = input; input = ""
                        handleCommand(t)
                    },
                    modifier = Modifier.background(Tomato, RoundedCornerShape(24.dp))
                ) { Icon(Icons.Filled.Send, contentDescription = "Send", tint = Color.White) }
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = { startListening() },
                    modifier = Modifier.background(Tomato, RoundedCornerShape(24.dp)).size(56.dp)
                ) { Icon(Icons.Filled.Mic, contentDescription = "Speak", tint = Color.White) }
            }
        }

        if (showKeyDialog) {
            AlertDialog(
                onDismissRequest = { showKeyDialog = false },
                title = { Text("Gemini API Key (free)") },
                text = {
                    Column {
                        Text("Google AI Studio se free key banta hai (aistudio.google.com). Key daalne par agent koi bhi baat samajh kar kaam karega. Key sirf tumhare phone mein rehti hai.", fontSize = 13.sp)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = keyText,
                            onValueChange = { keyText = it },
                            placeholder = { Text("AIza...") },
                            singleLine = true
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        prefs.edit().putString("gemini_key", keyText.trim()).apply()
                        showKeyDialog = false
                    }) { Text("Save") }
                },
                dismissButton = {
                    TextButton(onClick = { showKeyDialog = false }) { Text("Band karo") }
                }
            )
        }
    }
}
