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
import kotlinx.coroutines.launch

@Composable
fun ChatScreen(assistant: String, color: Color, onBack: () -> Unit) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).dao() }
    val scope = rememberCoroutineScope()
    // -1 = history list, 0 = new chat, other = saved chat
    var chatId by rememberSaveable { mutableLongStateOf(-1L) }
    var draft by rememberSaveable { mutableStateOf("") }
    var toDelete by remember { mutableStateOf<Chat?>(null) }
    val chats by remember { dao.chats(assistant) }.collectAsState(emptyList())
    val messages by remember(chatId) { dao.messages(chatId) }.collectAsState(emptyList())
    val listState = rememberLazyListState()
    val goBack = { if (chatId == -1L) onBack() else { chatId = -1L; draft = "" } }

    BackHandler { goBack() }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.scrollToItem(messages.size - 1)
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
        TextButton(onClick = goBack) { Text("Back") }
        Text(assistant, color = color, fontSize = 24.sp)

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
            Text("No AI model yet. Messages are saved, but get no reply.", fontSize = 12.sp)
            LazyColumn(Modifier.weight(1f), state = listState) {
                items(messages, key = { it.id }) { message ->
                    Text(
                        message.text,
                        Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            .background(Color(0xFF241F42), RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(draft, { draft = it }, Modifier.weight(1f), placeholder = { Text("Message") }, maxLines = 4)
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
                        }
                    }
                ) { Text("Send") }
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
