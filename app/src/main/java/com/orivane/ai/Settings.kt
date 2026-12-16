package com.orivane.ai

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.StatFs
import android.text.format.Formatter
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.io.File
import java.util.Date
import kotlin.math.roundToInt

object Diagnostics {
    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                File(app.filesDir, "last_crash.txt").writeText(Date().toString() + "\n" + Log.getStackTraceString(error))
            } catch (ex: Exception) {
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun lastCrash(context: Context): String {
        val f = File(context.filesDir, "last_crash.txt")
        return if (f.exists()) f.readText().take(3000) else ""
    }

    private fun reasonName(r: Int) = when (r) {
        ApplicationExitInfo.REASON_LOW_MEMORY -> "Android ran out of memory and closed the app"
        ApplicationExitInfo.REASON_CRASH -> "crash"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash (inside the AI engine)"
        ApplicationExitInfo.REASON_ANR -> "app stopped responding"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "closed by you"
        ApplicationExitInfo.REASON_USER_STOPPED -> "force stopped"
        ApplicationExitInfo.REASON_SIGNALED -> "killed by a signal"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "used too many resources"
        else -> "other ($r)"
    }

    fun exitReasons(context: Context): List<String> {
        if (Build.VERSION.SDK_INT < 30) return listOf("Not available on this Android version.")
        val am = context.getSystemService(ActivityManager::class.java)
        return am.getHistoricalProcessExitReasons(context.packageName, 0, 6)
            .map { "${Date(it.timestamp)}: ${reasonName(it.reason)} ${it.description ?: ""}".trim() }
    }
}

@Composable
fun SettingsScreen(
    name: String, onName: (String) -> Unit, themeName: String, onTheme: (String) -> Unit,
    textScale: Float, onTextScale: (Float) -> Unit, onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var section by rememberSaveable { mutableStateOf("Account") }
    var nameText by remember { mutableStateOf(name) }
    var hasPin by remember { mutableStateOf(Account.hasPin(context)) }
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val sections = listOf("Account", "Appearance", "Device", "Data", "About")
    val memory = remember {
        ActivityManager.MemoryInfo().also {
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it)
        }
    }
    val freeStorage = remember { StatFs(context.filesDir.path).availableBytes }
    val reasons = remember { Diagnostics.exitReasons(context) }
    val crash = remember { Diagnostics.lastCrash(context) }
    val version = remember {
        try { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "" } catch (e: Exception) { "" }
    }
    fun size(bytes: Long) = Formatter.formatFileSize(context, bytes)

    BackHandler { onBack() }

    @Composable
    fun NavButton(s: String) {
        TextButton(onClick = { section = s }) {
            Text(if (s == section) "● $s" else s)
        }
    }

    @Composable
    fun Body() {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (section) {
                "Account" -> {
                    Text("Profile", fontSize = 20.sp)
                    OutlinedTextField(
                        nameText, { nameText = it.take(30); if (nameText.isNotBlank()) onName(nameText.trim()) },
                        singleLine = true, label = { Text("Your name") }
                    )
                    Text("Your account is stored only on this device.", fontSize = 12.sp)
                    HorizontalDivider()
                    Text("PIN lock", fontSize = 20.sp)
                    if (hasPin) {
                        Text("A PIN is asked each time the app starts.")
                        OutlinedButton(onClick = { Account.clearPin(context); hasPin = false }) { Text("Turn off PIN") }
                    } else {
                        OutlinedTextField(
                            pin, { pin = it.filter { c -> c.isDigit() }.take(4) }, singleLine = true,
                            label = { Text("New 4-digit PIN") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                        )
                        Button(enabled = pin.length == 4, onClick = {
                            Account.setPin(context, pin)
                            hasPin = true
                            pin = ""
                        }) { Text("Turn on PIN") }
                    }
                }
                "Appearance" -> {
                    Text("Theme", fontSize = 20.sp)
                    for (t in themes) {
                        Row(
                            Modifier.fillMaxWidth().clickable { onTheme(t.name) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(24.dp).background(t.accent, CircleShape))
                            Spacer(Modifier.width(12.dp))
                            Text(t.name, Modifier.weight(1f))
                            if (t.name == themeName) Text("✓")
                        }
                    }
                    Text("All themes are dark for now.", fontSize = 12.sp)
                    HorizontalDivider()
                    Text("Text size: ${(textScale * 100).roundToInt()}%")
                    Slider(value = textScale, onValueChange = onTextScale, valueRange = 0.8f..1.5f)
                    Text("This is how text will look.", fontSize = (16 * textScale).sp)
                }
                "Device" -> {
                    Text("This device", fontSize = 20.sp)
                    Text("Total RAM: ${size(memory.totalMem)}")
                    Text("Available RAM: ${size(memory.availMem)}")
                    Text("Free storage: ${size(freeStorage)}")
                }
                "Data" -> {
                    Text("Chats", fontSize = 20.sp)
                    Button(onClick = { confirm = true }) { Text("Delete all chats") }
                    Text(status)
                    Text("Chats are stored in this app on your device.", fontSize = 12.sp)
                }
                else -> {
                    Text("About", fontSize = 20.sp)
                    Text("Orivane $version")
                    HorizontalDivider()
                    Text("Why did the app close?", fontSize = 20.sp)
                    for (r in reasons) Text(r, fontSize = 12.sp)
                    if (crash.isNotEmpty()) {
                        Text("Last crash message", fontSize = 16.sp)
                        Text(crash, fontSize = 11.sp)
                    }
                    Button(onClick = {
                        clipboard.setText(AnnotatedString(reasons.joinToString("\n") + "\n\n" + crash))
                        status = "Copied."
                    }) { Text("Copy report") }
                    Text(status)
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Back") }
            Text("Settings", fontSize = 24.sp)
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (maxWidth >= 600.dp) {
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.width(180.dp)) { for (s in sections) NavButton(s) }
                    Box(Modifier.weight(1f)) { Body() }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.horizontalScroll(rememberScrollState())) { for (s in sections) NavButton(s) }
                    Box(Modifier.weight(1f)) { Body() }
                }
            }
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete all chats?") },
            text = { Text("This removes every chat and can't be undone.") },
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
