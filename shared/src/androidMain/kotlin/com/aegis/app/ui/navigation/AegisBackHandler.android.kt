package com.aegis.app.ui.navigation

import androidx.compose.runtime.Composable

@Composable
actual fun AegisBackHandler(enabled: Boolean, onBack: () -> Unit) {
    androidx.activity.compose.BackHandler(enabled = enabled, onBack = onBack)
}
