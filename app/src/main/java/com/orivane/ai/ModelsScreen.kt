package com.orivane.ai

import android.app.ActivityManager
import android.content.Context
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun ModelsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val progress = remember { mutableStateMapOf<String, Float>() }
    val errors = remember { mutableStateMapOf<String, String>() }
    val jobs = remember { mutableMapOf<String, Job>() }
    var tick by remember { mutableIntStateOf(0) }
    var toDelete by remember { mutableStateOf<ModelInfo?>(null) }
    val totalRamGb = remember {
        val info = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        info.totalMem / 1e9
    }
    val free = remember(tick) { ModelStore.freeBytes(context) }
    fun size(bytes: Long) = Formatter.formatFileSize(context, bytes)

    BackHandler { onBack() }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack) { Text("Back") }
        Text("AI models", fontSize = 28.sp)
        Text("Free storage: ${size(free)}. Stay on this screen while a download runs.")

        for (m in models) {
            val installed = remember(tick) { ModelStore.isInstalled(context, m) }
            val p = progress[m.file]
            Column(
                Modifier.fillMaxWidth()
                    .background(Color(0xFF241F42), RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                Text(m.assistant, fontSize = 13.sp)
                Text(m.name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text(m.note)
                Text("Download about ${size(m.approxBytes)}. Needs about ${m.minRamGb} GB of RAM.", fontSize = 12.sp)
                if (totalRamGb < m.minRamGb) Text("Your device may not have enough RAM for this model.")

                when {
                    p != null -> {
                        LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                        Text("${(p * 100).toInt()}%")
                        TextButton(onClick = { jobs[m.file]?.cancel() }) { Text("Cancel") }
                    }
                    installed -> {
                        Text("Installed (${size(ModelStore.file(context, m).length())})")
                        TextButton(onClick = { toDelete = m }) { Text("Delete") }
                    }
                    else -> {
                        val enoughSpace = free > m.approxBytes * 12 / 10
                        Button(
                            enabled = enoughSpace,
                            onClick = {
                                errors.remove(m.file)
                                progress[m.file] = 0f
                                jobs[m.file] = scope.launch {
                                    try {
                                        ModelStore.download(context, m) { progress[m.file] = it }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        errors[m.file] = e.message ?: "Download failed"
                                    } finally {
                                        progress.remove(m.file)
                                        jobs.remove(m.file)
                                        tick++
                                    }
                                }
                            }
                        ) { Text("Download") }
                        if (!enoughSpace) Text("Not enough free storage.")
                    }
                }
                errors[m.file]?.let { Text("Error: $it") }
            }
        }
    }

    toDelete?.let { m ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Delete ${m.name}?") },
            text = { Text("You can download it again later.") },
            confirmButton = {
                TextButton(onClick = {
                    ModelStore.delete(context, m)
                    toDelete = null
                    tick++
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancel") } }
        )
    }
}
