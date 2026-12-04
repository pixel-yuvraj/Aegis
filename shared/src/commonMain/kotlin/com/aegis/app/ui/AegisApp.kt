package com.aegis.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.aegis.app.di.AppGraph
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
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

/**
 * The app shell: one app bar, one back affordance, one destination at a time.
 *
 * [graph] is nullable only for the Compose preview; a running app always passes the process graph.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AegisApp(graph: AppGraph? = null, modifier: Modifier = Modifier) {
    androidx.compose.runtime.LaunchedEffect(graph) {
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

    val showAppBar = screen != Screen.Onboarding

    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Scaffold(
            topBar = {
                if (showAppBar) {
                    TopAppBar(
                        title = { Text(screen.title) },
                        navigationIcon = {
                            if (nav.canGoBack) {
                                IconButton(onClick = nav::pop) {
                                    Text("‹", style = MaterialTheme.typography.headlineMedium)
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            titleContentColor = MaterialTheme.colorScheme.onSurface,
                            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    )
                }
            },
        ) { insets ->
            val content = Modifier.padding(insets)
            when (screen) {
                Screen.Onboarding -> OnboardingScreen(nav, content)
                Screen.Register -> RegisterScreen(nav, graph, content)
                Screen.Login -> LoginScreen(nav, graph, content)
                Screen.Conversations -> ConversationsScreen(nav, graph, content)
                is Screen.Chat -> ChatScreen(nav, graph, screen, content)
                Screen.AddContact -> AddContactScreen(nav, graph, content)
                Screen.Groups -> GroupsScreen(content)
                Screen.Settings -> SettingsScreen(nav, graph, content)
            }
        }
    }
}
