package com.orivane.ai

import android.Manifest
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun IntegrationCard(
    title: String, why: String, status: String,
    onEnable: () -> Unit, onSkip: () -> Unit
) {
    Column(
        Modifier.fillMaxWidth()
            .background(Color(0xFF241F42), RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        Text(title, fontSize = 20.sp)
        Text(why)
        Text("Status: $status", fontSize = 12.sp)
        Row {
            Button(onClick = onEnable) { Text("Enable") }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = onSkip) { Text("Not now") }
        }
    }
}

@Composable
fun SetupScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var files by remember { mutableStateOf(prefs.getString("int_files", null)) }
    var calendar by remember { mutableStateOf(prefs.getBoolean("int_calendar", false)) }
    var email by remember { mutableStateOf(prefs.getBoolean("int_email", false)) }
    var device by remember { mutableStateOf(prefs.getBoolean("int_device", false)) }
    var note by remember { mutableStateOf("") }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            files = uri.toString()
            prefs.edit().putString("int_files", files).apply()
        }
    }
    val calendarPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        calendar = result.isNotEmpty() && result.values.all { it }
        prefs.edit().putBoolean("int_calendar", calendar).apply()
        note = if (calendar) "" else "Calendar permission was not given, so Calendar stays off."
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Welcome to Orivane", fontSize = 28.sp)
        Text(
            "These features are optional. Each one explains what it needs before asking. " +
                "For now this only saves your choices. The AI can't use them yet."
        )

        IntegrationCard(
            "Files",
            "You pick one folder. Later, the AI will only be able to see that folder. " +
                "Android shows its own folder picker and no other files are shared.",
            if (files != null) "Folder chosen" else "Off",
            onEnable = { folderPicker.launch(null) },
            onSkip = { files = null; prefs.edit().remove("int_files").apply() }
        )
        IntegrationCard(
            "Calendar",
            "Lets Orivane read your calendar events and add or change events. " +
                "Android will ask you to allow Calendar access.",
            if (calendar) "On" else "Off",
            onEnable = {
                calendarPermission.launch(
                    arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
                )
            },
            onSkip = { calendar = false; prefs.edit().putBoolean("int_calendar", false).apply() }
        )
        IntegrationCard(
            "Email and messages",
            "The AI can write email and message drafts and open them in your own apps. " +
                "You press Send there. It can't read your inbox yet. No permission is needed.",
            if (email) "On" else "Off",
            onEnable = { email = true; prefs.edit().putBoolean("int_email", true).apply() },
            onSkip = { email = false; prefs.edit().putBoolean("int_email", false).apply() }
        )
        IntegrationCard(
            "Device helper",
            "Shows your free storage and memory, and opens Android settings pages or other apps. " +
                "No permission is needed.",
            if (device) "On" else "Off",
            onEnable = { device = true; prefs.edit().putBoolean("int_device", true).apply() },
            onSkip = { device = false; prefs.edit().putBoolean("int_device", false).apply() }
        )

        if (note.isNotEmpty()) Text(note)
        Button(onClick = {
            prefs.edit().putBoolean("setup_done", true).apply()
            onDone()
        }) { Text("Finish") }
        Text("You can run this again any time from the Setup button on the dashboard.", fontSize = 12.sp)
    }
}
