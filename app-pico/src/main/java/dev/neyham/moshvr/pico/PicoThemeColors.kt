package dev.neyham.moshvr.pico

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect

object PicoColors {
    val Background = Color(0xFF0B0F0C)
    val Surface = Color(0xFF111712)
    val SurfaceBright = Color(0xFF1A231C)
    val Green = Color(0xFF00FF66)
    val GreenDim = Color(0xFF00B34A)
    val TextPrimary = Color(0xFFD9FFE8)
    val TextSecondary = Color(0xFF7BA98C)
    val Error = Color(0xFFFF5555)
    val OverlayScrim = Color(0xCC060907)
}

internal fun Modifier.picoUnfocusable(): Modifier = focusProperties { canFocus = false }

@Composable
internal fun PicoChromeText(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = modifier
            .picoUnfocusable()
            .clip(shape)
            .spatialHoverEffect()
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = color,
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            maxLines = 1,
        )
    }
}

@Composable
internal fun PicoChip(
    label: String,
    selected: Boolean,
    danger: Boolean = false,
    showCheck: Boolean = true,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    val accent = if (danger) PicoColors.Error else PicoColors.Green
    val bg = when {
        selected -> PicoColors.SurfaceBright
        else -> Color(0xFF0D1410)
    }
    Box(
        modifier = Modifier
            .picoUnfocusable()
            .clip(shape)
            .background(bg)
            .border(1.dp, if (selected) accent else PicoColors.SurfaceBright, shape)
            .spatialHoverEffect()
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = (if (selected && showCheck) "✓ " else "") + label,
            color = if (selected) accent else PicoColors.TextSecondary,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            maxLines = 1,
        )
    }
}
