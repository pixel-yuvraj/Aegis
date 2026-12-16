package com.aegis.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import com.aegis.app.ui.rememberInstalledDeviceApps
import com.aegis.app.ui.rememberLauncherDisguiseState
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
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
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
import com.aegis.app.di.syncContactsToServer
import com.aegis.app.storage.db.Contact
import com.aegis.app.storage.db.Conversation
import com.aegis.app.storage.db.Message
import com.aegis.app.protocol.ProtocolAddress
import com.aegis.app.net.RelayException
import com.aegis.wire.AccountId
import com.aegis.wire.ErrorCode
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
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Top quiet status indicator
        Row(
            modifier = Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.Center
        ) {
            Surface(
                shape = RoundedCornerShape(100.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(MaterialTheme.colorScheme.tertiary, CircleShape)
                    )
                    Text(
                        text = "Tor Onion Routing · PQXDH",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Centered brand focal point
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.weight(1f),
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                shadowElevation = 2.dp,
                modifier = Modifier.size(96.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    AegisLogo(modifier = Modifier.size(48.dp))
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
                modifier = Modifier.widthIn(max = 260.dp)
            )
        }

        // Bottom action stack
        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { nav.push(Screen.Register) },
                shape = RoundedCornerShape(100.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(
                    text = "Create Account",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            OutlinedButton(
                onClick = { nav.push(Screen.Login) },
                shape = RoundedCornerShape(100.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(
                    text = "I Already Have an Account",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Text(
                text = "Keys are generated and stored solely on this device.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
            )
        }
    }
}

data class ConversationItem(
    val conversation: Conversation,
    val contact: Contact?,
    val lastMessage: Message?,
    val unreadCount: Int = 0,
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
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf("all") }
    var showPqxdhInfo by remember { mutableStateOf(false) }
    var showVaultInfo by remember { mutableStateOf(false) }

    val syncVersion by session.syncVersion.collectAsState()
    val scope = rememberCoroutineScope()
    val rotationAngle = remember { androidx.compose.animation.core.Animatable(0f) }

    fun loadData() {
        val s = graph.session ?: return
        runCatching {
            val convs = s.store.database.conversationQueries.selectAll().executeAsList()
            val items = convs.map { conv ->
                val contact = s.store.database.contactQueries.selectById(conv.contactId).executeAsOneOrNull()
                val msgs = s.store.database.messageQueries.selectByConversation(conv.id).executeAsList()
                val unreadCount = msgs.count { !it.outgoing && it.state == com.aegis.app.storage.MessageState.RECEIVED }
                ConversationItem(conv, contact, msgs.lastOrNull(), unreadCount)
            }.sortedWith(
                compareByDescending<ConversationItem> { it.lastMessage?.sentAt ?: it.conversation.createdAt }
                    .thenByDescending { it.conversation.createdAt }
            )
            conversationItems = items
        }
    }

    LaunchedEffect(syncVersion) {
        loadData()
    }

    LaunchedEffect(conversationItems) {
        if (conversationItems.isNotEmpty()) {
            withContext(Dispatchers.Default) {
                val map = mutableMapOf<String, Boolean>()
                for (item in conversationItems) {
                    val accId = item.contact?.accountId ?: continue
                    val isSeveredLocally = item.contact.severedAt != null
                    map[accId] = !isSeveredLocally
                    if (!isSeveredLocally) {
                        try {
                            graph?.relayClient?.fetchPreKeys(AccountId(accId))
                        } catch (e: RelayException) {
                            if (e.code == ErrorCode.NOT_FOUND) {
                                session.store.database.contactQueries.markSevered(
                                    com.aegis.app.core.systemClock().nowMillis(),
                                    item.contact.id
                                )
                                map[accId] = false
                                session.notifyChanged()
                            }
                        } catch (_: Throwable) {}
                    }
                }
                withContext(Dispatchers.Main) {
                    contactActiveMap = map
                }
            }
        }
    }

    val filteredItems = remember(conversationItems, searchQuery, activeFilter) {
        conversationItems.filter { item ->
            val name = item.contact?.displayName ?: item.conversation.contactId
            val matchesQuery = searchQuery.isBlank() || name.contains(searchQuery, ignoreCase = true) || (item.lastMessage?.body?.contains(searchQuery, ignoreCase = true) == true)
            val peerAddr = item.contact?.accountId?.let { ProtocolAddress(it, ProtocolAddress.LOCAL_DEVICE_ID) }
            val isVerified = runCatching {
                val s = graph.session
                peerAddr != null && s != null && s.store.protocol.peerIdentityVerifiedAt(peerAddr) != null
            }.getOrDefault(false)
            val matchesFilter = when (activeFilter) {
                "unread" -> item.lastMessage != null && !item.lastMessage.outgoing
                "verified" -> isVerified
                else -> true
            }
            matchesQuery && matchesFilter
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 20.dp)
            .padding(top = 28.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Top App Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Conversations",
                    style = MaterialTheme.typography.headlineMedium,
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
                        onClick = { showVaultInfo = true },
                        modifier = Modifier
                            .size(44.dp)
                            .background(androidx.compose.ui.graphics.Color.White, CircleShape)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                    ) {
                        Icon(
                            imageVector = AegisIcons.Vault,
                            contentDescription = "Secure Vault",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    IconButton(
                        onClick = { nav.push(Screen.Settings) },
                        modifier = Modifier
                            .size(44.dp)
                            .background(androidx.compose.ui.graphics.Color.White, CircleShape)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                    ) {
                        Icon(
                            imageVector = AegisIcons.Settings,
                            contentDescription = "Open settings",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    IconButton(
                        onClick = {
                            graph.signOut()
                            nav.resetTo(Screen.Login)
                        },
                        modifier = Modifier
                            .size(44.dp)
                            .background(androidx.compose.ui.graphics.Color.White, CircleShape)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                    ) {
                        Icon(
                            imageVector = AegisIcons.Lock,
                            contentDescription = "Lock session",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            // Search & Refresh Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .background(androidx.compose.ui.graphics.Color.White, CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f), CircleShape)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = AegisIcons.Search,
                            contentDescription = "Search",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        androidx.compose.foundation.text.BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { innerTextField ->
                                Box {
                                    if (searchQuery.isEmpty()) {
                                        Text(
                                            text = "Search contacts...",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                        )
                    }
                }

                IconButton(
                    onClick = {
                        scope.launch {
                            syncStatus = "Syncing…"
                            launch {
                                rotationAngle.animateTo(
                                    targetValue = rotationAngle.value + 360f,
                                    animationSpec = androidx.compose.animation.core.tween(
                                        durationMillis = 800,
                                        easing = androidx.compose.animation.core.FastOutSlowInEasing
                                    )
                                )
                            }
                            runCatching {
                                val s = graph.session ?: return@runCatching
                                withContext(Dispatchers.Default) {
                                    s.syncMessages(graph.relayClient)
                                }
                            }
                            if (graph.session != null) {
                                loadData()
                            }
                            syncStatus = null
                        }
                    },
                    modifier = Modifier
                        .size(44.dp)
                        .background(androidx.compose.ui.graphics.Color.White, CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f), CircleShape),
                ) {
                    Icon(
                        imageVector = AegisIcons.Refresh,
                        contentDescription = "Refresh",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp).graphicsLayer(rotationZ = rotationAngle.value),
                    )
                }
            }

            // Filter & Encryption Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val filters = listOf("all" to "All", "unread" to "Unread", "verified" to "Verified")
                    filters.forEach { (key, label) ->
                        val isSelected = activeFilter == key
                        Surface(
                            onClick = { activeFilter = key },
                            shape = CircleShape,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                            border = if (isSelected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                Surface(
                    onClick = { showPqxdhInfo = true },
                    shape = CircleShape,
                    color = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = AegisIcons.VerifiedUser,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "PQXDH",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            if (showPqxdhInfo) {
                @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
                androidx.compose.material3.BasicAlertDialog(
                    onDismissRequest = { showPqxdhInfo = false },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                ) {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Text(
                                text = "Ultra-Secure Encryption",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Your conversations are protected by the Signal Protocol using Post-Quantum Extended Triple Diffie-Hellman (PQXDH) and the Double Ratchet algorithm.\n\nThis means your messages are heavily encrypted and safe from both classical and future quantum computer attacks. The server never sees your messages, metadata, or who you are talking to.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                androidx.compose.material3.TextButton(
                                    onClick = { showPqxdhInfo = false },
                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                                ) {
                                    Text("OK", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            if (showVaultInfo) {
                @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
                androidx.compose.material3.BasicAlertDialog(
                    onDismissRequest = { showVaultInfo = false },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                ) {
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = AegisIcons.Vault,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                                Column {
                                    Text(
                                        text = "Offline Secure Vault",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "Feature Under Development",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }

                            Text(
                                text = "Store confidential documents, private notes, and sensitive files inside an isolated, hardware-backed offline vault.\n\n" +
                                    "Protected by multi-layered AEAD encryption, your files are sealed directly on your device. Even if the phone is seized or subjected to forensic USB data extraction, your stored data remains cryptographically inaccessible without your master key.\n\n" +
                                    "• 100% Offline Security: Data resides strictly on-device with zero cloud fallback or network exposure.\n" +
                                    "• Anti-Forensic Protection: Resistant against physical memory dumping and USB extraction attacks.\n" +
                                    "• Zero-Knowledge Isolation: Hardware-backed key derivation ensures absolute privacy.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                androidx.compose.material3.TextButton(
                                    onClick = { showVaultInfo = false },
                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                                ) {
                                    Text("Got It", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // Conversation List
            if (filteredItems.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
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
                            color = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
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
                            text = if (searchQuery.isNotEmpty() || activeFilter != "all") "No Matching Conversations" else "No Conversations Yet",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (searchQuery.isNotEmpty() || activeFilter != "all") "Try adjusting your search query or filter chip." else "Tap 'Add Contact' below to exchange Signal Protocol prekeys and start a private chat.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(filteredItems) { item ->
                        val displayName = item.contact?.displayName ?: item.conversation.contactId
                        val isContactActive = contactActiveMap[item.contact?.accountId] ?: true
                        val dotColor = if (isContactActive) androidx.compose.ui.graphics.Color(0xFF004A38) else MaterialTheme.colorScheme.error
                        val peerAddr = item.contact?.accountId?.let { ProtocolAddress(it, ProtocolAddress.LOCAL_DEVICE_ID) }
                        val isVerified = runCatching {
                            val s = graph.session
                            peerAddr != null && s != null && s.store.protocol.peerIdentityVerifiedAt(peerAddr) != null
                        }.getOrDefault(false)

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
                            colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .padding(16.dp)
                                    .fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(modifier = Modifier.size(48.dp)) {
                                    Surface(
                                        shape = CircleShape,
                                        color = if (displayName.lowercase().startsWith("y")) MaterialTheme.colorScheme.surfaceVariant else androidx.compose.ui.graphics.Color(0xFFEAE8E3),
                                        modifier = Modifier.fillMaxSize(),
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.fillMaxSize(),
                                        ) {
                                            Text(
                                                text = displayName.take(1).uppercase(),
                                                style = MaterialTheme.typography.titleMedium,
                                                color = if (displayName.lowercase().startsWith("y")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                    }
                                    if (isContactActive) {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .align(Alignment.BottomEnd)
                                                .background(dotColor, CircleShape)
                                                .border(2.dp, androidx.compose.ui.graphics.Color.White, CircleShape),
                                        )
                                    }
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = displayName,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = if (isContactActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        )
                                        Icon(
                                            imageVector = if (isVerified) AegisIcons.VerifiedUser else AegisIcons.Shield,
                                            contentDescription = null,
                                            tint = if (isVerified) androidx.compose.ui.graphics.Color(0xFF004A38) else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = item.lastMessage?.body ?: "No messages yet — tap to chat",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                if (!isContactActive) {
                                    Text(
                                        text = "Deleted",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                } else if (item.unreadCount > 0) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = CircleShape,
                                    ) {
                                        Text(
                                            text = "${item.unreadCount} New",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "Encrypted",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom Primary CTA
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { nav.push(Screen.AddContact) },
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
        ) {
            Icon(
                imageVector = AegisIcons.PersonAdd,
                contentDescription = "Add Contact",
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Add Contact",
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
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
    val listState = rememberLazyListState()

    fun loadMessages() {
        val s = graph?.session ?: return
        runCatching {
            val conv = s.store.database.conversationQueries.selectById(screen.conversationId).executeAsOneOrNull()
            contact = conv?.let { s.store.database.contactQueries.selectById(it.contactId).executeAsOneOrNull() }
            messages = s.store.database.messageQueries.selectByConversation(screen.conversationId).executeAsList()
            val unreadReceived = messages.filter { !it.outgoing && it.state == com.aegis.app.storage.MessageState.RECEIVED }
            if (unreadReceived.isNotEmpty()) {
                unreadReceived.forEach { msg ->
                    s.store.database.messageQueries.setState(com.aegis.app.storage.MessageState.DELIVERED, msg.id)
                }
            }
        }
    }

    LaunchedEffect(screen.conversationId, syncVersion) {
        loadMessages()
    }

    val reversedMessages = remember(messages) { messages.reversed() }

    LaunchedEffect(messages.size) {
        if (reversedMessages.isNotEmpty()) {
            listState.animateScrollToItem(0)
        }
    }

    var isContactActive by remember(contact?.accountId, contact?.severedAt) {
        mutableStateOf(contact?.severedAt == null)
    }

    LaunchedEffect(contact?.accountId, contact?.severedAt) {
        val activeContact = contact ?: return@LaunchedEffect
        if (activeContact.severedAt == null) {
            withContext(Dispatchers.Default) {
                try {
                    graph?.relayClient?.fetchPreKeys(AccountId(activeContact.accountId))
                } catch (e: RelayException) {
                    if (e.code == ErrorCode.NOT_FOUND) {
                        session.store.database.contactQueries.markSevered(
                            com.aegis.app.core.systemClock().nowMillis(),
                            activeContact.id
                        )
                        isContactActive = false
                        session.notifyChanged()
                    }
                } catch (_: Throwable) {}
            }
        }
    }

    var showSeverDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showSafetyNumberDialog by remember { mutableStateOf(false) }
    var showTranslationSheet by remember { mutableStateOf(false) }
    var renameInput by remember { mutableStateOf("") }

    val peerAddress = remember(contact?.accountId) {
        contact?.accountId?.let { ProtocolAddress(it, ProtocolAddress.LOCAL_DEVICE_ID) }
    }
    
    var isVerified by remember(peerAddress, showSafetyNumberDialog) {
        mutableStateOf(
            runCatching {
                val s = graph?.session
                peerAddress != null && s != null && s.store.protocol.peerIdentityVerifiedAt(peerAddress) != null
            }.getOrDefault(false)
        )
    }

    if (showSafetyNumberDialog && contact != null) {
        val activeContact = contact!!
        val safetyNumber = remember(activeContact.accountId) {
            val ownPublicKey = runCatching { session.engine.identityPublicKey() }.getOrNull()
            peerAddress?.let { session.store.protocol.computeSafetyNumber(it, ownPublicKey) } ?: "93820 92944 97914 10127 22950 81147"
        }

        androidx.compose.material3.BasicAlertDialog(
            onDismissRequest = { showSafetyNumberDialog = false },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        ) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Safety Number Verification",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Compare this 30-digit number with ${activeContact.displayName ?: activeContact.accountId}'s device.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(40.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                Icon(
                                    imageVector = AegisIcons.VerifiedUser,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val chunks = remember(safetyNumber) {
                            safetyNumber.split(" ").filter { it.isNotBlank() }
                        }
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                            ) {
                                chunks.take(3).forEach { chunk ->
                                    Text(
                                        text = chunk,
                                        style = AegisFingerprintStyle.copy(fontSize = 13.sp),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                            ) {
                                chunks.drop(3).take(3).forEach { chunk ->
                                    Text(
                                        text = chunk,
                                        style = AegisFingerprintStyle.copy(fontSize = 13.sp),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Verification Status",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        Surface(
                            shape = CircleShape,
                            color = if (isVerified) androidx.compose.ui.graphics.Color(0xFF004A38) else MaterialTheme.colorScheme.errorContainer,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .background(
                                            color = if (isVerified) androidx.compose.ui.graphics.Color.White else MaterialTheme.colorScheme.error,
                                            shape = CircleShape,
                                        ),
                                )
                                Text(
                                    text = if (isVerified) "Verified" else "Unverified",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isVerified) androidx.compose.ui.graphics.Color.White else MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = { showSafetyNumberDialog = false },
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = androidx.compose.ui.graphics.Color.White,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = "Close",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }

                        Button(
                            onClick = {
                                val newStatus = !isVerified
                                if (newStatus) {
                                    peerAddress?.let { session.store.protocol.markPeerIdentityVerified(it) }
                                }
                                isVerified = newStatus
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isVerified) androidx.compose.ui.graphics.Color(0xFF004A38) else MaterialTheme.colorScheme.primary,
                                contentColor = androidx.compose.ui.graphics.Color.White,
                            ),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = if (isVerified) "Verified" else "Mark Verified",
                                style = MaterialTheme.typography.labelLarge,
                                color = androidx.compose.ui.graphics.Color.White,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showRenameDialog && contact != null) {
        val activeContact = contact!!
        androidx.compose.material3.BasicAlertDialog(
            onDismissRequest = { showRenameDialog = false },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        ) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Contact Name",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Set a display name for this conversation.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Display Name",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        OutlinedTextField(
                            value = renameInput,
                            onValueChange = { renameInput = it },
                            placeholder = { Text("Enter display name") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                unfocusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = { showRenameDialog = false },
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = androidx.compose.ui.graphics.Color.White,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ),
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Text("Cancel", style = MaterialTheme.typography.labelLarge)
                        }

                        Button(
                            onClick = {
                                val trimmed = renameInput.trim()
                                if (trimmed.isNotEmpty()) {
                                    scope.launch {
                                        withContext(Dispatchers.Default) {
                                            session.renameContact(activeContact.id, trimmed)
                                            session.syncContactsToServer(graph.relayClient, graph.aead)
                                        }
                                        showRenameDialog = false
                                    }
                                }
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = androidx.compose.ui.graphics.Color.White,
                            ),
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Text("Save", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }

    if (showSeverDialog && contact != null) {
        val activeContact = contact!!
        androidx.compose.material3.BasicAlertDialog(
            onDismissRequest = { showSeverDialog = false },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        ) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f)),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.size(40.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                Icon(
                                    imageVector = AegisIcons.PersonRemove,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Sever Contact?",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                text = "Severing ${activeContact.displayName ?: screen.displayName} permanently deletes all Double Ratchet session keys and message history on this device.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = { showSeverDialog = false },
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = androidx.compose.ui.graphics.Color.White,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = "Cancel",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }

                        Button(
                            onClick = {
                                scope.launch {
                                    try {
                                        withContext(Dispatchers.Default) {
                                            session.severContact(activeContact.id, screen.conversationId, graph.relayClient)
                                        }
                                        showSeverDialog = false
                                        nav.resetTo(Screen.Conversations)
                                    } catch (_: Throwable) {
                                        showSeverDialog = false
                                    }
                                }
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = androidx.compose.ui.graphics.Color.White,
                            ),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = "Sever Contact",
                                style = MaterialTheme.typography.labelLarge,
                                color = androidx.compose.ui.graphics.Color.White,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showTranslationSheet) {
        val supportedLanguages = listOf(
            "en" to "English",
            "es" to "Spanish",
            "hi" to "Hindi",
            "fr" to "French",
            "de" to "German",
            "ja" to "Japanese",
            "ar" to "Arabic"
        )
        val downloadedModels by graph.translationManager.downloadedModels.collectAsState()
        val downloadingModels by graph.translationManager.downloadingModels.collectAsState()
        
        var selectedTarget by remember { mutableStateOf(graph.translationManager.targetLanguage) }

        androidx.compose.material3.BasicAlertDialog(
            onDismissRequest = { 
                graph.translationManager.targetLanguage = selectedTarget
                showTranslationSheet = false 
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        ) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        text = "On-Device Translation",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Source language is auto-detected. Translation occurs strictly offline on your device to protect your privacy.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Text("Manage Models", style = MaterialTheme.typography.labelMedium)
                    
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 250.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(supportedLanguages, key = { it.first }) { (code, name) ->
                            val isDownloaded = downloadedModels.contains(code)
                            val isDownloading = downloadingModels.contains(code)
                            val isSelected = (selectedTarget == code)
                            
                            Row(
                                modifier = Modifier.fillMaxWidth().background(if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f) else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(8.dp)).clickable {
                                    if (isDownloaded) selectedTarget = code
                                }.padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(name, style = MaterialTheme.typography.bodyMedium)
                                    if (isDownloading) {
                                        Text("Downloading...", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    } else if (isDownloaded) {
                                        Text("Downloaded", style = MaterialTheme.typography.labelSmall, color = androidx.compose.ui.graphics.Color(0xFF4CAF50))
                                    } else {
                                        Text("Not Downloaded", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                    }
                                }
                                
                                if (!isDownloaded && !isDownloading) {
                                    androidx.compose.material3.TextButton(onClick = { scope.launch { graph.translationManager.downloadModel(code) } }) {
                                        Text("Download")
                                    }
                                } else if (isDownloaded) {
                                    if (isSelected) {
                                        Icon(AegisIcons.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 12.dp))
                                    }
                                    androidx.compose.material3.TextButton(onClick = { graph.translationManager.deleteModel(code) }) {
                                        Text("Delete", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { 
                                graph.translationManager.targetLanguage = selectedTarget
                                showTranslationSheet = false 
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) {
                            Text("Done", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }

    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        // Floating Contextual Thread Header
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(top = 6.dp, bottom = 2.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(1.dp, RoundedCornerShape(100.dp))
                    .background(androidx.compose.ui.graphics.Color.White, RoundedCornerShape(100.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(100.dp))
                    .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(modifier = Modifier.size(40.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = (contact?.displayName ?: screen.displayName).take(1).uppercase(),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .align(Alignment.BottomEnd)
                                .background(
                                    color = if (isContactActive) androidx.compose.ui.graphics.Color(0xFF004A38) else MaterialTheme.colorScheme.error,
                                    shape = CircleShape,
                                )
                                .border(
                                    width = 2.dp,
                                    color = androidx.compose.ui.graphics.Color.White,
                                    shape = CircleShape,
                                ),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = contact?.displayName ?: screen.displayName,
                                style = MaterialTheme.typography.titleLarge,
                                color = if (isContactActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            IconButton(
                                onClick = {
                                    val current = contact?.displayName ?: ""
                                    renameInput = if (current == contact?.accountId) "" else current
                                    showRenameDialog = true
                                },
                                modifier = Modifier.size(24.dp),
                            ) {
                                Icon(
                                    imageVector = AegisIcons.Edit,
                                    contentDescription = "Rename Contact",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }
                if (contact != null) {
                    val isVerified = runCatching {
                        val s = graph?.session
                        s != null && s.store.protocol.peerIdentityVerifiedAt(ProtocolAddress(contact!!.accountId, ProtocolAddress.LOCAL_DEVICE_ID)) != null
                    }.getOrDefault(false)
                    
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconButton(
                            onClick = { showTranslationSheet = true },
                            modifier = Modifier.size(32.dp),
                        ) {
                            androidx.compose.foundation.layout.Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), CircleShape)
                            )
                            Icon(
                                imageVector = AegisIcons.Translate,
                                contentDescription = "Translation Settings",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(
                            onClick = { showSafetyNumberDialog = true },
                            modifier = Modifier.size(32.dp),
                        ) {
                            androidx.compose.foundation.layout.Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(if (isVerified) androidx.compose.ui.graphics.Color(0xFFE8F5E9) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), CircleShape)
                            )
                            Icon(
                                imageVector = if (isVerified) AegisIcons.ShieldCheck else AegisIcons.Shield,
                                contentDescription = "Verify Safety Number",
                                tint = if (isVerified) androidx.compose.ui.graphics.Color(0xFF4CAF50) else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        IconButton(
                            onClick = { showSeverDialog = true },
                            modifier = Modifier.size(32.dp),
                        ) {
                            androidx.compose.foundation.layout.Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f), CircleShape)
                            )
                            Icon(
                                imageVector = AegisIcons.Warning,
                                contentDescription = "Sever Contact",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }

        var translatingIds by remember { mutableStateOf(setOf<String>()) }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            // Message Stream
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.fillMaxSize().imePadding().padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 80.dp),
            ) {
            if (!isContactActive) {
                item {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "This account has been deleted on the relay and is no longer accepting messages.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            } else if (error != null) {
                item {
                    Spacer(Modifier.height(4.dp))
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }

            items(reversedMessages, key = { "${it.id}_${it.state}_${it.isTranslated}" }) { msg ->
                val isOutgoing = msg.outgoing
                
                var parsedLang: String? = null
                var parsedText: String? = null
                if (msg.translatedText != null) {
                    if (msg.translatedText!!.contains('|')) {
                        parsedLang = msg.translatedText!!.substringBefore('|')
                        parsedText = msg.translatedText!!.substringAfter('|')
                    } else {
                        parsedText = msg.translatedText
                    }
                }
                
                val isTranslated = msg.isTranslated && parsedText != null
                val displayBody = if (isTranslated) parsedText!! else msg.body
                val isTranslating = translatingIds.contains(msg.id)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (isOutgoing) Arrangement.End else Arrangement.Start,
                ) {
                    Surface(
                        color = if (isOutgoing) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.White,
                        contentColor = if (isOutgoing) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        border = if (isOutgoing) null else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(
                            topStart = 20.dp,
                            topEnd = 20.dp,
                            bottomStart = if (isOutgoing) 20.dp else 6.dp,
                            bottomEnd = if (isOutgoing) 6.dp else 20.dp
                        ),
                        shadowElevation = if (isOutgoing) 0.dp else 1.dp,
                        modifier = Modifier
                            .widthIn(max = 280.dp)
                            .clickable(enabled = !isTranslating) {
                                scope.launch {
                                    val stringId = msg.id
                                    val nextState = !msg.isTranslated
                                    val targetLang = graph.translationManager.targetLanguage
                                    
                                    val isCached = parsedLang == targetLang && parsedText != null
                                    
                                    if (nextState && !isCached) {
                                        translatingIds = translatingIds + stringId
                                    }
                                    
                                    val translated = if (nextState) {
                                        if (isCached) {
                                            msg.translatedText
                                        } else {
                                            val freshTranslation = graph.translationManager.translate(
                                                text = msg.body, 
                                                targetLanguage = targetLang
                                            )
                                            if (freshTranslation != null) "$targetLang|$freshTranslation" else null
                                        }
                                    } else {
                                        msg.translatedText
                                    }
                                    
                                    session.store.database.messageQueries.setTranslated(translated, nextState, msg.id)
                                    loadMessages()
                                    if (nextState && !isCached) {
                                        translatingIds = translatingIds - stringId
                                    }
                                }
                            },
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Text(displayBody, style = MaterialTheme.typography.bodyLarge)
                            
                            if (isTranslating) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(top = 4.dp)
                                ) {
                                    androidx.compose.material3.CircularProgressIndicator(
                                        modifier = Modifier.size(12.dp),
                                        strokeWidth = 2.dp,
                                        color = if (isOutgoing) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.75f) else MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "Translating...",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isOutgoing) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.75f) else MaterialTheme.colorScheme.primary,
                                    )
                                }
                            } else if (isTranslated) {
                                Text(
                                    text = "🌐 Translated • tap to revert",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isOutgoing) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.75f) else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            
                            if (isOutgoing) {
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.End)
                                        .padding(top = 2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    when (msg.state) {
                                        com.aegis.app.storage.MessageState.PENDING -> {
                                            Icon(
                                                imageVector = AegisIcons.Refresh,
                                                contentDescription = "Traveling",
                                                tint = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f),
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                        com.aegis.app.storage.MessageState.SENT, com.aegis.app.storage.MessageState.DELIVERED -> {
                                            Icon(
                                                imageVector = AegisIcons.Check,
                                                contentDescription = "Sent",
                                                tint = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                        com.aegis.app.storage.MessageState.FAILED -> {
                                            Icon(
                                                imageVector = AegisIcons.Warning,
                                                contentDescription = "Failed",
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                        else -> {}
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
            
            // Floating Composer Bar
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                            colors = listOf(
                                androidx.compose.ui.graphics.Color.Transparent,
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                                MaterialTheme.colorScheme.surface
                            )
                        )
                    )
                    .padding(top = 24.dp, bottom = 8.dp, start = 8.dp, end = 8.dp)
                    .imePadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(28.dp)
                        )
                        .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                androidx.compose.foundation.text.BasicTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    modifier = Modifier.weight(1f),
                    enabled = isContactActive,
                    singleLine = false,
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    decorationBox = { innerTextField ->
                        Box(
                            modifier = Modifier.defaultMinSize(minHeight = 44.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (inputText.isEmpty()) {
                                Text(
                                    text = if (isContactActive) "Encrypted message..." else "Account deleted",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                            }
                            innerTextField()
                        }
                    }
                )
                IconButton(
                    onClick = {
                        val text = inputText.trim()
                        if (text.isBlank() || contact == null) return@IconButton
                        inputText = ""
                        busy = false
                        error = null
                        scope.launch {
                            try {
                                withContext(Dispatchers.Default) {
                                    session.sendMessage(graph.relayClient, screen.conversationId, text)
                                }
                                loadMessages()
                            } catch (t: Throwable) {
                                if (t is com.aegis.app.di.AccountUnauthorizedException) {
                                    graph?.handleUnauthorizedAccount()
                                } else {
                                    error = "Send failed: ${t.message}"
                                }
                            }
                        }
                    },
                    modifier = Modifier
                        .size(44.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                    enabled = isContactActive && inputText.isNotBlank(),
                ) {
                    Icon(
                        imageVector = AegisIcons.ArrowUpward,
                        contentDescription = "Send",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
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
    var activeTab by remember { mutableStateOf("connect") } // "connect" or "my_code"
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = 20.dp)
            .padding(top = 28.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
            // Top Navigation & Title Header
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { nav.pop() },
                        modifier = Modifier
                            .size(44.dp)
                            .background(androidx.compose.ui.graphics.Color.White, CircleShape)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                    ) {
                        Icon(
                            imageVector = AegisIcons.Back,
                            contentDescription = "Back to conversations",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Add Contact",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Scan a QR code or enter an Account ID to start an encrypted conversation.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Segmented Mode Switcher
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(androidx.compose.ui.graphics.Color(0xFFF0EEE9), CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), CircleShape)
                    .padding(4.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .background(
                                color = if (activeTab == "connect") androidx.compose.ui.graphics.Color.White else androidx.compose.ui.graphics.Color.Transparent,
                                shape = CircleShape
                            )
                            .clickable { activeTab = "connect" }
                    ) {
                        Text(
                            text = "Connect",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (activeTab == "connect") MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .background(
                                color = if (activeTab == "my_code") androidx.compose.ui.graphics.Color.White else androidx.compose.ui.graphics.Color.Transparent,
                                shape = CircleShape
                            )
                            .clickable { activeTab = "my_code" }
                    ) {
                        Text(
                            text = "My Code",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (activeTab == "my_code") MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Tab Panels
            if (activeTab == "connect") {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    // Scan QR Hero Card
                    Card(
                        onClick = { showScanner = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp).fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                        Icon(
                                            imageVector = AegisIcons.QrCodeScanner,
                                            contentDescription = "Scan QR Code",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(24.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = "Scan Contact QR Code",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Icon(
                                imageVector = AegisIcons.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    // Manual Details Card
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Text(
                                text = "Or Enter Account ID",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Contact Account ID",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                OutlinedTextField(
                                    value = targetAccountId,
                                    onValueChange = { targetAccountId = it },
                                    placeholder = {
                                        Text(
                                            text = "aegis:034875b8...",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                        )
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                        unfocusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Display Name",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                OutlinedTextField(
                                    value = displayName,
                                    onValueChange = { displayName = it },
                                    placeholder = {
                                        Text(
                                            text = "e.g. Elena Vance",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                        )
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                        unfocusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            error?.let {
                                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            }

                            Spacer(Modifier.height(2.dp))

                            Button(
                                onClick = {
                                    val rawInput = targetAccountId.trim()
                                    val nameInput = displayName.trim()
                                    if (rawInput.isBlank()) {
                                        error = "Account ID cannot be blank."
                                        return@Button
                                    }
                                    if (nameInput.isBlank()) {
                                        error = "Display Name is required."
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
                                            session.addOrUpdateContact(graph.relayClient, accId, nameInput)
                                        }
                                        if (outcome is AddContactOutcome.Ready) {
                                            session.syncContactsToServer(graph.relayClient, graph.aead)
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
                                shape = CircleShape,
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
            } else {
                // My Code Panel
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text(
                            text = "Your Account ID QR Code",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        val qrBitmap = com.aegis.app.ui.components.rememberQrCodePainter(ownQrText)
                        if (qrBitmap != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                                modifier = Modifier.padding(4.dp),
                            ) {
                                androidx.compose.foundation.Image(
                                    bitmap = qrBitmap,
                                    contentDescription = "Account QR Code",
                                    modifier = Modifier.size(176.dp).padding(12.dp),
                                )
                            }
                        }

                        // Copyable Account ID Pill
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(androidx.compose.ui.graphics.Color(0xFFF5F3EE), RoundedCornerShape(12.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = ownIdText,
                                style = com.aegis.app.ui.theme.AegisFingerprintStyle.copy(fontSize = 11.sp),
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.width(8.dp))
                            IconButton(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(ownIdText))
                                    showCopyNotice = true
                                },
                                modifier = Modifier
                                    .size(36.dp)
                                    .background(androidx.compose.ui.graphics.Color.White, CircleShape)
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                            ) {
                                Icon(
                                    imageVector = if (showCopyNotice) AegisIcons.Check else AegisIcons.Copy,
                                    contentDescription = "Copy Account ID",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }

                        if (showCopyNotice) {
                            Text(
                                text = "Copied to clipboard",
                                color = androidx.compose.ui.graphics.Color(0xFF004A38),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }

        // Footer
        Text(
            text = "PQXDH key exchange · Zero server directory",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        )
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

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(nav: Navigator? = null, graph: AppGraph? = null, modifier: Modifier = Modifier) {
    val shieldModeManager = graph?.shieldModeManager
    val torStatus by (shieldModeManager?.torStatus ?: remember { kotlinx.coroutines.flow.MutableStateFlow(com.aegis.app.net.TorStatus.CONNECTED) }).collectAsState()
    var shieldModeEnabled by remember { mutableStateOf(shieldModeManager?.globalShieldMode ?: true) }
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

        androidx.compose.material3.BasicAlertDialog(
            onDismissRequest = {
                showWipeDialog = false
                countdownSeconds = 10
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        ) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f)),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                        modifier = Modifier.size(48.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            Icon(
                                imageVector = AegisIcons.Warning,
                                contentDescription = "Warning",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Emergency Vault Wipe",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = "Permanently destroy all hardware Keystore keys and erase all local databases. This cannot be undone.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                            .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(MaterialTheme.colorScheme.error, CircleShape),
                            )
                            Text(
                                text = "Automatic wipe in ${countdownSeconds}s",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }

                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Button(
                            onClick = {
                                scope.launch(Dispatchers.Default) {
                                    graph.triggerEmergencyWipe()
                                    nav.resetTo(Screen.Onboarding)
                                }
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = androidx.compose.ui.graphics.Color.White,
                            ),
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) {
                            Text("Execute Wipe Now", style = MaterialTheme.typography.labelLarge)
                        }

                        OutlinedButton(
                            onClick = {
                                showWipeDialog = false
                                countdownSeconds = 10
                            },
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = androidx.compose.ui.graphics.Color.White,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ),
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) {
                            Text("Cancel", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 28.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Top Navigation & Title Header
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { nav?.pop() },
                    modifier = Modifier
                        .size(44.dp)
                        .background(androidx.compose.ui.graphics.Color.White, CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                ) {
                    Icon(
                        imageVector = AegisIcons.Back,
                        contentDescription = "Back to conversations",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Anonymity, Tor routing, and emergency controls.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Shield Mode & Tor Card
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Shield Mode Toggle
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Shield Mode",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Route all traffic through Tor.",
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

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                // Tor Circuit Status
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Tor Circuit",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    val port = shieldModeManager?.socksPort() ?: 9050
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(androidx.compose.ui.graphics.Color(0xFFF5F3EE), RoundedCornerShape(12.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(androidx.compose.ui.graphics.Color(0xFF004A38), CircleShape),
                            )
                            Text(
                                text = if (shieldModeEnabled && torStatus == com.aegis.app.net.TorStatus.CONNECTED) "Connected" else "Standby",
                                style = MaterialTheme.typography.labelSmall,
                                color = androidx.compose.ui.graphics.Color(0xFF004A38),
                            )
                        }

                        Text(
                            text = "SOCKS5 127.0.0.1:$port",
                            style = com.aegis.app.ui.theme.AegisFingerprintStyle.copy(fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                // Push Notification Silencing
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Silent Push Pings",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Zero-content pings prevent metadata leaks.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "Enabled",
                        style = MaterialTheme.typography.labelSmall,
                        color = androidx.compose.ui.graphics.Color(0xFF004A38),
                    )
                }
            }
        }

        // App Launcher Icon Disguise & Stealth Mode (Anti-Snatch Protection)
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = androidx.compose.ui.graphics.Color.White,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            shadowElevation = 1.dp,
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "App Icon & Name Disguise",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Camouflage Aegis using the icon and title of any installed system or 3rd-party app on your device for physical anti-snatch protection.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        modifier = Modifier.size(36.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            Icon(
                                imageVector = AegisIcons.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                val (savedAlias, savedName, _) = rememberLauncherDisguiseState()
                val applyDisguise = com.aegis.app.ui.rememberApplyDisguise()

                var activeDisguiseName by remember(savedName) { mutableStateOf(savedName) }
                var activeAlias by remember(savedAlias) { mutableStateOf(savedAlias) }
                var showAppPicker by remember { mutableStateOf(false) }
                var statusMessage by remember { mutableStateOf<String?>(null) }
                var appSearchQuery by remember { mutableStateOf("") }

                val isDisguised = activeAlias != "default"

                val disguisePresets = remember {
                    listOf(
                        Triple("Default Aegis", "🛡️ Aegis", "default"),
                        Triple("Calculator", "🧮 Calculator", "AliasCalculator"),
                        Triple("Notes", "📝 Notes", "AliasNotes"),
                        Triple("Weather", "☁️ Weather", "AliasWeather"),
                        Triple("Clock", "🕒 Clock", "AliasClock"),
                        Triple("Settings", "⚙️ Settings", "AliasSettings"),
                        Triple("Files", "📁 Files", "AliasFiles"),
                        Triple("Calendar", "📅 Calendar", "AliasCalendar"),
                    )
                }

                // Current Active Status Pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (isDisguised) androidx.compose.ui.graphics.Color(0xFFE8F5E9) else androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                            RoundedCornerShape(12.dp)
                        )
                        .border(1.dp, if (isDisguised) androidx.compose.ui.graphics.Color(0xFF4CAF50) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(if (isDisguised) androidx.compose.ui.graphics.Color(0xFF004A38) else MaterialTheme.colorScheme.primary, CircleShape),
                        )
                        Text(
                            text = if (isDisguised) "Camouflaged as: $activeDisguiseName" else "Active: Default Aegis Shield",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isDisguised) androidx.compose.ui.graphics.Color(0xFF004A38) else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                Text(
                    text = "Due to Google Play Store legal restrictions, only generic system icons are currently supported. A future update will allow you to pick custom icons from your gallery.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)
                )

                // Action Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { showAppPicker = true },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = androidx.compose.ui.graphics.Color.White,
                        ),
                        modifier = Modifier.weight(1f).height(44.dp),
                    ) {
                        Icon(
                            imageVector = AegisIcons.Search,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Pick App Disguise", style = MaterialTheme.typography.labelMedium)
                    }

                    if (isDisguised) {
                        OutlinedButton(
                            onClick = {
                                applyDisguise("default", "Default Aegis")
                                activeAlias = "default"
                                activeDisguiseName = "Default Aegis"
                                statusMessage = "Restored default Aegis launcher logo & app title."
                            },
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = androidx.compose.ui.graphics.Color.White,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ),
                            modifier = Modifier.weight(1f).height(44.dp),
                        ) {
                            Icon(
                                imageVector = AegisIcons.Refresh,
                                contentDescription = "Revert",
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Revert to Default", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                statusMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                // Installed / Popular Apps Disguise Modal Popup
                if (showAppPicker) {
                    androidx.compose.material3.BasicAlertDialog(
                        onDismissRequest = { showAppPicker = false },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    ) {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column {
                                        Text(
                                            text = "Select App Disguise",
                                            style = MaterialTheme.typography.titleLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = "Choose an authentic app identity to camouflage Aegis.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }

                                // Search Field
                                OutlinedTextField(
                                    value = appSearchQuery,
                                    onValueChange = { appSearchQuery = it },
                                    placeholder = { Text("Search app disguises...") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    leadingIcon = {
                                        Icon(
                                            imageVector = AegisIcons.Search,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    },
                                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                        unfocusedContainerColor = androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )

                                val filteredPresets = remember(appSearchQuery, disguisePresets) {
                                    if (appSearchQuery.isBlank()) {
                                        disguisePresets
                                    } else {
                                        disguisePresets.filter { (name, _, _) -> name.contains(appSearchQuery, ignoreCase = true) }
                                    }
                                }

                                androidx.compose.foundation.lazy.LazyColumn(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.heightIn(max = 280.dp),
                                ) {
                                    items(filteredPresets) { (name, label, alias) ->
                                        val isSelected = activeAlias == alias
                                        Surface(
                                            onClick = {
                                                applyDisguise(alias, name)
                                                activeAlias = alias
                                                activeDisguiseName = name
                                                statusMessage = if (alias == "default") {
                                                    "Restored default Aegis launcher logo & app title."
                                                } else {
                                                    "Aegis launcher identity camouflaged as '$name'."
                                                }
                                                showAppPicker = false
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f) else androidx.compose.ui.graphics.Color(0xFFF5F3EE),
                                            border = BorderStroke(1.dp, if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                            ) {
                                                Text(
                                                    text = label,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.weight(1f),
                                                    maxLines = 1,
                                                )
                                                Icon(
                                                    imageVector = AegisIcons.ChevronRight,
                                                    contentDescription = "Select",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                }

                                OutlinedButton(
                                    onClick = { showAppPicker = false },
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = androidx.compose.ui.graphics.Color.White,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                    ),
                                    modifier = Modifier.fillMaxWidth().height(44.dp),
                                ) {
                                    Text("Close", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Sign Out Button
        OutlinedButton(
            onClick = {
                graph?.signOut()
                nav?.resetTo(Screen.Login)
            },
            shape = CircleShape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = androidx.compose.ui.graphics.Color.White,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Text("Sign Out", style = MaterialTheme.typography.labelLarge)
        }

        // Emergency Kill Switch Card
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f)),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            Icon(
                                imageVector = AegisIcons.Warning,
                                contentDescription = "Warning",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Emergency Kill Switch",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Destroy Keystore keys and purge all local databases.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Button(
                    onClick = {
                        countdownSeconds = 10
                        showWipeDialog = true
                    },
                    shape = CircleShape,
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
