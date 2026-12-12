package com.aegis.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap

data class DisguiseAppInfo(
    val packageName: String,
    val appName: String,
    val iconBitmap: ImageBitmap? = null,
)

@Composable
expect fun rememberInstalledDeviceApps(shouldLoad: Boolean): List<DisguiseAppInfo>

@Composable
expect fun rememberLauncherDisguiseState(): Triple<String, String, Boolean>

@Composable
expect fun rememberApplyDisguise(): (aliasName: String, displayName: String) -> Unit
