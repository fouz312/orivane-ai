package com.orivane.ai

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val assistants = listOf("Coding AI", "Daily Life AI", "Advanced AI")

fun assistantColor(name: String) = when (name) {
    "Coding AI" -> Color(0xFFFFB547)
    "Daily Life AI" -> Color(0xFF3DD6C6)
    else -> Color(0xFFFF7A70)
}

@Composable
private fun Bubble(
    label: String, text: String, tint: Color, attachment: String? = null,
    extra: @Composable ColumnScope.() -> Unit = {}
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .background(Color(0xFF241F42), RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Text(label, color = tint, fontSize = 12.sp)
        if (attachment != null) Text("Attached: $attachment", color = tint, fontSize = 12.sp)
        Text(text)
        extra()
    }
}

@Composable
fun ChatScreen(
    chatId: Long, assistant: String, title: String, showMenu: Boolean,
    onMenu: () -> Unit, onAssistant: (String) -> Unit, onChat: (Long) -> Unit, onDelete: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE) }
    val emailOn = prefs.getBoolean("int_email", false)
    val filesOn = prefs.getString("int_files", null) != null
    val dao = remember { AppDatabase.get(context).dao() }
    var draft by rememberSaveable { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var follow by remember { mutableStateOf(true) }
    var pick by remember { mutableStateOf(false) }
    var attached by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }
    var actionFor by remember { mutableStateOf<Message?>(null) }
    var actionKind by remember { mutableStateOf("") }
    var actionField by remember { mutableStateOf("") }
    val messages by remember(chatId) { dao.messages(chatId) }.collectAsState(emptyList())
    val listState = rememberLazyListState()
    val busy = ChatEngine.busy
    val color = assistantColor(assistant)
    val showStreaming = chatId != 0L && ChatEngine.streaming.isNotEmpty() && ChatEngine.streamingChat == chatId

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
                    item { Text("Ask anything. Pick an AI below before your first message.", Modifier.padding(16.dp)) }
                }
                items(messages, key = { it.id }) { message ->
                    val parsed = parseMessage(message.text)
                    val fileLabel = parsed.fileName?.let { "$it (${parsed.fileContent.length} characters)" }
                    Bubble(if (message.fromUser) "You" else assistant, parsed.text, color, fileLabel) {
                        if (!message.fromUser && !busy && (emailOn || filesOn)) {
                            Row(Modifier.horizontalScroll(rememberScrollState())) {
                                if (emailOn) {
                                    TextButton(onClick = { actionKind = "email"; actionField = ""; actionFor = message }) { Text("Email draft") }
                                    TextButton(onClick = { actionKind = "sms"; actionField = ""; actionFor = message }) { Text("Message draft") }
                                }
                                if (filesOn) {
                                    TextButton(onClick = { actionKind = "file"; actionField = ""; actionFor = message }) { Text("Save file") }
                                }
                            }
                        }
                    }
                }
                item(key = "streaming") {
                    if (showStreaming) Bubble(assistant, ChatEngine.streaming, color)
                }
            }

            val line = note.ifEmpty {
                ChatEngine.status.replace(
                    " (Dashboard, then Models)",
                    " (see Models in the menu; it may still be downloading)"
                )
            }
            if (line.isNotEmpty()) Text(line, fontSize = 12.sp)

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (chatId == 0L) {
                    Box {
                        TextButton(onClick = { pick = true }) { Text("$assistant  v", color = color) }
                        DropdownMenu(expanded = pick, onDismissRequest = { pick = false }) {
                            for (name in assistants) {
                                DropdownMenuItem(
                                    text = { Text(name) },
                                    onClick = { onAssistant(name); pick = false }
                                )
                            }
                        }
                    }
                } else {
                    Text(assistant, color = color, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 12.dp))
                }
                Text("Model: ${ChatEngine.activeModel ?: "none loaded"}", fontSize = 11.sp)
            }
            attached?.let { file ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Attached: ${file.first} (${file.second.length} characters)", Modifier.weight(1f), fontSize = 12.sp)
                    TextButton(onClick = { attached = null; note = "" }) { Text("Remove") }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = !busy, onClick = { picker.launch(arrayOf("*/*")) }) { Text("+") }
                OutlinedTextField(draft, { draft = it }, Modifier.weight(1f), placeholder = { Text("Message") }, maxLines = 4)
                if (busy) {
                    TextButton(onClick = { ChatEngine.cancel() }) { Text("Stop") }
                } else {
                    TextButton(
                        enabled = draft.isNotBlank() || attached != null,
                        onClick = {
                            val file = attached
                            val text = draft.trim().ifEmpty { "Please read this file and summarize it." }
                            draft = ""
                            attached = null
                            note = ""
                            follow = true
                            ChatEngine.send(context, assistant, chatId, text, file?.first, file?.second ?: "") { onChat(it) }
                        }
                    ) { Text("Send") }
                }
            }
        }
    }

    actionFor?.let { m ->
        AlertDialog(
            onDismissRequest = { actionFor = null },
            title = {
                Text(
                    when (actionKind) {
                        "email" -> "Prepare an email draft"
                        "sms" -> "Prepare a message draft"
                        else -> "Save as a text file"
                    }
                )
            },
            text = {
                Column {
                    OutlinedTextField(
                        actionField, { actionField = it }, singleLine = true,
                        label = {
                            Text(
                                when (actionKind) {
                                    "email" -> "To (email address)"
                                    "sms" -> "Phone number"
                                    else -> "File name, like reply.txt"
                                }
                            )
                        }
                    )
                    Text("This AI reply will be used as the text.", fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = actionField.isNotBlank(),
                    onClick = {
                        val value = actionField.trim()
                        when (actionKind) {
                            "email" -> {
                                prepareEmail(value, m.text.lines().firstOrNull().orEmpty().take(60), m.text)
                                note = "Email draft is waiting in Actions."
                            }
                            "sms" -> {
                                prepareMessage(value, m.text)
                                note = "Message draft is waiting in Actions."
                            }
                            else -> note = FileTools.create(context, value, m.text)
                        }
                        actionFor = null
                        actionField = ""
                    }
                ) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { actionFor = null }) { Text("Cancel") } }
        )
    }
}
