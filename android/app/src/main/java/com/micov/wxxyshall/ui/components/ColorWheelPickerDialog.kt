package com.micov.wxxyshall.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.micov.wxxyshall.domain.DEFAULT_CUSTOM_THEME_HEX
import com.micov.wxxyshall.domain.normalizeHexColor
import com.micov.wxxyshall.ui.theme.tonalColorScheme
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val HUE_SWEEP_COLORS =
    listOf(
        Color(0xFFFF0000),
        Color(0xFFFFFF00),
        Color(0xFF00FF00),
        Color(0xFF00FFFF),
        Color(0xFF0000FF),
        Color(0xFFFF00FF),
        Color(0xFFFF0000),
    )

internal fun hsvToArgb(hue: Float, saturation: Float, value: Float): Int {
    val h = ((hue % 360f) + 360f) % 360f
    val s = saturation.coerceIn(0f, 1f)
    val v = value.coerceIn(0f, 1f)
    val c = v * s
    val sector = h / 60f
    val x = c * (1f - kotlin.math.abs(sector % 2f - 1f))
    val m = v - c
    val (r1, g1, b1) =
        when (sector.toInt()) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
    val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}

internal fun argbToHsv(argb: Int): FloatArray {
    val r = ((argb ushr 16) and 0xFF) / 255f
    val g = ((argb ushr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val delta = maxC - minC
    val hue =
        when {
            delta < 1e-5f -> 0f
            maxC == r -> 60f * (((g - b) / delta + 6f) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
    val sat = if (maxC < 1e-5f) 0f else (delta / maxC)
    return floatArrayOf(hue.coerceIn(0f, 360f), sat.coerceIn(0f, 1f), maxC.coerceIn(0f, 1f))
}

internal fun argbToHex6(argb: Int): String =
    "%02X%02X%02X".format((argb ushr 16) and 0xFF, (argb ushr 8) and 0xFF, argb and 0xFF)

internal fun hex6ToArgb(hex: String): Int {
    val normalized = normalizeHexColor(hex) ?: DEFAULT_CUSTOM_THEME_HEX
    return (0xFF000000L or normalized.toLong(16)).toInt()
}

/**
 * Reusable circular swatch item for preset palettes and per-dorm color options.
 */
@Composable
fun ColorSwatchOption(
    label: String,
    swatchColor: Color?,
    selected: Boolean,
    rainbowRing: Boolean = false,
    onClick: () -> Unit,
) {
    val borderColor =
        if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outlineVariant
    Surface(
        shape = MaterialTheme.shapes.medium,
        color =
            if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier =
            Modifier.semantics(mergeDescendants = true) {
                    role = Role.RadioButton
                    this.selected = selected
                    contentDescription = label
                }
                .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier.size(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (rainbowRing) {
                    Canvas(Modifier.size(32.dp)) {
                        drawCircle(
                            brush = Brush.sweepGradient(HUE_SWEEP_COLORS),
                            style = Stroke(width = 4.dp.toPx()),
                        )
                    }
                    Box(
                        modifier =
                            Modifier.size(20.dp)
                                .background(
                                    swatchColor ?: MaterialTheme.colorScheme.primary,
                                    CircleShape,
                                ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                } else {
                    val fill = swatchColor ?: MaterialTheme.colorScheme.surfaceContainerHighest
                    Box(
                        modifier =
                            Modifier.size(32.dp)
                                .background(fill, CircleShape)
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = borderColor,
                                    shape = CircleShape,
                                ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint =
                                    if (swatchColor == null) MaterialTheme.colorScheme.primary
                                    else Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color =
                    if (selected) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * GPU-accelerated HSV color wheel dialog with brightness slider, live Material 3 tonal preview, and
 * two-way synchronized 6-digit `#RRGGBB` input. Allocates zero Bitmaps during touch dragging.
 */
@Composable
fun ColorWheelPickerDialog(
    title: String,
    initialHex: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    onResetDefault: (() -> Unit)? = null,
    resetLabel: String = "恢复跟随全局主题",
) {
    val startHex = normalizeHexColor(initialHex) ?: DEFAULT_CUSTOM_THEME_HEX
    val initialHsv = remember(startHex) { argbToHsv(hex6ToArgb(startHex)) }
    var hue by remember(startHex) { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember(startHex) { mutableFloatStateOf(initialHsv[1]) }
    var value by remember(startHex) { mutableFloatStateOf(initialHsv[2].coerceIn(0.12f, 1f)) }
    var hexInput by remember(startHex) { mutableStateOf(startHex) }

    val currentArgb = hsvToArgb(hue, saturation, value)
    val currentColor = Color(currentArgb)
    val validTypedHex = normalizeHexColor(hexInput)
    val lightPreview = remember(currentArgb) { tonalColorScheme(currentArgb, dark = false) }
    val darkPreview = remember(currentArgb) { tonalColorScheme(currentArgb, dark = true) }

    fun syncFromWheel(newHue: Float, newSat: Float, newVal: Float) {
        hue = newHue
        saturation = newSat
        value = newVal
        hexInput = argbToHex6(hsvToArgb(newHue, newSat, newVal))
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier =
                    Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (onResetDefault != null) {
                        TextButton(
                            onClick = {
                                onResetDefault()
                                onDismiss()
                            }
                        ) {
                            Text(resetLabel)
                        }
                    }
                }

                // 2D HSV Hue × Saturation wheel (pure vector GPU shaders, zero Bitmap allocation)
                Box(
                    modifier = Modifier.size(216.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(
                        modifier =
                            Modifier.size(204.dp)
                                .semantics { contentDescription = "颜色轮盘" }
                                .pointerInput(Unit) {
                                    fun updateAt(pos: Offset) {
                                        val cx = size.width * 0.5f
                                        val cy = size.height * 0.5f
                                        val r = min(cx, cy)
                                        if (r <= 0f) return
                                        val dx = pos.x - cx
                                        val dy = pos.y - cy
                                        val angle =
                                            ((Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) +
                                                    360.0) % 360.0)
                                                .toFloat()
                                        val dist = (hypot(dx, dy) / r).coerceIn(0f, 1f)
                                        syncFromWheel(angle, dist, value)
                                    }
                                    detectTapGestures { offset -> updateAt(offset) }
                                }
                                .pointerInput(Unit) {
                                    fun updateAt(pos: Offset) {
                                        val cx = size.width * 0.5f
                                        val cy = size.height * 0.5f
                                        val r = min(cx, cy)
                                        if (r <= 0f) return
                                        val dx = pos.x - cx
                                        val dy = pos.y - cy
                                        val angle =
                                            ((Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) +
                                                    360.0) % 360.0)
                                                .toFloat()
                                        val dist = (hypot(dx, dy) / r).coerceIn(0f, 1f)
                                        syncFromWheel(angle, dist, value)
                                    }
                                    detectDragGestures { change, _ ->
                                        change.consume()
                                        updateAt(change.position)
                                    }
                                }
                    ) {
                        val radius = size.minDimension * 0.5f
                        drawCircle(
                            brush = Brush.sweepGradient(HUE_SWEEP_COLORS, center = center),
                            radius = radius,
                            center = center,
                        )
                        drawCircle(
                            brush =
                                Brush.radialGradient(
                                    colors = listOf(Color.White, Color.Transparent),
                                    center = center,
                                    radius = radius.coerceAtLeast(1f),
                                ),
                            radius = radius,
                            center = center,
                        )
                        if (value < 0.999f) {
                            drawCircle(
                                color = Color.Black.copy(alpha = (1f - value).coerceIn(0f, 0.88f)),
                                radius = radius,
                                center = center,
                            )
                        }
                        drawCircle(
                            color = Color.Black.copy(alpha = 0.14f),
                            radius = radius,
                            center = center,
                            style = Stroke(width = 1.dp.toPx()),
                        )

                        val rad = Math.toRadians(hue.toDouble())
                        val thumbCenter =
                            Offset(
                                x = center.x + (cos(rad) * saturation * radius).toFloat(),
                                y = center.y + (sin(rad) * saturation * radius).toFloat(),
                            )
                        drawCircle(
                            color = Color.Black.copy(alpha = 0.38f),
                            radius = 12.dp.toPx(),
                            center = thumbCenter,
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 10.5.dp.toPx(),
                            center = thumbCenter,
                        )
                        drawCircle(
                            color = currentColor,
                            radius = 7.5.dp.toPx(),
                            center = thumbCenter,
                        )
                    }
                }

                // Brightness / Value slider
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "明度调节",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${(value * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val fullBrightColor = Color(hsvToArgb(hue, saturation, 1f))
                    Canvas(
                        modifier =
                            Modifier.fillMaxWidth()
                                .height(28.dp)
                                .semantics { contentDescription = "明度滑块" }
                                .pointerInput(hue, saturation) {
                                    fun updateVal(x: Float) {
                                        val pad = 12.dp.toPx()
                                        val track = (size.width - 2f * pad).coerceAtLeast(1f)
                                        val frac = ((x - pad) / track).coerceIn(0f, 1f)
                                        val nextV = 0.12f + frac * 0.88f
                                        syncFromWheel(hue, saturation, nextV)
                                    }
                                    detectTapGestures { offset -> updateVal(offset.x) }
                                }
                                .pointerInput(hue, saturation) {
                                    fun updateVal(x: Float) {
                                        val pad = 12.dp.toPx()
                                        val track = (size.width - 2f * pad).coerceAtLeast(1f)
                                        val frac = ((x - pad) / track).coerceIn(0f, 1f)
                                        val nextV = 0.12f + frac * 0.88f
                                        syncFromWheel(hue, saturation, nextV)
                                    }
                                    detectDragGestures { change, _ ->
                                        change.consume()
                                        updateVal(change.position.x)
                                    }
                                }
                    ) {
                        val pad = 12.dp.toPx()
                        val trackHeight = 14.dp.toPx()
                        val top = (size.height - trackHeight) * 0.5f
                        val trackWidth = (size.width - 2f * pad).coerceAtLeast(1f)
                        drawRoundRect(
                            brush =
                                Brush.horizontalGradient(
                                    colors = listOf(Color(0xFF1A1A1A), fullBrightColor),
                                    startX = pad,
                                    endX = pad + trackWidth,
                                ),
                            topLeft = Offset(pad, top),
                            size = androidx.compose.ui.geometry.Size(trackWidth, trackHeight),
                            cornerRadius = CornerRadius(trackHeight * 0.5f, trackHeight * 0.5f),
                        )
                        val frac = ((value - 0.12f) / 0.88f).coerceIn(0f, 1f)
                        val cx = pad + frac * trackWidth
                        val cy = size.height * 0.5f
                        drawCircle(Color.Black.copy(alpha = 0.32f), 11.dp.toPx(), Offset(cx, cy))
                        drawCircle(Color.White, 9.5.dp.toPx(), Offset(cx, cy))
                        drawCircle(currentColor, 6.5.dp.toPx(), Offset(cx, cy))
                    }
                }

                // Live tonal preview (seed + light container + dark container)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier =
                            Modifier.size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(currentColor)
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(10.dp),
                                )
                    )
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        color = lightPreview.primaryContainer,
                        contentColor = lightPreview.onPrimaryContainer,
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("亮色卡片预览", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        color = darkPreview.primaryContainer,
                        contentColor = darkPreview.onPrimaryContainer,
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("暗色卡片预览", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                // Synchronized HEX input inside dialog
                OutlinedTextField(
                    value = hexInput,
                    onValueChange = { raw ->
                        val cleaned =
                            raw.trim()
                                .removePrefix("#")
                                .uppercase()
                                .filter { it in '0'..'9' || it in 'A'..'F' }
                                .take(6)
                        hexInput = cleaned
                        if (cleaned.length == 6) {
                            val hsv = argbToHsv(hex6ToArgb(cleaned))
                            hue = hsv[0]
                            saturation = hsv[1]
                            value = hsv[2].coerceIn(0.05f, 1f)
                        }
                    },
                    label = { Text("颜色代码 HEX") },
                    prefix = { Text("#") },
                    isError = hexInput.isNotEmpty() && hexInput.length == 6 && validTypedHex == null,
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(
                            capitalization = KeyboardCapitalization.Characters,
                            keyboardType = KeyboardType.Ascii,
                        ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(2.dp))
                AdaptiveDialogActions(
                    secondary = { mod ->
                        OutlinedButton(onClick = onDismiss, modifier = mod) {
                            Text("取消")
                        }
                    },
                    primary = { mod ->
                        Button(
                            onClick = {
                                val finalHex =
                                    validTypedHex ?: argbToHex6(currentArgb)
                                onConfirm(finalHex)
                            },
                            modifier = mod,
                        ) {
                            Text("应用颜色")
                        }
                    },
                )
            }
        }
    }
}
