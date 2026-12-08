package com.aegis.app.ui.navigation

import androidx.compose.runtime.Composable

@Composable
expect fun AegisBackHandler(enabled: Boolean = true, onBack: () -> Unit)
