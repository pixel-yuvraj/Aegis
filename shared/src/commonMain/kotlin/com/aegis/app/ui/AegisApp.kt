package com.aegis.app.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.aegis.app.di.AppGraph
import com.aegis.app.di.syncMessages
import com.aegis.app.ui.navigation.Navigator
import com.aegis.app.ui.navigation.Screen
import com.aegis.app.ui.screens.AddContactScreen
import com.aegis.app.ui.screens.ChatScreen
import com.aegis.app.ui.screens.ConversationsScreen
import com.aegis.app.ui.screens.GroupsScreen
import com.aegis.app.ui.screens.LoginScreen
import com.aegis.app.ui.screens.OnboardingScreen
import com.aegis.app.ui.screens.RegisterScreen
import com.aegis.app.ui.screens.SettingsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * The app shell: single-header, edge-to-edge screens with native back gesture support.
 *
 * [graph] is nullable only for the Compose preview; a running app always passes the process graph.
 */
@Composable
fun AegisApp(graph: AppGraph? = null, modifier: Modifier = Modifier) {
    LaunchedEffect(graph) {
        if (graph != null) {
            while (isActive) {
                runCatching { graph.relayClient.ping() }
                delay(120_000L)
            }
        }
    }

    val initialScreen = remember(graph) {
        when {
            graph?.session != null -> Screen.Conversations
            graph?.isProvisioned() == true -> Screen.Login
            else -> Screen.Onboarding
        }
    }
    val nav = remember { Navigator(initialScreen) }
    val screen = nav.current

    com.aegis.app.ui.navigation.AegisBackHandler(enabled = nav.canGoBack) {
        nav.pop()
    }

    val activeSession = graph?.session
    LaunchedEffect(activeSession) {
        if (graph != null && activeSession != null) {
            while (isActive) {
                if (activeSession.relayToken != null) {
                    runCatching {
                        withContext(Dispatchers.Default) {
                            activeSession.syncMessages(graph.relayClient)
                        }
                    }
                }
                delay(2500L)
            }
        }
    }

    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
        ) { insets ->
            val content = Modifier.padding(insets)
            when (screen) {
                Screen.Onboarding -> OnboardingScreen(nav, content)
                Screen.Register -> RegisterScreen(nav, graph, content)
                Screen.Login -> LoginScreen(nav, graph, content)
                Screen.Conversations -> ConversationsScreen(nav, graph, content)
                is Screen.Chat -> ChatScreen(nav, graph, screen, content)
                Screen.AddContact -> AddContactScreen(nav, graph, content)
                Screen.Groups -> GroupsScreen(nav, content)
                Screen.Settings -> SettingsScreen(nav, graph, content)
            }
        }
    }
}
