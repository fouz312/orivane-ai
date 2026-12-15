package com.orivane.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

// How much text the AI can hold at once. Raise this for longer memory
// (try 6144, then 8192). A bigger number uses more RAM.
const val CONTEXT_TOKENS = 4096
const val MAX_ATTACH_CHARS = 4000
private const val REPLY_TOKENS = 768
private const val CHARS_PER_TOKEN = 2.5

data class ParsedMessage(val fileName: String?, val fileContent: String, val text: String)

// A message with a file is stored as: [[file:NAME]], the file text, [[/file]], then what you typed.
fun packMessage(fileName: String?, fileContent: String, text: String): String =
    if (fileName == null) text
    else "[[file:${fileName.replace("]", "").replace("\n", " ")}]]\n$fileContent\n[[/file]]\n$text"

fun parseMessage(raw: String): ParsedMessage {
    if (!raw.startsWith("[[file:")) return ParsedMessage(null, "", raw)
    val nameEnd = raw.indexOf("]]\n")
    if (nameEnd < 0) return ParsedMessage(null, "", raw)
    val contentStart = nameEnd + 3
    val endMarker = raw.indexOf("\n[[/file]]\n", contentStart)
    if (endMarker < 0) return ParsedMessage(null, "", raw)
    return ParsedMessage(raw.substring(7, nameEnd), raw.substring(contentStart, endMarker), raw.substring(endMarker + 11))
}

fun modelText(raw: String): String {
    val p = parseMessage(raw)
    return if (p.fileName == null) raw else "File \"${p.fileName}\":\n```\n${p.fileContent}\n```\n\n${p.text}"
}

// Returns (file name, text, was it cut). Throws with a readable message if the file can't be used.
fun loadAttachment(context: Context, uri: Uri): Triple<String, String, Boolean> {
    val resolver = context.contentResolver
    var name = "file"
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) name = it.getString(0) ?: "file"
    }
    val input = resolver.openInputStream(uri) ?: throw IllegalArgumentException("Could not open that file.")
    val out = ByteArrayOutputStream()
    input.use { stream ->
        val buffer = ByteArray(8192)
        var total = 0
        while (total < 60_000) {
            val n = stream.read(buffer, 0, minOf(buffer.size, 60_000 - total))
            if (n < 0) break
            out.write(buffer, 0, n)
            total += n
        }
    }
    val text = String(out.toByteArray(), Charsets.UTF_8)
    if (text.contains('\u0000') || text.count { it == '\uFFFD' } > text.length / 20 + 2) {
        throw IllegalArgumentException("This isn't a text file, so the AI can't read it.")
    }
    val clean = text.replace("[[/file]]", "[/file]")
    return Triple(name, clean.take(MAX_ATTACH_CHARS), clean.length > MAX_ATTACH_CHARS)
}

object ChatEngine {
    var activeModel by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var streaming by mutableStateOf("")
    var streamingChat by mutableLongStateOf(-1L)
    var status by mutableStateOf("")
    private var loadedFile: String? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun systemPrompt(assistant: String) = when (assistant) {
        "Coding AI" ->
            "You are Orivane Coding AI, a careful programming assistant. " +
                "Give complete, working code and short explanations. If you are unsure, say so."
        "Daily Life AI" ->
            "You are Orivane Daily Life AI, a friendly assistant for everyday questions, " +
                "writing, summaries and planning. Keep answers clear and concise."
        else ->
            "You are Orivane Advanced AI. Think step by step, compare options carefully, " +
                "and explain your reasoning clearly."
    }

    private fun noThinking() = if (loadedFile?.startsWith("Qwen3.5") == true) "<think>\n\n</think>\n\n" else ""

    // Returns "" when the right model is ready, otherwise an error message.
    suspend fun ensureLoaded(context: Context, assistant: String): String =
        withContext(Dispatchers.Default) {
            val m = models.firstOrNull { it.assistant == assistant }
                ?: return@withContext "No model is set for $assistant."
            if (!ModelStore.isInstalled(context, m)) {
                return@withContext "Download ${m.name} first (Dashboard, then Models)."
            }
            if (loadedFile == m.file) return@withContext ""
            unload()
            val error = LlamaEngine.loadModel(
                ModelStore.file(context, m).absolutePath, CONTEXT_TOKENS, 4
            )
            if (error.isEmpty()) {
                loadedFile = m.file
                activeModel = m.name
            }
            error
        }

    fun unload() {
        LlamaEngine.unloadModel()
        loadedFile = null
        activeModel = null
    }

    fun cancel() {
        if (loadedFile != null) LlamaEngine.cancel()
    }

