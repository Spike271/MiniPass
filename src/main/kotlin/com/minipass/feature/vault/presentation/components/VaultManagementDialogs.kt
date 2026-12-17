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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.minipass.core.ui.components.DesktopDialogButton
import com.minipass.core.ui.components.DesktopPasswordField
import com.minipass.core.ui.components.DesktopTextField
import com.minipass.core.ui.icons.MiniPassIcons
import com.minipass.core.ui.theme.LocalMiniPassPalette
import com.minipass.core.ui.theme.MiniPassMonoFontFamily
import com.minipass.feature.vault.domain.model.AutoLockTimeout
import com.minipass.feature.vault.domain.model.Category
import com.minipass.feature.vault.domain.model.PasswordStrength
import com.minipass.feature.vault.domain.model.PasswordStrengthLevel
import com.minipass.feature.vault.domain.model.ThemePreference
import java.awt.FileDialog
import java.awt.Frame
import java.nio.file.Path

@Composable
fun VaultSettingsDialog(
    themePreference: ThemePreference,
    autoLockTimeout: AutoLockTimeout,
    closeToTray: Boolean = true,
    categories: List<Category>,
    vaultPathDisplay: String,
    onSelectTheme: (ThemePreference) -> Unit,
    onSelectAutoLockTimeout: (AutoLockTimeout) -> Unit,
    onSelectCloseToTray: (Boolean) -> Unit = {},
    onAddCategory: (String) -> Unit,
    onRenameCategory: (Int, String) -> Unit,
    onDeleteCategory: (Int) -> Unit,
    onOpenChangeMasterPassword: () -> Unit,
    onExportEncryptedBackup: (Path) -> Unit,
    onExportPlaintextJson: (Path) -> Unit,
    onImportPlaintextJson: (Path) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalMiniPassPalette.current
    var newCategoryName by remember { mutableStateOf("") }
    var editingCategoryId by remember { mutableStateOf<Int?>(null) }
    var editingCategoryName by remember { mutableStateOf("") }
    var showPlaintextExportWarning by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.windowBg,
        title = {
            Text(
                text = "Vault & Settings",
                color = palette.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SectionLabel("Appearance")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ThemePreference.entries.forEach { pref ->
                        OptionChip(
                            text = pref.label,
                            selected = pref == themePreference,
                            onClick = { onSelectTheme(pref) },
                        )
                    }
                }

                SectionLabel("Auto-Lock After Inactivity")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AutoLockTimeout.entries.forEach { timeout ->
                        OptionChip(
                            text = timeout.label,
                            selected = timeout == autoLockTimeout,
                            onClick = { onSelectAutoLockTimeout(timeout) },
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectCloseToTray(!closeToTray) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Checkbox(
                        checked = closeToTray,
                        onCheckedChange = onSelectCloseToTray,
                        colors = CheckboxDefaults.colors(
                            checkedColor = palette.focusBorder,
                            uncheckedColor = palette.border,
                        ),
                    )
                    Text(
                        text = "Close to System Tray (keep vault unlocked until auto-lock)",
                        color = palette.textPrimary,
                        fontSize = 13.5.sp,
                    )
                }

                HorizontalDivider(color = palette.divider)

                SectionLabel("Security & Backup")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DesktopDialogButton(
                        text = "Change Master Password",
                        onClick = onOpenChangeMasterPassword,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DesktopDialogButton(
                        text = "Backup (.mpass)",
                        onClick = {
                            chooseSaveFile("Save Encrypted Vault Backup", "vault-backup.mpass")
                                ?.let(onExportEncryptedBackup)
                        },
                    )
                    DesktopDialogButton(
                        text = "Export JSON",
                        onClick = { showPlaintextExportWarning = true },
                    )
                    DesktopDialogButton(
                        text = "Import JSON",
                        onClick = {
                            chooseOpenFile("Import MiniPass JSON")
                                ?.let(onImportPlaintextJson)
                        },
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(text = "Vault Location:", color = palette.textMuted, fontSize = 12.sp)
                    Text(
                        text = vaultPathDisplay,
                        color = palette.textPrimary,
                        fontSize = 13.sp,
                        fontFamily = MiniPassMonoFontFamily,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.readOnlyBg, RoundedCornerShape(6.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }

                HorizontalDivider(color = palette.divider)

                SectionLabel("Categories")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DesktopTextField(
                        value = newCategoryName,
                        onValueChange = { newCategoryName = it },
                        placeholder = "New category name...",
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .background(palette.buttonBg, RoundedCornerShape(6.dp))
                            .border(1.dp, palette.border, RoundedCornerShape(6.dp))
                            .clickable {
                                if (newCategoryName.isNotBlank()) {
                                    onAddCategory(newCategoryName)
                                    newCategoryName = ""
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MiniPassIcons.Add,
                            contentDescription = "Add category",
                            tint = palette.addIcon,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    categories.forEach { cat ->
                        val isEditing = editingCategoryId == cat.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.canvasBg, RoundedCornerShape(3.dp))
                                .border(1.dp, palette.divider, RoundedCornerShape(3.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (isEditing) {
                                DesktopTextField(
                                    value = editingCategoryName,
                                    onValueChange = { editingCategoryName = it },
                                    minHeight = 26.dp,
                                    modifier = Modifier.weight(1f),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clickable {
                                            if (editingCategoryName.isNotBlank()) {
                                                onRenameCategory(cat.id, editingCategoryName)
                                            }
                                            editingCategoryId = null
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = MiniPassIcons.Check,
                                        contentDescription = "Save rename",
                                        tint = palette.focusBorder,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clickable { editingCategoryId = null },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = MiniPassIcons.Close,
                                        contentDescription = "Cancel rename",
                                        tint = palette.textMuted,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            } else {
                                Text(
                                    text = cat.name,
                                    color = palette.textPrimary,
                                    fontSize = 12.5.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clickable {
                                            editingCategoryId = cat.id
                                            editingCategoryName = cat.name
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = MiniPassIcons.Edit,
                                        contentDescription = "Rename ${cat.name}",
                                        tint = palette.editIcon,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                                if (categories.size > 1) {
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clickable { onDeleteCategory(cat.id) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = MiniPassIcons.Delete,
                                            contentDescription = "Delete ${cat.name}",
                                            tint = palette.danger,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            DesktopDialogButton(text = "Done", isPrimary = true, onClick = onDismiss)
        },
    )

    if (showPlaintextExportWarning) {
        AlertDialog(
            onDismissRequest = { showPlaintextExportWarning = false },
            containerColor = palette.windowBg,
            title = { Text("Export Unencrypted JSON?", color = palette.danger, fontSize = 15.sp) },
            text = {
                Text(
                    text = "Plaintext JSON contains ALL your passwords unencrypted. Only use this for migration and securely delete the file afterwards.",
                    color = palette.textPrimary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                DesktopDialogButton(
                    text = "Export Plaintext",
                    isDanger = true,
                    onClick = {
                        showPlaintextExportWarning = false
                        chooseSaveFile("Export Unencrypted JSON", "minipass-export.json")
                            ?.let(onExportPlaintextJson)
                    },
                )
            },
            dismissButton = {
                DesktopDialogButton(
                    text = "Cancel",
                    onClick = { showPlaintextExportWarning = false },
                )
            },
        )
    }
}

@Composable
fun ChangeMasterPasswordDialog(
    isSaving: Boolean,
    errorMessage: String?,
    onEvaluateStrength: (String) -> PasswordStrength,
    onSubmit: (current: String, next: String, confirm: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalMiniPassPalette.current
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }

    val strength = remember(next) { onEvaluateStrength(next) }
    val targetColour = when (strength.level) {
        PasswordStrengthLevel.WEAK -> Color(0xFFDC3545)
        PasswordStrengthLevel.GOOD -> Color(0xFFD9A300)
        PasswordStrengthLevel.EXCELLENT -> Color(0xFF28A745)
    }
    val strengthColour by animateColorAsState(targetColour)

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        containerColor = palette.windowBg,
        title = {
            Text(
                text = "Change Master Password",
                color = palette.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Current Master Password:", color = palette.textPrimary, fontSize = 12.5.sp)
                DesktopPasswordField(
                    value = current,
                    onValueChange = { current = it },
                    visible = visible,
                    enabled = !isSaving,
                    trailing = {
                        Box(
                            modifier = Modifier.size(24.dp).clickable { visible = !visible },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (visible) MiniPassIcons.VisibilityOff else MiniPassIcons.Visibility,
                                contentDescription = "Toggle visibility",
                                tint = palette.textMuted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                Text("New Master Password:", color = palette.textPrimary, fontSize = 12.5.sp)
                DesktopPasswordField(
                    value = next,
                    onValueChange = { next = it },
                    visible = visible,
                    enabled = !isSaving,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (next.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LinearProgressIndicator(
                            progress = { strength.score / 100f },
                            color = strengthColour,
                            trackColor = palette.divider,
                            modifier = Modifier.weight(1f).height(4.dp),
                        )
                        Text(
                            text = "${strength.level.label} (${strength.entropyBits}b)",
                            color = strengthColour,
                            fontSize = 11.sp,
                        )
                    }
                }

                Text("Confirm New Password:", color = palette.textPrimary, fontSize = 12.5.sp)
                DesktopPasswordField(
                    value = confirm,
                    onValueChange = { confirm = it },
                    visible = visible,
                    enabled = !isSaving,
                    modifier = Modifier.fillMaxWidth(),
                )

                errorMessage?.let { err ->
                    Text(text = err, color = palette.danger, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            DesktopDialogButton(
                text = if (isSaving) "Re-encrypting..." else "Update Password",
                isPrimary = true,
                enabled = !isSaving,
                onClick = { onSubmit(current, next, confirm) },
            )
        },
        dismissButton = {
            DesktopDialogButton(text = "Cancel", enabled = !isSaving, onClick = onDismiss)
        },
    )
}

@Composable
private fun SectionLabel(text: String) {
    val palette = LocalMiniPassPalette.current
    Text(
        text = text,
        color = palette.textPrimary,
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun OptionChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalMiniPassPalette.current
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .background(if (selected) palette.rowSelectedBg else palette.buttonBg, shape)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) palette.focusBorder else palette.border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = palette.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

private fun chooseSaveFile(title: String, defaultFileName: String): Path? {
    val dialog = FileDialog(null as Frame?, title, FileDialog.SAVE)
    dialog.file = defaultFileName
    dialog.isVisible = true
    val dir = dialog.directory ?: return null
    val file = dialog.file ?: return null
    return Path.of(dir, file)
}

private fun chooseOpenFile(title: String): Path? {
    val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
    dialog.isVisible = true
    val dir = dialog.directory ?: return null
    val file = dialog.file ?: return null
    return Path.of(dir, file)
}
