package com.example.musicspeed.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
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
    tickColor: Color = Color(0xFF46505E),
    fractionProvider: (() -> Float)? = null
) {
    val staticClamped = fraction.coerceIn(0f, 1f)
    val latestOnChange by rememberUpdatedState(onFractionChange)
    val latestOnFinished by rememberUpdatedState(onChangeFinished)
    val latestProvider by rememberUpdatedState(fractionProvider)
    var isDragging by remember { mutableStateOf(false) }

    Canvas(
        modifier = modifier
            .height(36.dp)
            .semantics(mergeDescendants = true) {
                progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(
                    current = (latestProvider?.invoke() ?: staticClamped).coerceIn(0f, 1f),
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
        val clampedFraction = (latestProvider?.invoke() ?: staticClamped).coerceIn(0f, 1f)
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

private val SwitchInactiveBorderColor = Color(0xFF48525E)

/**
 * Custom rounded-square studio switch rendered in a single drawBehind pass with one Animatable
 * so toggling or mounting 8+ switches never runs parallel color/dp coroutines or clip layers.
 */
@Composable
fun StudioSquareSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val extras = LocalStudioThemeExtras.current
    val animEnabled = extras.uiAnimationsEnabled
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
    val inactiveTrackColor = extras.trackBg

    val progress = remember { Animatable(if (checked) 1f else 0f) }
    LaunchedEffect(checked, animEnabled) {
        val target = if (checked) 1f else 0f
        if (!animEnabled) {
            progress.snapTo(target)
        } else if (progress.targetValue != target) {
            progress.animateTo(target, animationSpec = tween(durationMillis = 180))
        }
    }

    Spacer(
        modifier = modifier
            .size(width = 48.dp, height = 48.dp)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .drawBehind {
                val t = progress.value.coerceIn(0f, 1f)
                val trackW = 48.dp.toPx()
                val trackH = 28.dp.toPx()
                val trackTop = (size.height - trackH) * 0.5f
                val trackCorner = CornerRadius(9.dp.toPx(), 9.dp.toPx())
                val borderPx = 2.dp.toPx()

                val fillColor = lerp(inactiveTrackColor, primaryColor, t)
                val borderColor = lerp(SwitchInactiveBorderColor, primaryColor, t)
                val knobColor = lerp(onSurfaceVariantColor, onPrimaryColor, t)

                drawRoundRect(
                    color = fillColor,
                    topLeft = Offset(0f, trackTop),
                    size = Size(trackW, trackH),
                    cornerRadius = trackCorner
                )
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(borderPx * 0.5f, trackTop + borderPx * 0.5f),
                    size = Size(trackW - borderPx, trackH - borderPx),
                    cornerRadius = trackCorner,
                    style = Stroke(width = borderPx)
                )

                val knobSize = 18.dp.toPx()
                val knobX = (4.dp + 21.dp * t).toPx()
                val knobY = trackTop + (trackH - knobSize) * 0.5f
                val knobCorner = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                drawRoundRect(
                    color = knobColor,
                    topLeft = Offset(knobX, knobY),
                    size = Size(knobSize, knobSize),
                    cornerRadius = knobCorner
                )
            }
    )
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

    val titleLargeStyle = MaterialTheme.typography.titleMedium
    val bodyLargeStyle = MaterialTheme.typography.bodyLarge
    val headerLabelStyle = remember(titleLargeStyle, fontScale) {
        titleLargeStyle.copy(
            fontFamily = ChakraPetchFontFamily,
            fontSize = (17f * fontScale).sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.35.sp
        )
    }
    val headerValueStyle = remember(titleLargeStyle, fontScale) {
        titleLargeStyle.copy(
            fontFamily = ChakraPetchFontFamily,
            fontSize = (17f * fontScale).sp,
            fontWeight = FontWeight.Bold,
            fontFeatureSettings = "tnum"
        )
    }
    val compactLabelStyle = remember(bodyLargeStyle, fontScale) {
        bodyLargeStyle.copy(
            fontFamily = ChakraPetchFontFamily,
            fontSize = (14.5f * fontScale).sp,
            fontWeight = FontWeight.Medium
        )
    }
    val compactValueStyle = remember(bodyLargeStyle, fontScale) {
        bodyLargeStyle.copy(
            fontFamily = ChakraPetchFontFamily,
            fontSize = (14.5f * fontScale).sp,
            fontWeight = FontWeight.SemiBold,
            fontFeatureSettings = "tnum"
        )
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
                    style = headerLabelStyle,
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
                        style = headerValueStyle,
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
                    style = compactLabelStyle,
                    color = labelColor
                )
                Text(
                    text = formattedValue,
                    style = compactValueStyle,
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
