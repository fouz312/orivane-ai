package com.orivane.ai

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

@Composable
fun CodeEditor(file: File, onClose: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var loaded by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf("") }
    var value by remember { mutableStateOf(TextFieldValue("")) }
    val undo = remember { ArrayList<TextFieldValue>() }
    val redo = remember { ArrayList<TextFieldValue>() }
    var lastChange by remember { mutableLongStateOf(0L) }
    var tick by remember { mutableIntStateOf(0) }
    var askClose by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val dirty = loaded && value.text != saved

    LaunchedEffect(file) {
        val result: Pair<String, String> = withContext(Dispatchers.IO) {
            if (file.length() > 500_000) return@withContext "This file is too large to edit here (limit 500 KB)." to ""
            val text = try { file.readText() } catch (e: Exception) { return@withContext "Could not open the file." to "" }
            if (text.contains('\u0000')) "This looks like a binary file, so it can't be edited." to "" else "" to text
        }
        loadError = result.first
        if (loadError.isEmpty()) {
            saved = result.second
            value = TextFieldValue(result.second)
            loaded = true
        }
    }

    fun change(new: TextFieldValue) {
        val old = value
        var next = new
        var newline = false
        if (new.text.length == old.text.length + 1 && new.selection.collapsed &&
            new.selection.start > 0 && new.text[new.selection.start - 1] == '\n'
        ) {
            val pos = new.selection.start
            val prevLine = new.text.substring(0, pos - 1).substringAfterLast('\n')
            var indent = prevLine.takeWhile { it == ' ' || it == '\t' }
            val end = prevLine.trimEnd()
            if (end.endsWith("{") || end.endsWith("(") || end.endsWith(":")) indent += "    "
            next = TextFieldValue(
                new.text.substring(0, pos) + indent + new.text.substring(pos),
                TextRange(pos + indent.length)
            )
            newline = true
        }
        if (next.text != old.text) {
            val now = System.currentTimeMillis()
            if (now - lastChange > 800 || newline || abs(next.text.length - old.text.length) > 1) {
                undo.add(old)
                if (undo.size > 200) undo.removeAt(0)
            }
            lastChange = now
            redo.clear()
            tick++
        }
        value = next
    }

    fun save(): Boolean = try {
        file.writeText(value.text)
        saved = value.text
        message = "Saved."
        true
    } catch (e: Exception) {
        message = "Could not save."
        false
    }

    BackHandler { if (dirty) askClose = true else onClose() }

    val style = TextStyle(
        fontFamily = FontFamily.Monospace, fontSize = 14.sp,
        lineHeight = 20.sp, color = Color(0xFFEDE9FF)
    )

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(8.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            TextButton(onClick = { if (dirty) askClose = true else onClose() }) { Text("Back") }
            Text(file.name + if (dirty) " *" else "", Modifier.weight(1f), fontSize = 16.sp)
            Button(enabled = dirty, onClick = { save() }) { Text("Save") }
        }
        Row {
            TextButton(enabled = tick >= 0 && undo.isNotEmpty(), onClick = {
                redo.add(value)
                value = undo.removeAt(undo.size - 1)
                lastChange = 0L
                tick++
            }) { Text("Undo") }
            TextButton(enabled = tick >= 0 && redo.isNotEmpty(), onClick = {
                undo.add(value)
                value = redo.removeAt(redo.size - 1)
                lastChange = 0L
                tick++
            }) { Text("Redo") }
            TextButton(onClick = {
                val s = value.selection.start
                val e = value.selection.end
                change(
                    TextFieldValue(
                        value.text.substring(0, s) + "    " + value.text.substring(e),
                        TextRange(s + 4)
                    )
                )
            }) { Text("Indent") }
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(value.text))
                message = "Copied."
            }) { Text("Copy all") }
        }
        if (message.isNotEmpty()) Text(message, fontSize = 12.sp)
        if (loadError.isNotEmpty()) Text(loadError)
        if (!loaded && loadError.isEmpty()) Text("Loading...")

        if (loaded) {
            val lineCount = value.text.count { it == '\n' } + 1
            val numbers = remember(lineCount) { (1..lineCount).joinToString("\n") }
            Row(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    numbers,
                    style = style.copy(color = Color(0xFF8A84B0), textAlign = TextAlign.End),
                    modifier = Modifier.widthIn(min = 32.dp).padding(end = 8.dp)
                )
                Box(Modifier.horizontalScroll(rememberScrollState())) {
                    BasicTextField(
                        value = value,
                        onValueChange = { change(it) },
                        textStyle = style,
                        softWrap = false,
                        cursorBrush = SolidColor(Color.White),
                        modifier = Modifier.widthIn(min = 200.dp)
                    )
                }
            }
        }
    }

    if (askClose) {
        AlertDialog(
            onDismissRequest = { askClose = false },
            title = { Text("Save your changes?") },
            text = { Text(file.name) },
            confirmButton = {
                TextButton(onClick = { if (save()) { askClose = false; onClose() } else askClose = false }) {
                    Text("Save")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { askClose = false }) { Text("Cancel") }
                    TextButton(onClick = { askClose = false; onClose() }) { Text("Discard") }
                }
            }
        )
    }
}
