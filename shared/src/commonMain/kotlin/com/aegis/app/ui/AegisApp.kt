package com.aegis.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.aegis.app.di.AppGraph
import com.aegis.app.di.syncMessages
import com.aegis.app.ui.components.AegisLogo
import com.aegis.app.ui.components.TorStatusBar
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
import com.aegis.app.ui.screens.TorBrowserScreen
import com.aegis.app.ui.components.TorBrowserState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * The app shell: single-header, edge-to-edge screens with native back gesture support.
 *
 * [graph] is nullable only for the Process graph.
 * [isPaused] indicates whether the host activity is paused/backgrounded, rendering a privacy cover.
 */
@Composable
fun AegisApp(
    graph: AppGraph? = null,
    isPaused: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current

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
    
    // Hydrate Bookmarks once on app load
    LaunchedEffect(graph) {
        if (graph != null) {
            val session = graph.session
            if (session != null) {
                val db = session.store.database
                val savedBookmarks = db.localMetaQueries.get("tor_bookmarks").executeAsOneOrNull()
                if (savedBookmarks != null) {
                    TorBrowserState.initializeBookmarks(savedBookmarks.split(",").filter { it.isNotBlank() }.toSet())
                }
                
                // Listen for changes
                TorBrowserState.onBookmarksChanged = { newBookmarks ->
                    db.localMetaQueries.put("tor_bookmarks", newBookmarks.joinToString(","))
                }
            }
        }
    }

    val nav = remember { Navigator(initialScreen) }
    val screen = nav.current

    val canHandleBack = nav.canGoBack || screen is Screen.Login || screen is Screen.Register
    com.aegis.app.ui.navigation.AegisBackHandler(enabled = canHandleBack) {
        if (nav.canGoBack) {
            nav.pop()
        } else if (screen is Screen.Login || screen is Screen.Register) {
            graph?.signOut()
            nav.resetTo(Screen.Onboarding)
        }
    }

    val activeSession = graph?.session
    LaunchedEffect(activeSession) {
        if (activeSession == null) {
            TorBrowserState.minimize()
        }
        if (graph != null && activeSession != null) {
            while (isActive) {
                runCatching {
                    withContext(Dispatchers.Default) {
                        activeSession.syncMessages(graph.relayClient)
                    }
                }.onFailure { t ->
                    if (t is com.aegis.app.di.AccountUnauthorizedException) {
                        graph.handleUnauthorizedAccount()
                    }
                }
                delay(2500L)
            }
        } else if (graph != null) {
            val current = nav.current
            if (current !is Screen.Onboarding && current !is Screen.Register && current !is Screen.Login) {
                if (graph.isProvisioned()) {
                    nav.resetTo(Screen.Login)
                } else {
                    nav.resetTo(Screen.Onboarding)
                }
            }
        }
    }

    val unauthorizedEventState = graph?.unauthorizedAccountEvent?.collectAsState()
    val unauthorizedEvent = unauthorizedEventState?.value

    if (unauthorizedEvent != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = {
                graph?.clearUnauthorizedAccountEvent()
                nav.resetTo(Screen.Onboarding)
            },
            title = {
                Text(
                    text = "Account Unauthorized",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = unauthorizedEvent,
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        graph?.clearUnauthorizedAccountEvent()
                        nav.resetTo(Screen.Onboarding)
                    }
                ) {
                    Text("OK", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                }
            }
        )
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onTap = {
                    focusManager.clearFocus()
                })
            },
        color = MaterialTheme.colorScheme.surface
    ) {
        if (isPaused) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    AegisLogo(modifier = Modifier.size(72.dp))
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "AEGIS",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.surface,
                contentWindowInsets = WindowInsets.systemBars,
            ) { insets ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(insets)
                        .consumeWindowInsets(insets)
                ) {
                    TorStatusBar(
                        torProvider = graph?.torProvider,
                        isSessionActive = activeSession != null
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .weight(1f),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        val content = Modifier.widthIn(max = 600.dp)
                        when {
                            screen is Screen.InAppBrowser || (TorBrowserState.isOpen && !TorBrowserState.isMinimized) -> {
                                TorBrowserScreen(
                                    nav = nav,
                                    graph = graph,
                                    initialUrl = (screen as? Screen.InAppBrowser)?.initialUrl ?: TorBrowserState.currentUrl,
                                    modifier = content
                                )
                            }
                            else -> {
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
                }
            }
        }
    }
}
