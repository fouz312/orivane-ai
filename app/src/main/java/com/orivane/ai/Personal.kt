package com.orivane.ai

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import androidx.documentfile.provider.DocumentFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private val textEndings = listOf(".txt", ".md", ".json", ".xml", ".html", ".css", ".js", ".py", ".java", ".kt", ".cpp", ".csv")

object FileTools {
    fun root(context: Context): DocumentFile? {
        val saved = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .getString("int_files", null) ?: return null
        return DocumentFile.fromTreeUri(context, Uri.parse(saved))
    }

    fun list(context: Context): List<DocumentFile> =
        root(context)?.listFiles()?.sortedBy { it.name?.lowercase() } ?: emptyList()

    fun readText(context: Context, file: DocumentFile, maxChars: Int = 20000): String {
        val name = file.name?.lowercase() ?: ""
        if (!file.isFile || textEndings.none { name.endsWith(it) }) {
            return "This is not a text file, so it can't be previewed."
        }
        return context.contentResolver.openInputStream(file.uri)?.use { stream ->
            stream.reader().use { it.readText() }.take(maxChars)
        } ?: "Could not open the file."
    }

    fun create(context: Context, name: String, text: String): String {
        val root = root(context) ?: return "No folder chosen. Use Setup."
        if (root.findFile(name) != null) return "A file with that name already exists."
        val file = root.createFile("application/octet-stream", name) ?: return "Could not create the file."
        context.contentResolver.openOutputStream(file.uri, "wt")?.use { it.write(text.toByteArray()) }
        return "Created $name."
    }
}

fun prepareDelete(file: DocumentFile) =
    ActionQueue.prepare("Delete a file", "Delete \"${file.name}\" from your chosen folder. This can't be undone.") { _ ->
        if (file.delete()) "deleted." else "could not delete."
    }

fun prepareRename(file: DocumentFile, newName: String) =
    ActionQueue.prepare("Rename a file", "\"${file.name}\" becomes \"$newName\".") { _ ->
        if (file.renameTo(newName)) "renamed." else "could not rename."
    }

object CalendarTools {
    private val shown = SimpleDateFormat("EEE d MMM HH:mm", Locale.getDefault())

    fun upcoming(context: Context): List<String> {
        if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return listOf("Calendar permission is missing. Turn it on in Setup.")
        }
        val now = System.currentTimeMillis()
        val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(builder, now)
        ContentUris.appendId(builder, now + 7L * 24 * 3600 * 1000)
        val result = ArrayList<String>()
        context.contentResolver.query(
            builder.build(),
            arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN),
            null, null, "${CalendarContract.Instances.BEGIN} ASC"
        )?.use { c ->
            while (c.moveToNext()) {
                result.add("${shown.format(Date(c.getLong(1)))}  ${c.getString(0) ?: "(no title)"}")
            }
        }
        return result
    }

    fun create(context: Context, title: String, start: Long, minutes: Int): String {
        var calendarId: Long? = null
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID),
            "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ${CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR}",
            null, "${CalendarContract.Calendars.IS_PRIMARY} DESC"
        )?.use { if (it.moveToFirst()) calendarId = it.getLong(0) }
        val id = calendarId ?: return "no calendar that can be changed was found."
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, id)
            put(CalendarContract.Events.TITLE, title)
            put(CalendarContract.Events.DTSTART, start)
            put(CalendarContract.Events.DTEND, start + minutes * 60_000L)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
        }
        val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
        return if (uri != null) "event added." else "could not add the event."
    }
}

fun prepareEvent(title: String, start: Long, minutes: Int) =
    ActionQueue.prepare(
        "Add a calendar event",
        "$title\nStarts: ${SimpleDateFormat("EEE d MMM yyyy HH:mm", Locale.getDefault()).format(Date(start))}\nLasts $minutes minutes"
    ) { c -> CalendarTools.create(c, title, start, minutes) }
