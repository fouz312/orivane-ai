package com.orivane.ai

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val MAX_FILE_CHARS = 3000
private const val AGENT_REPLY_TOKENS = 1800

data class DiffLine(val kind: Char, val text: String)

fun diffLines(a: List<String>, b: List<String>): List<DiffLine> {
    val n = a.size
    val m = b.size
    val dp = Array(n + 1) { IntArray(m + 1) }
    for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
        dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
    }
    val out = ArrayList<DiffLine>()
    var i = 0
    var j = 0
    while (i < n && j < m) {
        if (a[i] == b[j]) { out.add(DiffLine(' ', a[i])); i++; j++ }
        else if (dp[i + 1][j] >= dp[i][j + 1]) { out.add(DiffLine('-', a[i])); i++ }
        else { out.add(DiffLine('+', b[j])); j++ }
    }
    while (i < n) { out.add(DiffLine('-', a[i])); i++ }
    while (j < m) { out.add(DiffLine('+', b[j])); j++ }
    return out
}

// Keeps changed lines plus one line of context around each change.
private fun compact(all: List<DiffLine>): List<DiffLine> {
    val keep = BooleanArray(all.size)
    all.forEachIndexed { i, d ->
        if (d.kind != ' ') for (k in maxOf(0, i - 1)..minOf(all.size - 1, i + 1)) keep[k] = true
    }
    return all.filterIndexed { i, _ -> keep[i] }
}

private fun safeFile(project: File, rel: String): File? {
    val parts = rel.trim().split("/")
    val bad = parts.any { p ->
        p.isBlank() || p == "." || p == ".." || p.length > 60 || !p.all { it.isLetterOrDigit() || it in "._- " }
    }
    if (bad) return null
    val f = File(project, parts.joinToString("/"))
    return if (f.canonicalPath.startsWith(project.canonicalPath + File.separator)) f else null
}

// Returns (explanation, file content), or null if the reply has no complete code block.
private fun extractCode(reply: String): Pair<String, String>? {
    val start = reply.indexOf("```")
    if (start < 0) return null
    val lineEnd = reply.indexOf('\n', start)
    if (lineEnd < 0) return null
    val end = reply.indexOf("```", lineEnd)
    if (end < 0) return null
    return reply.substring(0, start).trim() to reply.substring(lineEnd + 1, end).trimEnd('\n') + "\n"
}

private fun agentPrompt(name: String, original: String?, request: String): String {
    val system = "You are Orivane Coding Agent. Follow the request exactly. First write one or two sentences " +
        "explaining your plan. Then give the COMPLETE new content of the file in one code block. " +
        "Never shorten the file or skip parts of it."
    val user = if (original == null) {
        "Create a new file named $name.\nRequest: $request"
    } else {
        "File: $name\n```\n$original\n```\nRequest: $request"
    }
    return "<|im_start|>system\n$system<|im_end|>\n<|im_start|>user\n$user<|im_end|>\n<|im_start|>assistant\n"
}

