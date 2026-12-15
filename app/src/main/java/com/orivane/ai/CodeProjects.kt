package com.orivane.ai

import android.content.Context
import java.io.File

object CodeProjects {
    private const val BAD_NAME = "Use letters, numbers, spaces, dots, dashes or underscores."

    fun root(context: Context): File = File(context.filesDir, "projects").also { it.mkdirs() }

    fun projects(context: Context): List<File> =
        root(context).listFiles()?.filter { it.isDirectory }?.sortedBy { it.name.lowercase() } ?: emptyList()

    fun children(dir: File): List<File> =
        dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: emptyList()

    private fun cleanName(name: String): String? {
        val n = name.trim()
        if (n.isEmpty() || n.length > 60 || n == "." || n == "..") return null
        return if (n.all { it.isLetterOrDigit() || it in "._- " }) n else null
    }

    private fun inside(base: File, target: File): Boolean =
        target.canonicalPath == base.canonicalPath ||
            target.canonicalPath.startsWith(base.canonicalPath + File.separator)

    // Every function returns "" on success, otherwise an error message.
    fun createProject(context: Context, name: String): String {
        val clean = cleanName(name) ?: return BAD_NAME
        val dir = File(root(context), clean)
        if (dir.exists()) return "A project with that name already exists."
        return if (dir.mkdirs()) "" else "Could not create the project."
    }

    fun createFile(parent: File, name: String, base: File): String {
        val clean = cleanName(name) ?: return BAD_NAME
        val file = File(parent, clean)
        if (!inside(base, file)) return "That location is not allowed."
        if (file.exists()) return "That name already exists."
        return try {
            if (file.createNewFile()) "" else "Could not create the file."
        } catch (e: Exception) {
            "Could not create the file."
        }
    }

    fun createFolder(parent: File, name: String, base: File): String {
        val clean = cleanName(name) ?: return BAD_NAME
        val folder = File(parent, clean)
        if (!inside(base, folder)) return "That location is not allowed."
        if (folder.exists()) return "That name already exists."
        return if (folder.mkdir()) "" else "Could not create the folder."
    }

    fun rename(file: File, newName: String, base: File): String {
        val clean = cleanName(newName) ?: return BAD_NAME
        val target = File(file.parentFile, clean)
        if (!inside(base, file) || !inside(base, target)) return "That location is not allowed."
        if (target.exists()) return "That name already exists."
        return if (file.renameTo(target)) "" else "Could not rename."
    }

    fun delete(file: File, base: File): String {
        if (!inside(base, file) || file.canonicalPath == base.canonicalPath) return "That location is not allowed."
        return if (file.deleteRecursively()) "" else "Could not delete."
    }
}
