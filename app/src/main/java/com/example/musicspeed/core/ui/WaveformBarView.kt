package com.example.musicspeed.core.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.ChakraPetchFontFamily
import com.example.ui.theme.LocalStudioThemeExtras
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/**
 * Legacy vertical waveform canvas retained only if needed by standalone utilities;
 * no longer mounted in PlayerScreen.
 */
@Composable
fun WaveformBarView(
    peaks: FloatArray,
    durationMs: Long,
    positionMs: Long,
    onSeekMs: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeBarColor = MaterialTheme.colorScheme.primary
    val inactiveBarColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.42f)
    val currentPosMs by rememberUpdatedState(positionMs)
    val currentDurMs by rememberUpdatedState(durationMs)
    val currentOnSeek by rememberUpdatedState(onSeekMs)

    var isDragging by remember { mutableStateOf(false) }
    var dragPreviewMs by remember { mutableLongStateOf(0L) }

    val effectivePosMs = if (isDragging) dragPreviewMs else positionMs
    val playedFraction = if (durationMs > 0L) {
        (effectivePosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val bars = remember(peaks) {
        if (peaks.isNotEmpty()) peaks
        else FloatArray(72) { 0.14f }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .testTag("waveform_bar_view")
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val dur = currentDurMs
                    if (dur > 0L && size.width > 0) {
                        val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        currentOnSeek((frac * dur).toLong())
                    }
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        isDragging = true
                        dragPreviewMs = currentPosMs
                    },
                    onDragEnd = {
                        if (currentDurMs > 0L) {
                            currentOnSeek(dragPreviewMs)
                        }
                        isDragging = false
                    },
                    onDragCancel = {
                        isDragging = false
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val dur = currentDurMs
                        if (dur > 0L && size.width > 0) {
                            val deltaMs = ((dragAmount / size.width.toFloat()) * dur).toLong()
                            dragPreviewMs = (dragPreviewMs + deltaMs).coerceIn(0L, dur)
                        }
                    }
                )
            }
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f || bars.isEmpty()) return@Canvas

        val count = bars.size
        val stepX = w / count.toFloat()
        val strokeW = max(2.2f, stepX * 0.45f).coerceAtMost(7f)
        val centerY = h * 0.5f
        val maxHalfH = h * 0.44f

        for (i in 0 until count) {
            val frac = i.toFloat() / count.toFloat()
            val amp = bars[i].coerceIn(0.03f, 1f)
            val halfH = max(2.5f, amp * maxHalfH)
            val x = (i + 0.5f) * stepX
            val color = if (frac <= playedFraction) activeBarColor else inactiveBarColor
            drawLine(
                color = color,
                start = Offset(x, centerY - halfH),
                end = Offset(x, centerY + halfH),
                strokeWidth = strokeW,
                cap = StrokeCap.Round
            )
        }
    }
}

/**
 * Sleek studio track slider matching the Music Speed Changer HTML layout:
 * configurable track thickness (3dp / 5dp / 7dp), optional center neutral tick,
 * bidirectional or start-aligned accent fill bar, and bordered circular dot thumb.
 */
