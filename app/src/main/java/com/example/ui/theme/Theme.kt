package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.musicspeed.domain.model.AccentColorOption
import com.example.musicspeed.domain.model.AppThemeMode
import com.example.musicspeed.domain.model.FontSizeScale

@Immutable
data class StudioThemeExtras(
    val barBg: Color = StudioDarkBar,
    val drawerBg: Color = StudioDarkDrawer,
    val iconTileBg: Color = StudioDarkIconTile,
    val trackBg: Color = StudioDarkSurfaceVariant,
    val accentHover: Color = Color(0xFFD4FF1AL),
    val accentTint: Color = Color(0x24C6F600L),
    val uiAnimationsEnabled: Boolean = true,
    val sliderBarThicknessDp: Float = 5f,
    val fontSizeScale: Float = 1.0f
)

val LocalStudioThemeExtras = staticCompositionLocalOf { StudioThemeExtras() }

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp)
)

@Composable
fun MusicSpeedTheme(
    themeMode: AppThemeMode = AppThemeMode.BLACK,
    accentColor: AccentColorOption = AccentColorOption.VOLT_LIME,
    amoledBlackMode: Boolean = false,
    fontSizeScale: FontSizeScale = FontSizeScale.MEDIUM,
    uiAnimationsEnabled: Boolean = true,
    sliderBarThicknessDp: Float = 5f,
    content: @Composable () -> Unit
) {
    val primary = Color(accentColor.accentHex)
    val accentHover = Color(accentColor.accentHoverHex)
    val onPrimary = Color(accentColor.onAccentHex)
    val accentTint = remember(primary) { primary.copy(alpha = 0.14f) }

    val colorScheme = remember(amoledBlackMode, themeMode, primary, onPrimary, accentTint) {
        when {
            amoledBlackMode -> darkColorScheme(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = accentTint,
                onPrimaryContainer = primary,
                secondary = primary,
                onSecondary = onPrimary,
                background = AmoledBlackBg,
                onBackground = StudioDarkOnBg,
                surface = AmoledBlackSurface,
                onSurface = StudioDarkOnBg,
                surfaceVariant = AmoledBlackSurfaceVariant,
                onSurfaceVariant = StudioDarkOnSurfaceVariant,
                surfaceContainerHigh = Color(0xFF101318),
                outline = AmoledBlackOutline,
                error = SemanticError,
                onError = Color.White
            )
            themeMode == AppThemeMode.DARK_BLUE -> darkColorScheme(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = accentTint,
                onPrimaryContainer = primary,
                secondary = primary,
                onSecondary = onPrimary,
                background = DarkBlueBg,
                onBackground = DarkBlueOnBg,
                surface = DarkBlueSurface,
                onSurface = DarkBlueOnBg,
                surfaceVariant = DarkBlueSurfaceVariant,
                onSurfaceVariant = DarkBlueOnSurfaceVariant,
                surfaceContainerHigh = Color(0xFF102242),
                outline = DarkBlueOutline,
                error = SemanticError,
                onError = Color.White
            )
            else -> darkColorScheme(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = accentTint,
                onPrimaryContainer = primary,
                secondary = primary,
                onSecondary = onPrimary,
                background = StudioDarkBg,
                onBackground = StudioDarkOnBg,
                surface = StudioDarkSurface,
                onSurface = StudioDarkOnBg,
                surfaceVariant = StudioDarkSurfaceVariant,
                onSurfaceVariant = StudioDarkOnSurfaceVariant,
                surfaceContainerHigh = Color(0xFF13171D),
                outline = StudioDarkOutline,
                error = SemanticError,
                onError = Color.White
            )
        }
    }

    val extras = remember(
        amoledBlackMode,
        themeMode,
        accentHover,
        accentTint,
        uiAnimationsEnabled,
        sliderBarThicknessDp,
        fontSizeScale
    ) {
        when {
            amoledBlackMode -> StudioThemeExtras(
                barBg = AmoledBlackBar,
                drawerBg = AmoledBlackDrawer,
                iconTileBg = AmoledBlackIconTile,
                trackBg = AmoledBlackSurfaceVariant,
                accentHover = accentHover,
                accentTint = accentTint,
                uiAnimationsEnabled = uiAnimationsEnabled,
                sliderBarThicknessDp = sliderBarThicknessDp,
                fontSizeScale = fontSizeScale.multiplier
            )
            themeMode == AppThemeMode.DARK_BLUE -> StudioThemeExtras(
                barBg = DarkBlueBar,
                drawerBg = DarkBlueDrawer,
                iconTileBg = DarkBlueIconTile,
                trackBg = DarkBlueSurfaceVariant,
                accentHover = accentHover,
                accentTint = accentTint,
                uiAnimationsEnabled = uiAnimationsEnabled,
                sliderBarThicknessDp = sliderBarThicknessDp,
                fontSizeScale = fontSizeScale.multiplier
            )
            else -> StudioThemeExtras(
                barBg = StudioDarkBar,
                drawerBg = StudioDarkDrawer,
                iconTileBg = StudioDarkIconTile,
                trackBg = StudioDarkSurfaceVariant,
                accentHover = accentHover,
                accentTint = accentTint,
                uiAnimationsEnabled = uiAnimationsEnabled,
                sliderBarThicknessDp = sliderBarThicknessDp,
                fontSizeScale = fontSizeScale.multiplier
            )
        }
    }

    val typography = remember(fontSizeScale) {
        buildStudioTypography(fontSizeScale.multiplier)
    }

    CompositionLocalProvider(LocalStudioThemeExtras provides extras) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = AppShapes,
            content = content
        )
    }
}
