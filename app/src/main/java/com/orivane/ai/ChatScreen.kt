package com.orivane.ai

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import kotlinx.coroutines.launch

@Composable
private fun Bubble(label: String, text: String, tint: Color, extra: @Composable ColumnScope.() -> Unit = {}) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .background(Color(0xFF241F42), RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Text(label, color = tint, fontSize = 12.sp)
        Text(text)
        extra()
    }
}

@Composable
fun ChatScreen(assistant: String, color: Color, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE) }
    val emailOn = prefs.getBoolean("int_email", false)
    val filesOn = prefs.getString("int_files", null) != null
    val dao = remember { AppDatabase.get(context).dao() }
    val scope = rememberCoroutineScope()
    // -1 = history list, 0 = new chat, other = saved chat
    var chatId by rememberSaveable { mutableLongStateOf(-1L) }
    var draft by rememberSaveable { mutableStateOf("") }
    var toDelete by remember { mutableStateOf<Chat?>(null) }
    var note by remember { mutableStateOf("") }
    var follow by remember { mutableStateOf(true) }
    var actionFor by remember { mutableStateOf<Message?>(null) }
    var actionKind by remember { mutableStateOf("") }
    var actionField by remember { mutableStateOf("") }
    val chats by remember { dao.chats(assistant) }.collectAsState(emptyList())
    val messages by remember(chatId) { dao.messages(chatId) }.collectAsState(emptyList())
    val listState = rememberLazyListState()
    val busy = ChatEngine.busy
    val showStreaming = ChatEngine.streaming.isNotEmpty() && ChatEngine.streamingChat == chatId
    val goBack = { if (chatId == -1L) onBack() else { chatId = -1L; draft = "" } }

    BackHandler { goBack() }

    // Remember whether the reader is at the bottom (follow the answer) or reading higher up.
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

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
        TextButton(onClick = goBack) { Text("Back") }
        Text(assistant, color = color, fontSize = 24.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Model: ${ChatEngine.activeModel ?: "none loaded"}", fontSize = 12.sp, modifier = Modifier.weight(1f))
            if (ChatEngine.activeModel != null && !busy) {
                TextButton(onClick = { ChatEngine.unload() }) { Text("Unload") }
            }
        }

        if (chatId == -1L) {
            Button(onClick = { chatId = 0L }) { Text("New chat") }
            if (chats.isEmpty()) Text("No saved chats yet.")
            LazyColumn(Modifier.weight(1f)) {
                items(chats, key = { it.id }) { chat ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(chat.title, Modifier.weight(1f).clickable { chatId = chat.id }.padding(vertical = 16.dp))
                        TextButton(onClick = { toDelete = chat }) { Text("Delete") }
                    }
                }
            }
        } else {
            LazyColumn(Modifier.weight(1f), state = listState) {
                items(messages, key = { it.id }) { message ->
                    Bubble(if (message.fromUser) "You" else assistant, message.text, color) {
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
            val line = note.ifEmpty { ChatEngine.status }
            if (line.isNotEmpty()) Text(line, fontSize = 12.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(draft, { draft = it }, Modifier.weight(1f), placeholder = { Text("Message") }, maxLines = 4)
                if (busy) {
                    TextButton(onClick = { ChatEngine.cancel() }) { Text("Stop") }
                } else {
                    TextButton(
                        enabled = draft.isNotBlank(),
                        onClick = {
                            val text = draft.trim()
                            draft = ""
                            note = ""
                            follow = true
                            ChatEngine.send(context, assistant, chatId, text) { chatId = it }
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

    toDelete?.let { chat ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Delete this chat?") },
            text = { Text(chat.title) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { dao.deleteChat(chat) }
                    toDelete = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancel") } }
        )
    }
}
        
