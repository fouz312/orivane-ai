package com.orivane.ai

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private fun inside(base: File, f: File) =
    f.canonicalPath == base.canonicalPath || f.canonicalPath.startsWith(base.canonicalPath + File.separator)

private fun okName(s: String) =
    s.isNotEmpty() && s.length <= 60 && s != "." && s != ".." && s.all { it.isLetterOrDigit() || it in "._- " }

private fun readTextOrNull(f: File): String? = try {
    if (!f.isFile || f.length() > 500_000) null
    else f.readText().takeIf { !it.contains('\u0000') }
} catch (e: Exception) {
    null
}

@SuppressLint("SetJavaScriptEnabled")
private suspend fun runJs(context: Context, code: String): List<String> = withContext(Dispatchers.Main) {
    val logs = ArrayList<String>()
    val view = WebView(context.applicationContext)
    view.settings.javaScriptEnabled = true
    view.settings.blockNetworkLoads = true
    view.settings.allowFileAccess = false
    view.webChromeClient = object : WebChromeClient() {
        override fun onConsoleMessage(m: ConsoleMessage): Boolean {
            logs.add("[${m.messageLevel().name.lowercase()}] ${m.message()} (line ${m.lineNumber() - 1})")
            return true
        }
    }
    val safe = code.replace("</script", "<\\/script")
    view.loadDataWithBaseURL("about:blank", "<html><body><script>\n$safe\n</script></body></html>", "text/html", "utf-8", null)
    delay(2500)
    view.destroy()
    logs
}

