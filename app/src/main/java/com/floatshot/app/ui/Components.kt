package com.floatshot.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.floatshot.app.R
import com.floatshot.app.data.CaptureMode
import com.floatshot.app.data.ShotItem
import com.floatshot.app.ui.theme.FS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------------------------------
// Contenedores y textos
// ---------------------------------------------------------------------------------------

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 30.dp, bottom = 12.dp),
        color = FS.colors.textPrimary,
        fontSize = 18.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
fun FSCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = FS.colors
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.line, shape)
            .padding(18.dp),
        content = content
    )
}

// ---------------------------------------------------------------------------------------
// Barra superior y estado
// ---------------------------------------------------------------------------------------

@Composable
fun TopBar(running: Boolean, modifier: Modifier = Modifier) {
    val c = FS.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(c.accent),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_center_focus),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = stringResource(R.string.app_name),
            color = c.textPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        StatusChip(active = running)
    }
}

@Composable
fun StatusChip(active: Boolean) {
    val c = FS.colors
    val transition = rememberInfiniteTransition(label = "status")
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "statusPulse"
    )
    val dot = if (active) c.success.copy(alpha = pulse) else c.textTertiary
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(c.surface)
            .border(1.dp, c.line, CircleShape)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dot)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(if (active) R.string.status_active else R.string.status_inactive),
            color = c.textSecondary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

// ---------------------------------------------------------------------------------------
// Botón principal (hero) y botones de acción
// ---------------------------------------------------------------------------------------

@Composable
fun HeroButton(running: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = FS.colors
    val transition = rememberInfiniteTransition(label = "hero")
    val ripple by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart),
        label = "heroRipple"
    )
    val glow by animateFloatAsState(if (running) 1f else 0f, tween(500), label = "heroGlow")
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, label = "heroScale")

    Box(modifier = modifier.size(250.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = 75.dp.toPx()
            for (i in 1..3) {
                drawCircle(
                    color = c.accentA.copy(alpha = 0.16f - i * 0.04f),
                    radius = radius + i * 20.dp.toPx(),
                    style = Stroke(width = 1.dp.toPx())
                )
            }
            if (glow > 0.01f) {
                for (k in 0..1) {
                    val p = (ripple + k * 0.5f) % 1f
                    drawCircle(
                        color = c.accentB.copy(alpha = (1f - p) * 0.5f * glow),
                        radius = radius + p * 55.dp.toPx(),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(c.accentA.copy(alpha = 0.30f + 0.25f * glow), Color.Transparent),
                    center = center,
                    radius = radius * 2.1f
                ),
                radius = radius * 2.1f
            )
        }
        Box(
            modifier = Modifier
                .size(150.dp)
                .scale(scale)
                .clip(CircleShape)
                .background(c.accent)
                .border(2.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_center_focus),
                contentDescription = stringResource(R.string.bubble_cd),
                tint = Color.White,
                modifier = Modifier.size(64.dp)
            )
        }
    }
}

enum class ButtonKind { Accent, Danger, Quiet }