@Composable
fun StudioSleekTrackSlider(
    fraction: Float,
    onFractionChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onChangeFinished: (() -> Unit)? = null,
    centerFraction: Float? = null,
    trackThicknessDp: Float = LocalStudioThemeExtras.current.sliderBarThicknessDp,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    accentHoverColor: Color = LocalStudioThemeExtras.current.accentHover,
    trackColor: Color = LocalStudioThemeExtras.current.trackBg,
    thumbRingColor: Color = MaterialTheme.colorScheme.background,
    tickColor: Color = Color(0xFF46505E)
) {
    val clampedFraction = fraction.coerceIn(0f, 1f)
    val latestOnChange by rememberUpdatedState(onFractionChange)
    val latestOnFinished by rememberUpdatedState(onChangeFinished)
    var isDragging by remember { mutableStateOf(false) }

    Canvas(
        modifier = modifier
            .height(36.dp)
            .semantics(mergeDescendants = true) {
                progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(
                    current = clampedFraction,
                    range = 0f..1f
                )
                setProgress { target ->
                    latestOnChange(target.coerceIn(0f, 1f))
                    latestOnFinished?.invoke()
                    true
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val pad = 8.dp.toPx()
                    val usable = (w - pad * 2f).coerceAtLeast(1f)
                    val f = ((offset.x - pad) / usable).coerceIn(0f, 1f)
                    latestOnChange(f)
                    latestOnFinished?.invoke()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { startOffset ->
                        isDragging = true
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val pad = 8.dp.toPx()
                        val usable = (w - pad * 2f).coerceAtLeast(1f)
                        val f = ((startOffset.x - pad) / usable).coerceIn(0f, 1f)
                        latestOnChange(f)
                    },
                    onDragEnd = {
                        isDragging = false
                        latestOnFinished?.invoke()
                    },
                    onDragCancel = {
                        isDragging = false
                        latestOnFinished?.invoke()
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val pad = 8.dp.toPx()
                        val usable = (w - pad * 2f).coerceAtLeast(1f)
                        val f = ((change.position.x - pad) / usable).coerceIn(0f, 1f)
                        latestOnChange(f)
                    }
                )
            }
    ) {
        val padPx = 8.dp.toPx()
        val usableW = (size.width - padPx * 2f).coerceAtLeast(1f)
        val centerY = size.height * 0.5f
        val barH = (trackThicknessDp + if (isDragging) 1f else 0f).dp.toPx()
        val trackTop = centerY - barH * 0.5f
        val trackCorner = CornerRadius(barH * 0.5f, barH * 0.5f)

        // Base inactive track
        drawRoundRect(
            color = trackColor,
            topLeft = Offset(padPx, trackTop),
            size = Size(usableW, barH),
            cornerRadius = trackCorner
        )

        // Optional neutral center tick
        if (centerFraction != null) {
            val tickX = padPx + centerFraction.coerceIn(0f, 1f) * usableW
            val tickW = 2.dp.toPx()
            val tickH = 11.dp.toPx()
            drawRoundRect(
                color = tickColor,
                topLeft = Offset(tickX - tickW * 0.5f, centerY - tickH * 0.5f),
                size = Size(tickW, tickH),
                cornerRadius = CornerRadius(tickW * 0.5f, tickW * 0.5f)
            )
        }

        // Accent fill bar (center-out when centerFraction != null, otherwise start-aligned)
        val fillStartFrac = if (centerFraction != null) {
            min(centerFraction, clampedFraction)
        } else {
            0f
        }
        val fillEndFrac = if (centerFraction != null) {
            max(centerFraction, clampedFraction)
        } else {
            clampedFraction
        }
        val fillLeft = padPx + fillStartFrac * usableW
        val fillWidth = (fillEndFrac - fillStartFrac) * usableW
        if (fillWidth > 0.5f) {
            drawRoundRect(
                color = accentColor,
                topLeft = Offset(fillLeft, trackTop),
                size = Size(fillWidth, barH),
                cornerRadius = trackCorner
            )
        }

        // Thumb dot with clean contrast ring
        val thumbX = padPx + clampedFraction * usableW
        val thumbRadius = (if (isDragging) 9.dp else 8.dp).toPx()
        val ringWidth = 2.5.dp.toPx()
        drawCircle(
            color = if (isDragging) accentHoverColor else accentColor,
            radius = thumbRadius,
            center = Offset(thumbX, centerY)
        )
        drawCircle(
            color = thumbRingColor,
            radius = thumbRadius,
            center = Offset(thumbX, centerY),
            style = Stroke(width = ringWidth)
        )
    }
}

/**
 * Custom rounded-square studio switch matching the Reverb switch in the mockup.
 */