@Composable
fun TerminalPane(project: File, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val base = remember(project.path) { project.canonicalFile }
    val lines = remember { mutableStateListOf("Orivane terminal. Type help. Commands stay inside this project.") }
    var cwd by remember { mutableStateOf(base) }
    var input by remember { mutableStateOf("") }
    val history = remember { ArrayList<String>() }
    var histPos by remember { mutableIntStateOf(0) }
    var confirmDelete by remember { mutableStateOf<File?>(null) }
    var running by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()

    fun out(s: String) {
        lines.add(s)
        if (lines.size > 500) lines.removeAt(0)
    }

    fun rel(f: File): String = "/" + f.relativeTo(base).path

    fun resolve(arg: String): File? {
        val f = (if (arg.startsWith("/")) File(base, arg.trimStart('/')) else File(cwd, arg)).canonicalFile
        return if (inside(base, f)) f else null
    }

    fun execute(line: String) {
        val pending = confirmDelete
        if (pending != null) {
            confirmDelete = null
            if (line.trim() == "y") {
                val result = CodeProjects.delete(pending, base)
                out(if (result.isEmpty()) "Deleted ${rel(pending)}" else result)
                onChanged()
            } else out("Cancelled.")
            return
        }
        out("${rel(cwd)} $ $line")
        val parts = line.trim().split(Regex("\\s+"), limit = 2)
        val cmd = parts[0]
        val arg = parts.getOrNull(1)?.trim().orEmpty()
        when (cmd) {
            "" -> {}
            "help" -> {
                out("ls [path]   cd [path]   pwd   cat file   wc file")
                out("mkdir name   touch name   cp a b   mv a b   rm path")
                out("grep text   find name   echo text   clear")
                out("run file.js   (runs JavaScript, no internet, 2.5 seconds)")
            }
            "pwd" -> out(rel(cwd))
            "clear" -> lines.clear()
            "echo" -> out(arg)
            "ls" -> {
                val d = if (arg.isEmpty()) cwd else resolve(arg)
                if (d == null || !d.isDirectory) out("Not a folder inside this project.")
                else for (f in CodeProjects.children(d)) out(if (f.isDirectory) f.name + "/" else f.name)
            }
            "cd" -> {
                val d = if (arg.isEmpty() || arg == "/") base else resolve(arg)
                if (d == null || !d.isDirectory) out("Not a folder inside this project.") else cwd = d
            }
            "cat" -> {
                val f = resolve(arg)
                val text = f?.let { readTextOrNull(it) }
                if (text == null) out("Can't read that. It must be a text file under 500 KB.")
                else text.take(6000).lines().forEach { out(it) }
            }
            "wc" -> {
                val text = resolve(arg)?.let { readTextOrNull(it) }
                if (text == null) out("Can't read that file.")
                else out("${text.lines().size} lines, ${text.split(Regex("\\s+")).count { it.isNotEmpty() }} words, ${text.length} characters")
            }
            "mkdir" -> { val r = CodeProjects.createFolder(cwd, arg, base); out(if (r.isEmpty()) "Created." else r); onChanged() }
            "touch" -> { val r = CodeProjects.createFile(cwd, arg, base); out(if (r.isEmpty()) "Created." else r); onChanged() }
            "cp", "mv" -> {
                val names = arg.split(Regex("\\s+"))
                val src = if (names.size == 2) resolve(names[0]) else null
                var dst = if (names.size == 2) resolve(names[1]) else null
                if (src == null || dst == null || !src.isFile) {
                    out("Usage: $cmd file target (both inside this project)")
                } else {
                    if (dst.isDirectory) dst = File(dst, src.name)
                    if (dst.exists() || !okName(dst.name) || dst.parentFile?.isDirectory != true) {
                        out("Can't use that target.")
                    } else {
                        val ok = try { if (cmd == "cp") { src.copyTo(dst); true } else src.renameTo(dst) } catch (e: Exception) { false }
                        out(if (ok) "Done." else "Failed.")
                        onChanged()
                    }
                }
            }
            "rm" -> {
                val f = resolve(arg)
                if (f == null || !f.exists() || f.canonicalPath == base.canonicalPath) out("Nothing to delete there.")
                else {
                    confirmDelete = f
                    out("Delete ${rel(f)}? Type y to confirm. Anything else cancels.")
                }
            }
            "grep" -> {
                if (arg.isEmpty()) out("Usage: grep text") else {
                    var found = 0
                    for (f in base.walkTopDown().take(2000)) {
                        val text = readTextOrNull(f) ?: continue
                        text.lines().forEachIndexed { i, l ->
                            if (found < 50 && l.contains(arg, true)) { found++; out("${rel(f)}:${i + 1}: ${l.trim().take(120)}") }
                        }
                    }
                    if (found == 0) out("No matches.")
                }
            }
            "find" -> {
                if (arg.isEmpty()) out("Usage: find name") else {
                    val hits = base.walkTopDown().take(2000).filter { it != base && it.name.contains(arg, true) }.take(50).toList()
                    if (hits.isEmpty()) out("No matches.") else hits.forEach { out(rel(it)) }
                }
            }
            "run" -> {
                val f = resolve(arg)
                val code = f?.takeIf { it.extension.equals("js", true) }?.let { readTextOrNull(it) }
                if (code == null) out("Usage: run file.js (a JavaScript file under 500 KB)")
                else if (running) out("Already running.")
                else {
                    running = true
                    out("Running ${rel(f)} ...")
                    scope.launch {
                        val logs = runJs(context, code)
                        if (logs.isEmpty()) out("(no output)") else logs.forEach { out(it) }
                        out("(finished)")
                        running = false
                    }
                }
            }
            else -> out("Unknown command. Type help.")
        }
    }

    fun submit() {
        val line = input
        input = ""
        if (line.isNotBlank() && confirmDelete == null) { history.add(line); histPos = history.size }
        execute(line)
    }

    LaunchedEffect(lines.size) { scroll.scrollBy(1_000_000f) }

    Column(Modifier.fillMaxSize().padding(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Terminal${if (running) " (running...)" else ""}", Modifier.weight(1f), fontSize = 12.sp)
            TextButton(onClick = { lines.clear() }) { Text("Clear") }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)) {
            for (l in lines) Text(l, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(rel(cwd) + " $", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            OutlinedTextField(
                input, { input = it }, Modifier.weight(1f).padding(horizontal = 4.dp), singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() })
            )
            TextButton(onClick = {
                if (history.isNotEmpty()) { histPos = (histPos - 1).coerceAtLeast(0); input = history[histPos] }
            }) { Text("↑") }
            Button(onClick = { submit() }) { Text("Run") }
        }
    }
}
