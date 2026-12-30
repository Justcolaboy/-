package com.justcolaboy.boardnote

import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.justcolaboy.boardnote.ui.theme.BoardNoteTheme
import com.justcolaboy.boardnote.ui.theme.ThemeMode

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = getSharedPreferences("appearance", MODE_PRIVATE)
        setContent {
            var theme by remember {
                mutableStateOf(ThemeMode.entries.firstOrNull { it.name == settings.getString("theme", null) } ?: ThemeMode.System)
            }
            val systemDark = isSystemInDarkTheme()
            val dark = when (theme) {
                ThemeMode.System -> systemDark
                ThemeMode.Dark -> true
                ThemeMode.Light, ThemeMode.EyeComfort -> false
            }
            SideEffect {
                val transparent = android.graphics.Color.TRANSPARENT
                val barStyle = if (dark) SystemBarStyle.dark(transparent) else
                    SystemBarStyle.light(transparent, 0x991B2430.toInt())
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }
            BoardNoteTheme(darkTheme = dark, eyeComfort = theme == ThemeMode.EyeComfort) {
                BoardNoteApp(theme, onThemeChange = {
                    theme = it
                    settings.edit { putString("theme", it.name) }
                })
            }
        }
    }
}
