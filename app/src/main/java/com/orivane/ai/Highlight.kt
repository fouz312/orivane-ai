package com.orivane.ai

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString

private fun words(s: String) = s.split(" ").toSet()

private val keywordSets = mapOf(
    "py" to words("def class import from return if elif else for while in not and or is None True False try except finally with as lambda pass break continue yield raise global"),
    "js" to words("function const let var return if else for while switch case break continue new class extends import export from async await try catch finally throw typeof null true false this undefined"),
    "java" to words("public private protected class interface extends implements static final void int long double float boolean char new return if else for while switch case break continue try catch finally throw throws import package null true false this super"),
    "kt" to words("fun val var class object interface return if else when for while in is as import package null true false this super override private public internal data sealed open try catch finally throw companion suspend"),
    "cpp" to words("int long double float char bool void const static struct class namespace using include define return if else for while switch case break continue new delete nullptr true false this template typename public private protected virtual auto unsigned")
)

private fun group(ext: String) = when (ext) {
    "ts", "jsx", "tsx", "mjs" -> "js"
    "c", "h", "hpp", "cc" -> "cpp"
    else -> ext
}

private const val NEVER = "[^\\s\\S]"

fun highlight(text: String, extension: String): AnnotatedString {
    val ext = group(extension.lowercase())
    val markup = ext == "html" || ext == "xml"
    val comment = when {
        ext == "py" -> "#[^\\n]*"
        markup -> "<!--[\\s\\S]*?-->"
        ext == "json" || ext == "md" -> NEVER
        else -> "//[^\\n]*|/\\*[\\s\\S]*?\\*/"
    }
    val string = "\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*'" + if (ext == "js") "|`[^`]*`" else ""
    val number = "\\b\\d+(?:\\.\\d+)?\\b"
    val word = "\\b[A-Za-z_][A-Za-z0-9_]*\\b"
    val tag = if (markup) "</?[A-Za-z][\\w:-]*" else NEVER
    val regex = Regex("($comment)|($string)|($number)|($word)|($tag)")
    val keywords = keywordSets[ext] ?: emptySet()
    val commentColor = Color(0xFF7F8AA8)
    val stringColor = Color(0xFF9CE37D)
    val numberColor = Color(0xFFFFB86C)
    val keywordColor = Color(0xFFFF7AB2)
    val tagColor = Color(0xFF6FC3FF)

    return buildAnnotatedString {
        append(text)
        for (m in regex.findAll(text)) {
            val color = when {
                m.groups[1] != null -> commentColor
                m.groups[2] != null -> stringColor
                m.groups[3] != null -> numberColor
                m.groups[4] != null -> if (m.value in keywords) keywordColor else null
                else -> tagColor
            } ?: continue
            addStyle(SpanStyle(color = color), m.range.first, m.range.last + 1)
        }
    }
}
