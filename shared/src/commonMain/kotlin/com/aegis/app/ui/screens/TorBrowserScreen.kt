package com.aegis.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aegis.app.di.AppGraph
import com.aegis.app.ui.components.AegisIcons
import com.aegis.app.ui.components.TorBrowserState
import com.aegis.app.ui.navigation.Navigator

@Composable
expect fun TorBrowserPlatformView(
    url: String,
    torSocksPort: Int,
    modifier: Modifier = Modifier,
)

/**
 * Inbuilt Tor Web Browser screen with strict Tor SOCKS5 proxying, privacy hardening,
 * immediate header rendering, address bar navigation, JS toggling, bookmarks, and background minimization.
 */
@Composable
fun TorBrowserScreen(
    nav: Navigator,
    graph: AppGraph?,
    initialUrl: String = "https://check.torproject.org",
    modifier: Modifier = Modifier,
) {
    val torPort = remember(graph) { graph?.torProvider?.socksProxyPort() ?: 9050 }
    var inputAddress by remember(TorBrowserState.currentUrl) { mutableStateOf(TorBrowserState.currentUrl) }

    val torStateFlow = remember(graph) { graph?.torProvider?.state }
    val torProgressFlow = remember(graph) { graph?.torProvider?.bootstrapProgress }
    val torState by torStateFlow?.collectAsState(com.aegis.app.net.TorStatus.DISCONNECTED) ?: remember { mutableStateOf(com.aegis.app.net.TorStatus.DISCONNECTED) }
    val torProgress by torProgressFlow?.collectAsState(0) ?: remember { mutableStateOf(0) }

    val isTorConnected = torState == com.aegis.app.net.TorStatus.CONNECTED && torProgress >= 100
    val badgeColor = when {
        isTorConnected -> Color(0xFF7D4698)
        torState == com.aegis.app.net.TorStatus.DISCONNECTED || torState == com.aegis.app.net.TorStatus.FAILED -> Color(0xFFB71C1C)
        else -> Color(0xFF0D47A1)
    }
    val badgeText = when {
        isTorConnected -> "TOR ONION ROUTED"
        torState == com.aegis.app.net.TorStatus.DISCONNECTED || torState == com.aegis.app.net.TorStatus.FAILED -> "TOR OFFLINE"
        else -> "TOR CONNECTING ($torProgress%)"
    }

    com.aegis.app.ui.navigation.AegisBackHandler(enabled = true) {
        if (TorBrowserState.canGoBack) {
            TorBrowserState.goBackAction?.invoke()
        } else {
            TorBrowserState.minimize()
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header Bar & Address Navigation (Renders Immediately)
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    // Top Row: Tor Status Badge, JS Toggle, & Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Tor Status Badge
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .background(badgeColor.copy(alpha = 0.15f), CircleShape)
                                    .border(1.dp, badgeColor.copy(alpha = 0.4f), CircleShape)
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(badgeColor, CircleShape)
                                )
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = badgeColor
                                )
                            }

                            // JS Toggle Button
                            val isJsOn = TorBrowserState.isJsEnabled
                            val jsBgColor = if (isJsOn) Color(0xFF2E7D32) else Color(0xFFC62828)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .background(jsBgColor.copy(alpha = 0.15f), CircleShape)
                                    .border(1.dp, jsBgColor.copy(alpha = 0.5f), CircleShape)
                                    .clickable { TorBrowserState.toggleJs() }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (isJsOn) "JS ON" else "JS OFF",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = jsBgColor
                                )
                            }
                        }

                        // Minimize & Close Buttons
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { TorBrowserState.minimize() },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = AegisIcons.Minimize,
                                    contentDescription = "Minimize Browser",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            IconButton(
                                onClick = { TorBrowserState.close() },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = AegisIcons.Close,
                                    contentDescription = "Close Browser",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Address Bar Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Address Field Box
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(20.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = AegisIcons.Lock,
                                contentDescription = "Security Status",
                                tint = if (TorBrowserState.currentUrl.contains(".onion")) Color(0xFF7D4698) else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))

                            BasicTextField(
                                value = inputAddress,
                                onValueChange = { inputAddress = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = {
                                    val target = formatUrl(inputAddress)
                                    TorBrowserState.loadUrl(target)
                                }),
                                modifier = Modifier.weight(1f)
                            )

                            // Bookmark Toggle Icon
                            val isBookmarked = TorBrowserState.isBookmarked()
                            Icon(
                                imageVector = if (isBookmarked) AegisIcons.StarFilled else AegisIcons.StarOutline,
                                contentDescription = if (isBookmarked) "Remove Bookmark" else "Add Bookmark",
                                tint = if (isBookmarked) Color(0xFFFFB300) else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(18.dp)
                                    .clickable { TorBrowserState.toggleBookmark() }
                            )

                            Spacer(Modifier.width(8.dp))

                            if (TorBrowserState.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                Icon(
                                    imageVector = AegisIcons.Refresh,
                                    contentDescription = "Reload Page",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable {
                                            TorBrowserState.loadUrl(TorBrowserState.currentUrl)
                                        }
                                )
                            }
                        }
                    }

                    // Bookmarks Quick-Picker Bar
                    if (TorBrowserState.bookmarks.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TorBrowserState.bookmarks.forEach { bookmarkUrl ->
                                val displayName = when {
                                    bookmarkUrl.contains("check.torproject.org") -> "Tor Check"
                                    bookmarkUrl.contains("duckduckgo") -> "DuckDuckGo"
                                    bookmarkUrl.contains("ahmia") -> "Ahmia Search"
                                    else -> bookmarkUrl.removePrefix("https://").removePrefix("http://").take(18)
                                }
                                val isActive = TorBrowserState.isBookmarked(bookmarkUrl) && TorBrowserState.currentUrl.contains(bookmarkUrl.take(15))

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier
                                        .background(
                                            color = if (isActive) Color(0xFF7D4698).copy(alpha = 0.2f) else MaterialTheme.colorScheme.surface,
                                            shape = CircleShape
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (isActive) Color(0xFF7D4698) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                            shape = CircleShape
                                        )
                                        .clickable { TorBrowserState.loadUrl(bookmarkUrl) }
                                        .padding(horizontal = 10.dp, vertical = 3.dp)
                                ) {
                                    Icon(
                                        imageVector = AegisIcons.StarFilled,
                                        contentDescription = null,
                                        tint = Color(0xFFFFB300),
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = displayName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isActive) Color(0xFF7D4698) else MaterialTheme.colorScheme.onSurface,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Web Content View
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                TorBrowserPlatformView(
                    url = TorBrowserState.currentUrl,
                    torSocksPort = torPort,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

private fun formatUrl(input: String): String {
    val trimmed = input.trim()
    return when {
        trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
        trimmed.endsWith(".onion") -> "http://$trimmed"
        trimmed.contains(".") -> "https://$trimmed"
        else -> "https://duckduckgo.com/?q=${trimmed.replace(" ", "+")}"
    }
}
