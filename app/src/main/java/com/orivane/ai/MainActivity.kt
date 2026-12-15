package com.orivane.ai

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen

private val Ink = Color(0xFF17142B)
private val Panel = Color(0xFF241F42)
private val Amber = Color(0xFFFFB547)
private val Teal = Color(0xFF3DD6C6)
private val Coral = Color(0xFFFF7A70)

data class Tool(val name: String, val about: String, val color: Color)

private val tools = listOf(
    Tool("Coding AI", "Write, fix and explain code", Amber),
    Tool("Daily Life AI", "Everyday questions, writing and tasks", Teal),
    Tool("Advanced AI", "Reasoning, research and planning", Coral),
    Tool("Code Studio", "Edit and preview your projects", Amber),
    Tool("Voice Dubbing Studio", "Add spoken narration to videos", Teal),
    Tool("Movie Studio", "Scripts, characters and timeline", Coral)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Ink, surface = Panel)) {
                Surface(Modifier.fillMaxSize(), color = Ink) {
                    var open by rememberSaveable { mutableIntStateOf(-1) }
                    var setupDone by remember { mutableStateOf(prefs.getBoolean("setup_done", false)) }
                    var textScale by remember { mutableFloatStateOf(prefs.getFloat("textScale", 1f)) }
                    if (!setupDone) {
                        SetupScreen { setupDone = true }
                    } else when (open) {
                        -1 -> Dashboard { open = it }
                        -2 -> SettingsScreen(
                            textScale,
                            onTextScale = {
                                textScale = it
                                prefs.edit().putFloat("textScale", it).apply()
                            },
                            onBack = { open = -1 }
                        )
                        -3 -> ModelsScreen { open = -1 }
                        -4 -> SetupScreen { open = -1 }
                        -5 -> ActionsScreen { open = -1 }
                        -6 -> PersonalScreen { open = -1 }
                        3 -> CodeStudioScreen { open = -1 }
                        else -> {
                            val density = LocalDensity.current
                            CompositionLocalProvider(
                                LocalDensity provides Density(density.density, density.fontScale * textScale)
                            ) {
                                ChatScreen(tools[open].name, tools[open].color) { open = -1 }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Dashboard(onOpen: (Int) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().safeDrawingPadding(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Image(painterResource(R.drawable.ic_logo), "Orivane logo", Modifier.size(96.dp))
            Text("Orivane", fontSize = 36.sp, fontWeight = FontWeight.Bold)
            Text("Active model: ${ChatEngine.activeModel ?: "none loaded"}")
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton(onClick = { onOpen(-3) }) { Text("Models") }
                TextButton(onClick = { onOpen(-6) }) { Text("Personal") }
                TextButton(onClick = { onOpen(-5) }) { Text("Actions") }
                TextButton(onClick = { onOpen(-4) }) { Text("Setup") }
                TextButton(onClick = { onOpen(-2) }) { Text("Settings") }
            }
        }
        itemsIndexed(tools) { index, tool ->
            val ready = index < 4
            Column(
                Modifier.fillMaxWidth()
                    .background(Panel, RoundedCornerShape(16.dp))
                    .clickable(enabled = ready) { onOpen(index) }
                    .padding(18.dp)
            ) {
                Text(tool.name, color = tool.color, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text(tool.about)
                Text(if (ready) "Open" else "Not built yet", fontSize = 12.sp)
            }
        }
    }
}
