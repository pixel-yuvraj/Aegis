package com.aegis.goodrootstudio

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

object AppDisguiseManager {

    private const val PREF_NAME = "aegis_disguise_prefs"
    private const val KEY_ALIAS = "active_alias"
    private const val KEY_NAME = "active_name"

    fun getSavedAlias(context: Context): String {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_ALIAS, "default") ?: "default"
    }

    fun getSavedName(context: Context): String {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_NAME, "Default Aegis") ?: "Default Aegis"
    }

    fun applyDisguise(context: Context, aliasName: String, displayName: String) {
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

        // Broadcast launcher icon refresh signals for Xiaomi/Redmi (HyperOS/MIUI), Samsung (OneUI), Oppo/Realme (ColorOS)
        runCatching {
            context.sendBroadcast(Intent("com.miui.home.action.REFRESH_LAUNCHER").setPackage("com.miui.home"))
            context.sendBroadcast(Intent("com.sec.android.app.launcher.action.UNREAD_CHANGED"))
            context.sendBroadcast(Intent("com.oppo.launcher.action.REFRESH"))
        }
    }
}
