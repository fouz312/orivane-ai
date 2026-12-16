package com.orivane.ai

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

val assistants = listOf("Coding AI", "Daily Life AI", "Advanced AI")

fun assistantColor(name: String) = when (name) {
    "Coding AI" -> Color(0xFFFFB547)
    "Daily Life AI" -> Color(0xFF3DD6C6)
    else -> Color(0xFFFF7A70)
}

// Splits a reply into (isCode, text) parts using triple-backtick fences.
private fun splitCode(text: String): List<Pair<Boolean, String>> {
    val out = ArrayList<Pair<Boolean, String>>()
    var i = 0
    while (i < text.length) {
        val s = text.indexOf("```", i)
        if (s < 0) { out.add(false to text.substring(i)); break }
        if (s > i) out.add(false to text.substring(i, s))
        val nl = text.indexOf('\n', s)
        if (nl < 0) { out.add(false to text.substring(s)); break }
        val e = text.indexOf("```", nl)
        if (e < 0) { out.add(true to text.substring(nl + 1)); break }
        out.add(true to text.substring(nl + 1, e).trimEnd('\n'))
        i = e + 3
    }
    return out
}

@Composable
private fun CodeBox(code: String, onCopy: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .background(Color(0xFF12102A), RoundedCornerShape(10.dp))
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Copy box", Modifier.weight(1f), fontSize = 11.sp)
            TextButton(onClick = onCopy) { Text("Copy") }
        }
        Text(
            code, fontFamily = FontFamily.Monospace, fontSize = 13.sp, softWrap = false,
            modifier = Modifier.horizontalScroll(rememberScrollState())
        )
    }
}

@Composable
private fun AiText(text: String, onCopy: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        for ((isCode, part) in splitCode(text)) {
            if (isCode) CodeBox(part) { onCopy(part) }
            else if (part.isNotBlank()) Text(part.trim())
        }
    }
}

