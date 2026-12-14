package com.orivane.ai

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(textScale: Float, onTextScale: (Float) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val memory = remember {
        ActivityManager.MemoryInfo().also {
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it)
        }
    }
    val freeStorage = remember { StatFs(context.filesDir.path).availableBytes }
    fun size(bytes: Long) = Formatter.formatFileSize(context, bytes)

    BackHandler { onBack() }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack) { Text("Back") }
        Text("Settings", fontSize = 28.sp)

        Text("Chat text size: ${(textScale * 100).roundToInt()}%")
        Slider(value = textScale, onValueChange = onTextScale, valueRange = 0.8f..1.5f)
        Text("This is how chat text will look.", fontSize = (16 * textScale).sp)

        HorizontalDivider()
        Text("This device", fontSize = 20.sp)
        Text("Total RAM: ${size(memory.totalMem)}")
        Text("Available RAM: ${size(memory.availMem)}")
        Text("Free storage: ${size(freeStorage)}")

        HorizontalDivider()
        Button(onClick = { confirm = true }) { Text("Delete all chats") }
        Text(status)
        Text("Orivane stores your chats in this app on your device.")
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete all chats?") },
            text = { Text("This removes chats for all three assistants and can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    scope.launch {
                        AppDatabase.get(context).dao().deleteAllChats()
                        status = "All chats deleted."
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
        )
    }
}
