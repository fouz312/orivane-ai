package com.orivane.ai

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.io.File

// Keeps a pane alive (so nothing is lost) but shows it only when it is selected.
@Composable
private fun Pane(visible: Boolean, content: @Composable () -> Unit) {
    Box(if (visible) Modifier.fillMaxSize() else Modifier.size(0.dp)) { content() }
}

@Composable
fun CodeStudioScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var projectPath by rememberSaveable { mutableStateOf<String?>(null) }
    var dirPath by rememberSaveable { mutableStateOf<String?>(null) }
    var openPath by rememberSaveable { mutableStateOf<String?>(null) }
    var previewPath by rememberSaveable { mutableStateOf<String?>(null) }
    var showAgent by rememberSaveable { mutableStateOf(false) }
    var showTerminal by rememberSaveable { mutableStateOf(false) }
    var pane by rememberSaveable { mutableStateOf("files") }
    var tick by remember { mutableIntStateOf(0) }
    var dialog by remember { mutableStateOf("") }
    var target by remember { mutableStateOf<File?>(null) }
    var input by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }

    val project = projectPath?.let { File(it) }
    val dir = dirPath?.let { File(it) }
    val projects = remember(tick) { CodeProjects.projects(context) }
    val items = remember(tick, dirPath) { dir?.let { CodeProjects.children(it) } ?: emptyList() }
    val editing = openPath != null
    val panel = MaterialTheme.colorScheme.surface

    LaunchedEffect(showAgent, showTerminal, pane) {
        while (showAgent || showTerminal || pane == "ai" || pane == "terminal") {
            delay(2500)
            tick++
        }
    }

    fun leaveProject() {
        projectPath = null
        dirPath = null
        openPath = null
        message = ""
    }

    fun goBack() {
        message = ""
        if (project != null && dir != null && dir.canonicalPath != project.canonicalPath) {
            dirPath = dir.parentFile?.path
        } else if (project != null) {
            leaveProject()
        } else {
            onBack()
        }
    }
    BackHandler(enabled = previewPath == null) { goBack() }

    fun finish(result: String) {
        message = result
        if (result.isEmpty()) { dialog = ""; input = ""; tick++ }
    }

    val previewing = previewPath
    if (previewing != null) {
        val page = File(previewing)
        PreviewScreen(page, project ?: page.parentFile ?: page) { previewPath = null }
    } else if (project == null || dir == null) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding()
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextButton(onClick = { goBack() }) { Text("Back") }
            Text("Orivane Code", fontSize = 28.sp)
            if (message.isNotEmpty()) Text(message)
            Button(onClick = { dialog = "project"; input = ""; message = "" }) { Text("New project") }
            if (projects.isEmpty()) Text("No projects yet.")
            for (p in projects) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        modifier = Modifier.weight(1f),
                        onClick = { projectPath = p.path; dirPath = p.path; message = ""; pane = "files" }
                    ) { Text(p.name) }
                    TextButton(onClick = { target = p; dialog = "deleteProject" }) { Text("Delete") }
                }
            }
        }
    } else {
        val explorer: @Composable () -> Unit = {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp)) {
                Text("Explorer", fontSize = 12.sp)
                Text("/" + dir.relativeTo(project).path, fontSize = 12.sp)
                Row {
                    TextButton(enabled = !editing, onClick = { dialog = "file"; input = ""; message = "" }) { Text("New file") }
                    TextButton(enabled = !editing, onClick = { dialog = "folder"; input = ""; message = "" }) { Text("New folder") }
                }
                if (message.isNotEmpty()) Text(message, fontSize = 12.sp)
                if (editing) Text("Close the open file (Back in the editor) before opening or changing other files.", fontSize = 11.sp)
                if (dir.canonicalPath != project.canonicalPath) {
                    TextButton(onClick = { dirPath = dir.parentFile?.path }) { Text("..") }
                }
                if (items.isEmpty()) Text("This folder is empty.", fontSize = 12.sp)
                for (f in items) key(f.path) {
                    var menu by remember { mutableStateOf(false) }
                    val isPage = f.isFile && (f.extension.equals("html", true) || f.extension.equals("htm", true))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            modifier = Modifier.weight(1f),
                            enabled = f.isDirectory || !editing,
                            onClick = {
                                if (f.isDirectory) dirPath = f.path else { openPath = f.path; pane = "editor" }
                            }
                        ) { Text(if (f.isDirectory) "[folder] ${f.name}" else f.name, maxLines = 1) }
                        Box {
                            TextButton(enabled = !editing, onClick = { menu = true }) { Text("⋮") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                if (isPage) {
                                    DropdownMenuItem(text = { Text("Preview") }, onClick = { menu = false; previewPath = f.path })
                                }
                                DropdownMenuItem(text = { Text("Rename") }, onClick = {
                                    menu = false; target = f; input = f.name; dialog = "rename"; message = ""
                                })
                                DropdownMenuItem(text = { Text("Delete") }, onClick = {
                                    menu = false; target = f; dialog = "delete"
                                })
                            }
                        }
                    }
                }
            }
        }

        val editorPane: @Composable () -> Unit = {
            Box(Modifier.fillMaxSize()) {
                val p = openPath
                if (p != null) {
                    key(p) { CodeEditor(File(p)) { openPath = null; pane = "files"; tick++ } }
                } else {
                    Text("Open a file from the explorer to start editing.", Modifier.padding(16.dp))
                }
            }
        }

        val agentPane: @Composable () -> Unit = {
            AgentScreen(project) { showAgent = false; pane = "files" }
        }

        val terminalPane: @Composable () -> Unit = {
            key(project.path) { TerminalPane(project) { tick++ } }
        }

        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val wide = maxWidth >= 700.dp
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = !editing, onClick = { leaveProject() }) { Text("Projects") }
                    Text("Orivane Code  ·  ${project.name}", Modifier.weight(1f), fontSize = 16.sp, maxLines = 1)
                    if (wide) {
                        TextButton(onClick = { showTerminal = !showTerminal }) { Text(if (showTerminal) "Hide terminal" else "Terminal") }
                        TextButton(onClick = { showAgent = !showAgent }) { Text(if (showAgent) "Hide AI" else "Show AI") }
                    }
                }
                if (wide) {
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        Box(Modifier.width(210.dp).fillMaxHeight().background(panel)) { explorer() }
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            Box(Modifier.weight(1f).fillMaxWidth()) { editorPane() }
                            if (showTerminal) {
                                Box(Modifier.fillMaxWidth().height(240.dp).background(panel)) { terminalPane() }
                            }
                        }
                        if (showAgent) {
                            Box(Modifier.width(320.dp).fillMaxHeight().background(panel)) { agentPane() }
                        }
                    }
                } else {
                    Row {
                        for ((id, label) in listOf("files" to "Files", "editor" to "Editor", "ai" to "AI", "terminal" to "Terminal")) {
                            TextButton(onClick = { pane = id }) { Text(if (pane == id) "● $label" else label) }
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        Pane(pane == "files") { explorer() }
                        Pane(pane == "editor") { editorPane() }
                        Pane(pane == "ai") { agentPane() }
                        Pane(pane == "terminal") { terminalPane() }
                    }
                }
            }
        }
    }

    if (dialog == "project" || dialog == "file" || dialog == "folder" || dialog == "rename") {
        AlertDialog(
            onDismissRequest = { dialog = "" },
            title = {
                Text(
                    when (dialog) {
                        "project" -> "New project"
                        "file" -> "New file"
                        "folder" -> "New folder"
                        else -> "Rename"
                    }
                )
            },
            text = { OutlinedTextField(input, { input = it }, singleLine = true, label = { Text("Name") }) },
            confirmButton = {
                TextButton(enabled = input.isNotBlank(), onClick = {
                    val p = project
                    val d = dir
                    val t = target
                    when {
                        dialog == "project" -> finish(CodeProjects.createProject(context, input))
                        p == null || d == null -> dialog = ""
                        dialog == "file" -> finish(CodeProjects.createFile(d, input, p))
                        dialog == "folder" -> finish(CodeProjects.createFolder(d, input, p))
                        t != null -> finish(CodeProjects.rename(t, input, p))
                    }
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Cancel") } }
        )
    }

    if (dialog == "delete" || dialog == "deleteProject") {
        AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text("Delete ${target?.name}?") },
            text = { Text("This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    val t = target
                    val base = if (dialog == "deleteProject") CodeProjects.root(context) else project
                    if (t != null && base != null) message = CodeProjects.delete(t, base)
                    dialog = ""
                    tick++
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Cancel") } }
        )
    }
}
