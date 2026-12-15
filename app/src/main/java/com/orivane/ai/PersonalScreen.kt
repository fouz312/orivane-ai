package com.orivane.ai

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
private fun Box2(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .background(Color(0xFF241F42), RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, fontSize = 18.sp)
        content()
    }
}

@Composable
fun PersonalScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val filesOn = prefs.getString("int_files", null) != null
    val calendarOn = prefs.getBoolean("int_calendar", false)
    var tick by remember { mutableIntStateOf(0) }
    val files = remember(tick) { if (filesOn) FileTools.list(context) else emptyList() }
    val events = remember(tick) { if (calendarOn) CalendarTools.upcoming(context) else emptyList() }
    var selected by remember { mutableStateOf<DocumentFile?>(null) }
    var preview by remember { mutableStateOf("") }
    var newName by rememberSaveable { mutableStateOf("") }
    var createName by rememberSaveable { mutableStateOf("") }
    var createText by rememberSaveable { mutableStateOf("") }
    var evTitle by rememberSaveable { mutableStateOf("") }
    var evStart by rememberSaveable { mutableStateOf("") }
    var evMinutes by rememberSaveable { mutableStateOf("60") }
    var message by remember { mutableStateOf("") }

    BackHandler { onBack() }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack) { Text("Back") }
        Text("Personal", fontSize = 28.sp)
        Text("Renaming, deleting and new calendar events wait in Actions until you approve them.")
        if (message.isNotEmpty()) Text(message)
        TextButton(onClick = { tick++ }) { Text("Refresh") }

        Box2("Files") {
            if (!filesOn) Text("Choose a folder in Setup first.") else {
                if (files.isEmpty()) Text("The folder is empty.")
                for (f in files) {
                    TextButton(onClick = {
                        selected = f
                        newName = f.name ?: ""
                        preview = if (f.isFile) FileTools.readText(context, f) else "This is a folder."
                    }) { Text((if (f.isDirectory) "[folder] " else "") + (f.name ?: "?")) }
                }
                selected?.let { f ->
                    Text("Selected: ${f.name}")
                    Text(preview, fontSize = 12.sp)
                    OutlinedTextField(newName, { newName = it }, Modifier.fillMaxWidth(), label = { Text("New name") })
                    Row {
                        Button(
                            enabled = newName.isNotBlank() && newName != f.name,
                            onClick = { prepareRename(f, newName.trim()); message = "Rename is waiting in Actions." }
                        ) { Text("Prepare rename") }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { prepareDelete(f); message = "Delete is waiting in Actions." }) {
                            Text("Prepare delete")
                        }
                    }
                }
                HorizontalDivider()
                Text("Create a text file")
                OutlinedTextField(createName, { createName = it }, Modifier.fillMaxWidth(), label = { Text("File name, like notes.txt") })
                OutlinedTextField(createText, { createText = it }, Modifier.fillMaxWidth(), label = { Text("Text") })
                Button(
                    enabled = createName.isNotBlank(),
                    onClick = {
                        message = FileTools.create(context, createName.trim(), createText)
                        tick++
                    }
                ) { Text("Create file") }
            }
        }

        Box2("Calendar: next 7 days") {
            if (!calendarOn) Text("Turn on Calendar in Setup first.") else {
                if (events.isEmpty()) Text("No events.")
                for (line in events) Text(line, fontSize = 14.sp)
                HorizontalDivider()
                Text("Add an event")
                OutlinedTextField(evTitle, { evTitle = it }, Modifier.fillMaxWidth(), label = { Text("Title") })
                OutlinedTextField(evStart, { evStart = it }, Modifier.fillMaxWidth(), label = { Text("Start, like 2026-12-20 15:00") })
                OutlinedTextField(evMinutes, { evMinutes = it }, Modifier.fillMaxWidth(), label = { Text("Minutes") })
                Button(
                    enabled = evTitle.isNotBlank(),
                    onClick = {
                        val start = try {
                            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse(evStart.trim())?.time
                        } catch (e: Exception) { null }
                        val minutes = evMinutes.trim().toIntOrNull()
                        if (start == null || minutes == null || minutes <= 0) {
                            message = "Write the start like 2026-12-20 15:00 and minutes as a number."
                        } else {
                            prepareEvent(evTitle.trim(), start, minutes)
                            message = "The event is waiting in Actions."
                        }
                    }
                ) { Text("Prepare event") }
            }
        }
    }
}
