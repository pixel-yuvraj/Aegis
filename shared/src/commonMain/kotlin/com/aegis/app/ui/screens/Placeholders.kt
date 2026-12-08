package com.aegis.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aegis.app.di.AddContactOutcome
import com.aegis.app.di.AppGraph
import com.aegis.app.di.addOrUpdateContact
import com.aegis.app.di.renameContact
import com.aegis.app.di.sendMessage
import com.aegis.app.di.severContact
import com.aegis.app.di.syncMessages
import com.aegis.app.storage.db.Contact
import com.aegis.app.storage.db.Conversation
import com.aegis.app.storage.db.Message
import com.aegis.app.protocol.ProtocolAddress
import com.aegis.app.ui.components.AegisIcons
import com.aegis.app.ui.components.AegisLogo
import com.aegis.app.ui.navigation.Navigator
import com.aegis.app.ui.navigation.Screen
import com.aegis.app.ui.theme.AegisFingerprintStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun ScreenScaffold(
    headline: String,
    body: String? = null,
    nav: Navigator? = null,
    actions: @Composable RowScope.() -> Unit = {},
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 20.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f, fill = false),
            ) {
                if (nav?.canGoBack == true) {
                    IconButton(
                        onClick = nav::pop,
                        modifier = Modifier
                            .size(40.dp)
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                shape = CircleShape,
                            ),
                    ) {
                        Icon(
                            imageVector = AegisIcons.ChevronLeft,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                }
                Text(headline, style = MaterialTheme.typography.headlineLarge)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                actions()
            }
        }
        if (!body.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(24.dp))
        content()
    }
}

