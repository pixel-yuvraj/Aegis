package com.aegis.app

import androidx.compose.foundation.layout.safeContentPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.aegis.app.di.AppGraph
import com.aegis.app.ui.AegisApp
import com.aegis.app.ui.theme.AegisTheme

@Composable
fun App(graph: AppGraph? = null, isPaused: Boolean = false) {
    AegisTheme {
        AegisApp(graph, isPaused = isPaused, modifier = Modifier.safeContentPadding())
    }
}
