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
 *
 * TODO(phase 1): wire system/predictive back into [Navigator.pop], and hoist the navigator
 * into [AppGraph] so a lock event can call `resetTo(Screen.Login)` from outside composition.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AegisApp(graph: AppGraph? = null, modifier: Modifier = Modifier) {
    val nav = remember { Navigator(Screen.Onboarding) }
    val screen = nav.current

    // Onboarding is a full-bleed splash; an app bar titled "Aegis" above a logo titled
    // "Aegis" is just noise.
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
                                    // U+2039 rather than material-icons-core: one fewer
                                    // dependency for one glyph. Revisit in phase 1 when the
                                    // real icon set arrives.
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
                Screen.Conversations -> ConversationsScreen(nav, content)
                is Screen.Chat -> ChatScreen(screen, content)
                Screen.AddContact -> AddContactScreen(content)
                Screen.Groups -> GroupsScreen(content)
                Screen.Settings -> SettingsScreen(content)
            }
        }
    }
}
