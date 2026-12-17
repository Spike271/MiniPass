package com.minipass.feature.generator.presentation

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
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
import org.koin.compose.viewmodel.koinViewModel
import kotlin.math.roundToInt

@Composable
fun PasswordGeneratorDialog(
    onDismiss: () -> Unit,
    onCopied: (String) -> Unit,
    onClipboardCleared: () -> Unit,
    viewModel: PasswordGeneratorViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    (val windowBg, val buttonBg, val border, val divider, val focusBorder, val textPrimary) = LocalMiniPassPalette.current
    val sliderState = rememberSliderState(
        state.options.length.toFloat(),
        55,
        8f..64f
    )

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
        PasswordStrengthLevel.WEAK      -> Color(0xFFDC3545)
        PasswordStrengthLevel.GOOD      -> Color(0xFFD9A300)
        PasswordStrengthLevel.EXCELLENT -> Color(0xFF28A745)
    }
    val strengthColour by animateColorAsState(targetColour)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = windowBg,
        title = {
            Text(
                text = "Password Generator",
                color = textPrimary,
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
                        modifier = Modifier.size(34.dp)
                            .background(
                                buttonBg,
                                RoundedCornerShape(6.dp)
                            )
                            .border(
                                1.dp,
                                border,
                                RoundedCornerShape(6.dp)
                            )
                            .clickable(onClick = viewModel::onRegenerate),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MiniPassIcons.Refresh,
                            contentDescription = "Generate a new password",
                            tint = textPrimary,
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
                        trackColor = divider,
                        modifier = Modifier.fillMaxWidth()
                            .height(7.dp),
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
                        color = textPrimary,
                        fontSize = 13.sp,
                    )
                    Slider(
                        state = sliderState,
                        onValueChange = { value ->
                            sliderState.value = value
                            viewModel.onLengthChanged(value.roundToInt())
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = focusBorder,
                            activeTrackColor = focusBorder,
                            inactiveTrackColor = divider,
                        ),
                    )
                }

                Column {
                    OptionCheckRow(
                        "A-Z (Uppercase)",
                        state.options.includeUppercase,
                        viewModel::onUppercaseChanged
                    )
                    OptionCheckRow(
                        "a-z (Lowercase)",
                        state.options.includeLowercase,
                        viewModel::onLowercaseChanged
                    )
                    OptionCheckRow(
                        "0-9 (Numbers)",
                        state.options.includeDigits,
                        viewModel::onDigitsChanged
                    )
                    OptionCheckRow(
                        "!@#\$ (Symbols)",
                        state.options.includeSymbols,
                        viewModel::onSymbolsChanged
                    )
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
            DesktopDialogButton(
                text = "Cancel",
                onClick = onDismiss
            )
        },
    )
}

@Composable
private fun OptionCheckRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    (val border, val focusBorder, val textPrimary) = LocalMiniPassPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(
                checkedColor = focusBorder,
                uncheckedColor = border,
            ),
        )
        Text(
            text = label,
            color = textPrimary,
            fontSize = 13.sp
        )
    }
}
