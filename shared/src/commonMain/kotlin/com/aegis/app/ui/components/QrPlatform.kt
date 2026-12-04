package com.aegis.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap

expect fun rememberQrCodePainter(text: String): ImageBitmap?

@Composable
expect fun QrScannerDialog(onScanResult: (String) -> Unit, onDismiss: () -> Unit)
