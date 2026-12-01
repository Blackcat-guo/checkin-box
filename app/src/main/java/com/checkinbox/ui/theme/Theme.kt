package com.checkinbox.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** iOS 风格配色。所有界面只从这里取色，避免散落硬编码。 */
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

/** iOS 动画常量。所有界面动效统一从此处取值。 */
object IosMotion {
    /** 轻微按压缩放比例（按下时缩到 96%）。 */
    val PressedScale = 0.96f
    /** 按下时透明度。 */
    val PressedAlpha = 0.8f
}

/** 当前主题下的语义色，界面里用 IosPalette.xxx 而不是写死 Color。 */
data class IosPalette(
    val background: Color,
    val card: Color,
    val separator: Color,
    val text: Color,
    val secondary: Color,
    val shadow: Color,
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
            shadow = Color(0x1A000000),
            isDark = true
        )
    } else {
        IosPalette(
            background = IosColors.LightBackground,
            card = IosColors.LightCard,
            separator = IosColors.LightSeparator,
            text = IosColors.LightText,
            secondary = IosColors.LightSecondary,
            shadow = Color(0x0D000000),
            isDark = false
        )
    }
}

/** 应用顶层主题包装。不再嵌 MaterialTheme，各屏通过 [iosPalette] 取语义色。 */
@Composable
fun CheckinBoxTheme(content: @Composable () -> Unit) {
    val palette = iosPalette()
    content()
}

