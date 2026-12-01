package com.checkinbox.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.checkinbox.data.CheckinStatus
import com.checkinbox.ui.theme.IosColors
import com.checkinbox.ui.theme.IosMotion
import com.checkinbox.ui.theme.iosPalette

/** iOS 分组卡片：圆角 12、卡片底色、下方阴影、内部行之间画 0.5dp 分隔线。 */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val palette = iosPalette()
    Box(
        modifier = modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .drawBehind {
                drawRoundRect(
                    color = palette.shadow,
                    topLeft = Offset(0f, 4.dp.toPx()),
                    size = size,
                    cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx())
                )
            }
    ) {
        Column(
            modifier = Modifier
                .background(palette.card, RoundedCornerShape(12.dp))
                .clipToBounds()
        ) {
            content()
        }
    }
}

/** iOS 分隔线：0.5dp，左侧留 16dp 边距。 */
@Composable
fun IosDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp)
            .height(0.5.dp)
            .background(iosPalette().separator)
    )
}

/** iOS 列表行：带按压缩放反馈（0.96×），支持点击与前导/后置内容。 */
@Composable
fun IosRow(
    title: String,
    subtitle: String? = null,
    trailing: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    leading: @Composable (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = iosPalette()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale = if (isPressed) IosMotion.PressedScale else 1f
    val pressAlpha = if (isPressed) IosMotion.PressedAlpha else 1f
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .scale(pressScale)
            .alpha(pressAlpha),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(text = title, fontSize = 17.sp, color = palette.text)
            if (subtitle != null) {
                Text(text = subtitle, fontSize = 13.sp, color = palette.secondary, maxLines = 2)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

/** iOS 开关：自绘圆轨道 + 滑块，点击切换，150ms 位移动画，不依赖 material3。 */
@Composable
fun IosSwitch(
    checked: Boolean,
    modifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = tween(durationMillis = 150),
        label = "ios-switch"
    )
    Box(
        modifier = modifier
            .size(51.dp, 31.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = { onCheckedChange(!checked) }
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val trackColor = if (checked) IosColors.Green else Color(0xFFE5E5EA)
            drawRoundRect(
                color = trackColor,
                size = size,
                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
            )
            val thumbSize = 27.dp.toPx()
            val padding = 2.dp.toPx()
            val travel = size.width - thumbSize - padding * 2f
            val x = padding + travel * progress
            drawCircle(
                color = Color.White,
                center = Offset(x + thumbSize / 2f, size.height / 2f),
                radius = thumbSize / 2f
            )
        }
    }
}

/** 居中确认对话框：卡片式圆角面板 + 取消/确认两个文字按钮（全 App 共用）。 */
@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val palette = iosPalette()
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(palette.card, RoundedCornerShape(16.dp))
                .padding(20.dp)
        ) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = palette.text)
            Spacer(Modifier.height(8.dp))
            Text(message, fontSize = 14.sp, color = palette.secondary)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IosTextButton(text = "取消", onClick = onDismiss)
                IosTextButton(text = confirmText, onClick = onConfirm)
            }
        }
    }
}

/** iOS 图标：矢量图标，可选着色、大小。 */
@Composable
fun IosIcon(
    imageVector: ImageVector,
    tint: Color = IosColors.Gray,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier
) {
    Image(
        painter = rememberVectorPainter(image = imageVector),
        contentDescription = null,
        modifier = modifier.size(size),
        colorFilter = ColorFilter.tint(tint)
    )
}

/** iOS 文字按钮：无背景、蓝色文字、带按压反馈。 */
@Composable
fun IosTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressAlpha = if (isPressed && enabled) IosMotion.PressedAlpha else 1f
    Box(
        modifier = modifier
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .alpha(pressAlpha)
    ) {
        Text(
            text = text,
            color = if (enabled) IosColors.Blue else IosColors.Gray,
            fontSize = 16.sp
        )
    }
}

/** iOS 输入框：浅灰底、圆角、可带小标签。 */
@Composable
fun IosTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLine: Boolean = true
) {
    val palette = iosPalette()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                if (enabled) Color(0xFFF5F5F7) else Color(0xFFE9E9EC),
                RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        if (label != null) {
            Text(text = label, fontSize = 12.sp, color = palette.secondary)
            Spacer(Modifier.height(2.dp))
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            singleLine = singleLine,
            textStyle = TextStyle(
                fontSize = 16.sp,
                color = if (enabled) palette.text else palette.secondary
            )
        )
    }
}

/** 状态胶囊（成功/已签到/需登录/失败/结果未知/已跳过/未运行）。 */
@Composable
fun StatusPill(status: String?, modifier: Modifier = Modifier) {
    val (label, color) = when (status) {
        CheckinStatus.SUCCESS -> "成功" to IosColors.Green
        CheckinStatus.ALREADY -> "今日已签" to IosColors.Blue
        CheckinStatus.NEED_LOGIN -> "需登录" to IosColors.Orange
        CheckinStatus.FAILED -> "失败" to IosColors.Red
        CheckinStatus.UNKNOWN -> "结果未知" to IosColors.Orange
        CheckinStatus.SKIPPED -> "已跳过" to IosColors.Gray
        else -> "未运行" to IosColors.Gray
    }
    Text(
        text = label,
        modifier = modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = color,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium
    )
}

/** 空状态。 */
@Composable
fun EmptyState(title: String, hint: String, modifier: Modifier = Modifier) {
    val palette = iosPalette()
    Column(
        modifier = modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier
                .size(56.dp)
                .background(palette.separator.copy(alpha = 0.3f), CircleShape)
        )
        Spacer(Modifier.height(14.dp))
        Text(text = title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = palette.text)
        Spacer(Modifier.height(6.dp))
        Text(text = hint, fontSize = 13.sp, color = palette.secondary)
    }
}

/** 主按钮（实心蓝色，带按压反馈）。 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale = if (isPressed && enabled) IosMotion.PressedScale else 1f
    val pressAlpha = if (isPressed && enabled) IosMotion.PressedAlpha else 1f
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(
                if (enabled) IosColors.Blue else IosColors.Blue.copy(alpha = 0.35f),
                RoundedCornerShape(12.dp)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .scale(pressScale)
            .alpha(pressAlpha),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** 次要按钮（浅底蓝字，带按压反馈）。 */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val palette = iosPalette()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale = if (isPressed) IosMotion.PressedScale else 1f
    val pressAlpha = if (isPressed) IosMotion.PressedAlpha else 1f
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(palette.separator.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .scale(pressScale)
            .alpha(pressAlpha),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, color = IosColors.Blue, fontSize = 16.sp)
    }
}

/** 大标题（iOS navigation bar 大字标题）。 */
@Composable
fun LargeTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp),
        fontSize = 34.sp,
        fontWeight = FontWeight.Bold,
        color = iosPalette().text
    )
}

/** 分区小标题（次要灰色小字）。 */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp),
        fontSize = 13.sp,
        color = iosPalette().secondary
    )
}