@Composable
fun StudioSquareSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val extras = LocalStudioThemeExtras.current
    val animEnabled = extras.uiAnimationsEnabled
    val trackFill by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.primary else extras.trackBg,
        animationSpec = tween(durationMillis = if (animEnabled) 180 else 0),
        label = "switch_fill"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.primary else Color(0xFF48525E),
        animationSpec = tween(durationMillis = if (animEnabled) 180 else 0),
        label = "switch_border"
    )
    val knobColor by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(durationMillis = if (animEnabled) 180 else 0),
        label = "switch_knob"
    )
    val knobOffset: Dp by animateDpAsState(
        targetValue = if (checked) 25.dp else 4.dp,
        animationSpec = tween(durationMillis = if (animEnabled) 180 else 0),
        label = "switch_offset"
    )

    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
    ) {
        Box(
            modifier = Modifier
                .size(width = 48.dp, height = 28.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(trackFill)
                .border(2.dp, borderColor, RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = knobOffset)
                    .size(18.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(knobColor)
            )
        }
    }
}

/**
 * Flat studio slider row for Tempo, Pitch, and Reverb parameters:
 * Row 1: [Label]     [Accent Chakra Petch Value (tap for manual entry)]     [Reset icon]
 * Row 2: [ - ]       [---------●---------]                                  [ + ]
 */
