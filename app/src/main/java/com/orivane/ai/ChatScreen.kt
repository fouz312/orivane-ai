package com.orivane.ai

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
private fun Bubble(label: String, text: String, tint: Color) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .background(Color(0xFF241F42), RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Text(label, color = tint, fontSize = 12.sp)
        Text(text)
    }
}

@Composable
fun ChatScreen(assistant: String, color: Color, onBack: () -> Unit) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).dao() }
    val scope = rememberCoroutineScope()
    // -1 = history list, 0 = new chat, other = saved chat
    var chatId by rememberSaveable { mutableLongStateOf(-1L) }
    var draft by rememberSaveable { mutableStateOf("") }
    var toDelete by remember { mutableStateOf<Chat?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var streaming by remember { mutableStateOf("") }
    val chats by remember { dao.chats(assistant) }.collectAsState(emptyList())
    val messages by remember(chatId) { dao.messages(chatId) }.collectAsState(emptyList())
    val listState = rememberLazyListState()
    val goBack = { if (chatId == -1L) onBack() else { chatId = -1L; draft = "" } }

    BackHandler { goBack() }
    DisposableEffect(Unit) { onDispose { ChatEngine.cancel() } }
    LaunchedEffect(messages.size, streaming.length) {
        val count = messages.size + if (streaming.isNotEmpty()) 1 else 0
        if (count > 0) listState.scrollToItem(count - 1)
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
                    Bubble(if (message.fromUser) "You" else assistant, message.text, color)
                }
                item(key = "streaming") {
                    if (streaming.isNotEmpty()) Bubble(assistant, streaming, color)
                }
            }
            if (status.isNotEmpty()) Text(status, fontSize = 12.sp)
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
                            scope.launch {
                                var id = chatId
                                if (id == 0L) {
                                    id = dao.addChat(Chat(title = text.take(40), assistant = assistant))
                                    chatId = id
                                }
                                dao.addMessage(Message(chatId = id, fromUser = true, text = text))
                                busy = true
                                streaming = ""
                                status = "Loading model..."
                                val loadError = ChatEngine.ensureLoaded(context, assistant)
                                if (loadError.isNotEmpty()) {
                                    status = loadError
                                    busy = false
                                    return@launch
                                }
                                status = "Thinking..."
                                val history = dao.messages(id).first()
                                val prompt = ChatEngine.buildPrompt(assistant, history)
                                val error = ChatEngine.reply(prompt) { streaming = it; status = "" }
                                val answer = streaming.trim()
                                if (answer.isNotEmpty()) {
                                    dao.addMessage(Message(chatId = id, fromUser = false, text = answer))
                                }
                                streaming = ""
                                status = error
                                busy = false
                            }
                        }
                    ) { Text("Send") }
                }
            }
        }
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