@Composable
fun ChatScreen(
    chatId: Long, assistant: String, title: String, showMenu: Boolean,
    onMenu: () -> Unit, onAssistant: (String) -> Unit, onChat: (Long) -> Unit, onDelete: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val dao = remember { AppDatabase.get(context).dao() }
    val scope = rememberCoroutineScope()
    var draft by rememberSaveable { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var follow by remember { mutableStateOf(true) }
    var pick by remember { mutableStateOf(false) }
    var effort by remember { mutableStateOf(prefs.getString("effort", "Medium") ?: "Medium") }
    var attached by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }
    val messages by remember(chatId) { dao.messages(chatId) }.collectAsState(emptyList())
    val listState = rememberLazyListState()
    val color = assistantColor(assistant)
    val writing = chatId != 0L && chatId == ChatEngine.activeChat
    val waiting = chatId != 0L && chatId in ChatEngine.queued
    val showStreaming = chatId != 0L && ChatEngine.streaming.isNotEmpty() && ChatEngine.streamingChat == chatId

    fun copy(text: String) {
        clipboard.setText(AnnotatedString(text))
        note = "Copied."
    }

    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val file = loadAttachment(context, uri)
                attached = file
                note = if (file.third) "Only the first $MAX_ATTACH_CHARS characters were attached." else ""
            } catch (e: Exception) {
                note = e.message ?: "Could not read that file."
            }
        }
    }

    LaunchedEffect(chatId) { note = ""; follow = true }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { moving ->
            if (!moving) follow = !listState.canScrollForward
        }
    }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty() && follow) listState.scrollToItem(messages.size - 1)
    }
    LaunchedEffect(ChatEngine.streaming.length) {
        if (showStreaming && follow) listState.scrollBy(1_000_000f)
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 820.dp).fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showMenu) TextButton(onClick = onMenu) { Text("Menu") }
                Text(title, Modifier.weight(1f), fontSize = 18.sp, maxLines = 1)
                if (chatId != 0L) TextButton(onClick = onDelete) { Text("Delete") }
            }

            LazyColumn(Modifier.weight(1f), state = listState) {
                if (messages.isEmpty() && !showStreaming) {
                    item { Text("Ask anything. You can change the AI and effort at the bottom right.", Modifier.padding(16.dp)) }
                }
                items(messages, key = { it.id }) { message ->
                    val parsed = parseMessage(message.text)
                    if (message.fromUser) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = Alignment.End) {
                            Column(
                                Modifier.widthIn(max = 600.dp)
                                    .background(Color(0xFF2C2752), RoundedCornerShape(16.dp))
                                    .padding(12.dp)
                            ) {
                                parsed.fileName?.let {
                                    Text("Attached: $it (${parsed.fileContent.length} characters)", color = color, fontSize = 12.sp)
                                }
                                Text(parsed.text)
                            }
                            Row {
                                TextButton(onClick = { copy(parsed.text) }) { Text("Copy") }
                                if (!writing && !waiting) {
                                    TextButton(onClick = {
                                        scope.launch { dao.deleteMessagesFrom(chatId, message.id) }
                                        ChatEngine.resetSummary(context, chatId)
                                        draft = parsed.text
                                        attached = null
                                    }) { Text("Edit") }
                                }
                            }
                        }
                    } else {
                        AiText(message.text) { copy(it) }
                        TextButton(onClick = { copy(message.text) }) { Text("Copy") }
                    }
                }
                item(key = "streaming") {
                    if (showStreaming) AiText(ChatEngine.streaming) { copy(it) }
                }
            }

            val line = note.ifEmpty {
                if (ChatEngine.statusChat == chatId) {
                    ChatEngine.status.replace(
                        " (Dashboard, then Models)",
                        " (see Models in the menu; it may still be downloading)"
                    )
                } else ""
            }
            attached?.let { file ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Attached: ${file.first} (${file.second.length} characters)", Modifier.weight(1f), fontSize = 12.sp)
                    TextButton(onClick = { attached = null; note = "" }) { Text("Remove") }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = !writing && !waiting, onClick = { picker.launch(arrayOf("*/*")) }) { Text("+") }
                OutlinedTextField(
                    draft, { draft = it }, Modifier.weight(1f), maxLines = 4,
                    shape = RoundedCornerShape(20.dp), placeholder = { Text("Message") }
                )
                if (writing) {
                    TextButton(onClick = { ChatEngine.cancel() }) { Text("Stop") }
                } else if (waiting) {
                    Text("Waiting...", fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp))
                } else {
                    TextButton(
                        enabled = draft.isNotBlank() || attached != null,
                        onClick = {
                            val file = attached
                            val text = draft.trim().ifEmpty { "Please read this file and summarize it." }
                            if (Build.VERSION.SDK_INT >= 33 &&
                                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                            ) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                            draft = ""
                            attached = null
                            note = ""
                            follow = true
                            ChatEngine.send(
                                context, assistant, chatId, text, file?.first, file?.second ?: "", effort
                            ) { onChat(it) }
                        }
                    ) { Text("Send") }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    line.ifEmpty { "Model: ${ChatEngine.activeModel ?: "none loaded"}" },
                    Modifier.weight(1f).padding(start = 12.dp), fontSize = 11.sp
                )
                Box {
                    TextButton(onClick = { pick = true }) { Text("$assistant  |  $effort  v", color = color) }
                    DropdownMenu(expanded = pick, onDismissRequest = { pick = false }) {
                        for (name in assistants) {
                            DropdownMenuItem(
                                text = { Text((if (name == assistant) "✓ " else "    ") + name) },
                                onClick = {
                                    pick = false
                                    if (chatId == 0L) onAssistant(name)
                                    else scope.launch { dao.setAssistant(chatId, name) }
                                }
                            )
                        }
                        Text("Effort", Modifier.padding(horizontal = 16.dp, vertical = 6.dp), fontSize = 12.sp)
                        for (e in efforts) {
                            DropdownMenuItem(
                                text = { Text((if (e == effort) "✓ " else "    ") + e) },
                                onClick = {
                                    effort = e
                                    prefs.edit().putString("effort", e).apply()
                                    pick = false
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}    
