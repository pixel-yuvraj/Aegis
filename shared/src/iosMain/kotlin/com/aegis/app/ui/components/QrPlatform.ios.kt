package com.aegis.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap

actual fun rememberQrCodePainter(text: String): ImageBitmap? = null

@Composable
actual fun QrScannerDialog(onScanResult: (String) -> Unit, onDismiss: () -> Unit) {
    // iOS placeholder scanner
}