@Composable
fun OnboardingScreen(nav: Navigator, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Spacer(Modifier.height(32.dp))

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.weight(1f),
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier.size(96.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    AegisLogo(modifier = Modifier.size(56.dp))
                }
            }
            Spacer(Modifier.height(24.dp))
            Text(
                text = "Aegis",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Private messaging for people who need it.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = { nav.push(Screen.Register) },
                shape = RoundedCornerShape(100.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(
                    text = "Create account",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            OutlinedButton(
                onClick = { nav.push(Screen.Login) },
                shape = RoundedCornerShape(100.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(
                    text = "I already have an account",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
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
        ScreenScaffold("Conversations", "Session is locked.", nav, modifier = modifier) {
            Button(onClick = { nav.resetTo(Screen.Login) }) { Text("Go to Unlock") }
        }
        return
    }

    val session = graph.session!!
    var conversationItems by remember { mutableStateOf(emptyList<ConversationItem>()) }
    var contactActiveMap by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var syncStatus by remember { mutableStateOf<String?>(null) }
    val syncVersion by session.syncVersion.collectAsState()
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

    LaunchedEffect(syncVersion) {
        loadData()
    }

    LaunchedEffect(conversationItems) {
        if (conversationItems.isNotEmpty() && graph != null) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val map = mutableMapOf<String, Boolean>()
                for (item in conversationItems) {
                    val accId = item.contact?.accountId ?: continue
                    val isActive = runCatching {
                        graph.relayClient.fetchPreKeys(com.aegis.wire.AccountId(accId))
                        true
                    }.getOrElse { e ->
                        if (e is com.aegis.app.net.RelayException && e.code == com.aegis.wire.ErrorCode.NOT_FOUND) false else true
                    }
                    map[accId] = isActive
                }
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    contactActiveMap = map
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 20.dp),
    ) {
        // Header & Primary Controls
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Conversations",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(
                        onClick = { nav.push(Screen.Settings) },
                        modifier = Modifier
                            .size(40.dp)
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                shape = CircleShape,
                            ),
                    ) {
                        Icon(
                            imageVector = AegisIcons.Settings,
                            contentDescription = "Settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            graph.signOut()
                            nav.resetTo(Screen.Onboarding)
                        },
                        shape = RoundedCornerShape(100.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = AegisIcons.Lock,
                            contentDescription = "Lock",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Lock",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                        )
                    }
                }
            }

            // Subtle Encryption Trust Status
            Row(modifier = Modifier.fillMaxWidth()) {
                Surface(
                    shape = RoundedCornerShape(100.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = AegisIcons.ShieldLock,
                            contentDescription = "Encrypted",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "End-to-End Encrypted (PQXDH)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Quick Action Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { nav.push(Screen.AddContact) },
                    shape = RoundedCornerShape(100.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier.weight(1.4f).height(48.dp),
                ) {
                    Icon(
                        imageVector = AegisIcons.PersonAdd,
                        contentDescription = "Add Contact",
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Add Contact",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                OutlinedButton(
                    onClick = {
                        scope.launch {
                            syncStatus = "Syncing…"
                            runCatching {
                                withContext(Dispatchers.Default) {
                                    session.syncMessages(graph.relayClient)
                                }
                            }
                            loadData()
                            syncStatus = null
                        }
                    },
                    shape = RoundedCornerShape(100.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Icon(
                        imageVector = AegisIcons.Refresh,
                        contentDescription = "Refresh",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = syncStatus ?: "Refresh",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }

        Spacer(Modifier.height(24.dp))

        if (conversationItems.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth().weight(1f),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                        modifier = Modifier.size(64.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            Icon(
                                imageVector = AegisIcons.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    Text(
                        text = "No Conversations Yet",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Tap 'Add Contact' above to exchange Signal Protocol prekeys and start a private end-to-end encrypted conversation.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(24.dp))
                    Button(
                        onClick = { nav.push(Screen.AddContact) },
                        shape = RoundedCornerShape(100.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.height(48.dp),
                    ) {
                        Text(
                            text = "Start First Chat",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(conversationItems) { item ->
                    val displayName = item.contact?.displayName ?: item.conversation.contactId
                    val isContactActive = contactActiveMap[item.contact?.accountId] ?: true
                    val dotColor = if (isContactActive) androidx.compose.ui.graphics.Color(0xFF4CAF50) else androidx.compose.ui.graphics.Color(0xFFE53935)

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                nav.push(
                                    Screen.Chat(
                                        conversationId = item.conversation.id,
                                        displayName = displayName,
                                    )
                                )
                            },
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                .fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(modifier = Modifier.size(52.dp)) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.fillMaxSize(),
                                    ) {
                                        Text(
                                            text = displayName.take(1).uppercase(),
                                            style = MaterialTheme.typography.titleLarge,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .align(Alignment.BottomEnd)
                                        .background(
                                            color = dotColor,
                                            shape = CircleShape,
                                        )
                                        .border(
                                            width = 2.dp,
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            shape = CircleShape,
                                        ),
                                )
                            }
                            Spacer(Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (isContactActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (!isContactActive) "Account Deleted" else if (item.lastMessage != null) "Encrypted" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (!isContactActive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = item.lastMessage?.body ?: "No messages yet — tap to chat",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Icon(
                                imageVector = AegisIcons.ShieldLock,
                                contentDescription = "Encrypted Chat",
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChatScreen(
    nav: Navigator,
    graph: AppGraph?,
    screen: Screen.Chat,
    modifier: Modifier = Modifier,
) {
    if (graph == null || graph.session == null) {
        ScreenScaffold("Chat", "Session is not active.", nav, modifier = modifier)
        return
    }

    val session = graph.session!!
    var messages by remember { mutableStateOf(emptyList<Message>()) }
    var contact by remember { mutableStateOf<Contact?>(null) }
    var inputText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val syncVersion by session.syncVersion.collectAsState()
    val scope = rememberCoroutineScope()

    fun loadMessages() {
        val conv = session.store.database.conversationQueries.selectById(screen.conversationId).executeAsOneOrNull()
        contact = conv?.let { session.store.database.contactQueries.selectById(it.contactId).executeAsOneOrNull() }
        messages = session.store.database.messageQueries.selectByConversation(screen.conversationId).executeAsList()
    }

    LaunchedEffect(screen.conversationId, syncVersion) {
        loadMessages()
    }

    var isContactActive by remember(contact?.accountId) { mutableStateOf(true) }

    LaunchedEffect(contact?.accountId) {
        val accId = contact?.accountId ?: return@LaunchedEffect
        if (graph != null) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val active = runCatching {
                    graph.relayClient.fetchPreKeys(com.aegis.wire.AccountId(accId))
                    true
                }.getOrElse { e ->
                    if (e is com.aegis.app.net.RelayException && e.code == com.aegis.wire.ErrorCode.NOT_FOUND) false else true
                }
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    isContactActive = active
                }
            }
        }
    }

    var showSeverDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showSafetyNumberDialog by remember { mutableStateOf(false) }
    var renameInput by remember { mutableStateOf("") }

    if (showSafetyNumberDialog && contact != null) {
        val activeContact = contact!!
        val peerAddress = ProtocolAddress(activeContact.accountId, ProtocolAddress.LOCAL_DEVICE_ID)
        val safetyNumber = remember(activeContact.accountId) {
            val ownPublicKey = runCatching { session.engine.identityPublicKey() }.getOrNull()
            session.store.protocol.computeSafetyNumber(peerAddress, ownPublicKey) ?: "00000 00000 00000 00000 00000 00000"
        }
        var isVerified by remember(activeContact.accountId) {
            mutableStateOf(session.store.protocol.peerIdentityVerifiedAt(peerAddress) != null)
        }

        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showSafetyNumberDialog = false },
            title = { Text("Safety Number Verification") },
            text = {
                Column {
                    Text(
                        "Compare this 30-digit safety number with ${activeContact.displayName ?: activeContact.accountId}'s device to verify end-to-end encryption:",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(12.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(4.dp),
                    ) {
                        Text(
                            text = safetyNumber,
                            style = AegisFingerprintStyle,
                            modifier = Modifier.padding(12.dp),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = if (isVerified) "Status: Verified ✓" else "Status: Unverified",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isVerified) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        session.store.protocol.markPeerIdentityVerified(peerAddress)
                        isVerified = true
                        showSafetyNumberDialog = false
                    },
                ) {
                    Text(if (isVerified) "Verified" else "Mark as Verified")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showSafetyNumberDialog = false }) {
                    Text("Close")
                }
            },
        )
    }

    if (showRenameDialog && contact != null) {
        val activeContact = contact!!
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Contact Name") },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    label = { Text("Display Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = renameInput.trim()
                        if (trimmed.isNotEmpty()) {
                            scope.launch {
                                withContext(Dispatchers.Default) {
                                    session.renameContact(activeContact.id, trimmed)
                                }
                                showRenameDialog = false
                            }
                        }
                    },
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showRenameDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showSeverDialog && contact != null) {
        val activeContact = contact!!
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showSeverDialog = false },
            title = { Text("Sever Contact?", color = MaterialTheme.colorScheme.error) },
            text = {
                Text(
                    "Severing '${activeContact.displayName ?: screen.displayName}' will permanently delete all Double Ratchet session keys " +
                        "and message history for this contact on your device.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            try {
                                withContext(Dispatchers.Default) {
                                    session.severContact(activeContact.id, screen.conversationId)
                                }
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
            },
        )
    }

    Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                IconButton(
                    onClick = nav::pop,
                    modifier = Modifier.size(36.dp).padding(end = 4.dp),
                ) {
                    Icon(
                        imageVector = AegisIcons.Back,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Box(
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(10.dp)
                        .background(
                            color = if (isContactActive) androidx.compose.ui.graphics.Color(0xFF4CAF50) else androidx.compose.ui.graphics.Color(0xFFE53935),
                            shape = CircleShape,
                        )
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = contact?.displayName ?: screen.displayName,
                        style = MaterialTheme.typography.titleLarge,
                        color = if (isContactActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    contact?.accountId?.let {
                        Text(
                            text = if (isContactActive) it else "$it • Account Deleted",
                            style = AegisFingerprintStyle,
                            color = if (isContactActive) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (contact != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(
                        onClick = { showSafetyNumberDialog = true },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = AegisIcons.Shield,
                            contentDescription = "Verify Safety Number",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = {
                            val current = contact?.displayName ?: ""
                            renameInput = if (current == contact?.accountId) "" else current
                            showRenameDialog = true
                        },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = AegisIcons.Settings,
                            contentDescription = "Rename Contact",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = { showSeverDialog = true },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = AegisIcons.Warning,
                            contentDescription = "Sever Contact",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp),
                        )
                    }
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
                        }
                    }
                }
            }
        }

        if (!isContactActive) {
            Spacer(Modifier.height(4.dp))
            Text(
                "This account has been deleted on the relay and is no longer accepting messages.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        } else if (error != null) {
            Spacer(Modifier.height(4.dp))
            Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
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
                placeholder = { Text(if (isContactActive) "Encrypted message…" else "Account deleted") },
                modifier = Modifier.weight(1f),
                enabled = isContactActive,
                singleLine = true,
            )
            Button(
                onClick = {
                    val text = inputText.trim()
                    if (text.isBlank() || contact == null) return@Button
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            withContext(Dispatchers.Default) {
                                session.sendMessage(graph.relayClient, screen.conversationId, text)
                            }
                            inputText = ""
                            loadMessages()
                        } catch (t: Throwable) {
                            error = "Send failed: ${t.message}"
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = isContactActive && !busy && inputText.isNotBlank(),
            ) {
                Text(if (busy) "…" else "Send")
            }
        }
    }
}

@Composable
fun AddContactScreen(nav: Navigator, graph: AppGraph? = null, modifier: Modifier = Modifier) {
    if (graph == null || graph.session == null) {
        ScreenScaffold("Add Contact", "Session is not active.", nav, modifier = modifier)
        return
    }

    val session = graph.session!!
    var targetAccountId by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showScanner by remember { mutableStateOf(false) }
    var showCopyNotice by remember { mutableStateOf(false) }
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val ownAccount = remember {
        session.store.database.accountQueries.select().executeAsOneOrNull()
    }
    val ownIdText = ownAccount?.accountId ?: "aegis:unregistered"
    val ownQrText = if (ownAccount != null) "aegis:id:${ownAccount.accountId}" else ownIdText

    if (showScanner) {
        com.aegis.app.ui.components.QrScannerDialog(
            onScanResult = { scannedValue ->
                val parsed = if (scannedValue.startsWith("aegis:id:")) {
                    scannedValue.removePrefix("aegis:id:")
                } else {
                    scannedValue
                }
                targetAccountId = parsed
                showScanner = false
            },
            onDismiss = { showScanner = false }
        )
    }

    ScreenScaffold(
        headline = "Add Contact",
        body = "Exchange Account IDs or scan QR codes to start an end-to-end encrypted chat.",
        nav = nav,
        modifier = modifier,
    ) {
        // Own Account QR & ID Section Card
        Card(
            modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Column(
                modifier = Modifier.padding(20.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Your Account ID QR Code", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))

                val qrBitmap = com.aegis.app.ui.components.rememberQrCodePainter(ownQrText)
                if (qrBitmap != null) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.padding(4.dp),
                    ) {
                        androidx.compose.foundation.Image(
                            bitmap = qrBitmap,
                            contentDescription = "Your Account QR Code",
                            modifier = Modifier.width(180.dp).height(180.dp).padding(8.dp)
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }

                // Account ID with Copy Icon Button
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        ownIdText,
                        style = AegisFingerprintStyle,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(ownIdText))
                            showCopyNotice = true
                        },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = AegisIcons.Copy,
                            contentDescription = "Copy Account ID",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                if (showCopyNotice) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Copied Account ID to clipboard!",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }

        OutlinedButton(
            onClick = { showScanner = true },
            shape = RoundedCornerShape(100.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Icon(
                imageVector = AegisIcons.Camera,
                contentDescription = "Scan QR Code",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text("Scan Contact QR Code", style = MaterialTheme.typography.labelLarge)
        }

        Spacer(Modifier.height(20.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text("Enter Contact Details", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = targetAccountId,
                    onValueChange = { targetAccountId = it },
                    label = { Text("Contact Account ID (e.g. aegis:...)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Display Name (optional)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = {
                        val rawInput = targetAccountId.trim()
                        if (rawInput.isBlank()) {
                            error = "Account ID cannot be blank."
                            return@Button
                        }
                        val accId = when {
                            rawInput.startsWith("aegis:") -> rawInput
                            rawInput.startsWith(":") -> "aegis" + rawInput
                            rawInput.filter { it.isDigit() }.length in 10..12 -> rawInput
                            else -> "aegis:$rawInput"
                        }
                        busy = true
                        error = null
                        scope.launch {
                            val outcome = withContext(Dispatchers.Default) {
                                session.addOrUpdateContact(graph.relayClient, accId, displayName)
                            }
                            busy = false
                            when (outcome) {
                                is AddContactOutcome.Ready -> {
                                    nav.push(Screen.Chat(conversationId = outcome.conversationId, displayName = outcome.displayName))
                                }
                                is AddContactOutcome.Error -> {
                                    error = outcome.message
                                }
                            }
                        }
                    },
                    enabled = !busy,
                    shape = RoundedCornerShape(100.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Text(
                        if (busy) "Fetching PreKeys & Handshaking…" else "Add Contact",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
fun GroupsScreen(nav: Navigator? = null, modifier: Modifier = Modifier) {
    ScreenScaffold(
        headline = "Groups",
        body = "Group messaging is not yet available.",
        nav = nav,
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
    val shieldModeManager = graph?.shieldModeManager
    val torStatus by (shieldModeManager?.torStatus ?: remember { kotlinx.coroutines.flow.MutableStateFlow(com.aegis.app.net.TorStatus.CONNECTED) }).collectAsState()
    var shieldModeEnabled by remember { mutableStateOf(shieldModeManager?.globalShieldMode ?: true) }
    var showWipeDialog by remember { mutableStateOf(false) }
    var countdownSeconds by remember { androidx.compose.runtime.mutableIntStateOf(10) }
    val scope = rememberCoroutineScope()

    val activeGreen = androidx.compose.ui.graphics.Color(0xFF10B981)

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
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            icon = {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.size(52.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Icon(
                            imageVector = AegisIcons.Warning,
                            contentDescription = "Warning",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            },
            title = {
                Text(
                    text = "Emergency Vault Wipe",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "This action will permanently destroy all hardware-backed Keystore keys and erase all local database files. This operation is strictly irreversible.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Automatic wipe in ${countdownSeconds}s",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        onClick = {
                            scope.launch(Dispatchers.Default) {
                                graph.triggerEmergencyWipe()
                                nav.resetTo(Screen.Onboarding)
                            }
                        },
                        shape = RoundedCornerShape(100.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Text("EXECUTE WIPE NOW", style = MaterialTheme.typography.labelLarge)
                    }

                    OutlinedButton(
                        onClick = {
                            showWipeDialog = false
                            countdownSeconds = 10
                        },
                        shape = RoundedCornerShape(100.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Text("Cancel", style = MaterialTheme.typography.labelLarge)
                    }
                }
            },
            dismissButton = null,
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 20.dp),
    ) {
        if (nav?.canGoBack == true) {
            IconButton(
                onClick = nav::pop,
                modifier = Modifier
                    .size(40.dp)
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        shape = CircleShape,
                    ),
            ) {
                Icon(
                    imageVector = AegisIcons.ChevronLeft,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.height(24.dp))
        }

        Text(
            text = "Settings",
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Configure Shield Mode anonymity, Tor onion routing circuits, and emergency duress controls.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))

        // Shield Mode & Routing Card
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                        Text(
                            text = "Shield Mode",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Default-on Tor Onion Routing for all registration, key exchange, and message traffic.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = shieldModeEnabled,
                        onCheckedChange = {
                            shieldModeEnabled = it
                            shieldModeManager?.globalShieldMode = it
                        },
                    )
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                )

                // Tor Circuit Status
                Text(
                    text = "Tor Circuit Status",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(8.dp))
                val port = shieldModeManager?.socksPort() ?: 9050
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f, fill = false),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = if (shieldModeEnabled && torStatus == com.aegis.app.net.TorStatus.CONNECTED) {
                                    activeGreen
                                } else {
                                    MaterialTheme.colorScheme.outline
                                },
                                modifier = Modifier.size(8.dp),
                            ) {}
                            Text(
                                text = if (shieldModeEnabled && torStatus == com.aegis.app.net.TorStatus.CONNECTED) {
                                    "Active ($torStatus)"
                                } else {
                                    "Standby ($torStatus)"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (shieldModeEnabled && torStatus == com.aegis.app.net.TorStatus.CONNECTED) {
                                    activeGreen
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }

                        Text(
                            text = "SOCKS5 127.0.0.1:$port",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                )

                // Push Notification Silencing
                Text(
                    text = "Push Notification Silencing",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Zero-Content Silent Pings enabled. Push notifications carry no text, sender ID, or timestamps to prevent metadata leaks.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        // Account Sign Out Button
        Button(
            onClick = {
                graph?.signOut()
                nav?.resetTo(Screen.Login)
            },
            shape = RoundedCornerShape(100.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Text("Sign Out", style = MaterialTheme.typography.labelLarge)
        }

        Spacer(Modifier.height(16.dp))

        // Emergency Kill Switch Card
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(20.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = AegisIcons.Warning,
                        contentDescription = "Warning",
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Emergency Kill Switch",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Immediately destroy hardware Keystore aliases and purge all database files off this device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = {
                        countdownSeconds = 10
                        showWipeDialog = true
                    },
                    shape = RoundedCornerShape(100.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Text(
                        text = "Trigger Emergency Wipe",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}