@Composable
fun CompactEffectSliderRow(
    label: String,
    value: Float,
    minValue: Float,
    maxValue: Float,
    defaultValue: Float,
    step: Float,
    formattedValue: String,
    onValueChange: (Float) -> Unit,
    testTagPrefix: String,
    modifier: Modifier = Modifier,
    centerValue: Float? = null,
    unitSuffix: String = "",
    decimals: Int = 0,
    isActiveTint: Boolean = true,
    showResetButton: Boolean = true,
    activeTrackHighlight: Boolean = false,
    compactVertical: Boolean = false,
    sliderTestTag: String = "${testTagPrefix}_slider"
) {
    var showManualDialog by remember { mutableStateOf(false) }
    val latestValue by rememberUpdatedState(value)
    val latestOnChange by rememberUpdatedState(onValueChange)
    val scope = rememberCoroutineScope()
    val extras = LocalStudioThemeExtras.current
    val fontScale = extras.fontSizeScale

    val mutedGray = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
    val accentColor = if (isActiveTint) MaterialTheme.colorScheme.primary else mutedGray
    val labelColor = if (showResetButton || isActiveTint) {
        MaterialTheme.colorScheme.onBackground
    } else {
        mutedGray
    }
    val fillAccent = if (activeTrackHighlight) {
        if (isActiveTint) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.primary
    }

    fun valueToSliderFraction(v: Float): Float {
        val clamped = v.coerceIn(minValue, maxValue)
        return if (centerValue != null && centerValue > minValue && centerValue < maxValue) {
            if (clamped <= centerValue) {
                0.5f * ((clamped - minValue) / (centerValue - minValue)).coerceIn(0f, 1f)
            } else {
                0.5f + 0.5f * ((clamped - centerValue) / (maxValue - centerValue)).coerceIn(0f, 1f)
            }
        } else {
            ((clamped - minValue) / (maxValue - minValue)).coerceIn(0f, 1f)
        }
    }

    fun sliderFractionToValue(fraction: Float): Float {
        val f = fraction.coerceIn(0f, 1f)
        return if (centerValue != null && centerValue > minValue && centerValue < maxValue) {
            if (f <= 0.5f) {
                minValue + (f / 0.5f) * (centerValue - minValue)
            } else {
                centerValue + ((f - 0.5f) / 0.5f) * (maxValue - centerValue)
            }
        } else {
            minValue + f * (maxValue - minValue)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = 18.dp,
                vertical = if (compactVertical) 2.dp else 10.dp
            )
    ) {
        if (showResetButton) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = ChakraPetchFontFamily,
                        fontSize = (17f * fontScale).sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.35.sp
                    ),
                    color = labelColor,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { showManualDialog = true },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("${testTagPrefix}_value_button")
                ) {
                    Text(
                        text = formattedValue,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = ChakraPetchFontFamily,
                            fontSize = (17f * fontScale).sp,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = accentColor
                    )
                }
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    IconButton(
                        onClick = { latestOnChange(defaultValue.coerceIn(minValue, maxValue)) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("${testTagPrefix}_reset_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Reset $label",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontFamily = ChakraPetchFontFamily,
                        fontSize = (14.5f * fontScale).sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = labelColor
                )
                Text(
                    text = formattedValue,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontFamily = ChakraPetchFontFamily,
                        fontSize = (14.5f * fontScale).sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = accentColor,
                    modifier = Modifier.testTag("${testTagPrefix}_value_label")
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compactVertical) 42.dp else 46.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StepRepeatIconButton(
                isPlus = false,
                enabled = value > minValue + 0.0001f,
                isActiveTint = isActiveTint,
                contentDescription = "Decrease $label",
                testTag = "${testTagPrefix}_minus_button",
                onStep = { latestOnChange((latestValue - step).coerceIn(minValue, maxValue)) },
                scope = scope
            )

            StudioSleekTrackSlider(
                fraction = valueToSliderFraction(value),
                onFractionChange = { frac ->
                    latestOnChange(sliderFractionToValue(frac).coerceIn(minValue, maxValue))
                },
                centerFraction = if (centerValue != null) 0.5f else null,
                accentColor = fillAccent,
                accentHoverColor = if (isActiveTint) extras.accentHover else fillAccent,
                trackColor = extras.trackBg,
                thumbRingColor = MaterialTheme.colorScheme.background,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
                    .testTag(sliderTestTag)
            )

            StepRepeatIconButton(
                isPlus = true,
                enabled = value < maxValue - 0.0001f,
                isActiveTint = isActiveTint,
                contentDescription = "Increase $label",
                testTag = "${testTagPrefix}_plus_button",
                onStep = { latestOnChange((latestValue + step).coerceIn(minValue, maxValue)) },
                scope = scope
            )
        }
    }

    if (showManualDialog) {
        var input by remember {
            mutableStateOf(
                if (decimals <= 0) round(value).toInt().toString()
                else String.format(java.util.Locale.US, "%.${decimals}f", value)
            )
        }
        AlertDialog(
            onDismissRequest = { showManualDialog = false },
            title = { Text("Set $label") },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    suffix = if (unitSuffix.isNotEmpty()) {
                        { Text(unitSuffix) }
                    } else null,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = {
                        input.trim().toFloatOrNull()?.let {
                            latestOnChange(it.coerceIn(minValue, maxValue))
                        }
                        showManualDialog = false
                    }),
                    modifier = Modifier.fillMaxWidth().testTag("${testTagPrefix}_manual_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        input.trim().toFloatOrNull()?.let {
                            latestOnChange(it.coerceIn(minValue, maxValue))
                        }
                        showManualDialog = false
                    },
                    modifier = Modifier.testTag("${testTagPrefix}_manual_apply")
                ) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { showManualDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun StepRepeatIconButton(
    isPlus: Boolean,
    enabled: Boolean,
    isActiveTint: Boolean,
    contentDescription: String,
    testTag: String,
    onStep: () -> Unit,
    scope: kotlinx.coroutines.CoroutineScope
) {
    val currentStep by rememberUpdatedState(onStep)
    val currentEnabled by rememberUpdatedState(enabled)
    var holdJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .testTag(testTag)
            .semantics {
                onClick(label = contentDescription) {
                    if (currentEnabled) {
                        currentStep()
                        true
                    } else false
                }
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitPointerEvent()
                        val pressed = down.changes.any { it.pressed }
                        if (pressed && currentEnabled && holdJob == null) {
                            currentStep()
                            holdJob = scope.launch {
                                delay(350L)
                                while (currentEnabled) {
                                    currentStep()
                                    delay(85L)
                                }
                            }
                        } else if (!pressed && holdJob != null) {
                            holdJob?.cancel()
                            holdJob = null
                        }
                    }
                }
            }
    ) {
        val baseTint = if (isActiveTint) {
            MaterialTheme.colorScheme.onBackground
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
        }
        Icon(
            imageVector = if (isPlus) Icons.Rounded.Add else Icons.Rounded.Remove,
            contentDescription = contentDescription,
            tint = if (enabled) baseTint else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
        )
    }
}
