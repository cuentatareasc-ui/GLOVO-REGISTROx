package com.glovotracker.pro.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

@Composable
fun GlovoTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) {
        darkColorScheme(primary = Color(0xFF4DD0B0), secondary = Color(0xFFFFC244))
    } else {
        lightColorScheme(primary = Color(0xFF00A082), secondary = Color(0xFFB88700))
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
