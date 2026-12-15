package com.orivane.ai

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

object ModelDownloader {
    val progress = mutableStateMapOf<String, Float>()
    val errors = mutableStateMapOf<String, String>()
    private val jobs = ConcurrentHashMap<String, Job>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var queue: Job? = null

    private fun prefs(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    // Downloads every model that is missing, smallest first. Skips ones you deleted or cancelled.
    fun startMissing(context: Context) {
        val app = context.applicationContext
        if (queue?.isActive == true) return
        queue = scope.launch {
            for (m in models.sortedBy { it.approxBytes }) {
                if (ModelStore.isInstalled(app, m) || prefs(app).getBoolean("skip_${m.file}", false)) continue
                download(app, m).join()
            }
        }
    }

    fun start(context: Context, m: ModelInfo) {
        val app = context.applicationContext
        prefs(app).edit().putBoolean("skip_${m.file}", false).apply()
        download(app, m)
    }

    fun cancel(context: Context, m: ModelInfo) {
        prefs(context).edit().putBoolean("skip_${m.file}", true).apply()
        jobs[m.file]?.cancel()
    }

    fun forget(context: Context, m: ModelInfo) {
        prefs(context).edit().putBoolean("skip_${m.file}", true).apply()
    }

    private fun download(app: Context, m: ModelInfo): Job {
        jobs[m.file]?.takeIf { it.isActive }?.let { return it }
        val job = scope.launch {
            progress[m.file] = 0f
            errors.remove(m.file)
            val part = File(ModelStore.dir(app), m.file + ".part")
            var conn: HttpURLConnection? = null
            try {
                val existing = if (part.exists()) part.length() else 0L
                val c = URL(m.url).openConnection() as HttpURLConnection
                conn = c
                c.connectTimeout = 15000
                c.readTimeout = 30000
                if (existing > 0) c.setRequestProperty("Range", "bytes=$existing-")
                val code = c.responseCode
                if (code == 416) {
                    part.delete()
                    throw IOException("Download restarted. Tap Download again.")
                }
                if (code != 200 && code != 206) throw IOException("Server answered $code")
                val resumed = code == 206
                val start = if (resumed) existing else 0L
                val remaining = c.contentLengthLong
                if (remaining > ModelStore.freeBytes(app)) throw IOException("Not enough free storage")
                val total = if (remaining > 0) start + remaining else 0L
                c.inputStream.use { input ->
                    FileOutputStream(part, resumed).use { out ->
                        val buffer = ByteArray(65536)
                        var done = start
                        var last = -1
                        while (true) {
                            ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            done += n
                            if (total > 0) {
                                val percent = (done * 100 / total).toInt()
                                if (percent != last) {
                                    last = percent
                                    progress[m.file] = percent / 100f
                                }
                            }
                        }
                    }
                }
                if (!part.renameTo(ModelStore.file(app, m))) throw IOException("Could not save the file")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errors[m.file] = e.message ?: "Download failed"
            } finally {
                conn?.disconnect()
                progress.remove(m.file)
            }
        }
        jobs[m.file] = job
        return job
    }
}