@Composable
fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.Accent,
) {
    val c = FS.colors
    val shape = RoundedCornerShape(18.dp)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, label = "buttonScale")

    val container = when (kind) {
        ButtonKind.Accent -> Modifier.background(c.accent, shape)
        ButtonKind.Danger -> Modifier
            .background(c.danger.copy(alpha = 0.12f), shape)
            .border(1.dp, c.danger.copy(alpha = 0.55f), shape)
        ButtonKind.Quiet -> Modifier
            .background(c.surfaceHigh, shape)
            .border(1.dp, c.line, shape)
    }
    val textColor = when (kind) {
        ButtonKind.Accent -> Color.White
        ButtonKind.Danger -> c.danger
        ButtonKind.Quiet -> c.textPrimary
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(58.dp)
            .scale(scale)
            .clip(shape)
            .then(container)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, color = textColor, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun TipRow(text: String, modifier: Modifier = Modifier) {
    val c = FS.colors
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.accentA.copy(alpha = 0.10f))
            .border(1.dp, c.accentA.copy(alpha = 0.25f), shape)
            .padding(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_info),
            contentDescription = null,
            tint = c.accentB,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(18.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(text = text, color = c.textSecondary, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

// ---------------------------------------------------------------------------------------
// Permisos
// ---------------------------------------------------------------------------------------

@Composable
fun PermissionRow(
    title: String,
    description: String,
    granted: Boolean,
    onAllow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = FS.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(if (granted) R.drawable.ic_check_circle else R.drawable.ic_circle_outline),
            contentDescription = null,
            tint = if (granted) c.success else c.textTertiary,
            modifier = Modifier.size(26.dp)
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(text = title, color = c.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(
                text = description,
                color = c.textSecondary,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Spacer(Modifier.width(8.dp))
        if (granted) {
            Text(
                text = stringResource(R.string.setup_done),
                color = c.success,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        } else {
            Text(
                text = stringResource(R.string.setup_allow),
                color = c.accentB,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onAllow)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
    }
}

// ---------------------------------------------------------------------------------------
// Modos de captura (ilustraciones dibujadas con Canvas)
// ---------------------------------------------------------------------------------------

@Composable
fun ModeCard(mode: CaptureMode, title: String, description: String, modifier: Modifier = Modifier) {
    val c = FS.colors
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.line, shape)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ModeIllustration(
            mode = mode,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.8f)
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = title,
            color = c.textPrimary,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        Text(
            text = description,
            color = c.textSecondary,
            fontSize = 11.5.sp,
            lineHeight = 15.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 3.dp)
        )
    }
}

@Composable
private fun ModeIllustration(mode: CaptureMode, modifier: Modifier = Modifier) {
    val c = FS.colors
    Canvas(modifier) {
        val phoneW = size.width * 0.66f
        val phoneH = size.height
        val left = (size.width - phoneW) / 2f
        val corner = CornerRadius(12.dp.toPx())
        val phoneTopLeft = Offset(left, 0f)
        val phoneSize = Size(phoneW, phoneH)

        drawRoundRect(color = c.surfaceHigh, topLeft = phoneTopLeft, size = phoneSize, cornerRadius = corner)
        drawRoundRect(
            color = c.line,
            topLeft = phoneTopLeft,
            size = phoneSize,
            cornerRadius = corner,
            style = Stroke(width = 1.5.dp.toPx())
        )

        // Contenido "falso" de la pantalla
        val barCorner = CornerRadius(3.dp.toPx())
        for (i in 0..3) {
            drawRoundRect(
                color = c.line.copy(alpha = 0.8f),
                topLeft = Offset(left + phoneW * 0.12f, phoneH * (0.10f + i * 0.085f)),
                size = Size(phoneW * (if (i % 2 == 0) 0.62f else 0.44f), 5.dp.toPx()),
                cornerRadius = barCorner
            )
        }

        val brush = Brush.linearGradient(
            colors = listOf(c.accentA, c.accentB),
            start = Offset(left, 0f),
            end = Offset(left + phoneW, phoneH)
        )
        val cx = left + phoneW / 2f
        val cy = phoneH * 0.58f
        val side = phoneW * 0.58f
        val stroke = Stroke(width = 2.dp.toPx())
        when (mode) {
            CaptureMode.FULL -> {
                drawRoundRect(brush = brush, topLeft = phoneTopLeft, size = phoneSize, cornerRadius = corner, alpha = 0.30f)
                drawRoundRect(brush = brush, topLeft = phoneTopLeft, size = phoneSize, cornerRadius = corner, style = stroke)
            }

            CaptureMode.SQUARE -> {
                val topLeft = Offset(cx - side / 2f, cy - side / 2f)
                drawRect(brush = brush, topLeft = topLeft, size = Size(side, side), alpha = 0.30f)
                drawRect(brush = brush, topLeft = topLeft, size = Size(side, side), style = stroke)
                val dot = 3.5.dp.toPx()
                for (dx in listOf(-1f, 1f)) {
                    for (dy in listOf(-1f, 1f)) {
                        drawCircle(color = Color.White, radius = dot, center = Offset(cx + dx * side / 2f, cy + dy * side / 2f))
                    }
                }
            }

            CaptureMode.CIRCLE -> {
                drawCircle(brush = brush, radius = side / 2f, center = Offset(cx, cy), alpha = 0.30f)
                drawCircle(brush = brush, radius = side / 2f, center = Offset(cx, cy), style = stroke)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------
// Controles de personalización
// ---------------------------------------------------------------------------------------

@Composable
fun Segmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = FS.colors
    val outer = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(outer)
            .background(c.surfaceHigh)
            .border(1.dp, c.line, outer)
            .padding(4.dp)
    ) {
        options.forEachIndexed { index, label ->
            val isSelected = index == selected
            val bg by animateColorAsState(if (isSelected) c.accentA else Color.Transparent, label = "segment")
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(bg)
                    .clickable { onSelect(index) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = if (isSelected) Color.White else c.textSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
fun SettingSlider(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onChangeFinished: (() -> Unit)? = null,
) {
    val c = FS.colors
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                color = c.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Text(text = valueLabel, color = c.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            onValueChangeFinished = onChangeFinished,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = c.accentB,
                activeTrackColor = c.accentA,
                inactiveTrackColor = c.surfaceHigh
            )
        )
    }
}

@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = FS.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = c.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = c.accentA,
                checkedBorderColor = c.accentA,
                uncheckedThumbColor = c.textSecondary,
                uncheckedTrackColor = c.surfaceHigh,
                uncheckedBorderColor = c.line
            )
        )
    }
}

/** Maqueta de pantalla con la burbuja al tamaño y opacidad elegidos. */
@Composable
fun BubblePreview(sizeDp: Int, opacity: Float, modifier: Modifier = Modifier) {
    val c = FS.colors
    val animatedSize by animateDpAsState(sizeDp.dp, label = "bubbleSize")
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(104.dp)
            .clip(shape)
            .background(Brush.linearGradient(listOf(c.surfaceHigh, c.bg)))
            .border(1.dp, c.line, shape)
            .drawBehind {
                // Iconos de "escritorio" para que se note la transparencia de la burbuja.
                val iconSize = 26.dp.toPx()
                val gap = 22.dp.toPx()
                var x = 18.dp.toPx()
                while (x + iconSize < size.width) {
                    for (row in 0..1) {
                        drawRoundRect(
                            color = c.line.copy(alpha = 0.9f),
                            topLeft = Offset(x, 14.dp.toPx() + row * (iconSize + 12.dp.toPx())),
                            size = Size(iconSize, iconSize),
                            cornerRadius = CornerRadius(8.dp.toPx())
                        )
                    }
                    x += iconSize + gap
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(animatedSize)
                .alpha(opacity)
                .shadow(10.dp, CircleShape)
                .clip(CircleShape)
                .background(c.accent),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_center_focus),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(animatedSize * 0.52f)
            )
        }
    }
}

// ---------------------------------------------------------------------------------------
// Capturas recientes
// ---------------------------------------------------------------------------------------

@Composable
fun ShotThumb(item: ShotItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = FS.colors
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(initialValue = null, item.uri) {
        value = withContext(Dispatchers.IO) { decodeThumb(context, item.uri, 320)?.asImageBitmap() }
    }
    val shape = if (item.mode == CaptureMode.CIRCLE) CircleShape else RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .size(104.dp)
            .clip(shape)
            .background(c.surfaceHigh)
            .border(1.dp, c.line, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = stringResource(R.string.recent_open),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/** Decodifica una miniatura reducida (inSampleSize) sin cargar la imagen completa en memoria. */
private fun decodeThumb(context: Context, uri: Uri, target: Int): Bitmap? = try {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= target && bounds.outHeight / (sample * 2) >= target) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
} catch (e: Exception) {
    null
}
