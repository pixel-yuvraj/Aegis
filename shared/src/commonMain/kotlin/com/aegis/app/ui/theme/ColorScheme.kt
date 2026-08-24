package com.aegis.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.aegis.app.ui.theme.AegisPalette as P

internal val AegisLightColors = lightColorScheme(
    primary = P.Burgundy600,
    onPrimary = P.Parchment50,
    primaryContainer = P.Rose100,
    onPrimaryContainer = P.Oxblood900,
    secondary = P.Leather600,
    onSecondary = P.Parchment50,
    secondaryContainer = P.Bone200,
    onSecondaryContainer = P.Ink700,
    tertiary = P.Gilt600,
    onTertiary = P.Parchment50,
    background = P.Parchment100,
    onBackground = P.Ink700,
    surface = P.Parchment50,
    onSurface = P.Ink700,
    surfaceVariant = P.Bone200,
    onSurfaceVariant = P.Ink500,
    outline = P.Stone400,
    outlineVariant = P.Bone300,
    error = P.Danger600,
    onError = P.Parchment50,
    errorContainer = P.Danger200,
    onErrorContainer = P.Danger900,
    inverseSurface = P.Ink800,
    inverseOnSurface = P.Bone100,
)

internal val AegisDarkColors = darkColorScheme(
    primary = P.Rose200,
    onPrimary = P.Oxblood800,
    primaryContainer = P.Burgundy700,
    onPrimaryContainer = P.Rose50,
    secondary = P.ParchmentGold,
    onSecondary = P.Leather800,
    secondaryContainer = P.Leather800,
    onSecondaryContainer = P.Bone200,
    tertiary = P.Gilt300,
    onTertiary = P.Leather800,
    background = P.Ink900,
    onBackground = P.Bone100,
    surface = P.Ink800,
    onSurface = P.Bone100,
    surfaceVariant = P.Ink500,
    onSurfaceVariant = P.Bone150,
    outline = P.Stone300,
    outlineVariant = P.Ink500,
    error = P.Danger200,
    onError = P.Danger900,
    errorContainer = P.Danger600,
    onErrorContainer = P.Danger200,
    inverseSurface = P.Bone100,
    inverseOnSurface = P.Ink800,
)

/**
 * Colours Material3 has no slot for.
 *
 * [danger] is not the same thing as `colorScheme.error`. Material's error role is used for
 * recoverable problems — a bad password, a failed send. [danger] is reserved for
 * irreversible destructive action: the kill switch, Sever, account deletion. Keeping them
 * separate means a wrong-password message can never accidentally wear the same colour as
 * a wipe confirmation.
 */
@Immutable
data class AegisExtendedColors(
    val danger: Color,
    val onDanger: Color,
    val dangerContainer: Color,
    val onDangerContainer: Color,
    /** The wax-seal accent: the logo dot, and the decorative per-account "Seal" code. */
    val seal: Color,
    val sealHighlight: Color,
)

internal val LightExtendedColors = AegisExtendedColors(
    danger = P.Danger600,
    onDanger = P.Parchment50,
    dangerContainer = P.Danger200,
    onDangerContainer = P.Danger900,
    seal = P.WaxSeal,
    sealHighlight = P.WaxSealBright,
)

internal val DarkExtendedColors = AegisExtendedColors(
    danger = P.Danger500,
    onDanger = P.Parchment50,
    dangerContainer = P.Danger900,
    onDangerContainer = P.Danger200,
    seal = P.WaxSeal,
    sealHighlight = P.WaxSealBright,
)

internal val LocalAegisColors = staticCompositionLocalOf { LightExtendedColors }
