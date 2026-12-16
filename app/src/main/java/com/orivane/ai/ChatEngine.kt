package com.orivane.ai

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger

// How much text the AI can hold at once. Bigger uses more RAM (try 6144 later).
const val CONTEXT_TOKENS = 4096
const val MAX_ATTACH_CHARS = 4000
private const val CHARS_PER_TOKEN = 2.5

val efforts = listOf("Low", "Medium", "High")

private fun replyTokens(effort: String) = when (effort) {
    "Low" -> 300
    "High" -> 1200
    else -> 768
}

data class ParsedMessage(val fileName: String?, val fileContent: String, val text: String)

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
    var activeChat by mutableLongStateOf(-1L)
    var status by mutableStateOf("")
    var statusChat by mutableLongStateOf(-1L)
    val queued = mutableStateListOf<Long>()
    private var loadedFile: String? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private val jobsLeft = AtomicInteger(0)

    private fun say(id: Long, text: String) {
        statusChat = id
        status = text
    }

    private fun systemPrompt(assistant: String, effort: String): String {
        val base = when (assistant) {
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
        val style = when (effort) {
            "Low" -> " Answer briefly."
            "High" -> " Think carefully and explain your reasoning step by step."
            else -> ""
        }
        return base + style + " Put code, or text the user will want to copy, inside triple-backtick " +
            "code blocks. Write everything else as normal text."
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
            forceUnload()
            val error = LlamaEngine.loadModel(
                ModelStore.file(context, m).absolutePath, CONTEXT_TOKENS, 4
            )
            if (error.isEmpty()) {
                loadedFile = m.file
                activeModel = m.name
            }
            error
        }

    private fun forceUnload() {
        LlamaEngine.unloadModel()
        loadedFile = null
        activeModel = null
    }

    // Does nothing while the AI is writing, so the model can't be freed mid-reply.
    fun unload() {
        if (!busy) forceUnload()
    }

    fun cancel() {
        if (loadedFile != null) LlamaEngine.cancel()
    }

    fun resetSummary(context: Context, chatId: Long) {
        summaryPrefs(context).edit().remove("s_$chatId").remove("u_$chatId").apply()
    }

    private fun summaryPrefs(c: Context) = c.getSharedPreferences("summaries", Context.MODE_PRIVATE)

    private fun buildPrompt(
        assistant: String, effort: String, history: List<Message>,
        summary: String, upTo: Long, rt: Int
    ): String {
        val system = systemPrompt(assistant, effort) +
            if (summary.isNotEmpty()) "\n\nSummary of the earlier conversation:\n$summary" else ""
        val budget = ((CONTEXT_TOKENS - rt - 200) * CHARS_PER_TOKEN).toInt()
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

    private fun turnText(m: Message) = (if (m.fromUser) "User: " else "AI: ") + modelText(m.text).take(1500)

    private suspend fun compressIfNeeded(app: Context, chatId: Long, history: List<Message>, rt: Int) {
        val prefs = summaryPrefs(app)
        val summary = prefs.getString("s_$chatId", "") ?: ""
        val upTo = prefs.getLong("u_$chatId", 0L)
        val pending = history.filter { it.id > upTo }
        val budget = ((CONTEXT_TOKENS - rt - 200) * CHARS_PER_TOKEN).toInt() - summary.length
        if (pending.sumOf { modelText(it.text).length + 20 } <= budget * 0.75) return
        val old = pending.dropLast(4)
        if (old.isEmpty()) return

        say(chatId, "Compressing earlier messages...")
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

    private suspend fun reply(prompt: String, maxTokens: Int, onText: (String) -> Unit): String =
        withContext(Dispatchers.Default) {
            val text = StringBuilder()
            LlamaEngine.generate(prompt, maxTokens, TokenSink { bytes ->
                text.append(String(bytes, Charsets.UTF_8))
                onText(text.toString())
                true
            })
        }

    private suspend fun nameChat(dao: ChatDao, id: Long, text: String, answer: String) {
        say(id, "Naming the chat...")
        val out = StringBuilder()
        val prompt = "<|im_start|>system\nWrite a title of 2 to 5 words for this conversation. " +
            "Output only the title.<|im_end|>\n<|im_start|>user\nUser: ${text.take(300)}\n" +
            "AI: ${answer.take(300)}<|im_end|>\n<|im_start|>assistant\n" + noThinking()
        withContext(Dispatchers.Default) {
            LlamaEngine.generate(prompt, 16, TokenSink { bytes ->
                out.append(String(bytes, Charsets.UTF_8))
                true
            })
        }
        val title = out.toString().trim().lines().firstOrNull().orEmpty()
            .trim('"', '*', '.', '#', ' ').take(40)
        if (title.isNotBlank()) dao.setTitle(id, title)
        say(id, "")
    }

    private suspend fun generateFor(
        app: Context, dao: ChatDao, id: Long, assistant: String,
        effort: String, text: String, isNew: Boolean
    ) {
        val rt = replyTokens(effort)
        say(id, "Loading model...")
        val loadError = ensureLoaded(app, assistant)
        if (loadError.isNotEmpty()) {
            say(id, loadError)
            return
        }
        val history = dao.messages(id).first()
        compressIfNeeded(app, id, history, rt)
        say(id, "Thinking...")
        val prefs = summaryPrefs(app)
        val prompt = buildPrompt(
            assistant, effort, history,
            prefs.getString("s_$id", "") ?: "", prefs.getLong("u_$id", 0L), rt
        )
        val error = reply(prompt, rt) {
            streaming = it
            if (status.isNotEmpty()) say(id, "")
        }
        val answer = streaming.trim()
        if (answer.isNotEmpty()) {
            dao.addMessage(Message(chatId = id, fromUser = false, text = answer))
        }
        streaming = ""
        say(id, error)
        if (isNew && answer.isNotEmpty()) nameChat(dao, id, text, answer)
    }

    // Saves your message now, then writes the reply when it is this chat's turn.
    // chatId 0 means "start a new chat"; onChat receives the new chat's id.
    fun send(
        context: Context, assistant: String, chatId: Long, text: String,
        fileName: String?, fileContent: String, effort: String, onChat: (Long) -> Unit
    ) {
        val app = context.applicationContext
        if (jobsLeft.getAndIncrement() == 0) {
            ContextCompat.startForegroundService(app, Intent(app, WorkService::class.java))
        }
        scope.launch {
            val dao = AppDatabase.get(app).dao()
            var id = chatId
            try {
                val isNew = id == 0L
                if (isNew) {
                    val title = (if (text.isNotBlank()) text else "File: ${fileName ?: ""}").take(40)
                    id = dao.addChat(Chat(title = title, assistant = assistant))
                    onChat(id)
                }
                dao.addMessage(Message(chatId = id, fromUser = true, text = packMessage(fileName, fileContent, text)))
                queued.add(id)
                say(id, "Waiting for the AI...")
                mutex.withLock {
                    queued.remove(id)
                    while (busy) delay(300)
                    busy = true
                    activeChat = id
                    streamingChat = id
                    streaming = ""
                    try {
                        generateFor(app, dao, id, assistant, effort, text, isNew)
                    } finally {
                        streaming = ""
                        streamingChat = -1L
                        activeChat = -1L
                        busy = false
                    }
                }
            } catch (e: Exception) {
                say(id, "Something went wrong: ${e.message}")
            } finally {
                queued.remove(id)
                if (jobsLeft.decrementAndGet() == 0) app.stopService(Intent(app, WorkService::class.java))
            }
        }
    }
}
