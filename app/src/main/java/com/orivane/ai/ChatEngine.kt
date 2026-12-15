package com.orivane.ai

import android.content.Context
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

// How much text the AI can hold at once. Raise this for longer memory
// (try 6144, then 8192). A bigger number uses more RAM.
const val CONTEXT_TOKENS = 4096
private const val REPLY_TOKENS = 768
private const val CHARS_PER_TOKEN = 2.5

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

    // Keeps the newest messages that fit and leaves out the oldest ones.
    fun buildPrompt(assistant: String, history: List<Message>): String {
        val system = systemPrompt(assistant)
        val budget = ((CONTEXT_TOKENS - REPLY_TOKENS - 200) * CHARS_PER_TOKEN).toInt()
        val turns = ArrayList<String>()
        var used = system.length
        for (message in history.asReversed()) {
            val role = if (message.fromUser) "user" else "assistant"
            val turn = "<|im_start|>$role\n${message.text}<|im_end|>\n"
            if (turns.isNotEmpty() && used + turn.length > budget) break
            turns.add(turn)
            used += turn.length
        }
        turns.reverse()
        val noThinking = if (loadedFile?.startsWith("Qwen3.5") == true) "<think>\n\n</think>\n\n" else ""
        return "<|im_start|>system\n$system<|im_end|>\n" +
            turns.joinToString("") + "<|im_start|>assistant\n" + noThinking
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
    fun send(context: Context, assistant: String, chatId: Long, text: String, onChat: (Long) -> Unit) {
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
                    id = dao.addChat(Chat(title = text.take(40), assistant = assistant))
                    onChat(id)
                }
                streamingChat = id
                dao.addMessage(Message(chatId = id, fromUser = true, text = text))
                val loadError = ensureLoaded(app, assistant)
                if (loadError.isNotEmpty()) {
                    status = loadError
                    return@launch
                }
                status = "Thinking..."
                val prompt = buildPrompt(assistant, dao.messages(id).first())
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
}
