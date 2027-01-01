package com.sunnyssh.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunnyssh.app.ui.theme.SunnyColors
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun SunnyCard(
    modifier: Modifier = Modifier,
    color: Color = SunnyColors.Surface,
    borderColor: Color = SunnyColors.Border,
    padding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = color,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(padding), content = content)
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = SunnyColors.Muted,
            letterSpacing = 1.4.sp,
            fontWeight = FontWeight.Bold
        )
        if (trailing != null) trailing()
    }
}

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier, background: Color = color.copy(alpha = 0.14f)) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = background,
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f))
    ) {
        Text(
            text = text,
            color = color,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier, size: Dp = 8.dp) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
fun MonoText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = SunnyColors.Text,
    size: Int = 12,
    weight: FontWeight = FontWeight.Medium,
    maxLines: Int = Int.MAX_VALUE
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontFamily = FontFamily.Monospace,
        fontSize = size.sp,
        fontWeight = weight,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
fun KeyValueRow(label: String, value: String, valueColor: Color = SunnyColors.Text, mono: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = SunnyColors.Muted, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = valueColor,
            fontWeight = FontWeight.SemiBold,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.SansSerif,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun Banner(
    text: String,
    color: Color,
    background: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    title: String? = null
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = background,
        border = BorderStroke(1.dp, color.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp).padding(top = 1.dp))
                Spacer(Modifier.width(10.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                if (title != null) {
                    Text(title, style = MaterialTheme.typography.titleSmall, color = color, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(2.dp))
                }
                Text(text, style = MaterialTheme.typography.bodySmall, color = color)
            }
        }
    }
}

@Composable
fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = SunnyColors.Amber,
    contentColor: Color = Color(0xFF2A1A00),
    outlined: Boolean = false,
    leading: ImageVector? = null
) {
    if (outlined) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier,
            shape = RoundedCornerShape(12.dp),
            color = Color.Transparent,
            border = BorderStroke(1.dp, if (enabled) color.copy(alpha = 0.65f) else SunnyColors.Border)
        ) {
            ButtonContent(text, if (enabled) color else SunnyColors.Muted, leading)
        }
    } else {
        Surface(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier,
            shape = RoundedCornerShape(12.dp),
            color = if (enabled) color else SunnyColors.SurfaceHighest,
            border = BorderStroke(1.dp, if (enabled) color.copy(alpha = 0.5f) else SunnyColors.Border)
        ) {
            ButtonContent(text, if (enabled) contentColor else SunnyColors.Muted, leading)
        }
    }
}

@Composable
private fun ButtonContent(text: String, color: Color, leading: ImageVector?) {
    Row(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (leading != null) {
            Icon(leading, contentDescription = null, tint = color, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(text, color = color, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
fun SunnyLogo(modifier: Modifier = Modifier, size: Dp = 34.dp) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val center = Offset(w / 2f, h * 0.42f)
        val r = w * 0.19f
        drawCircle(color = SunnyColors.Amber, radius = r, center = center)
        val rayInner = w * 0.30f
        val rayOuter = w * 0.42f
        for (i in 0 until 8) {
            val angle = Math.toRadians((i * 45).toDouble())
            val dx = cos(angle).toFloat()
            val dy = sin(angle).toFloat()
            drawLine(
                color = SunnyColors.Amber,
                start = Offset(center.x + dx * rayInner, center.y + dy * rayInner),
                end = Offset(center.x + dx * rayOuter, center.y + dy * rayOuter),
                strokeWidth = w * 0.07f,
                cap = StrokeCap.Round
            )
        }
        val stroke = w * 0.075f
        drawLine(
            color = SunnyColors.Cyan,
            start = Offset(w * 0.30f, h * 0.72f),
            end = Offset(w * 0.43f, h * 0.80f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = SunnyColors.Cyan,
            start = Offset(w * 0.43f, h * 0.80f),
            end = Offset(w * 0.30f, h * 0.88f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = SunnyColors.Cyan,
            start = Offset(w * 0.52f, h * 0.88f),
            end = Offset(w * 0.72f, h * 0.88f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun OutlineBox(modifier: Modifier = Modifier, color: Color = SunnyColors.Border, content: @Composable () -> Unit) {
    Surface(modifier = modifier, shape = RoundedCornerShape(12.dp), color = SunnyColors.BgElevated, border = BorderStroke(1.dp, color)) {
        Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) { content() }
    }
}
