package com.rheo.ultracast.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.Color

/** The UltraCast colours ("obsidian cyan"). Dark has a neon glow on whatever is active; light uses a soft shadow. */
class UC(
    val dark: Boolean,
    val bg: Color,
    val surface: Color,
    val raised: Color,
    val border: Color,
    val accent: Color,
    val onAccent: Color,
    val text: Color,
    val muted: Color,
    val warn: Color,
    val bad: Color
)

val DarkUC = UC(
    dark = true,
    bg = Color(0xFF0B0F1A), surface = Color(0xFF141B2D), raised = Color(0xFF1B2440), border = Color(0xFF26314F),
    accent = Color(0xFF22D3EE), onAccent = Color(0xFF031318), text = Color(0xFFE8ECF4), muted = Color(0xFF8F9BB3),
    warn = Color(0xFFFBBF24), bad = Color(0xFFF87171)
)

val LightUC = UC(
    dark = false,
    bg = Color(0xFFF3F6FB), surface = Color(0xFFFFFFFF), raised = Color(0xFFE8EEF7), border = Color(0xFFD5DCE8),
    accent = Color(0xFF0E7490), onAccent = Color(0xFFFFFFFF), text = Color(0xFF0B1220), muted = Color(0xFF5B6477),
    warn = Color(0xFFB45309), bad = Color(0xFFB91C1C)
)

val LocalUC = staticCompositionLocalOf { DarkUC }

/** theme: "dark", "light" or "system". */
@Composable
fun UltraTheme(theme: String, content: @Composable () -> Unit) {
    val dark = when (theme) {
        "light" -> false
        "system" -> isSystemInDarkTheme()
        else -> true
    }
    val uc = if (dark) DarkUC else LightUC
    val scheme = if (dark) {
        darkColorScheme(primary = uc.accent, onPrimary = uc.onAccent, background = uc.bg, onBackground = uc.text, surface = uc.surface, onSurface = uc.text)
    } else {
        lightColorScheme(primary = uc.accent, onPrimary = uc.onAccent, background = uc.bg, onBackground = uc.text, surface = uc.surface, onSurface = uc.text)
    }
    val base = androidx.compose.material3.Typography()
    val type = androidx.compose.material3.Typography(
        displayLarge = base.displayLarge.copy(fontFamily = Jost), displayMedium = base.displayMedium.copy(fontFamily = Jost), displaySmall = base.displaySmall.copy(fontFamily = Jost),
        headlineLarge = base.headlineLarge.copy(fontFamily = Jost), headlineMedium = base.headlineMedium.copy(fontFamily = Jost), headlineSmall = base.headlineSmall.copy(fontFamily = Jost),
        titleLarge = base.titleLarge.copy(fontFamily = Jost), titleMedium = base.titleMedium.copy(fontFamily = Jost), titleSmall = base.titleSmall.copy(fontFamily = Jost),
        bodyLarge = base.bodyLarge.copy(fontFamily = Jost), bodyMedium = base.bodyMedium.copy(fontFamily = Jost), bodySmall = base.bodySmall.copy(fontFamily = Jost),
        labelLarge = base.labelLarge.copy(fontFamily = Jost), labelMedium = base.labelMedium.copy(fontFamily = Jost), labelSmall = base.labelSmall.copy(fontFamily = Jost)
    )
    MaterialTheme(colorScheme = scheme, typography = type) {
        CompositionLocalProvider(LocalUC provides uc) {
            Surface(modifier = Modifier.fillMaxSize(), color = uc.bg, contentColor = uc.text) {
                content()
            }
        }
    }
}
