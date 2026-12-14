package com.aegis.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aegis.app.net.TorProvider
import com.aegis.app.net.TorStatus

/**
 * A persistent top level status indicator bar showing real-time Tor bootstrapping progress (0 - 100%).
 * Turns bright green when Tor reaches 100% Active.
 */
@Composable
fun TorStatusBar(
    torProvider: TorProvider?,
    isSessionActive: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (torProvider == null) return

    val status by torProvider.state.collectAsState()
    val progress by torProvider.bootstrapProgress.collectAsState()

    val isConnected = status == TorStatus.CONNECTED && progress >= 100
    val isDisconnected = status == TorStatus.DISCONNECTED || (status == TorStatus.FAILED && progress == 0)
    val isBootstrapping = !isConnected && !isDisconnected

    val targetBgColor = when {
        isConnected -> Color(0xFF1B5E20) // Dark Green
        isDisconnected -> Color(0xFFB71C1C) // Dark Red
        else -> Color(0xFF0D47A1) // Dark Blue / Tor Navy
    }

    val backgroundColor by animateColorAsState(targetValue = targetBgColor, label = "TorBgColor")
    val contentColor = Color.White

    Surface(
        color = backgroundColor,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(
                                color = if (isConnected) Color(0xFF00E676) else if (isDisconnected) Color(0xFFFF5252) else Color(0xFFFFD600),
                                shape = CircleShape
                            )
                    )
                    Text(
                        text = when {
                            isConnected -> "Tor Active"
                            isDisconnected -> "Tor Offline"
                            else -> "Tor Bootstrapping"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = contentColor,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isConnected) "100%" else "$progress%",
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor,
                        fontWeight = FontWeight.Bold
                    )

                    if (isSessionActive) {
                        val isBrowserOpen = TorBrowserState.isOpen
                        val isBrowserMinimized = TorBrowserState.isMinimized

                        val labelText = when {
                            isBrowserOpen && isBrowserMinimized -> "🌐 Tor Browser ▲ (Minimized)"
                            isBrowserOpen -> "🌐 Tor Browser ▼"
                            else -> "🌐 Tor Browser"
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .background(
                                    color = if (isBrowserMinimized) Color(0xFFFFD600).copy(alpha = 0.35f) else Color.White.copy(alpha = 0.2f),
                                    shape = CircleShape
                                )
                                .clickable {
                                    if (isBrowserOpen) {
                                        if (isBrowserMinimized) {
                                            TorBrowserState.expand()
                                        } else {
                                            TorBrowserState.minimize()
                                        }
                                    } else {
                                        TorBrowserState.open("https://check.torproject.org")
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = labelText,
                                style = MaterialTheme.typography.labelSmall,
                                color = contentColor,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            if (isBootstrapping) {
                LinearProgressIndicator(
                    progress = { (progress.coerceIn(0, 100)) / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    color = Color(0xFF00E676),
                    trackColor = Color.White.copy(alpha = 0.2f),
                )
            }
        }
    }
}
