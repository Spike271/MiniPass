package com.minipass.feature.unlock.presentation

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.minipass.core.ui.components.DesktopDialogButton
import com.minipass.core.ui.components.DesktopPasswordField
import com.minipass.core.ui.icons.MiniPassIcons
import com.minipass.core.ui.theme.LocalMiniPassPalette
import com.minipass.core.ui.theme.MiniPassFontFamily
import com.minipass.feature.vault.domain.model.PasswordStrengthLevel
import java.awt.FileDialog
import java.awt.Frame
import java.nio.file.Path
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun UnlockScreen(
    onCancel: () -> Unit = {},
    viewModel: UnlockViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    (val windowBg, val divider, val focusBorder, val textPrimary, val textMuted, val danger, val lockIcon) = LocalMiniPassPalette.current
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        viewModel.refreshVaultPresence()
    }

    LaunchedEffect(
        state.isLockedOut,
        state.isCreateMode
    ) {
        if (!state.isLockedOut) {
            try {
                focusRequester.requestFocus()
            } catch (_: Throwable) { // Focus target may not be attached yet.
            }
        }
    }

    val targetStrengthColour = when (state.passwordStrength.level) {
        PasswordStrengthLevel.WEAK      -> Color(0xFFDC3545)
        PasswordStrengthLevel.GOOD      -> Color(0xFFD9A300)
        PasswordStrengthLevel.EXCELLENT -> Color(0xFF28A745)
    }
    val strengthColour by animateColorAsState(targetStrengthColour)

    Column(
        modifier = Modifier.fillMaxSize()
            .background(windowBg)
            .padding(
                horizontal = 24.dp,
                vertical = 18.dp
            ),
        verticalArrangement = Arrangement.SpaceBetween,
    ) { // Header row
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (state.isCreateMode) MiniPassIcons.ShieldCheck else MiniPassIcons.Lock,
                    contentDescription = null,
                    tint = lockIcon,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (state.isCreateMode) "Create New Vault" else "Enter Master Password",
                    color = textPrimary,
                    fontSize = 20.sp,
                    fontFamily = MiniPassFontFamily,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (state.isCreateMode) {
                Text(
                    text = "Choose a strong master password. It cannot be recovered if forgotten.",
                    color = textMuted,
                    fontSize = 12.sp,
                    fontFamily = MiniPassFontFamily,
                    textAlign = TextAlign.Center,
                )
            }
        }

        // Input rows
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Password:",
                    color = textPrimary,
                    fontSize = 14.sp,
                    fontFamily = MiniPassFontFamily,
                    fontWeight = FontWeight.Normal,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(74.dp),
                )
                DesktopPasswordField(
                    value = state.password,
                    onValueChange = viewModel::onPasswordChanged,
                    visible = state.isPasswordVisible,
                    enabled = !state.isSubmitting && !state.isLockedOut,
                    isError = state.errorMessage != null || state.isLockedOut,
                    fontSize = 15.sp,
                    fontFamily = MiniPassFontFamily,
                    minHeight = 38.dp,
                    cornerRadius = 6.dp,
                    onSubmit = if (!state.isCreateMode) viewModel::onSubmitClicked else null,
                    trailing = {
                        if (state.password.isNotEmpty() && !state.isSubmitting) {
                            Box(
                                modifier = Modifier.size(24.dp)
                                    .clickable(onClick = viewModel::onClearPassword),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = MiniPassIcons.Close,
                                    contentDescription = "Clear password",
                                    tint = textMuted,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                        Box(
                            modifier = Modifier.size(24.dp)
                                .clickable(onClick = viewModel::onTogglePasswordVisibility),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (state.isPasswordVisible) {
                                    MiniPassIcons.VisibilityOff
                                } else {
                                    MiniPassIcons.Visibility
                                },
                                contentDescription = if (state.isPasswordVisible) "Hide password" else "Show password",
                                tint = textMuted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    },
                    modifier = Modifier.weight(1f)
                        .focusRequester(focusRequester)
                        .onPreviewKeyEvent { keyEvent ->
                            when {
                                keyEvent.type == KeyEventType.KeyDown && !state.isCreateMode && (keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter) -> {
                                    viewModel.onSubmitClicked()
                                    true
                                }
                                keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.Escape -> {
                                    onCancel()
                                    true
                                }
                                else -> {
                                    false
                                }
                            }
                        },
                )
            }

            if (state.isCreateMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Confirm:",
                        color = textPrimary,
                        fontSize = 14.sp,
                        fontFamily = MiniPassFontFamily,
                        fontWeight = FontWeight.Normal,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(74.dp),
                    )
                    DesktopPasswordField(
                        value = state.confirmPassword,
                        onValueChange = viewModel::onConfirmPasswordChanged,
                        visible = state.isPasswordVisible,
                        enabled = !state.isSubmitting,
                        isError = state.errorMessage != null,
                        fontSize = 15.sp,
                        fontFamily = MiniPassFontFamily,
                        minHeight = 38.dp,
                        cornerRadius = 6.dp,
                        onSubmit = viewModel::onSubmitClicked,
                        modifier = Modifier.weight(1f)
                            .onPreviewKeyEvent { keyEvent ->
                                when {
                                    keyEvent.type == KeyEventType.KeyDown && (keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter) -> {
                                        viewModel.onSubmitClicked()
                                        true
                                    }
                                    keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.Escape -> {
                                        onCancel()
                                        true
                                    }
                                    else -> {
                                        false
                                    }
                                }
                            },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth()
                        .padding(start = 80.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LinearProgressIndicator(
                        progress = { state.passwordStrength.score / 100f },
                        color = strengthColour,
                        trackColor = divider,
                        modifier = Modifier.weight(1f)
                            .height(5.dp),
                    )
                    Text(
                        text = if (state.password.isEmpty()) {
                            "Min ${UnlockViewModel.MIN_MASTER_PASSWORD_LENGTH} chars"
                        } else {
                            "${state.passwordStrength.level.label} (${state.passwordStrength.entropyBits}b)"
                        },
                        color = if (state.password.isEmpty()) textMuted else strengthColour,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            // Status / error / info / lockout line
            Box(
                modifier = Modifier.fillMaxWidth()
                    .height(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    state.isSubmitting         -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = focusBorder,
                        )
                        Text(
                            text = if (state.isCreateMode) "Creating encrypted vault..." else "Unlocking vault...",
                            color = textMuted,
                            fontSize = 12.sp,
                        )
                    }

                    state.isLockedOut          -> Text(
                        text = "Too many attempts. Try again in ${state.lockoutRemainingSeconds}s",
                        color = danger,
                        fontSize = 12.sp,
                    )

                    state.errorMessage != null -> Text(
                        text = state.errorMessage.orEmpty(),
                        color = danger,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    state.infoMessage != null  -> Text(
                        text = state.infoMessage.orEmpty(),
                        color = focusBorder,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Bottom row: optional Restore Backup on left + Cancel / Submit on right
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.isCreateMode || state.isCorruptedError) {
                DesktopDialogButton(
                    text = "Restore Backup...",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = MiniPassFontFamily,
                    enabled = !state.isSubmitting,
                    onClick = {
                        chooseVaultBackupFile()?.let(viewModel::onRestoreBackupSelected)
                    },
                )
            } else {
                Spacer(Modifier.width(1.dp))
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DesktopDialogButton(
                    text = "Cancel",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = MiniPassFontFamily,
                    onClick = onCancel,
                    enabled = !state.isSubmitting,
                )
                DesktopDialogButton(
                    text = if (state.isCreateMode) "Create Vault" else "Unlock",
                    isPrimary = true,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = MiniPassFontFamily,
                    enabled = !state.isSubmitting && !state.isLockedOut,
                    onClick = viewModel::onSubmitClicked,
                )
            }
        }
    }
}

private fun chooseVaultBackupFile(): Path? {
    val dialog = FileDialog(
        null as Frame?,
        "Restore MiniPass Encrypted Vault (.mpass)",
        FileDialog.LOAD
    )
    dialog.isVisible = true
    val dir = dialog.directory ?: return null
    val file = dialog.file ?: return null
    return Path.of(
        dir,
        file
    )
}
