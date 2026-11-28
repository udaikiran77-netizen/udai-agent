package com.udai.agent

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONArray

/**
 * Agent ka apna browser (v1.3.0) — WebView par chalta hai.
 * Chat commands aur plan steps isko drive kar sakte hain (AgentWeb).
 */
object AgentWeb {
    @Volatile var view: WebView? = null

    /** Browser screen abhi khula na ho to URL yahan rakho — khulte hi load hoga. */
    @Volatile var pendingUrl: String? = null

    fun loadUrl(url: String) {
        val u = when {
            url.startsWith("http://") || url.startsWith("https://") -> url
            url.contains(".") && !url.contains(" ") -> "https://$url"
            else -> "https://www.google.com/search?q=" + java.net.URLEncoder.encode(url, "UTF-8")
        }
        val wv = view
        if (wv == null) {
            pendingUrl = u
        } else {
            wv.post { wv.loadUrl(u) }
        }
    }

    fun search(query: String) {
        loadUrl("https://www.google.com/search?q=" + java.net.URLEncoder.encode(query, "UTF-8"))
    }

    private fun decode(result: String?): String {
        if (result == null || result == "null") return ""
        return try {
            JSONArray("[$result]").optString(0, "")
        } catch (e: Exception) {
            result.trim('"')
        }
    }

    fun pageText(cb: (String) -> Unit) {
        val wv = view ?: return cb("")
        wv.post {
            wv.evaluateJavascript(
                "(function(){return document.body?document.body.innerText.slice(0,1500):''})()"
            ) { cb(decode(it)) }
        }
    }

    fun clickByText(text: String, cb: (Boolean) -> Unit) {
        val wv = view ?: return cb(false)
        val needle = text.lowercase().replace("\\", "\\\\").replace("'", "\\'")
        val js = "(function(){var t='$needle';" +
            "var els=document.querySelectorAll('a,button,[role=\"button\"],input[type=\"submit\"],input[type=\"button\"]');" +
            "for(var i=0;i<els.length;i++){var e=els[i];var s=(e.innerText||e.value||'').toLowerCase();" +
            "if(s.indexOf(t)>=0){e.scrollIntoView();e.click();return 'clicked';}}return 'notfound';})()"
        wv.post {
            wv.evaluateJavascript(js) { cb(decode(it) == "clicked") }
        }
    }

    /** Pehle dikhne wale input/search box mein text bhar kar submit karta hai. */
    fun typeAndSubmit(text: String, cb: (Boolean) -> Unit) {
        val wv = view ?: return cb(false)
        val safe = text.replace("\\", "\\\\").replace("'", "\\'")
        val js = "(function(){var v='$safe';" +
            "var ins=document.querySelectorAll('input[type=\"text\"],input[type=\"search\"],input:not([type])');" +
            "for(var i=0;i<ins.length;i++){var e=ins[i];if(e.offsetParent!==null){e.focus();e.value=v;" +
            "e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));" +
            "var f=e.form;if(f){f.submit();}else{e.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',bubbles:true}));}" +
            "return 'typed';}}return 'noinput';})()"
        wv.post {
            wv.evaluateJavascript(js) { cb(decode(it) == "typed") }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    bg: Color, surface: Color, border: Color, textMain: Color, textDim: Color,
    accent: Color, onBack: () -> Unit
) {
    val ctx = LocalContext.current
    var urlText by remember { mutableStateOf("https://www.google.com") }
    var pageInfo by remember { mutableStateOf("") }
    val webView = remember {
        WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (url != null) urlText = url
                    AgentLog.step("Browser: page load hua — ${view?.title ?: url ?: ""}")
                }
            }
            loadUrl("https://www.google.com")
        }
    }

    DisposableEffect(Unit) {
        AgentWeb.view = webView
        AgentWeb.pendingUrl?.let {
            webView.loadUrl(it)
            AgentWeb.pendingUrl = null
        }
        onDispose {
            if (AgentWeb.view === webView) AgentWeb.view = null
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(bg)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = textMain)
            }
            Text("Agent Browser", color = textMain, fontSize = 16.sp)
            Spacer(Modifier.weight(1f))
            Text("🌐", fontSize = 15.sp)
            Spacer(Modifier.width(10.dp))
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp)
        ) {
            OutlinedTextField(
                value = urlText,
                onValueChange = { urlText = it },
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(50),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = textMain, unfocusedTextColor = textMain,
                    focusedBorderColor = accent, unfocusedBorderColor = border
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { AgentWeb.loadUrl(urlText) })
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { AgentWeb.loadUrl(urlText) },
                colors = ButtonDefaults.buttonColors(containerColor = accent),
                shape = RoundedCornerShape(50)
            ) { Text("Go", color = Color.White) }
        }
        Spacer(Modifier.height(8.dp))
        AndroidView(
            factory = { webView },
            modifier = Modifier.fillMaxWidth().weight(1f)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    AgentLog.step("Browser page padh raha hoon")
                    AgentWeb.pageText { t ->
                        pageInfo = if (t.isBlank()) "Page par text nahi mila" else t.take(220)
                        AgentLog.ok("Page padh liya (${t.length} characters)")
                    }
                },
                shape = RoundedCornerShape(50)
            ) { Text("Page padho", color = accent, fontSize = 12.5.sp) }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                onClick = { webView.goBack() },
                shape = RoundedCornerShape(50)
            ) { Text("← Back", color = accent, fontSize = 12.5.sp) }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                onClick = { webView.reload() },
                shape = RoundedCornerShape(50)
            ) { Text("Reload", color = accent, fontSize = 12.5.sp) }
        }
        if (pageInfo.isNotBlank()) {
            Text(
                pageInfo, color = textDim, fontSize = 11.5.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)
            )
        }
        Text(
            "Chat mein bolo: 'browser mein example.com kholo' ya 'browser par cricket score search karo'",
            color = textDim, fontSize = 11.sp,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}
