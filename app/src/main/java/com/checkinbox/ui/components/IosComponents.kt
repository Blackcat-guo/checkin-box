package com.checkinbox.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.checkinbox.data.CheckinStatus
import com.checkinbox.ui.theme.IosColors
import com.checkinbox.ui.theme.iosPalette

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

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp),
        fontSize = 13.sp,
        color = iosPalette().secondary
    )
}

/** iOS 分组卡片：圆角 12、卡片底色、内部行之间画 0.5dp 分隔线。 */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val palette = iosPalette()
    Column(
        modifier = modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .background(palette.card, RoundedCornerShape(12.dp))
    ) {
        content()
    }
}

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

@Composable
fun IosRow(
    title: String,
    subtitle: String? = null,
    trailing: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    leading: @Composable (() -> Unit)? = null
) {
    val palette = iosPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp, color = palette.text)
            if (subtitle != null) {
                Text(subtitle, fontSize = 13.sp, color = palette.secondary, maxLines = 2)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

@Composable
fun IosSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = IosColors.Green,
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = Color(0xFFE5E5EA)
        )
    )
}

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
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = palette.text)
        Spacer(Modifier.height(6.dp))
        Text(hint, fontSize = 13.sp, color = palette.secondary)
    }
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(
                if (enabled) IosColors.Blue else IosColors.Blue.copy(alpha = 0.35f),
                RoundedCornerShape(12.dp)
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val palette = iosPalette()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(palette.separator.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = IosColors.Blue, fontSize = 16.sp)
    }
}
