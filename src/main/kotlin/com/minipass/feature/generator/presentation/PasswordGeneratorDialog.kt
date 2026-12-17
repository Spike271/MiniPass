package com.minipass.feature.generator.presentation

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.minipass.core.ui.components.DesktopDialogButton
import com.minipass.core.ui.components.DesktopTextField
import com.minipass.core.ui.icons.MiniPassIcons
import com.minipass.core.ui.theme.LocalMiniPassPalette
import com.minipass.feature.vault.domain.model.PasswordStrengthLevel
import kotlin.math.roundToInt
import org.koin.compose.viewmodel.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PasswordGeneratorDialog(
    onDismiss: () -> Unit,
    onCopied: (String) -> Unit,
    onClipboardCleared: () -> Unit,
    viewModel: PasswordGeneratorViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val palette = LocalMiniPassPalette.current
    val sliderState = rememberSliderState(state.options.length.toFloat(), 55, 8f..64f)

    LaunchedEffect(Unit) {
        viewModel.onRegenerate()
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is PasswordGeneratorEvent.CopiedAndClosed -> {
                    onCopied(event.message)
                    onDismiss()
                }
            }
        }
    }

    val targetColour = when (state.strength.level) {
        PasswordStrengthLevel.WEAK -> Color(0xFFDC3545)
        PasswordStrengthLevel.GOOD -> Color(0xFFD9A300)
        PasswordStrengthLevel.EXCELLENT -> Color(0xFF28A745)
    }
    val strengthColour by animateColorAsState(targetColour)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.windowBg,
        title = {
            Text(
                text = "Password Generator",
                color = palette.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    DesktopTextField(
                        value = state.generatedPassword,
                        onValueChange = {},
                        readOnly = true,
                        monospace = true,
                        textAlign = TextAlign.Center,
                        minHeight = 34.dp,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .background(palette.buttonBg, RoundedCornerShape(6.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                            .clickable(onClick = viewModel::onRegenerate),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MiniPassIcons.Refresh,
                            contentDescription = "Generate a new password",
                            tint = palette.textPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    LinearProgressIndicator(
                        progress = { state.strength.score / 100f },
                        color = strengthColour,
                        trackColor = palette.divider,
                        modifier = Modifier.fillMaxWidth().height(7.dp),
                    )
                    Text(
                        text = "Strength: ${state.strength.level.label} (${state.strength.entropyBits} bits)",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = strengthColour,
                    )
                }

                Column {
                    Text(
                        text = "Length: ${state.options.length}",
                        color = palette.textPrimary,
                        fontSize = 13.sp,
                    )
                    Slider(
                        state = sliderState,
                        onValueChange = { value ->
                            sliderState.value = value
                            viewModel.onLengthChanged(value.roundToInt())
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = palette.focusBorder,
                            activeTrackColor = palette.focusBorder,
                            inactiveTrackColor = palette.divider,
                        ),
                    )
                }

                Column {
                    OptionCheckRow("A-Z (Uppercase)", state.options.includeUppercase, viewModel::onUppercaseChanged)
                    OptionCheckRow("a-z (Lowercase)", state.options.includeLowercase, viewModel::onLowercaseChanged)
                    OptionCheckRow("0-9 (Numbers)", state.options.includeDigits, viewModel::onDigitsChanged)
                    OptionCheckRow("!@#\$ (Symbols)", state.options.includeSymbols, viewModel::onSymbolsChanged)
                    OptionCheckRow(
                        "Exclude ambiguous (0, O, 1, l, I)",
                        state.options.excludeAmbiguous,
                        viewModel::onExcludeAmbiguousChanged,
                    )
                }
            }
        },
        confirmButton = {
            DesktopDialogButton(
                text = "Copy & Close",
                isPrimary = true,
                onClick = { viewModel.onCopyAndClose(onClipboardCleared) },
            )
        },
        dismissButton = {
            DesktopDialogButton(text = "Cancel", onClick = onDismiss)
        },
    )
}

@Composable
private fun OptionCheckRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val palette = LocalMiniPassPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(
                checkedColor = palette.focusBorder,
                uncheckedColor = palette.border,
            ),
        )
        Text(text = label, color = palette.textPrimary, fontSize = 13.sp)
    }
}
