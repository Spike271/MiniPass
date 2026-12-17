package com.minipass.feature.vault.presentation.components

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minipass.core.ui.components.DesktopDialogButton
import com.minipass.core.ui.components.DesktopPasswordField
import com.minipass.core.ui.components.DesktopTextField
import com.minipass.core.ui.icons.MiniPassIcons
import com.minipass.core.ui.theme.LocalMiniPassPalette
import com.minipass.core.ui.theme.MiniPassMonoFontFamily
import com.minipass.feature.vault.domain.model.Category
import com.minipass.feature.vault.domain.model.EntryDraft
import com.minipass.feature.vault.domain.model.PasswordStrength
import com.minipass.feature.vault.domain.model.PasswordStrengthLevel

@Composable
fun EntryEditorDialog(
    initialDraft: EntryDraft,
    categories: List<Category>,
    externalError: String? = null,
    onGeneratePassword: () -> String,
    onEvaluateStrength: (String) -> PasswordStrength,
    onSave: (EntryDraft) -> Unit,
    onDismiss: () -> Unit,
) {
    (val windowBg, val inputBg, val buttonBg, val border, val divider, val textPrimary, val textMuted, val danger) = LocalMiniPassPalette.current
    val labelWidth = 74.dp

    var categoryId by remember(initialDraft) { mutableStateOf(initialDraft.categoryId) }
    var categoryMenuExpanded by remember { mutableStateOf(false) }
    var title by remember(initialDraft) { mutableStateOf(initialDraft.title) }
    var username by remember(initialDraft) { mutableStateOf(initialDraft.username) }
    var password by remember(initialDraft) { mutableStateOf(initialDraft.password) }
    var url by remember(initialDraft) { mutableStateOf(initialDraft.url) }
    var notes by remember(initialDraft) { mutableStateOf(initialDraft.notes) }
    var passwordVisible by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }
    var showDiscardConfirm by remember { mutableStateOf(false) }

    val isDirty = categoryId != initialDraft.categoryId ||
        title != initialDraft.title ||
        username != initialDraft.username ||
        password != initialDraft.password ||
        url != initialDraft.url ||
        notes != initialDraft.notes

    val requestClose = {
        if (isDirty) {
            showDiscardConfirm = true
        } else {
            onDismiss()
        }
    }

    (val score, val level, val entropyBits) = remember(password) { onEvaluateStrength(password) }
    val targetStrengthColour = when (level) {
        PasswordStrengthLevel.WEAK -> Color(0xFFDC3545)
        PasswordStrengthLevel.GOOD -> Color(0xFFD9A300)
        PasswordStrengthLevel.EXCELLENT -> Color(0xFF28A745)
    }
    val strengthColour by animateColorAsState(targetStrengthColour)

    val selectedCategoryName = categories.firstOrNull { it.id == categoryId }?.name
        ?: categories.firstOrNull()?.name
        ?: "Personal"

    AlertDialog(
        onDismissRequest = requestClose,
        containerColor = windowBg,
        title = {
            Text(
                text = if (initialDraft.id == null) "Add New Entry" else "Edit Entry",
                color = textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LabeledRow(label = "Category:", labelWidth = labelWidth) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(30.dp)
                                .background(inputBg, RoundedCornerShape(2.dp))
                                .border(1.dp,
                                        border, RoundedCornerShape(2.dp))
                                .clickable { categoryMenuExpanded = true }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(selectedCategoryName, color = textPrimary, fontSize = 13.sp)
                            Icon(
                                imageVector = MiniPassIcons.ArrowDropDown,
                                contentDescription = "Select category",
                                tint = textMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = categoryMenuExpanded,
                            onDismissRequest = { categoryMenuExpanded = false },
                            containerColor = buttonBg,
                        ) {
                            categories.forEach { (val id, val name) ->
                                DropdownMenuItem(
                                    text = { Text(name, color = textPrimary, fontSize = 13.sp) },
                                    onClick = {
                                        categoryId = id
                                        categoryMenuExpanded = false
                                    },
                                )
                            }
                        }
                    }
                }

                LabeledRow(label = "Title:", labelWidth = labelWidth) {
                    DesktopTextField(
                        value = title,
                        onValueChange = {
                            title = it
                            validationError = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                LabeledRow(label = "Username:", labelWidth = labelWidth) {
                    DesktopTextField(
                        value = username,
                        onValueChange = { username = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                LabeledRow(label = "Password:", labelWidth = labelWidth) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            DesktopPasswordField(
                                value = password,
                                onValueChange = {
                                    password = it
                                    validationError = null
                                },
                                visible = passwordVisible,
                                fontFamily = if (passwordVisible) MiniPassMonoFontFamily else com.minipass.core.ui.theme.MiniPassFontFamily,
                                modifier = Modifier.weight(1f),
                            )
                            CompactIconSquare(
                                icon = if (passwordVisible) MiniPassIcons.VisibilityOff else MiniPassIcons.Visibility,
                                contentDescription = if (passwordVisible) "Hide password" else "Show password",
                                onClick = { passwordVisible = !passwordVisible },
                            )
                            CompactIconSquare(
                                icon = MiniPassIcons.Dice,
                                contentDescription = "Generate strong password",
                                onClick = {
                                    password = onGeneratePassword()
                                    validationError = null
                                },
                            )
                        }
                        if (password.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                LinearProgressIndicator(
                                    progress = { score / 100f },
                                    color = strengthColour,
                                    trackColor = divider,
                                    modifier = Modifier.weight(1f).height(4.dp),
                                )
                                Text(
                                    text = "${level.label} (${entropyBits}b)",
                                    color = strengthColour,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }

                LabeledRow(label = "URL:", labelWidth = labelWidth) {
                    DesktopTextField(
                        value = url,
                        onValueChange = { url = it },
                        monospace = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                LabeledRow(label = "Notes:", labelWidth = labelWidth, alignTop = true) {
                    DesktopTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth().height(72.dp),
                    )
                }

                val displayedError = validationError ?: externalError
                displayedError?.let { error ->
                    Text(
                        text = error,
                        color = danger,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(start = labelWidth + 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            DesktopDialogButton(
                text = if (initialDraft.id == null) "Save Entry" else "Save Changes",
                isPrimary = true,
                onClick = {
                    if (title.isBlank() || password.isBlank()) {
                        validationError = "Title and Password cannot be empty."
                    } else {
                        onSave(
                            EntryDraft(
                                id = initialDraft.id,
                                categoryId = categoryId,
                                title = title,
                                username = username,
                                password = password,
                                url = url,
                                notes = notes,
                            ),
                        )
                    }
                },
            )
        },
        dismissButton = {
            DesktopDialogButton(text = "Cancel", onClick = requestClose)
        },
    )

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            containerColor = windowBg,
            title = { Text("Discard Unsaved Changes?", color = textPrimary, fontSize = 15.sp) },
            text = {
                Text(
                    text = "You have unsaved changes in this entry. Discard them?",
                    color = textPrimary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                DesktopDialogButton(
                    text = "Discard",
                    isDanger = true,
                    onClick = {
                        showDiscardConfirm = false
                        onDismiss()
                    },
                )
            },
            dismissButton = {
                DesktopDialogButton(
                    text = "Keep Editing",
                    onClick = { showDiscardConfirm = false },
                )
            },
        )
    }
}

@Composable
private fun LabeledRow(
    label: String,
    labelWidth: androidx.compose.ui.unit.Dp,
    alignTop: Boolean = false,
    content: @Composable () -> Unit,
) {
    val palette = LocalMiniPassPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = if (alignTop) Alignment.Top else Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            color = palette.textPrimary,
            fontSize = 13.sp,
            textAlign = TextAlign.End,
            modifier = Modifier
                .width(labelWidth)
                .padding(top = if (alignTop) 6.dp else 0.dp),
        )
        Box(modifier = Modifier.weight(1f)) {
            content()
        }
    }
}

@Composable
private fun CompactIconSquare(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    (val buttonBg, val border, val textPrimary) = LocalMiniPassPalette.current
    Box(
        modifier = Modifier
            .size(32.dp)
            .background(buttonBg, RoundedCornerShape(6.dp))
            .border(1.dp,
                    border, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = textPrimary,
            modifier = Modifier.size(16.dp),
        )
    }
}
