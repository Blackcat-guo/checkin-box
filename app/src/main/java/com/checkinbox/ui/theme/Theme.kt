package com.checkinbox.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** iOS 风配色。所有界面只从这里取色，避免散落硬编码。 */
object IosColors {
    val Blue = Color(0xFF007AFF)
    val Green = Color(0xFF34C759)
    val Orange = Color(0xFFFF9500)
    val Red = Color(0xFFFF3B30)
    val Gray = Color(0xFF8E8E93)

    val LightBackground = Color(0xFFF2F2F7)
    val LightCard = Color(0xFFFFFFFF)
    val LightSeparator = Color(0x4DC6C6C8)
    val LightText = Color(0xFF000000)
    val LightSecondary = Color(0xFF6C6C70)

    val DarkBackground = Color(0xFF000000)
    val DarkCard = Color(0xFF1C1C1E)
    val DarkSeparator = Color(0x4D38383A)
    val DarkText = Color(0xFFFFFFFF)
    val DarkSecondary = Color(0xFF98989F)
}

private val LightScheme = lightColorScheme(
    primary = IosColors.Blue,
    onPrimary = Color.White,
    secondary = IosColors.Green,
    background = IosColors.LightBackground,
    onBackground = IosColors.LightText,
    surface = IosColors.LightCard,
    onSurface = IosColors.LightText,
    error = IosColors.Red
)

private val DarkScheme = darkColorScheme(
    primary = IosColors.Blue,
    onPrimary = Color.White,
    secondary = IosColors.Green,
    background = IosColors.DarkBackground,
    onBackground = IosColors.DarkText,
    surface = IosColors.DarkCard,
    onSurface = IosColors.DarkText,
    error = IosColors.Red
)

private val IosTypography = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    labelSmall = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal)
)

/** 当前主题下的语义色，界面里用 IosPalette.xxx 而不是写死 Color。 */
data class IosPalette(
    val background: Color,
    val card: Color,
    val separator: Color,
    val text: Color,
    val secondary: Color,
    val isDark: Boolean
)

@Composable
fun iosPalette(): IosPalette {
    val dark = isSystemInDarkTheme()
    return if (dark) {
        IosPalette(
            background = IosColors.DarkBackground,
            card = IosColors.DarkCard,
            separator = IosColors.DarkSeparator,
            text = IosColors.DarkText,
            secondary = IosColors.DarkSecondary,
            isDark = true
        )
    } else {
        IosPalette(
            background = IosColors.LightBackground,
            card = IosColors.LightCard,
            separator = IosColors.LightSeparator,
            text = IosColors.LightText,
            secondary = IosColors.LightSecondary,
            isDark = false
        )
    }
}

@Composable
fun CheckinBoxTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkScheme else LightScheme,
        typography = IosTypography,
        content = content
    )
}
