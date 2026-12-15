package com.orivane.ai

import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PreviewScreen(file: File, root: File, onClose: () -> Unit) {
    val logs = remember { mutableStateListOf<String>() }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var showConsole by remember { mutableStateOf(true) }
    val rootPath = remember(root) { root.canonicalPath }

    fun log(line: String) {
        logs.add(line)
        if (logs.size > 200) logs.removeAt(0)
    }

    BackHandler { onClose() }
    DisposableEffect(Unit) {
        onDispose {
            webView?.destroy()
            webView = null
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose) { Text("Back") }
            Text("Preview: ${file.name}", Modifier.weight(1f), fontSize = 16.sp, maxLines = 1)
            TextButton(onClick = { logs.clear(); webView?.reload() }) { Text("Refresh") }
            TextButton(onClick = { showConsole = !showConsole }) { Text(if (showConsole) "Hide console" else "Console") }
        }

        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = true
                    settings.allowContentAccess = false
                    setBackgroundColor(android.graphics.Color.WHITE)
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                            log("${m.messageLevel()}: ${m.message()} (line ${m.lineNumber()})")
                            return true
                        }

                        override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult): Boolean {
                            log("ALERT: $message")
                            result.confirm()
                            return true
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val url = request.url
                            if (url.scheme == "file") {
                                val path = try { File(url.path ?: "").canonicalPath } catch (e: Exception) { "" }
                                if (path != rootPath && !path.startsWith(rootPath + File.separator)) {
                                    log("BLOCKED: link outside the project (${url.path})")
                                    return true
                                }
                            }
                            return false
                        }

                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                            log("ERROR: could not load ${request.url} (${error.description})")
                        }
                    }
                    loadUrl("file://" + file.absolutePath)
                    webView = this
                }
            }
        )

        if (showConsole) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Console", Modifier.weight(1f), fontSize = 14.sp)
                TextButton(onClick = { logs.clear() }) { Text("Clear") }
            }
            Column(Modifier.fillMaxWidth().height(150.dp).verticalScroll(rememberScrollState())) {
                if (logs.isEmpty()) Text("No messages.", fontSize = 12.sp)
                for (line in logs) {
                    val bad = line.startsWith("ERROR") || line.startsWith("BLOCKED")
                    Text(line, fontSize = 12.sp, color = if (bad) Color(0xFFFF7A70) else Color.Unspecified)
                }
            }
        }
    }
}
