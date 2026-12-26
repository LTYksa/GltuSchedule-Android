// GLTU 课表 App —— 主题（Material 3 动态取色 + 深色模式）
package com.ltyksa.gltuschedule.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.CompositionLocalProvider
import ui.feice.mochi.effect.glow.mochiPressIndication
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.animateMochiColorScheme
import ui.feice.mochi.theme.mochiGlassMaterials

private val DarkColorScheme = darkColorScheme(
    primary = Blue80,
    secondary = BlueGrey80,
    tertiary = Amber80,
)

private val LightColorScheme = lightColorScheme(
    primary = Blue40,
    secondary = BlueGrey40,
    tertiary = Amber40,
)

/**
 * 应用主题：优先使用 Material You 动态取色（Android 12+ / API 31+），
 * 低版本回退到上方静态配色；同时跟随系统深色模式。
 */
@Composable
fun GltuScheduleTheme(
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

    val target = remember(colorScheme, darkTheme) {
        if (darkTheme) ui.feice.mochi.theme.darkColorScheme(colorScheme.primary)
        else ui.feice.mochi.theme.lightColorScheme(colorScheme.primary)
    }
    val palette = animateMochiColorScheme(target)
    val accelerated = LocalView.current.isHardwareAccelerated
    val materials = remember(accelerated) {
        if (accelerated && Build.VERSION.SDK_INT >= 29) mochiGlassMaterials() else MochiMaterials()
    }
    MochiTheme(colors = palette, materials = materials) {
        val styles = MochiTheme.textStyles
        MaterialTheme(
            colorScheme = colorScheme.copy(
                primary = palette.primary, onPrimary = palette.onPrimary,
                primaryContainer = palette.primaryContainer, onPrimaryContainer = palette.onPrimaryContainer,
                surface = palette.surface, background = palette.surfaceContainerLow,
                onSurface = palette.onSurface, onBackground = palette.onSurface,
                surfaceVariant = palette.surfaceContainerHigh,
                surfaceContainerHighest = palette.surfaceContainerLowest,
            ),
            shapes = Shapes(
                extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(14.dp),
                medium = RoundedCornerShape(20.dp), large = RoundedCornerShape(26.dp),
                extraLarge = RoundedCornerShape(32.dp),
            ),
            typography = remember(styles) { styles.appTypography() },
            content = {
                CompositionLocalProvider(LocalIndication provides mochiPressIndication(), content = content)
            },
        )
    }
}