    // Keeps the newest messages that fit. Messages up to "upTo" are already inside the summary.
    fun buildPrompt(assistant: String, history: List<Message>, summary: String, upTo: Long): String {
        val system = systemPrompt(assistant) +
            if (summary.isNotEmpty()) "\n\nSummary of the earlier conversation:\n$summary" else ""
        val budget = ((CONTEXT_TOKENS - REPLY_TOKENS - 200) * CHARS_PER_TOKEN).toInt()
        val turns = ArrayList<String>()
        var used = system.length
        for (message in history.asReversed()) {
            if (message.id <= upTo) break
            val role = if (message.fromUser) "user" else "assistant"
            val turn = "<|im_start|>$role\n${modelText(message.text)}<|im_end|>\n"
            if (turns.isNotEmpty() && used + turn.length > budget) break
            turns.add(turn)
            used += turn.length
        }
        turns.reverse()
        return "<|im_start|>system\n$system<|im_end|>\n" +
            turns.joinToString("") + "<|im_start|>assistant\n" + noThinking()
    }

    private fun summaryPrefs(c: Context) = c.getSharedPreferences("summaries", Context.MODE_PRIVATE)

    private fun turnText(m: Message) = (if (m.fromUser) "User: " else "AI: ") + modelText(m.text).take(1500)

    // When the chat is nearly too long, folds the oldest messages into a short summary.
    private suspend fun compressIfNeeded(app: Context, chatId: Long, history: List<Message>) {
        val prefs = summaryPrefs(app)
        val summary = prefs.getString("s_$chatId", "") ?: ""
        val upTo = prefs.getLong("u_$chatId", 0L)
        val pending = history.filter { it.id > upTo }
        val budget = ((CONTEXT_TOKENS - REPLY_TOKENS - 200) * CHARS_PER_TOKEN).toInt() - summary.length
        if (pending.sumOf { modelText(it.text).length + 20 } <= budget * 0.75) return
        val old = pending.dropLast(4)
        if (old.isEmpty()) return

        status = "Compressing earlier messages..."
        val included = ArrayList<Message>()
        var chars = 0
        for (m in old) {
            val t = turnText(m).length
            if (included.isNotEmpty() && chars + t > 6000) break
            included.add(m)
            chars += t
        }
        val system = "You write the memory notes for an AI assistant. Keep names, facts, decisions, numbers, " +
            "code details and unanswered questions. Write under 200 words. Output only the notes."
        val user = "Previous notes:\n${summary.ifEmpty { "(none)" }}\n\nNew messages:\n" +
            included.joinToString("\n") { turnText(it) } + "\n\nWrite the updated notes."
        val prompt = "<|im_start|>system\n$system<|im_end|>\n<|im_start|>user\n$user<|im_end|>\n" +
            "<|im_start|>assistant\n" + noThinking()
        val text = StringBuilder()
        val error = withContext(Dispatchers.Default) {
            LlamaEngine.generate(prompt, 350, TokenSink { bytes ->
                text.append(String(bytes, Charsets.UTF_8))
                true
            })
        }
        val result = text.toString().trim()
        if (error.isEmpty() && result.isNotEmpty()) {
            prefs.edit().putString("s_$chatId", result).putLong("u_$chatId", included.last().id).apply()
        }
    }

    // Returns "" on success, otherwise an error message. onText gets the reply so far.
    suspend fun reply(prompt: String, onText: (String) -> Unit): String =
        withContext(Dispatchers.Default) {
            val text = StringBuilder()
            LlamaEngine.generate(prompt, REPLY_TOKENS, TokenSink { bytes ->
                text.append(String(bytes, Charsets.UTF_8))
                onText(text.toString())
                true
            })
        }

    // Saves your message, runs the AI, and always saves the reply, even if you leave the chat.
    // chatId 0 means "start a new chat"; onChat receives the new chat's id.
    fun send(
        context: Context, assistant: String, chatId: Long, text: String,
        fileName: String?, fileContent: String, onChat: (Long) -> Unit
    ) {
        if (busy) return
        val app = context.applicationContext
        busy = true
        streaming = ""
        status = "Loading model..."
        scope.launch {
            val dao = AppDatabase.get(app).dao()
            var id = chatId
            try {
                if (id == 0L) {
                    val title = if (text.isNotBlank()) text.take(40) else "File: ${fileName ?: ""}".take(40)
                    id = dao.addChat(Chat(title = title, assistant = assistant))
                    onChat(id)
                }
                streamingChat = id
                dao.addMessage(Message(chatId = id, fromUser = true, text = packMessage(fileName, fileContent, text)))
                val loadError = ensureLoaded(app, assistant)
                if (loadError.isNotEmpty()) {
                    status = loadError
                    return@launch
                }
                val history = dao.messages(id).first()
                compressIfNeeded(app, id, history)
                status = "Thinking..."
                val prefs = summaryPrefs(app)
                val prompt = buildPrompt(
                    assistant, history,
                    prefs.getString("s_$id", "") ?: "", prefs.getLong("u_$id", 0L)
                )
                val error = reply(prompt) { streaming = it; status = "" }
                val answer = streaming.trim()
                if (answer.isNotEmpty()) {
                    dao.addMessage(Message(chatId = id, fromUser = false, text = answer))
                }
                status = error
            } catch (e: Exception) {
                status = "Something went wrong: ${e.message}"
            } finally {
                streaming = ""
                streamingChat = -1L
                busy = false
            }
        }
    }
}x
