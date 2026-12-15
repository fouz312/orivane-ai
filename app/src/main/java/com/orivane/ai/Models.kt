package com.orivane.ai

import android.content.Context
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class ModelInfo(
    val file: String,
    val name: String,
    val assistant: String,
    val url: String,
    val approxBytes: Long,
    val minRamGb: Double,
    val note: String
)

val models = listOf(
    ModelInfo(
        "Qwen2.5-Coder-1.5B-Instruct-Q4_K_M.gguf", "Qwen2.5-Coder 1.5B", "Coding AI",
        "https://huggingface.co/bartowski/Qwen2.5-Coder-1.5B-Instruct-GGUF/resolve/main/Qwen2.5-Coder-1.5B-Instruct-Q4_K_M.gguf",
        941_000_000L, 2.5, "Made for code. Small, so check its answers."
    ),
    ModelInfo(
        "Qwen3.5-0.8B-Q4_K_M.gguf", "Qwen 3.5 0.8B", "Daily Life AI",
        "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M.gguf",
        533_000_000L, 2.0, "Lightest and fastest. Good for simple tasks."
    ),
    ModelInfo(
        "Qwen3.5-2B-Q4_K_M.gguf", "Qwen 3.5 2B", "Advanced AI",
        "https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/main/Qwen3.5-2B-Q4_K_M.gguf",
        1_280_000_000L, 3.0, "Strongest of the three. Close other apps first."
    )
)

object ModelStore {
    fun dir(context: Context): File = File(context.filesDir, "models").also { it.mkdirs() }
    fun file(context: Context, m: ModelInfo) = File(dir(context), m.file)
    fun isInstalled(context: Context, m: ModelInfo) = file(context, m).exists()
    fun delete(context: Context, m: ModelInfo) { file(context, m).delete() }
    fun freeBytes(context: Context): Long = StatFs(dir(context).path).availableBytes

    suspend fun download(context: Context, m: ModelInfo, onProgress: (Float) -> Unit) =
        withContext(Dispatchers.IO) {
            val part = File(dir(context), m.file + ".part")
            val conn = URL(m.url).openConnection() as HttpURLConnection
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            try {
                if (conn.responseCode != 200) throw IOException("Server answered ${conn.responseCode}")
                val total = conn.contentLengthLong
                if (total > freeBytes(context)) throw IOException("Not enough free storage")
                conn.inputStream.use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(65536)
                        var done = 0L
                        var lastPercent = -1
                        while (true) {
                            ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            done += n
                            if (total > 0) {
                                val percent = (done * 100 / total).toInt()
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    onProgress(percent / 100f)
                                }
                            }
                        }
                    }
                }
                if (!part.renameTo(file(context, m))) throw IOException("Could not save the file")
            } finally {
                conn.disconnect()
                part.delete()
            }
        }
}
