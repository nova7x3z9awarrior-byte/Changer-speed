package com.example.musicspeed.feature.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.musicspeed.data.local.entity.CustomReverbPresetEntity
import com.example.musicspeed.domain.model.BuiltInReverbPreset
import com.example.musicspeed.domain.model.ReverbParameters
import com.example.musicspeed.domain.model.StopPlayingAtOption
import kotlin.math.roundToInt

/**
 * Collapsible 6-control real-time Reverb panel with built-in + custom persisted presets.
 */
@Composable
fun ReverbExpandedPanel(
    params: ReverbParameters,
    activePresetId: String,
    customPresets: List<CustomReverbPresetEntity>,
    onUpdateParams: ((ReverbParameters) -> ReverbParameters) -> Unit,
    onSelectBuiltInPreset: (BuiltInReverbPreset) -> Unit,
    onSelectCustomPreset: (CustomReverbPresetEntity) -> Unit,
    onSaveCustomPreset: (String) -> Unit,
    onDeleteCustomPreset: (String) -> Unit,
    onRestoreDefault: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showSaveDialog by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .fillMaxWidth()
            .testTag("reverb_expanded_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Presets row (Built-in + Saved Custom presets)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BuiltInReverbPreset.entries.forEach { preset ->
                    val selected = activePresetId == preset.id
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectBuiltInPreset(preset) },
                        label = { Text(preset.displayName, fontSize = 12.sp) },
                        modifier = Modifier.testTag("reverb_preset_${preset.id}")
                    )
                }
                customPresets.forEach { custom ->
                    val selected = activePresetId == custom.presetId
                    InputChip(
                        selected = selected,
                        onClick = { onSelectCustomPreset(custom) },
                        label = { Text(custom.name, fontSize = 12.sp) },
                        trailingIcon = {
                            IconButton(
                                onClick = { onDeleteCustomPreset(custom.presetId) },
                                modifier = Modifier.size(20.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Delete preset ${custom.name}",
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        },
                        modifier = Modifier.testTag("reverb_custom_${custom.presetId}")
                    )
                }
            }

            // Preset actions: Save Preset / Restore Default
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { showSaveDialog = true },
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 40.dp).testTag("reverb_save_preset_button")
                ) {
                    Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save Preset", fontSize = 12.5.sp)
                }

                TextButton(
                    onClick = onRestoreDefault,
                    modifier = Modifier.defaultMinSize(minHeight = 40.dp).testTag("reverb_restore_default_button")
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Restore Default", fontSize = 12.5.sp)
                }
            }

            // All 6 real-time Reverb DSP sliders
            ReverbParamSlider(
                label = "Wet",
                value = params.wet,
                range = 0f..1f,
                displayText = "${(params.wet * 100f).roundToInt()}%",
                onValueChange = { v -> onUpdateParams { it.copy(wet = v) } },
                testTag = "reverb_slider_wet"
            )
            ReverbParamSlider(
                label = "Stereo Width",
                value = params.stereoWidth,
                range = 0f..1f,
                displayText = "${(params.stereoWidth * 100f).roundToInt()}%",
                onValueChange = { v -> onUpdateParams { it.copy(stereoWidth = v) } },
                testTag = "reverb_slider_width"
            )
            ReverbParamSlider(
                label = "High Freq Damping",
                value = params.damping,
                range = 0f..1f,
                displayText = "${(params.damping * 100f).roundToInt()}%",
                onValueChange = { v -> onUpdateParams { it.copy(damping = v) } },
                testTag = "reverb_slider_damping"
            )
            ReverbParamSlider(
                label = "Room Size",
                value = params.roomSize,
                range = 0f..1f,
                displayText = "${(params.roomSize * 100f).roundToInt()}%",
                onValueChange = { v -> onUpdateParams { it.copy(roomSize = v) } },
                testTag = "reverb_slider_room"
            )
            ReverbParamSlider(
                label = "Pre-Delay",
                value = params.preDelayMs,
                range = 0f..150f,
                displayText = "${params.preDelayMs.roundToInt()} ms",
                onValueChange = { v -> onUpdateParams { it.copy(preDelayMs = v) } },
                testTag = "reverb_slider_predelay"
            )
            ReverbParamSlider(
                label = "Low Freq Cut",
                value = params.lowCutHz,
                range = 20f..600f,
                displayText = "${params.lowCutHz.roundToInt()} Hz",
                onValueChange = { v -> onUpdateParams { it.copy(lowCutHz = v) } },
                testTag = "reverb_slider_lowcut"
            )
        }
    }

    if (showSaveDialog) {
        var presetName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save Reverb Preset") },
            text = {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    singleLine = true,
                    label = { Text("Preset name") },
                    placeholder = { Text("e.g. Warm Vocal") },
                    modifier = Modifier.fillMaxWidth().testTag("reverb_preset_name_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = presetName.trim()
                        if (trimmed.isNotEmpty()) {
                            onSaveCustomPreset(trimmed)
                            showSaveDialog = false
                        }
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ReverbParamSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    displayText: String,
    onValueChange: (Float) -> Unit,
    testTag: String
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = displayText,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .testTag(testTag)
        )
    }
}

@Composable
fun StopPlayingAtDialog(
    selectedOption: StopPlayingAtOption,
    onSelectOption: (StopPlayingAtOption) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Stop playing at") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                StopPlayingAtOption.entries.forEach { option ->
                    val selected = option == selectedOption
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                onSelectOption(option)
                                onDismiss()
                            }
                            .padding(horizontal = 6.dp)
                            .testTag("stop_at_${option.name.lowercase()}")
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = {
                                onSelectOption(option)
                                onDismiss()
                            }
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(option.label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
