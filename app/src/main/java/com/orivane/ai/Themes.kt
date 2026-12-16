package com.orivane.ai

import androidx.compose.ui.graphics.Color

data class AppTheme(val name: String, val ink: Color, val panel: Color, val accent: Color)

val themes = listOf(
    AppTheme("Indigo", Color(0xFF17142B), Color(0xFF1F1B38), Color(0xFFB9A6FF)),
    AppTheme("Midnight", Color(0xFF000000), Color(0xFF111111), Color(0xFF8AB4FF)),
    AppTheme("Forest", Color(0xFF0F1A14), Color(0xFF16261D), Color(0xFF7FE0A0)),
    AppTheme("Ocean", Color(0xFF0B1722), Color(0xFF11263A), Color(0xFF6FC3FF)),
    AppTheme("Ember", Color(0xFF1E1412), Color(0xFF2B1D19), Color(0xFFFFB27A))
)

fun themeByName(name: String) = themes.firstOrNull { it.name == name } ?: themes[0]
