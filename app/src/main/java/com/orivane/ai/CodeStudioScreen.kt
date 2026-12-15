package com.orivane.ai

import androidx.activity.compose.BackHandler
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
import java.io.File

@Composable
fun CodeStudioScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var projectPath by rememberSaveable { mutableStateOf<String?>(null) }
    var dirPath by rememberSaveable { mutableStateOf<String?>(null) }
    var openPath by rememberSaveable { mutableStateOf<String?>(null) }
    var previewPath by rememberSaveable { mutableStateOf<String?>(null) }
    var agentOpen by rememberSaveable { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var dialog by remember { mutableStateOf("") }
    var target by remember { mutableStateOf<File?>(null) }
    var input by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }

    val project = projectPath?.let { File(it) }
    val dir = dirPath?.let { File(it) }
    val projects = remember(tick) { CodeProjects.projects(context) }
    val items = remember(tick, dirPath) { dir?.let { CodeProjects.children(it) } ?: emptyList() }
    val explorerVisible = openPath == null && previewPath == null && !agentOpen

    fun goBack() {
        message = ""
        if (project != null && dir != null && dir.canonicalPath != project.canonicalPath) {
            dirPath = dir.parentFile?.path
        } else if (project != null) {
            projectPath = null
            dirPath = null
        } else {
            onBack()
        }
    }
    BackHandler(enabled = explorerVisible) { goBack() }

    fun finish(result: String) {
        message = result
        if (result.isEmpty()) { dialog = ""; input = ""; tick++ }
    }

    if (explorerVisible) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding()
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextButton(onClick = { goBack() }) { Text("Back") }
            Text("Code Studio", fontSize = 28.sp)
            if (message.isNotEmpty()) Text(message)

            if (project == null) {
                Button(onClick = { dialog = "project"; input = ""; message = "" }) { Text("New project") }
                if (projects.isEmpty()) Text("No projects yet.")
                for (p in projects) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            modifier = Modifier.weight(1f),
                            onClick = { projectPath = p.path; dirPath = p.path; message = "" }
                        ) { Text(p.name) }
                        TextButton(onClick = { target = p; dialog = "deleteProject" }) { Text("Delete") }
                    }
                }
            } else if (dir != null) {
                Text("Project: ${project.name}", fontSize = 16.sp)
                Text("Folder: /" + dir.relativeTo(project).path, fontSize = 12.sp)
                Row {
                    Button(onClick = { dialog = "file"; input = ""; message = "" }) { Text("New file") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { dialog = "folder"; input = ""; message = "" }) { Text("New folder") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { agentOpen = true }) { Text("AI agent") }
                }
                if (items.isEmpty()) Text("This folder is empty.")
                for (f in items) {
                    val isPage = f.isFile && (f.extension.equals("html", true) || f.extension.equals("htm", true))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (f.isDirectory) {
                            TextButton(modifier = Modifier.weight(1f), onClick = { dirPath = f.path }) { Text("[folder] ${f.name}") }
                        } else {
                            TextButton(modifier = Modifier.weight(1f), onClick = { openPath = f.path }) { Text(f.name) }
                        }
                        if (isPage) TextButton(onClick = { previewPath = f.path }) { Text("Preview") }
                        TextButton(onClick = { target = f; input = f.name; dialog = "rename"; message = "" }) { Text("Rename") }
                        TextButton(onClick = { target = f; dialog = "delete" }) { Text("Delete") }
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

    openPath?.let { path -> CodeEditor(File(path)) { openPath = null; tick++ } }
    previewPath?.let { path ->
        val page = File(path)
        PreviewScreen(page, project ?: page.parentFile ?: page) { previewPath = null }
    }
    if (agentOpen && project != null) {
        AgentScreen(project) { agentOpen = false; tick++ }
    }
}
