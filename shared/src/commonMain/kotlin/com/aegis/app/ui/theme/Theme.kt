package com.aegis.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable

@Composable
fun AegisTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) AegisDarkColors else AegisLightColors
    val extended = if (darkTheme) DarkExtendedColors else LightExtendedColors

    CompositionLocalProvider(LocalAegisColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AegisTypography,
            shapes = AegisShapes,
            content = content,
        )
    }
}

/**
 * Aegis colours with no Material3 equivalent. Use `AegisTheme.colors.danger` for
 * irreversible actions; use `MaterialTheme.colorScheme.error` for recoverable errors.
 */
object AegisTheme {
    val colors: AegisExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalAegisColors.current
}
