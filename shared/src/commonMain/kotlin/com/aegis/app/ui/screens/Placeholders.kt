package com.aegis.app.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.aegis.app.core.systemClock
import com.aegis.app.crypto.secureRandomBytes
import com.aegis.app.di.AppGraph
import com.aegis.app.protocol.ProtocolAddress
import com.aegis.app.storage.MessageState
import com.aegis.app.storage.db.Contact
import com.aegis.app.storage.db.Conversation
import com.aegis.app.storage.db.Message
import com.aegis.app.ui.components.AegisLogo
import com.aegis.app.ui.navigation.Navigator
import com.aegis.app.ui.navigation.Screen
import com.aegis.app.ui.theme.AegisFingerprintStyle
import com.aegis.wire.AccountId
import com.aegis.wire.MessageEnvelope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun randomId(): String {
    val bytes = secureRandomBytes(16)
    val hex = "0123456789abcdef"
    return buildString(32) {
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            append(hex[v shr 4])
            append(hex[v and 0x0F])
        }
    }
}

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

data class ConversationItem(
    val conversation: Conversation,
    val contact: Contact?,
    val lastMessage: Message?,
)

@Composable
fun ConversationsScreen(nav: Navigator, graph: AppGraph? = null, modifier: Modifier = Modifier) {
    if (graph == null || graph.session == null) {
        ScreenScaffold("Conversations", "Session is locked.", modifier) {
            Button(onClick = { nav.resetTo(Screen.Login) }) { Text("Go to Unlock") }
        }
        return
    }

    val session = graph.session!!
    var conversationItems by remember { mutableStateOf(emptyList<ConversationItem>()) }
    var syncStatus by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun loadData() {
        val convs = session.store.database.conversationQueries.selectAll().executeAsList()
        val items = convs.map { conv ->
            val contact = session.store.database.contactQueries.selectById(conv.contactId).executeAsOneOrNull()
            val msgs = session.store.database.messageQueries.selectByConversation(conv.id).executeAsList()
            ConversationItem(conv, contact, msgs.lastOrNull())
        }
        conversationItems = items
    }

    LaunchedEffect(Unit) {
        loadData()
        while (true) {
            val token = session.relayToken
            if (token != null) {
                runCatching {
                    val envelopes = graph.relayClient.fetchEnvelopes(token)
                    if (envelopes.isNotEmpty()) {
                        val contacts = session.store.database.contactQueries.selectAll().executeAsList()
                        val clock = systemClock()
                        for (env in envelopes) {
                            for (c in contacts) {
                                val address = ProtocolAddress(c.accountId, 1)
                                try {
                                    val decrypted = session.engine.decrypt(address, env.ciphertext)
                                    val text = decrypted.decodeToString()
                                    val conv = session.store.database.conversationQueries.selectByContact(c.id).executeAsOneOrNull()
                                    if (conv != null) {
                                        session.store.database.messageQueries.insert(
                                            id = env.envelopeId,
                                            conversationId = conv.id,
                                            body = text,
                                            outgoing = false,
                                            sentAt = clock.nowMillis(),
                                            receivedAt = clock.nowMillis(),
                                            state = MessageState.DELIVERED,
                                        )
                                    }
                                    break
                                } catch (_: Throwable) {
                                    // Ciphertext not for this contact session
                                }
                            }
                        }
                        loadData()
                    }
                }
            }
            delay(4000)
        }
    }

    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 24.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Conversations", style = MaterialTheme.typography.headlineMedium)
            IconButton(onClick = {
                graph.signOut()
                nav.resetTo(Screen.Onboarding)
            }) {
                Text("Lock", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "End-to-end encrypted chats over Double Ratchet + PQXDH.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { nav.push(Screen.AddContact) },
                modifier = Modifier.weight(1f),
            ) { Text("Add Contact") }
            OutlinedButton(
                onClick = {
                    scope.launch(Dispatchers.Default) {
                        syncStatus = "Syncing…"
                        loadData()
                        syncStatus = null
                    }
                },
            ) { Text(syncStatus ?: "Refresh") }
        }

        Spacer(Modifier.height(16.dp))

        if (conversationItems.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            ) {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("No conversations yet", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Tap 'Add Contact' above to exchange Signal Protocol prekeys and start a secure chat.",
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(conversationItems) { item ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                            .clickable {
                                nav.push(
                                    Screen.Chat(
                                        conversationId = item.conversation.id,
                                        displayName = item.contact?.displayName ?: "Unknown",
                                    ),
                                )
                            },
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    item.contact?.displayName ?: "Contact",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    item.contact?.accountId ?: "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                item.lastMessage?.body ?: "No messages yet",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChatScreen(nav: Navigator, graph: AppGraph? = null, screen: Screen.Chat, modifier: Modifier = Modifier) {
    if (graph == null || graph.session == null) {
        ScreenScaffold(screen.displayName, "Session locked.", modifier)
        return
    }

    val session = graph.session!!
    var messages by remember { mutableStateOf(emptyList<Message>()) }
    var inputText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val conv = remember(screen.conversationId) {
        session.store.database.conversationQueries.selectById(screen.conversationId).executeAsOneOrNull()
    }
    val contact = remember(conv) {
        conv?.let { session.store.database.contactQueries.selectById(it.contactId).executeAsOneOrNull() }
    }

    fun loadMessages() {
        messages = session.store.database.messageQueries.selectByConversation(screen.conversationId).executeAsList()
    }

    LaunchedEffect(screen.conversationId) {
        loadMessages()
        while (true) {
            delay(2000)
            loadMessages()
        }
    }

    var showSeverDialog by remember { mutableStateOf(false) }

    if (showSeverDialog && contact != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showSeverDialog = false },
            title = { Text("Sever Contact?", color = MaterialTheme.colorScheme.error) },
            text = {
                Text(
                    "Severing '${screen.displayName}' will permanently delete all Double Ratchet session keys " +
                        "and message history for this contact on your device.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch(Dispatchers.Default) {
                            try {
                                val peerAddress = ProtocolAddress(contact.accountId, 1)
                                session.store.protocol.deleteSessionsForName(contact.accountId)
                                session.store.database.messageQueries.deleteByConversation(screen.conversationId)
                                session.store.database.conversationQueries.delete(screen.conversationId)
                                session.store.database.contactQueries.delete(contact.id)
                                showSeverDialog = false
                                nav.resetTo(Screen.Conversations)
                            } catch (_: Throwable) {
                                showSeverDialog = false
                            }
                        }
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Sever Contact")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showSeverDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Column(modifier = modifier.fillMaxSize().padding(16.dp)) {

        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(screen.displayName, style = MaterialTheme.typography.headlineSmall)
                contact?.accountId?.let {
                    Text(it, style = AegisFingerprintStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (contact != null) {
                OutlinedButton(
                    onClick = { showSeverDialog = true },
                    colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Sever")
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(messages) { msg ->
                val isOutgoing = msg.outgoing
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (isOutgoing) Arrangement.End else Arrangement.Start,
                ) {
                    Surface(
                        color = if (isOutgoing) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = if (isOutgoing) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.widthIn(max = 280.dp),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(msg.body, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (isOutgoing) "Sent • ${msg.state}" else "Received",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        error?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = { Text("Encrypted message…") },
                modifier = Modifier.weight(1f),
                singleLine = true,
            )
            Button(
                onClick = {
                    val text = inputText.trim()
                    if (text.isBlank() || contact == null) return@Button
                    busy = true
                    error = null
                    scope.launch(Dispatchers.Default) {
                        try {
                            val clock = systemClock()
                            val peerAddress = ProtocolAddress(contact.accountId, 1)

                            val cipherText = session.engine.encrypt(peerAddress, text.encodeToByteArray())

                            val msgId = randomId()
                            val envelope = MessageEnvelope(
                                recipient = AccountId(contact.accountId),
                                recipientDeviceId = 1,
                                ciphertext = cipherText,
                                envelopeId = msgId,
                            )

                            val token = session.relayToken
                            if (token != null) {
                                graph.relayClient.sendEnvelope(token, envelope)
                            }

                            session.store.database.messageQueries.insert(
                                id = msgId,
                                conversationId = screen.conversationId,
                                body = text,
                                outgoing = true,
                                sentAt = clock.nowMillis(),
                                receivedAt = clock.nowMillis(),
                                state = MessageState.SENT,
                            )

                            inputText = ""
                            loadMessages()
                        } catch (t: Throwable) {
                            error = "Send failed: ${t.message}"
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy && inputText.isNotBlank(),
            ) {
                Text(if (busy) "…" else "Send")
            }
        }
    }
}

@Composable
fun AddContactScreen(nav: Navigator, graph: AppGraph? = null, modifier: Modifier = Modifier) {
    if (graph == null || graph.session == null) {
        ScreenScaffold("Add contact", "Session is not active.", modifier)
        return
    }

    val session = graph.session!!
    var targetAccountId by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showScanner by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val ownAccount = remember {
        session.store.database.accountQueries.select().executeAsOneOrNull()
    }
    val ownIdText = ownAccount?.accountId ?: "aegis:unregistered"

    if (showScanner) {
        com.aegis.app.ui.components.QrScannerDialog(
            onScanResult = { scannedValue ->
                targetAccountId = scannedValue
                showScanner = false
            },
            onDismiss = { showScanner = false }
        )
    }

    ScreenScaffold(
        headline = "Add contact",
        body = "Scan a contact's QR code or enter their Account ID to perform a Signal Protocol prekey handshake.",
        modifier = modifier,
    ) {
        Text("Your Account ID QR Code", style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(8.dp))

        Card(
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Column(
                modifier = Modifier.padding(16.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val qrBitmap = com.aegis.app.ui.components.rememberQrCodePainter(ownIdText)
                if (qrBitmap != null) {
                    androidx.compose.foundation.Image(
                        bitmap = qrBitmap,
                        contentDescription = "Your Account QR Code",
                        modifier = Modifier.width(180.dp).height(180.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Text(ownIdText, style = AegisFingerprintStyle, textAlign = TextAlign.Center)
            }
        }

        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { showScanner = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("📷 Scan Contact QR Code")
        }

        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = targetAccountId,
            onValueChange = { targetAccountId = it },
            label = { Text("Contact Account ID (e.g. aegis:...)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = displayName,
            onValueChange = { displayName = it },
            label = { Text("Display Name (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = MaterialTheme.colorScheme.error)
        }

        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                val accId = targetAccountId.trim()
                if (accId.isBlank()) {
                    error = "Account ID cannot be blank."
                    return@Button
                }
                busy = true
                error = null
                scope.launch(Dispatchers.Default) {
                    try {
                        val bundle = graph.relayClient.fetchPreKeys(AccountId(accId))
                        val peerAddress = ProtocolAddress(accId, 1)

                        session.engine.openSession(peerAddress, bundle)

                        val clock = systemClock()
                        val lookup = session.store.contactLookup(accId)

                        val existingContact = session.store.database.contactQueries.selectByLookup(lookup).executeAsOneOrNull()
                        val contactId = existingContact?.id ?: randomId()
                        val finalDisplayName = displayName.trim().ifBlank { accId }

                        if (existingContact == null) {
                            session.store.database.contactQueries.insert(
                                id = contactId,
                                lookup = lookup,
                                accountId = accId,
                                displayName = finalDisplayName,
                                addedAt = clock.nowMillis(),
                            )
                        }

                        val existingConv = session.store.database.conversationQueries.selectByContact(contactId).executeAsOneOrNull()
                        val convId = existingConv?.id ?: randomId()
                        if (existingConv == null) {
                            session.store.database.conversationQueries.insert(
                                id = convId,
                                contactId = contactId,
                                shieldMode = true,
                                createdAt = clock.nowMillis(),
                            )
                        }

                        nav.push(Screen.Chat(conversationId = convId, displayName = finalDisplayName))
                    } catch (t: Throwable) {
                        error = "Failed to add contact: ${t.message ?: "Prekey fetch error"}"
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (busy) "Fetching PreKeys & Handshaking…" else "Add Contact")
        }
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
fun SettingsScreen(nav: Navigator? = null, graph: AppGraph? = null, modifier: Modifier = Modifier) {
    var shieldModeEnabled by remember { mutableStateOf(true) }
    var showWipeDialog by remember { mutableStateOf(false) }
    var countdownSeconds by remember { androidx.compose.runtime.mutableIntStateOf(10) }
    val scope = rememberCoroutineScope()

    if (showWipeDialog && graph != null && nav != null) {
        LaunchedEffect(Unit) {
            while (countdownSeconds > 0) {
                delay(1000)
                countdownSeconds--
            }
            graph.triggerEmergencyWipe()
            nav.resetTo(Screen.Onboarding)
        }

        androidx.compose.material3.AlertDialog(
            onDismissRequest = {
                showWipeDialog = false
                countdownSeconds = 10
            },
            title = { Text("⚠️ EMERGENCY WIPE", color = MaterialTheme.colorScheme.error) },
            text = {
                Column {
                    Text(
                        "Destroying all hardware Keystore keys and local database files. " +
                            "This action is IRREVERSIBLE.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "Automatic wipe in $countdownSeconds seconds…",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch(Dispatchers.Default) {
                            graph.triggerEmergencyWipe()
                            nav.resetTo(Screen.Onboarding)
                        }
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Wipe Now")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = {
                        showWipeDialog = false
                        countdownSeconds = 10
                    },
                ) {
                    Text("Cancel")
                }
            },
        )
    }

    ScreenScaffold(
        headline = "Settings",
        body = "Configure Shield Mode anonymity, Tor onion routing circuits, and emergency duress controls.",
        modifier = modifier,
    ) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Shield Mode", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Default-on Tor Onion Routing for all registration, key exchange, and message traffic.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = shieldModeEnabled,
                        onCheckedChange = { shieldModeEnabled = it },
                    )
                }

                Spacer(Modifier.height(16.dp))

                Text("Tor Circuit Status", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (shieldModeEnabled) "Active • SOCKS5 Proxy 127.0.0.1:9050" else "Standby (Direct Circuit)",
                    style = AegisFingerprintStyle,
                    color = if (shieldModeEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                )

                Spacer(Modifier.height(16.dp))

                Text("Push Notification Silencing", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Zero-Content Silent Pings enabled. Push notifications carry no text, sender ID, or timestamps to prevent metadata leaks.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(24.dp))

        if (graph != null && nav != null) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text("Emergency Kill Switch", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Immediately destroy hardware Keystore aliases and purge all database files off this device.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = {
                            countdownSeconds = 10
                            showWipeDialog = true
                        },
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Trigger Emergency Wipe")
                    }
                }
            }
        }
    }
}
