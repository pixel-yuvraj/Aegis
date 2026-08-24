package com.aegis.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Aegis palette: burgundy/oxblood against warm bone and parchment.
 *
 * Deliberately warm throughout — no neutral greys. Even the dark theme's "black" carries
 * a brown cast, so the parchment identity survives in the low-light conditions this app
 * is most often used in.
 */
internal object AegisPalette {

    // Burgundy / oxblood — the brand spine.
    val Oxblood900 = Color(0xFF3D0710)
    val Oxblood800 = Color(0xFF5C1220)
    val Burgundy700 = Color(0xFF6B1626)
    val Burgundy600 = Color(0xFF7B1428)
    val Burgundy400 = Color(0xFFA8324A)
    val Rose200 = Color(0xFFE7B0AC)
    val Rose100 = Color(0xFFF0DAD8)
    val Rose50 = Color(0xFFFFDAD9)

    // Wax seal — the glossy dot in the logo. Warmer and brighter than the brand burgundy
    // so the seal reads as applied wax rather than as flat brand fill.
    val WaxSeal = Color(0xFF9E2233)
    val WaxSealBright = Color(0xFFC1394A)

    // Bone / parchment.
    val Parchment50 = Color(0xFFFBF6EC)
    val Parchment100 = Color(0xFFF6F0E2)
    val Bone200 = Color(0xFFE6DBC7)
    val Bone300 = Color(0xFFD8CAB2)

    // Aged leather and gilt — secondary/tertiary, and the rank-badge family.
    val Leather600 = Color(0xFF8A6A4F)
    val Leather800 = Color(0xFF52412D)
    val ParchmentGold = Color(0xFFD6BFA3)
    val Gilt600 = Color(0xFFA67C2E)
    val Gilt300 = Color(0xFFDCC08A)

    // Ink.
    val Ink900 = Color(0xFF16110F)
    val Ink800 = Color(0xFF1D1715)
    val Ink700 = Color(0xFF211A16)
    val Ink500 = Color(0xFF4E443A)
    val Stone400 = Color(0xFF857A6B)
    val Stone300 = Color(0xFF9B8F7F)
    val Bone100 = Color(0xFFEDE2D5)
    val Bone150 = Color(0xFFD2C5B4)

    // Danger. Distinct in *hue* from the burgundy brand on purpose: in an app whose
    // primary colour is already blood-red, a red error state reads as ordinary brand
    // chrome. Destructive and duress surfaces need to be unmistakable, so they run
    // burnt-orange instead. See AegisExtendedColors.danger.
    val Danger600 = Color(0xFFA3320B)
    val Danger500 = Color(0xFFC2410C)
    val Danger200 = Color(0xFFFFB59A)
    val Danger900 = Color(0xFF4A1400)
}
