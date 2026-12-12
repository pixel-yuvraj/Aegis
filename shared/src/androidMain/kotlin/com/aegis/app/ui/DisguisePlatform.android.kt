package com.aegis.app.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

private const val PREF_NAME = "aegis_disguise_prefs"
private const val KEY_ALIAS = "active_alias"
private const val KEY_NAME = "active_name"

private fun getSavedAlias(context: Context): String {
    val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    return prefs.getString(KEY_ALIAS, "default") ?: "default"
}

private fun getSavedName(context: Context): String {
    val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    return prefs.getString(KEY_NAME, "Default Aegis") ?: "Default Aegis"
}

@Composable
actual fun rememberInstalledDeviceApps(shouldLoad: Boolean): List<DisguiseAppInfo> = emptyList()

@Composable
actual fun rememberLauncherDisguiseState(): Triple<String, String, Boolean> {
    val context = LocalContext.current
    val alias = remember(context) { getSavedAlias(context) }
    val name = remember(context) { getSavedName(context) }
    val isDisguised = alias != "default"
    return Triple(alias, name, isDisguised)
}

@Composable
actual fun rememberApplyDisguise(): (aliasName: String, displayName: String) -> Unit {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        { aliasName: String, displayName: String ->
            val pm = context.packageManager
            val packageName = context.packageName

            val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .putString(KEY_ALIAS, aliasName)
                .putString(KEY_NAME, displayName)
                .apply()

            val allComponents = listOf(
                "$packageName.MainActivity",
                "$packageName.AliasBlinkit",
                "$packageName.AliasYoutube",
                "$packageName.AliasAmazon",
                "$packageName.AliasMyntra",
                "$packageName.AliasAjio",
                "$packageName.AliasPhonepe",
                "$packageName.AliasCanva",
                "$packageName.AliasReddit",
                "$packageName.AliasLinkedin",
                "$packageName.AliasDigilocker",
                "$packageName.AliasBrave",
                "$packageName.AliasFlipkart",
                "$packageName.AliasGoogleone",
                "$packageName.AliasGoogletv",
                "$packageName.AliasMeet",
                "$packageName.AliasPinterest",
                "$packageName.AliasBookmyshow"
            )

            val targetComponent = when {
                aliasName == "default" || aliasName == "MainActivity" || aliasName.endsWith(".MainActivity") -> "$packageName.MainActivity"
                aliasName.startsWith(packageName) -> aliasName
                else -> "$packageName.$aliasName"
            }

            val targetCn = ComponentName(packageName, targetComponent)
            runCatching {
                pm.setComponentEnabledSetting(
                    targetCn,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
            }

            for (comp in allComponents) {
                if (comp != targetComponent) {
                    val cn = ComponentName(packageName, comp)
                    runCatching {
                        pm.setComponentEnabledSetting(
                            cn,
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            PackageManager.DONT_KILL_APP
                        )
                    }
                }
            }

            runCatching {
                context.sendBroadcast(Intent("com.miui.home.action.REFRESH_LAUNCHER").setPackage("com.miui.home"))
                context.sendBroadcast(Intent("com.sec.android.app.launcher.action.UNREAD_CHANGED"))
                context.sendBroadcast(Intent("com.oppo.launcher.action.REFRESH"))
            }
        }
    }
}
