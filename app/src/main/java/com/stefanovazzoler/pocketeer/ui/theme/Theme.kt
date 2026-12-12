package com.stefanovazzoler.pocketeer.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

@Immutable
data class ThermalColors(
    val coolAccent: Color,
    val coolContainer: Color,
    val onCoolContainer: Color,
    val warmAccent: Color,
    val warmContainer: Color,
    val onWarmContainer: Color,
)

private val LightThermalColors = ThermalColors(
    coolAccent = CoolLightAccent,
    coolContainer = CoolLightContainer,
    onCoolContainer = CoolLightOnContainer,
    warmAccent = WarmLightAccent,
    warmContainer = WarmLightContainer,
    onWarmContainer = WarmLightOnContainer,
)

private val DarkThermalColors = ThermalColors(
    coolAccent = CoolDarkAccent,
    coolContainer = CoolDarkContainer,
    onCoolContainer = CoolDarkOnContainer,
    warmAccent = WarmDarkAccent,
    warmContainer = WarmDarkContainer,
    onWarmContainer = WarmDarkOnContainer,
)

val LocalThermalColors = staticCompositionLocalOf { LightThermalColors }

private val DarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = DarkTertiary,
    onTertiary = DarkOnTertiary,
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
)

private val LightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightSecondary,
    onSecondary = LightOnSecondary,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    tertiary = LightTertiary,
    onTertiary = LightOnTertiary,
    tertiaryContainer = LightTertiaryContainer,
    onTertiaryContainer = LightOnTertiaryContainer,
)

@Composable
fun PocketeerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val thermalColors = if (darkTheme) DarkThermalColors else LightThermalColors

    CompositionLocalProvider(LocalThermalColors provides thermalColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content,
        )
    }
}
