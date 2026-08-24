package com.aegis.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.aegis.app.ui.components.AegisLogo
import com.aegis.app.ui.navigation.Navigator
import com.aegis.app.ui.navigation.Screen
import com.aegis.app.ui.theme.AegisFingerprintStyle

/**
 * Phase 0 screens.
 *
 * These are intentionally empty shells that establish the theme, the navigation graph and
 * the screen inventory. They contain no fabricated sample data — a placeholder that looks
 * like working software is harder to reason about than one that plainly isn't.
 */

@Composable
private fun ScreenScaffold(
    headline: String,
    body: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
    ) {
        Text(headline, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(12.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(28.dp))
        content()
    }
}

@Composable
fun OnboardingScreen(nav: Navigator, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        AegisLogo(modifier = Modifier.width(128.dp).height(128.dp))
        Spacer(Modifier.height(20.dp))
        Text("Aegis", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(8.dp))
        Text(
            "Private messaging for people who need it.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(44.dp))
        Button(
            onClick = { nav.push(Screen.Register) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Create account") }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = { nav.push(Screen.Login) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("I already have an account") }
    }
}

@Composable
fun RegisterScreen(nav: Navigator, modifier: Modifier = Modifier) {
    ScreenScaffold(
        headline = "Create account",
        body = "Phase 1. Username and password, phone verification, and identity document " +
            "capture for legal compliance. A one-time recovery code is issued here.",
        modifier = modifier,
    ) {
        OutlinedButton(onClick = { nav.resetTo(Screen.Conversations) }) {
            Text("Skip to app (placeholder)")
        }
    }
}

@Composable
fun LoginScreen(nav: Navigator, modifier: Modifier = Modifier) {
    ScreenScaffold(
        headline = "Unlock",
        body = "Phase 1. Username and password, unwrapping the local database key. " +
            "Phase 5 adds the duress password to this same field — one field, two outcomes, " +
            "with no visible difference between them.",
        modifier = modifier,
    ) {
        OutlinedButton(onClick = { nav.resetTo(Screen.Conversations) }) {
            Text("Skip to app (placeholder)")
        }
    }
}

@Composable
fun ConversationsScreen(nav: Navigator, modifier: Modifier = Modifier) {
    ScreenScaffold(
        headline = "Conversations",
        body = "Phase 1. Sealed-sender messages over the Signal Protocol, stored locally in " +
            "the encrypted database.",
        modifier = modifier,
    ) {
        Button(
            onClick = { nav.push(Screen.AddContact) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Add contact") }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = {
                nav.push(Screen.Chat(conversationId = "placeholder", displayName = "Chat"))
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Open a chat") }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = { nav.push(Screen.Groups) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Groups") }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = { nav.push(Screen.Settings) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Settings") }
    }
}

@Composable
fun ChatScreen(screen: Screen.Chat, modifier: Modifier = Modifier) {
    ScreenScaffold(
        headline = screen.displayName,
        body = "Phase 1. Message composition and the Double Ratchet session live here. " +
            "Phase 5 adds Sever to this screen's menu.",
        modifier = modifier,
    )
}

@Composable
fun AddContactScreen(modifier: Modifier = Modifier) {
    ScreenScaffold(
        headline = "Add contact",
        body = "Phase 1. Account ID and QR code only. There is deliberately no username " +
            "search: a searchable directory would leak the social graph to the relay.",
        modifier = modifier,
    ) {
        Text("Your account ID", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(6.dp))
        Text("---- ---- ---- ----", style = AegisFingerprintStyle)
    }
}

@Composable
fun GroupsScreen(modifier: Modifier = Modifier) {
    ScreenScaffold(
        headline = "Groups",
        body = "Group messaging is not yet available.",
        modifier = modifier,
    ) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ),
        ) {
            Text(
                "Not yet available.\n\nGroup encryption has a materially different security " +
                    "model from one-to-one messaging. It ships once it can be built to the " +
                    "same standard as the rest of the app, and not before.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
    ScreenScaffold(
        headline = "Settings",
        body = "Shield Mode arrives in phase 3 and is on by default. The duress password " +
            "and kill switch arrive in phase 5.",
        modifier = modifier,
    )
}
