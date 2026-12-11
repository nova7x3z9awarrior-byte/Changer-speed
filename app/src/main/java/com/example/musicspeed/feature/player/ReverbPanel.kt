package com.example.musicspeed.feature.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import com.example.musicspeed.core.ui.CompactEffectSliderRow
import com.example.musicspeed.core.ui.StudioDropdownDivider
import com.example.musicspeed.core.ui.StudioDropdownMenu
import com.example.musicspeed.core.ui.StudioDropdownMenuItem
import com.example.musicspeed.data.local.entity.CustomReverbPresetEntity
import com.example.musicspeed.domain.model.BuiltInReverbPreset
import com.example.musicspeed.domain.model.ReverbParameters
import com.example.musicspeed.domain.model.StopPlayingAtOption
import com.example.ui.theme.ChakraPetchFontFamily
import com.example.ui.theme.LocalStudioThemeExtras
import kotlin.math.roundToInt

/**
 * Screenshot-matched 6-control real-time Reverb panel:
 * - Pure black/theme background with identical [- slider +] layout as Tempo & Pitch
 * - Muted gray controls when Reverb switch is OFF; accent blue when switched ON
 * - Built-in & custom presets bar neatly placed below the 6 controls
 */
@Composable
fun ReverbExpandedPanel(
    reverbEnabled: Boolean = true,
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

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(top = 2.dp, bottom = 10.dp)
            .testTag("reverb_expanded_panel"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        // 1. Wet (0..100%)
        CompactEffectSliderRow(
            label = "Wet",
            value = params.wet * 100f,
            minValue = 0f,
            maxValue = 100f,
            defaultValue = BuiltInReverbPreset.DEFAULT_NEUTRAL.params.wet * 100f,
            step = 1f,
            formattedValue = "${(params.wet * 100f).roundToInt()}%",
            onValueChange = { pct -> onUpdateParams { it.copy(wet = (pct / 100f).coerceIn(0f, 1f)) } },
            testTagPrefix = "reverb_wet",
            sliderTestTag = "reverb_slider_wet",
            isActiveTint = reverbEnabled,
            showResetButton = false,
            activeTrackHighlight = true,
            compactVertical = true
        )

        // 2. Stereo width (0..100%)
        CompactEffectSliderRow(
            label = "Stereo width",
            value = params.stereoWidth * 100f,
            minValue = 0f,
            maxValue = 100f,
            defaultValue = BuiltInReverbPreset.DEFAULT_NEUTRAL.params.stereoWidth * 100f,
            step = 1f,
            formattedValue = "${(params.stereoWidth * 100f).roundToInt()}%",
            onValueChange = { pct -> onUpdateParams { it.copy(stereoWidth = (pct / 100f).coerceIn(0f, 1f)) } },
            testTagPrefix = "reverb_width",
            sliderTestTag = "reverb_slider_width",
            isActiveTint = reverbEnabled,
            showResetButton = false,
            activeTrackHighlight = true,
            compactVertical = true
        )

        // 3. High freq damping (0..100%)
        CompactEffectSliderRow(
            label = "High freq damping",
            value = params.damping * 100f,
            minValue = 0f,
            maxValue = 100f,
            defaultValue = BuiltInReverbPreset.DEFAULT_NEUTRAL.params.damping * 100f,
            step = 1f,
            formattedValue = "${(params.damping * 100f).roundToInt()}%",
            onValueChange = { pct -> onUpdateParams { it.copy(damping = (pct / 100f).coerceIn(0f, 1f)) } },
            testTagPrefix = "reverb_damping",
            sliderTestTag = "reverb_slider_damping",
            isActiveTint = reverbEnabled,
            showResetButton = false,
            activeTrackHighlight = true,
            compactVertical = true
        )

        // 4. Room size (0..100%)
        CompactEffectSliderRow(
            label = "Room size",
            value = params.roomSize * 100f,
            minValue = 0f,
            maxValue = 100f,
            defaultValue = BuiltInReverbPreset.DEFAULT_NEUTRAL.params.roomSize * 100f,
            step = 1f,
            formattedValue = "${(params.roomSize * 100f).roundToInt()}%",
            onValueChange = { pct -> onUpdateParams { it.copy(roomSize = (pct / 100f).coerceIn(0f, 1f)) } },
            testTagPrefix = "reverb_room",
            sliderTestTag = "reverb_slider_room",
            isActiveTint = reverbEnabled,
            showResetButton = false,
            activeTrackHighlight = true,
            compactVertical = true
        )

        // 5. Pre-delay (0..150 ms)
        CompactEffectSliderRow(
            label = "Pre-delay",
            value = params.preDelayMs,
            minValue = 0f,
            maxValue = 150f,
            defaultValue = BuiltInReverbPreset.DEFAULT_NEUTRAL.params.preDelayMs,
            step = 1f,
            formattedValue = "${params.preDelayMs.roundToInt()} ms",
            onValueChange = { ms -> onUpdateParams { it.copy(preDelayMs = ms.coerceIn(0f, 150f)) } },
            testTagPrefix = "reverb_predelay",
            sliderTestTag = "reverb_slider_predelay",
            isActiveTint = reverbEnabled,
            showResetButton = false,
            activeTrackHighlight = true,
            compactVertical = true
        )

        // 6. Low freq cut (20..600 Hz)
        CompactEffectSliderRow(
            label = "Low freq cut",
            value = params.lowCutHz,
            minValue = 20f,
            maxValue = 600f,
            defaultValue = BuiltInReverbPreset.DEFAULT_NEUTRAL.params.lowCutHz,
            step = 5f,
            formattedValue = "${params.lowCutHz.roundToInt()} Hz",
            onValueChange = { hz -> onUpdateParams { it.copy(lowCutHz = hz.coerceIn(20f, 600f)) } },
            testTagPrefix = "reverb_lowcut",
            sliderTestTag = "reverb_slider_lowcut",
            isActiveTint = reverbEnabled,
            showResetButton = false,
            activeTrackHighlight = true,
            compactVertical = true
        )

        HorizontalDivider(
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
            modifier = Modifier.padding(top = 6.dp, bottom = 4.dp)
        )

        var showPresetMenu by remember { mutableStateOf(false) }
        val activePresetLabel = remember(activePresetId, customPresets) {
            BuiltInReverbPreset.entries.find { it.id == activePresetId }?.displayName
                ?: customPresets.find { it.presetId == activePresetId }?.name
                ?: "Custom"
        }

        val extras = LocalStudioThemeExtras.current
        // Compact Preset Dropdown Selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Preset",
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontFamily = ChakraPetchFontFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onBackground
            )
            Box {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = extras.iconTileBg,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { showPresetMenu = true }
                        .defaultMinSize(minHeight = 40.dp)
                        .testTag("reverb_preset_dropdown")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = activePresetLabel,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = ChakraPetchFontFamily,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = if (reverbEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                        Icon(
                            imageVector = Icons.Rounded.ArrowDropDown,
                            contentDescription = "Select reverb preset",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                StudioDropdownMenu(
                    expanded = showPresetMenu,
                    onDismissRequest = { showPresetMenu = false }
                ) {
                    BuiltInReverbPreset.entries.forEach { preset ->
                        val selected = activePresetId == preset.id
                        StudioDropdownMenuItem(
                            text = preset.displayName,
                            trailingIcon = if (selected) Icons.Rounded.Check else null,
                            isSelected = selected,
                            onClick = {
                                showPresetMenu = false
                                onSelectBuiltInPreset(preset)
                            },
                            modifier = Modifier.testTag("reverb_dropdown_item_${preset.id}")
                        )
                    }
                    if (customPresets.isNotEmpty()) {
                        StudioDropdownDivider()
                        customPresets.forEach { custom ->
                            val selected = activePresetId == custom.presetId
                            StudioDropdownMenuItem(
                                text = custom.name,
                                trailingIcon = if (selected) Icons.Rounded.Check else null,
                                isSelected = selected,
                                onClick = {
                                    showPresetMenu = false
                                    onSelectCustomPreset(custom)
                                }
                            )
                        }
                    }
                }
            }
        }

        // Built-in & Custom Presets quick strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 2.dp),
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

        // Preset Actions: Save Preset & Restore Default
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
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
