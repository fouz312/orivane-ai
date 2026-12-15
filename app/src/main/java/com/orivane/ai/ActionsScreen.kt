package com.orivane.ai

import android.content.Context
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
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
fun ActionsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val emailOn = prefs.getBoolean("int_email", false)
    val deviceOn = prefs.getBoolean("int_device", false)
    var emailTo by rememberSaveable { mutableStateOf("") }
    var emailSubject by rememberSaveable { mutableStateOf("") }
    var emailBody by rememberSaveable { mutableStateOf("") }
    var smsTo by rememberSaveable { mutableStateOf("") }
    var smsBody by rememberSaveable { mutableStateOf("") }
    var appFilter by rememberSaveable { mutableStateOf("") }
    val apps = remember(deviceOn) { if (deviceOn) launchableApps(context) else emptyList() }
    val matches = if (appFilter.isBlank()) emptyList() else apps.filter { it.first.contains(appFilter, true) }.take(5)

    BackHandler { onBack() }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack) { Text("Back") }
        Text("Actions", fontSize = 28.sp)
        Text("Nothing runs until you tap Approve. Waiting actions are cleared if you close the app.")

        Section("Waiting for your approval") {
            if (ActionQueue.pending.isEmpty()) Text("Nothing waiting.")
            for (action in ActionQueue.pending.toList()) {
                Text(action.title, fontSize = 16.sp)
                Text(action.details, fontSize = 13.sp)
                Row {
                    Button(onClick = { ActionQueue.approve(context, action) }) { Text("Approve") }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { ActionQueue.reject(action) }) { Text("Reject") }
                }
            }
        }

        Section("Email draft") {
            if (!emailOn) Text("Turn on Email and messages in Setup first.") else {
                OutlinedTextField(emailTo, { emailTo = it }, Modifier.fillMaxWidth(), label = { Text("To") })
                OutlinedTextField(emailSubject, { emailSubject = it }, Modifier.fillMaxWidth(), label = { Text("Subject") })
                OutlinedTextField(emailBody, { emailBody = it }, Modifier.fillMaxWidth(), label = { Text("Message") })
                Button(
                    enabled = emailTo.isNotBlank(),
                    onClick = { prepareEmail(emailTo.trim(), emailSubject, emailBody) }
                ) { Text("Prepare") }
            }
        }

        Section("Message draft") {
            if (!emailOn) Text("Turn on Email and messages in Setup first.") else {
                OutlinedTextField(smsTo, { smsTo = it }, Modifier.fillMaxWidth(), label = { Text("Phone number") })
                OutlinedTextField(smsBody, { smsBody = it }, Modifier.fillMaxWidth(), label = { Text("Message") })
                Button(
                    enabled = smsTo.isNotBlank(),
                    onClick = { prepareMessage(smsTo.trim(), smsBody) }
                ) { Text("Prepare") }
            }
        }

        Section("Android settings pages") {
            if (!deviceOn) Text("Turn on Device helper in Setup first.") else {
                val pages = listOf(
                    "Wi-Fi" to Settings.ACTION_WIFI_SETTINGS,
                    "Storage" to Settings.ACTION_INTERNAL_STORAGE_SETTINGS,
                    "Battery" to Settings.ACTION_BATTERY_SAVER_SETTINGS,
                    "Apps" to Settings.ACTION_APPLICATION_SETTINGS,
                    "Display" to Settings.ACTION_DISPLAY_SETTINGS
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((label, action) in pages) {
                        OutlinedButton(onClick = { prepareSettings(label, action) }) { Text(label) }
                    }
                }
            }
        }

        Section("Open an app") {
            if (!deviceOn) Text("Turn on Device helper in Setup first.") else {
                OutlinedTextField(appFilter, { appFilter = it }, Modifier.fillMaxWidth(), label = { Text("App name") })
                for ((label, pkg) in matches) {
                    OutlinedButton(onClick = { prepareOpenApp(label, pkg) }) { Text("Prepare: open $label") }
                }
            }
        }

        Section("History") {
            if (ActionQueue.history.isEmpty()) Text("Nothing yet.")
            for (line in ActionQueue.history) Text(line, fontSize = 13.sp)
        }
    }
}