@Composable
fun AgentScreen(project: File, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var path by rememberSaveable { mutableStateOf("") }
    var request by rememberSaveable { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var explanation by remember { mutableStateOf("") }
    var proposal by remember { mutableStateOf<String?>(null) }
    var original by remember { mutableStateOf<String?>(null) }
    var target by remember { mutableStateOf<File?>(null) }
    var undo by remember { mutableStateOf<Pair<File, String?>?>(null) }
    val isWorking by rememberUpdatedState(working)

    BackHandler { if (!working) onBack() }
    DisposableEffect(Unit) { onDispose { if (isWorking) ChatEngine.cancel() } }

    fun ask() {
        val file = safeFile(project, path)
        if (file == null) {
            status = "Use a path like index.html or js/app.js (letters, numbers and . _ - only)."
            return
        }
        if (ChatEngine.busy) {
            status = "The AI is busy with another reply. Try again in a moment."
            return
        }
        var before: String? = null
        if (file.exists()) {
            val text = try { if (file.isFile) file.readText() else null } catch (e: Exception) { null }
            if (text == null || text.length > MAX_FILE_CHARS || text.contains('\u0000')) {
                status = "This file is too big for the agent (limit 3,000 characters) or is not text."
                return
            }
            before = text
        }
        val snapshot = before
        ChatEngine.busy = true
        working = true
        proposal = null
        explanation = ""
        status = "Loading the Coding AI..."
        scope.launch {
            try {
                val loadError = ChatEngine.ensureLoaded(context, "Coding AI")
                if (loadError.isNotEmpty()) { status = loadError; return@launch }
                status = "Writing..."
                val text = StringBuilder()
                val prompt = agentPrompt(path.trim(), snapshot, request.trim())
                val error = withContext(Dispatchers.Default) {
                    LlamaEngine.generate(prompt, AGENT_REPLY_TOKENS, TokenSink { bytes ->
                        text.append(String(bytes, Charsets.UTF_8))
                        status = "Writing... ${text.length} characters"
                        true
                    })
                }
                if (error.isNotEmpty()) { status = error; return@launch }
                val parsed = extractCode(text.toString())
                if (parsed == null || parsed.second.isBlank()) {
                    status = "The reply was cut off or had no complete file, so nothing was changed. Try a smaller request."
                    return@launch
                }
                explanation = parsed.first
                proposal = parsed.second
                original = snapshot
                target = file
                status = ""
            } catch (e: Exception) {
                status = "Something went wrong: ${e.message}"
            } finally {
                ChatEngine.busy = false
                working = false
            }
        }
    }

    fun apply() {
        val file = target ?: return
        val newText = proposal ?: return
        try {
            val old = original
            if (old != null) {
                val dir = File(context.filesDir, "backups/${project.name}").also { it.mkdirs() }
                File(dir, "${System.currentTimeMillis()}_${file.name}").writeText(old)
            }
            file.parentFile?.mkdirs()
            file.writeText(newText)
            undo = file to old
            proposal = null
            status = "Applied to ${path.trim()}. A backup of the old version was saved."
        } catch (e: Exception) {
            status = "Could not write the file."
        }
    }

    fun undoLast() {
        val u = undo ?: return
        try {
            val previous = u.second
            if (previous == null) u.first.delete() else u.first.writeText(previous)
            undo = null
            status = "Change undone."
        } catch (e: Exception) {
            status = "Could not undo."
        }
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TextButton(enabled = !working, onClick = onBack) { Text("Back") }
        Text("AI agent", fontSize = 28.sp)
        Text("Project: ${project.name}", fontSize = 14.sp)
        Text(
            "Works on one small file (under 3,000 characters). It only changes a file after you approve.",
            fontSize = 12.sp
        )
        OutlinedTextField(
            path, { path = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("File, like index.html (new files allowed)") }
        )
        OutlinedTextField(
            request, { request = it }, Modifier.fillMaxWidth(),
            label = { Text("What should change?") }
        )
        Row {
            if (working) {
                OutlinedButton(onClick = { ChatEngine.cancel() }) { Text("Stop") }
            } else {
                Button(enabled = path.isNotBlank() && request.isNotBlank(), onClick = { ask() }) { Text("Ask AI") }
            }
            if (undo != null && !working) {
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { undoLast() }) { Text("Undo last change") }
            }
        }
        if (status.isNotEmpty()) Text(status, fontSize = 13.sp)

        val p = proposal
        if (p != null) {
            if (explanation.isNotEmpty()) Text("Plan: $explanation")
            val all = diffLines(original?.lines() ?: emptyList(), p.lines())
            val added = all.count { it.kind == '+' }
            val removed = all.count { it.kind == '-' }
            if (added == 0 && removed == 0) {
                Text("The AI made no changes.")
            } else {
                Text("Changes: +$added lines, -$removed lines", fontSize = 14.sp)
                val rows = compact(all)
                for (d in rows.take(400)) {
                    Text(
                        "${d.kind} ${d.text}",
                        fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                        color = when (d.kind) {
                            '+' -> Color(0xFF9CE37D)
                            '-' -> Color(0xFFFF7A70)
                            else -> Color(0xFF8A84B0)
                        }
                    )
                }
                if (rows.size > 400) Text("(Only the first 400 changed lines are shown.)", fontSize = 12.sp)
            }
            Row {
                Button(enabled = added + removed > 0, onClick = { apply() }) { Text("Approve") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { proposal = null; status = "Rejected. Nothing was changed." }) { Text("Reject") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { ask() }) { Text("Try again") }
            }
        }
    }
}
