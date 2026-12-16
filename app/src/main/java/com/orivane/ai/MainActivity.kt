package com.orivane.ai

import android.content.SharedPreferences
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        Diagnostics.install(this)
        ModelDownloader.startMissing(this)
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        setContent { App(prefs) }
    }
}

@Composable
private fun NavItem(label: String, selected: Boolean = false, onClick: () -> Unit) {
    Text(
        label,
        Modifier.fillMaxWidth()
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else Color.Transparent,
                RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(12.dp),
        maxLines = 1
    )
}

@Composable
fun App(prefs: SharedPreferences) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).dao() }
    val scope = rememberCoroutineScope()
    var themeName by remember { mutableStateOf(prefs.getString("theme", "Indigo") ?: "Indigo") }
    val theme = themeByName(themeName)
    var accountName by remember { mutableStateOf(Account.name(context)) }
    var locked by rememberSaveable { mutableStateOf(Account.hasPin(context)) }
    var setupDone by remember { mutableStateOf(prefs.getBoolean("setup_done", false)) }
    var textScale by remember { mutableFloatStateOf(prefs.getFloat("textScale", 1f)) }
    var page by rememberSaveable { mutableStateOf("chat") }
    var chatId by rememberSaveable { mutableLongStateOf(0L) }
    var newAssistant by rememberSaveable { mutableStateOf("Daily Life AI") }
    var search by remember { mutableStateOf("") }
    var drawer by remember { mutableStateOf(false) }
    var account by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Chat?>(null) }
    val chats by remember { dao.allChats() }.collectAsState(emptyList())
    val current = chats.firstOrNull { it.id == chatId }
    val density = LocalDensity.current

    MaterialTheme(
        colorScheme = darkColorScheme(
            background = theme.ink, surface = theme.panel,
            primary = theme.accent, onPrimary = Color.Black
        )
    ) {
        Surface(Modifier.fillMaxSize(), color = theme.ink) {
            CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * textScale)) {
                when {
                    accountName.isEmpty() -> AccountScreen { accountName = Account.name(context) }
                    locked -> LockScreen(accountName) { locked = false }
                    !setupDone -> SetupScreen { setupDone = true }
                    else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                        val wide = maxWidth >= 720.dp
                        fun go(p: String) { page = p; drawer = false }
                        BackHandler(enabled = drawer) { drawer = false }

                        val sidebar: @Composable () -> Unit = {
                            Column(Modifier.fillMaxHeight().background(theme.panel).safeDrawingPadding().padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Image(painterResource(R.drawable.ic_logo), "Orivane logo", Modifier.size(40.dp))
                                    Text("Orivane", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                }
                                NavItem("+  New chat") { chatId = 0L; go("chat") }
                                OutlinedTextField(
                                    search, { search = it }, Modifier.fillMaxWidth(),
                                    singleLine = true, placeholder = { Text("Search chats") }
                                )
                                NavItem("Models", page == "models") { go("models") }
                                NavItem("Orivane Code", page == "code") { go("code") }
                                NavItem("Personal", page == "personal") { go("personal") }
                                NavItem("Actions", page == "actions") { go("actions") }
                                Text("Chats", Modifier.padding(start = 12.dp, top = 12.dp), fontSize = 12.sp)
                                LazyColumn(Modifier.weight(1f)) {
                                    items(chats.filter { search.isBlank() || it.title.contains(search, true) }, key = { it.id }) { c ->
                                        NavItem(c.title, page == "chat" && c.id == chatId) { chatId = c.id; go("chat") }
                                    }
                                }
                                val downloading = ModelDownloader.progress.entries.firstOrNull()
                                if (downloading != null) {
                                    Text("Downloading AI models... ${(downloading.value * 100).toInt()}%", fontSize = 12.sp)
                                }
                                Box {
                                    NavItem("$accountName  v") { account = true }
                                    DropdownMenu(expanded = account, onDismissRequest = { account = false }) {
                                        DropdownMenuItem(text = { Text("Settings") }, onClick = { account = false; go("settings") })
                                        DropdownMenuItem(text = { Text("Setup") }, onClick = { account = false; go("setup") })
                                        DropdownMenuItem(text = { Text("Unload model") }, onClick = { account = false; ChatEngine.unload() })
                                    }
                                }
                            }
                        }

                        val content: @Composable () -> Unit = {
                            when (page) {
                                "models" -> ModelsScreen { page = "chat" }
                                "settings" -> SettingsScreen(
                                    accountName,
                                    { accountName = it; Account.setName(context, it) },
                                    themeName,
                                    { themeName = it; prefs.edit().putString("theme", it).apply() },
                                    textScale,
                                    { textScale = it; prefs.edit().putFloat("textScale", it).apply() }
                                ) { page = "chat" }
                                "setup" -> SetupScreen { page = "chat" }
                                "actions" -> ActionsScreen { page = "chat" }
                                "personal" -> PersonalScreen { page = "chat" }
                                "code" -> CodeStudioScreen { page = "chat" }
                                else -> ChatScreen(
                                    chatId, current?.assistant ?: newAssistant, current?.title ?: "New chat", !wide,
                                    { drawer = true }, { newAssistant = it }, { chatId = it }, { toDelete = current }
                                )
                            }
                        }

                        if (wide) {
                            Row(Modifier.fillMaxSize()) {
                                Box(Modifier.width(300.dp)) { sidebar() }
                                Box(Modifier.weight(1f)) { content() }
                            }
                        } else {
                            content()
                            if (drawer) {
                                Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable { drawer = false }) {
                                    Box(Modifier.width(300.dp)) { sidebar() }
                                }
                            }
                        }
                    }
                }
            }
        }

        toDelete?.let { c ->
            AlertDialog(
                onDismissRequest = { toDelete = null },
                title = { Text("Delete this chat?") },
                text = { Text(c.title) },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launch { dao.deleteChat(c) }
                        chatId = 0L
                        toDelete = null
                    }) { Text("Delete") }
                },
                dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancel") } }
            )
        }
    }
}
