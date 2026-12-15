package com.orivane.ai

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.mutableStateListOf

data class PendingAction(
    val id: Long,
    val title: String,
    val details: String,
    val run: (Context) -> String
)

object ActionQueue {
    val pending = mutableStateListOf<PendingAction>()
    val history = mutableStateListOf<String>()
    private var nextId = 1L

    fun prepare(title: String, details: String, run: (Context) -> String) {
        pending.add(PendingAction(nextId++, title, details, run))
    }

    fun approve(context: Context, action: PendingAction) {
        pending.remove(action)
        val result = try { action.run(context) } catch (e: Exception) { "failed (${e.message})" }
        history.add(0, "Approved: ${action.title} - $result")
    }

    fun reject(action: PendingAction) {
        pending.remove(action)
        history.add(0, "Rejected: ${action.title}")
    }
}

fun prepareEmail(to: String, subject: String, body: String) =
    ActionQueue.prepare("Open an email draft", "To: $to\nSubject: $subject\n\n$body") { c ->
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
            putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        c.startActivity(intent)
        "draft opened in your email app. Press Send there."
    }

fun prepareMessage(to: String, body: String) =
    ActionQueue.prepare("Open a message draft", "To: $to\n\n$body") { c ->
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$to")).apply {
            putExtra("sms_body", body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        c.startActivity(intent)
        "draft opened in your messages app. Press Send there."
    }

fun prepareSettings(label: String, action: String) =
    ActionQueue.prepare("Open Android settings: $label", "Opens the $label settings page.") { c ->
        c.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        "opened."
    }

fun prepareOpenApp(label: String, packageName: String) =
    ActionQueue.prepare("Open the app $label", "Opens $label.") { c ->
        val intent = c.packageManager.getLaunchIntentForPackage(packageName)
        if (intent == null) "app not found." else {
            c.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "opened."
        }
    }

fun launchableApps(context: Context): List<Pair<String, String>> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent, 0)
        .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
        .sortedBy { it.first.lowercase() }
}
