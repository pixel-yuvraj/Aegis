package com.aegis.app

import androidx.compose.foundation.layout.safeContentPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.aegis.app.di.AppGraph
import com.aegis.app.ui.AegisApp
import com.aegis.app.ui.theme.AegisTheme

@Composable
fun App(graph: AppGraph? = null) {
    AegisTheme {
        AegisApp(graph, modifier = Modifier.safeContentPadding())
    }
}
