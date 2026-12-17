package com.minipass.feature.vault.presentation

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.minipass.core.ui.components.DesktopDialogButton
import com.minipass.core.ui.components.DesktopTextField
import com.minipass.core.ui.components.DesktopToolbarButton
import com.minipass.core.ui.components.HorizontalSplitPane
import com.minipass.core.ui.icons.MiniPassIcons
import com.minipass.core.ui.theme.LocalMiniPassPalette
import com.minipass.core.ui.theme.MiniPassFontFamily
import com.minipass.core.ui.theme.MiniPassMonoFontFamily
import com.minipass.core.util.RelativeTimeFormatter
import com.minipass.feature.generator.presentation.PasswordGeneratorDialog
import com.minipass.feature.vault.domain.model.Category
import com.minipass.feature.vault.domain.model.VaultEntry
import com.minipass.feature.vault.presentation.components.ChangeMasterPasswordDialog
import com.minipass.feature.vault.presentation.components.EntryEditorDialog
import com.minipass.feature.vault.presentation.components.VaultSettingsDialog
import org.koin.compose.viewmodel.koinViewModel
import java.awt.FileDialog
import java.awt.Frame
import java.nio.file.Path
import androidx.compose.foundation.lazy.grid.items as gridItems

@Composable
fun VaultScreen(
    onRegisterFocusAutoLockCheck: ((() -> Unit)?) -> Unit = {},
    onRegisterTrayHideHandler: ((() -> Unit)?) -> Unit = {},
    viewModel: VaultViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    (val windowBg, val canvasBg, val buttonBg, val border, val divider, val focusBorder, val onPrimary, val textPrimary, val textMuted, val danger, val statusGreen, val removeIcon) = LocalMiniPassPalette.current
    val searchFocusRequester = remember { FocusRequester() }
    var searchFocused by remember { mutableStateOf(false) }
    var isGridView by remember { mutableStateOf(false) }
    var showExportMenu by remember { mutableStateOf(false) }
    var showPlaintextExportConfirm by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }

    DisposableEffect(viewModel) {
        onRegisterFocusAutoLockCheck { viewModel.checkAutoLockNow() }
        onRegisterTrayHideHandler { viewModel.onHiddenToTray() }
        onDispose {
            onRegisterFocusAutoLockCheck(null)
            onRegisterTrayHideHandler(null)
        }
    }

    val modalOpen = state.editorDraft != null || state.showPasswordGenerator || state.showSettingsDialog || state.showChangeMasterPasswordDialog || state.pendingPermanentDeleteEntry != null || state.showEmptyTrashConfirm || showPlaintextExportConfirm || showAboutDialog

    Row(
        modifier = Modifier.fillMaxSize()
            .background(windowBg)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type == PointerEventType.Press || event.type == PointerEventType.Scroll) {
                            viewModel.onUserActivity()
                        }
                    }
                }
            }
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                viewModel.onUserActivity()
                if (modalOpen) return@onPreviewKeyEvent false

                val cmd = keyEvent.isCtrlPressed || keyEvent.isMetaPressed
                val selected = state.selectedEntry
                when {
                    cmd && keyEvent.key == Key.F                                                                         -> {
                        try {
                            searchFocusRequester.requestFocus()
                        } catch (_: Throwable) { // Ignore if search box not yet laid out.
                        }
                        true
                    }

                    cmd && keyEvent.key == Key.N                                                                         -> {
                        viewModel.onOpenAddDialog()
                        true
                    }

                    cmd && keyEvent.key == Key.L                                                                         -> {
                        viewModel.onLockClicked()
                        true
                    }

                    cmd && keyEvent.isShiftPressed && keyEvent.key == Key.C && !searchFocused && selected != null        -> {
                        viewModel.onCopyUsername(selected)
                        true
                    }

                    cmd && keyEvent.key == Key.C && !searchFocused && selected != null                                   -> {
                        viewModel.onCopyPassword(selected)
                        true
                    }

                    keyEvent.key == Key.DirectionDown                                                                    -> {
                        viewModel.onSelectAdjacentEntry(+1)
                        true
                    }

                    keyEvent.key == Key.DirectionUp                                                                      -> {
                        viewModel.onSelectAdjacentEntry(-1)
                        true
                    }

                    (keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter) && !searchFocused && selected != null -> {
                        if (!selected.isTrashed) {
                            viewModel.onOpenEditDialog(selected)
                        }
                        true
                    }

                    keyEvent.key == Key.Delete && !searchFocused && selected != null                                     -> {
                        viewModel.onRequestRemove(selected)
                        true
                    }

                    else                                                                                                 -> false
                }
            },
    ) { // Left Navigation Sidebar
        VaultSidebar(
            categories = state.categories,
            selectedCategoryId = state.selectedCategoryId,
            showingTrash = state.showingTrash,
            trashedCount = state.trashedCount,
            onSelectAllEntries = { viewModel.onCategoryFilterSelected(null) },
            onSelectCategory = { viewModel.onCategoryFilterSelected(it) },
            onSelectTrash = viewModel::onSelectTrashView,
            onOpenSettings = viewModel::onOpenSettings,
            onOpenAbout = { showAboutDialog = true },
            onLockVault = { viewModel.onLockClicked() },
        )

        // Vertical separator between sidebar and main content
        Box(
            modifier = Modifier.width(1.dp)
                .fillMaxHeight()
                .background(divider),
        )

        // Main Workspace (Right of Sidebar)
        Column(
            modifier = Modifier.weight(1f)
                .fillMaxHeight()
                .padding(
                    horizontal = 14.dp,
                    vertical = 12.dp
                ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) { // Top Action Toolbar: + Add | Generate | Import | Export --- Search | List/Grid
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DesktopToolbarButton(
                    text = "Add",
                    icon = MiniPassIcons.Add,
                    iconTint = onPrimary,
                    isPrimary = true,
                    onClick = viewModel::onOpenAddDialog,
                )
                DesktopToolbarButton(
                    text = "Generate",
                    icon = MiniPassIcons.Key,
                    iconTint = textPrimary,
                    onClick = viewModel::onOpenPasswordGenerator,
                )

                Box(
                    modifier = Modifier.padding(horizontal = 2.dp)
                        .width(1.dp)
                        .height(22.dp)
                        .background(divider),
                )

                DesktopToolbarButton(
                    text = "Import",
                    icon = MiniPassIcons.Upload,
                    iconTint = textPrimary,
                    onClick = {
                        chooseOpenFile("Import MiniPass JSON")?.let(viewModel::onImportPlaintextJson)
                    },
                )

                Box {
                    DesktopToolbarButton(
                        text = "Export",
                        icon = MiniPassIcons.Download,
                        iconTint = textPrimary,
                        onClick = { showExportMenu = true },
                    )
                    DropdownMenu(
                        expanded = showExportMenu,
                        onDismissRequest = { showExportMenu = false },
                        containerColor = buttonBg,
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "Encrypted Backup (.mpass)",
                                    color = textPrimary,
                                    fontSize = 13.sp
                                )
                            },
                            onClick = {
                                showExportMenu = false
                                chooseSaveFile(
                                    "Save Encrypted Vault Backup",
                                    "vault-backup.mpass"
                                )?.let(viewModel::onExportEncryptedBackup)
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "Plaintext JSON...",
                                    color = danger,
                                    fontSize = 13.sp
                                )
                            },
                            onClick = {
                                showExportMenu = false
                                showPlaintextExportConfirm = true
                            },
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                DesktopTextField(
                    value = state.searchQuery,
                    onValueChange = viewModel::onSearchQueryChanged,
                    placeholder = "Search entries...  (Ctrl + F)",
                    minHeight = 34.dp,
                    cornerRadius = 8.dp,
                    leading = {
                        Icon(
                            imageVector = MiniPassIcons.Search,
                            contentDescription = null,
                            tint = textMuted,
                            modifier = Modifier.size(15.dp),
                        )
                    },
                    trailing = {
                        if (state.searchQuery.isNotEmpty()) {
                            Box(
                                modifier = Modifier.size(20.dp)
                                    .clickable { viewModel.onSearchQueryChanged("") },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = MiniPassIcons.Close,
                                    contentDescription = "Clear search",
                                    tint = textMuted,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    },
                    modifier = Modifier.width(240.dp)
                        .focusRequester(searchFocusRequester)
                        .onFocusChanged { searchFocused = it.hasFocus },
                )

                // Segmented List / Grid toggle
                Row(
                    modifier = Modifier.height(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(buttonBg)
                        .border(
                            1.dp,
                            border,
                            RoundedCornerShape(8.dp)
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ViewToggleSegment(
                        icon = MiniPassIcons.ListRows,
                        contentDescription = "List view",
                        selected = !isGridView,
                        onClick = { isGridView = false },
                    )
                    ViewToggleSegment(
                        icon = MiniPassIcons.Grid,
                        contentDescription = "Grid view",
                        selected = isGridView,
                        onClick = { isGridView = true },
                    )
                }
            }

            // Contextual Trash actions bar when viewing Trash
            if (state.showingTrash) {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .background(
                            canvasBg,
                            RoundedCornerShape(8.dp)
                        )
                        .border(
                            1.dp,
                            border,
                            RoundedCornerShape(8.dp)
                        )
                        .padding(
                            horizontal = 10.dp,
                            vertical = 6.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Trash (${state.trashedCount})",
                        color = textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.weight(1f))
                    DesktopToolbarButton(
                        text = "Restore",
                        icon = MiniPassIcons.Restore,
                        iconTint = onPrimary,
                        isPrimary = true,
                        enabled = state.selectedEntry != null,
                        onClick = { viewModel.onRestoreFromTrash() },
                    )
                    DesktopToolbarButton(
                        text = "Delete Forever",
                        icon = MiniPassIcons.Close,
                        iconTint = removeIcon,
                        enabled = state.selectedEntry != null,
                        onClick = { viewModel.onRequestRemove() },
                    )
                    DesktopToolbarButton(
                        text = "Empty Trash",
                        icon = MiniPassIcons.Delete,
                        iconTint = danger,
                        enabled = state.trashedCount > 0,
                        onClick = viewModel::onRequestEmptyTrash,
                    )
                }
            }

            if (state.isLoading) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth()
                        .height(2.dp),
                    color = focusBorder,
                    trackColor = divider,
                )
            }

            state.errorMessage?.let { error ->
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .background(
                            danger.copy(alpha = 0.14f),
                            RoundedCornerShape(8.dp)
                        )
                        .border(
                            1.dp,
                            danger.copy(alpha = 0.45f),
                            RoundedCornerShape(8.dp)
                        )
                        .padding(
                            horizontal = 12.dp,
                            vertical = 6.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = error,
                        color = danger,
                        fontSize = 12.5.sp,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = viewModel::onDismissError) {
                        Text(
                            "Dismiss",
                            color = danger,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            // Main Split Pane: Entries Table/Grid (left) + Entry Details Card (right)
            HorizontalSplitPane(
                modifier = Modifier.weight(1f)
                    .fillMaxWidth(),
                initialSplitFraction = 0.68f,
                left = {
                    EntriesPane(
                        entries = state.filteredEntries,
                        isGridView = isGridView,
                        showingTrash = state.showingTrash,
                        hasAnyActiveEntries = state.entries.any { !it.isTrashed },
                        selectedEntryId = state.selectedEntryId,
                        revealedPasswords = state.revealedPasswords,
                        sortColumn = state.sortColumn,
                        sortAscending = state.sortAscending,
                        onSortBy = viewModel::onSortBy,
                        onSelectEntry = viewModel::onSelectEntry,
                        onAddEntry = viewModel::onOpenAddDialog,
                        onEditEntry = { viewModel.onOpenEditDialog(it) },
                        onRestoreEntry = { viewModel.onRestoreFromTrash(it) },
                        onRemoveEntry = { viewModel.onRequestRemove(it) },
                        onCopyUsername = viewModel::onCopyUsername,
                        onCopyPassword = viewModel::onCopyPassword,
                        onToggleReveal = viewModel::onToggleRevealPassword,
                    )
                },
                right = {
                    val selected = state.selectedEntry
                    EntryDetailsPanel(
                        entry = selected,
                        isPasswordRevealed = selected != null && state.revealedPasswords.containsKey(selected.id),
                        onEdit = { selected?.let { viewModel.onOpenEditDialog(it) } },
                        onTrashOrDelete = { selected?.let { viewModel.onRequestRemove(it) } },
                        onRestore = { selected?.let { viewModel.onRestoreFromTrash(it) } },
                        onCopyUsername = { selected?.let(viewModel::onCopyUsername) },
                        onCopyPassword = { selected?.let(viewModel::onCopyPassword) },
                        onCopyUrl = { selected?.let(viewModel::onCopyUrl) },
                        onToggleReveal = { selected?.let(viewModel::onToggleRevealPassword) },
                        onCopyHistoryPassword = { historyId ->
                            selected?.let { entry ->
                                viewModel.onCopyHistoryPassword(
                                    entry.id,
                                    historyId
                                )
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                },
            )

            // Bottom status bar
            Row(
                modifier = Modifier.fillMaxWidth()
                    .padding(
                        horizontal = 2.dp,
                        vertical = 2.dp
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier.size(8.dp)
                            .clip(CircleShape)
                            .background(statusGreen),
                    )
                    Text(
                        text = state.statusMessage,
                        color = textMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = MiniPassIcons.Lock,
                        contentDescription = null,
                        tint = textMuted,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = "Auto-lock: ${state.autoLockTimeout.label}",
                        color = textMuted,
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }

    state.editorDraft?.let { draft ->
        EntryEditorDialog(
            initialDraft = draft,
            categories = state.categories,
            externalError = state.errorMessage,
            onGeneratePassword = viewModel::onGenerateQuickPassword,
            onEvaluateStrength = viewModel::evaluatePasswordStrength,
            onSave = viewModel::onSaveDraft,
            onDismiss = viewModel::onDismissEditor,
        )
    }

    if (state.showPasswordGenerator) {
        PasswordGeneratorDialog(
            onDismiss = viewModel::onDismissPasswordGenerator,
            onCopied = viewModel::onExternalStatusMessage,
            onClipboardCleared = { viewModel.onExternalStatusMessage("Clipboard cleared.") },
        )
    }

    if (state.showSettingsDialog) {
        VaultSettingsDialog(
            themePreference = state.themePreference,
            autoLockTimeout = state.autoLockTimeout,
            closeToTray = state.closeToTray,
            categories = state.categories,
            vaultPathDisplay = state.vaultPathDisplay,
            onSelectTheme = viewModel::onSelectTheme,
            onSelectAutoLockTimeout = viewModel::onSelectAutoLockTimeout,
            onSelectCloseToTray = viewModel::onSelectCloseToTray,
            onAddCategory = viewModel::onAddCategory,
            onRenameCategory = viewModel::onRenameCategory,
            onDeleteCategory = viewModel::onDeleteCategory,
            onOpenChangeMasterPassword = viewModel::onOpenChangeMasterPassword,
            onExportEncryptedBackup = viewModel::onExportEncryptedBackup,
            onExportPlaintextJson = viewModel::onExportPlaintextJson,
            onImportPlaintextJson = viewModel::onImportPlaintextJson,
            onDismiss = viewModel::onDismissSettings,
        )
    }

    if (state.showChangeMasterPasswordDialog) {
        ChangeMasterPasswordDialog(
            isSaving = state.isChangingPassword,
            errorMessage = state.changePasswordError,
            onEvaluateStrength = viewModel::evaluatePasswordStrength,
            onSubmit = viewModel::onSubmitChangeMasterPassword,
            onDismiss = viewModel::onDismissChangeMasterPassword,
        )
    }

    state.pendingPermanentDeleteEntry?.let { target ->
        AlertDialog(
            onDismissRequest = viewModel::onCancelPermanentDelete,
            containerColor = windowBg,
            title = {
                Text(
                    "Delete Permanently?",
                    color = danger,
                    fontSize = 16.sp
                )
            },
            text = {
                Text(
                    text = "Permanently delete '${target.title}'? This cannot be undone.",
                    color = textPrimary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                DesktopDialogButton(
                    text = "Delete Forever",
                    isDanger = true,
                    onClick = viewModel::onConfirmPermanentDelete,
                )
            },
            dismissButton = {
                DesktopDialogButton(
                    text = "Cancel",
                    onClick = viewModel::onCancelPermanentDelete,
                )
            },
        )
    }

    if (state.showEmptyTrashConfirm) {
        AlertDialog(
            onDismissRequest = viewModel::onCancelEmptyTrash,
            containerColor = windowBg,
            title = {
                Text(
                    "Empty Trash?",
                    color = danger,
                    fontSize = 16.sp
                )
            },
            text = {
                Text(
                    text = "Permanently delete all ${state.trashedCount} item(s) in Trash? This cannot be undone.",
                    color = textPrimary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                DesktopDialogButton(
                    text = "Empty Trash",
                    isDanger = true,
                    onClick = viewModel::onConfirmEmptyTrash,
                )
            },
            dismissButton = {
                DesktopDialogButton(
                    text = "Cancel",
                    onClick = viewModel::onCancelEmptyTrash,
                )
            },
        )
    }

    if (showPlaintextExportConfirm) {
        AlertDialog(
            onDismissRequest = { showPlaintextExportConfirm = false },
            containerColor = windowBg,
            title = {
                Text(
                    "Export Unencrypted JSON?",
                    color = danger,
                    fontSize = 15.sp
                )
            },
            text = {
                Text(
                    text = "Plaintext JSON contains ALL your passwords unencrypted. Only use this for migration and securely delete the file afterwards.",
                    color = textPrimary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                DesktopDialogButton(
                    text = "Export Plaintext",
                    isDanger = true,
                    onClick = {
                        showPlaintextExportConfirm = false
                        chooseSaveFile(
                            "Export Unencrypted JSON",
                            "minipass-export.json"
                        )?.let(viewModel::onExportPlaintextJson)
                    },
                )
            },
            dismissButton = {
                DesktopDialogButton(
                    text = "Cancel",
                    onClick = { showPlaintextExportConfirm = false },
                )
            },
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            containerColor = windowBg,
            title = {
                Text(
                    "About MiniPass",
                    color = textPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "MiniPass v2.0.0",
                        color = textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "100% offline, zero-network desktop password manager built with Kotlin, Compose Multiplatform, and JDK 25.",
                        color = textMuted,
                        fontSize = 12.5.sp,
                    )
                    Text(
                        text = "• Argon2id (64 MiB, 3 iterations) + AES-256-GCM\n• Ephemeral RAM secret sealing & wall-clock auto-lock\n• JDK 25 FFM concealed clipboard & DWM dark title bar",
                        color = textPrimary,
                        fontSize = 12.sp,
                    )
                }
            },
            confirmButton = {
                DesktopDialogButton(
                    text = "OK",
                    isPrimary = true,
                    onClick = { showAboutDialog = false })
            },
        )
    }
}

@Composable
private fun VaultSidebar(
    categories: List<Category>,
    selectedCategoryId: Int?,
    showingTrash: Boolean,
    trashedCount: Int,
    onSelectAllEntries: () -> Unit,
    onSelectCategory: (Int) -> Unit,
    onSelectTrash: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    onLockVault: () -> Unit,
) {
    (val sidebarBg, val divider, val primaryBg, val onPrimary, val textPrimary, val lockIcon) = LocalMiniPassPalette.current
    Column(
        modifier = Modifier.width(188.dp)
            .fillMaxHeight()
            .background(sidebarBg)
            .padding(
                horizontal = 10.dp,
                vertical = 14.dp
            ),
    ) { // Brand Header
        Row(
            modifier = Modifier.fillMaxWidth()
                .padding(
                    horizontal = 6.dp,
                    vertical = 4.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier.size(26.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(primaryBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MiniPassIcons.Lock,
                    contentDescription = null,
                    tint = onPrimary,
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = "MiniPass",
                color = textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        Spacer(Modifier.height(14.dp))

        // Scrollable primary navigation (All Entries, Categories, Trash)
        Column(
            modifier = Modifier.weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            SidebarNavItem(
                label = "All Entries",
                icon = MiniPassIcons.Grid,
                selected = !showingTrash && selectedCategoryId == null,
                onClick = onSelectAllEntries,
            )
            categories.forEach { (val id, val name) ->
                SidebarNavItem(
                    label = name,
                    icon = categoryIconFor(name),
                    selected = !showingTrash && selectedCategoryId == id,
                    onClick = { onSelectCategory(id) },
                )
            }
            SidebarNavItem(
                label = if (trashedCount > 0) "Trash ($trashedCount)" else "Trash",
                icon = MiniPassIcons.Delete,
                selected = showingTrash,
                onClick = onSelectTrash,
            )
        }

        HorizontalDivider(
            color = divider,
            modifier = Modifier.padding(vertical = 8.dp)
        )

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SidebarNavItem(
                label = "Settings",
                icon = MiniPassIcons.Settings,
                selected = false,
                onClick = onOpenSettings,
            )
            SidebarNavItem(
                label = "About",
                icon = MiniPassIcons.Info,
                selected = false,
                onClick = onOpenAbout,
            )
            SidebarNavItem(
                label = "Lock Vault",
                icon = MiniPassIcons.Lock,
                iconTint = lockIcon,
                selected = false,
                onClick = onLockVault,
            )
        }
    }
}

@Composable
private fun SidebarNavItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    iconTint: Color? = null,
    onClick: () -> Unit,
) {
    (val isDark, val rowHoverBg, val primaryBg, val onPrimary, val pillSelectedBg, val textPrimary, val textMuted) = LocalMiniPassPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val shape = RoundedCornerShape(8.dp)

    val bg = when {
        selected -> pillSelectedBg
        hovered  -> rowHoverBg
        else     -> Color.Transparent
    }
    val effectiveIconTint = when {
        iconTint != null    -> iconTint
        selected && !isDark -> primaryBg
        selected            -> onPrimary
        else                -> textMuted
    }
    val textColor = when {
        selected && !isDark -> primaryBg
        selected            -> onPrimary
        else                -> textPrimary
    }

    Row(
        modifier = Modifier.fillMaxWidth()
            .height(34.dp)
            .clip(shape)
            .background(
                bg,
                shape
            )
            .hoverable(interactionSource)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = effectiveIconTint,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            color = textColor,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun categoryIconFor(name: String): ImageVector = when (name.trim()
    .lowercase()) {
    "personal"           -> MiniPassIcons.Person
    "work"               -> MiniPassIcons.Work
    "banking", "finance" -> MiniPassIcons.Banking
    "email", "mail"      -> MiniPassIcons.Mail
    else                 -> MiniPassIcons.Folder
}

@Composable
private fun ViewToggleSegment(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    (val primaryBg, val onPrimary, val textMuted) = LocalMiniPassPalette.current
    Box(
        modifier = Modifier.width(34.dp)
            .fillMaxHeight()
            .background(if (selected) primaryBg else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (selected) onPrimary else textMuted,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun EntriesPane(
    entries: List<VaultEntry>,
    isGridView: Boolean,
    showingTrash: Boolean,
    hasAnyActiveEntries: Boolean,
    selectedEntryId: Int?,
    revealedPasswords: Map<Int, String>,
    sortColumn: SortColumn?,
    sortAscending: Boolean,
    onSortBy: (SortColumn) -> Unit,
    onSelectEntry: (Int?) -> Unit,
    onAddEntry: () -> Unit,
    onEditEntry: (VaultEntry) -> Unit,
    onRestoreEntry: (VaultEntry) -> Unit,
    onRemoveEntry: (VaultEntry) -> Unit,
    onCopyUsername: (VaultEntry) -> Unit,
    onCopyPassword: (VaultEntry) -> Unit,
    onToggleReveal: (VaultEntry) -> Unit,
) {
    (val canvasBg, val headerBg, val border, val divider, val onPrimary, val textPrimary, val textMuted) = LocalMiniPassPalette.current
    val cardShape = RoundedCornerShape(10.dp)

    Column(
        modifier = Modifier.fillMaxSize()
            .clip(cardShape)
            .background(
                canvasBg,
                cardShape
            )
            .border(
                1.dp,
                border,
                cardShape
            ),
    ) {
        if (!isGridView) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .height(38.dp)
                    .background(headerBg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.width(42.dp)
                        .fillMaxHeight()
                        .clickable(enabled = selectedEntryId != null) { onSelectEntry(null) },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier.size(15.dp)
                            .border(
                                1.2.dp,
                                border,
                                RoundedCornerShape(3.dp)
                            ),
                    )
                }
                TableHeaderCell(
                    title = "Title",
                    weight = 1.05f,
                    sortState = if (sortColumn == SortColumn.TITLE) sortAscending else null,
                    onClick = { onSortBy(SortColumn.TITLE) },
                )
                TableHeaderCell(
                    title = "Username",
                    weight = 1.05f,
                    sortState = if (sortColumn == SortColumn.USERNAME) sortAscending else null,
                    onClick = { onSortBy(SortColumn.USERNAME) },
                )
                TableHeaderCell(
                    title = "URL",
                    weight = 1.05f,
                    sortState = if (sortColumn == SortColumn.URL) sortAscending else null,
                    onClick = { onSortBy(SortColumn.URL) },
                )
                TableHeaderCell(
                    title = "Password",
                    weight = 0.95f,
                    sortState = null,
                    onClick = null,
                )
                TableHeaderCell(
                    title = "Category",
                    weight = 0.90f,
                    sortState = if (sortColumn == SortColumn.CATEGORY) sortAscending else null,
                    onClick = { onSortBy(SortColumn.CATEGORY) },
                )
            }
            HorizontalDivider(color = divider)
        }

        if (entries.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize()
                    .background(canvasBg),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    Icon(
                        imageVector = MiniPassIcons.Lock,
                        contentDescription = null,
                        tint = textMuted.copy(alpha = 0.55f),
                        modifier = Modifier.size(46.dp),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = when {
                            showingTrash        -> "Trash is empty"
                            hasAnyActiveEntries -> "No entries match your filter"
                            else                -> "Your vault is empty"
                        },
                        color = textPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = when {
                            showingTrash        -> "Deleted items appear here until permanently removed."
                            hasAnyActiveEntries -> "Try clearing your search or selecting another category."
                            else                -> "Add your first entry to get started"
                        },
                        color = textMuted,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                    )
                    if (!showingTrash && !hasAnyActiveEntries) {
                        Spacer(Modifier.height(8.dp))
                        DesktopToolbarButton(
                            text = "Add Entry",
                            icon = MiniPassIcons.Add,
                            iconTint = onPrimary,
                            isPrimary = true,
                            onClick = onAddEntry,
                        )
                    }
                }
            }
        } else if (isGridView) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 210.dp),
                modifier = Modifier.fillMaxSize()
                    .background(canvasBg),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                gridItems(
                    entries,
                    key = { it.id }) { entry ->
                    EntryGridCard(
                        entry = entry,
                        isSelected = entry.id == selectedEntryId,
                        revealedPassword = revealedPasswords[entry.id],
                        onSelect = { onSelectEntry(entry.id) },
                        onEdit = { onEditEntry(entry) },
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize()
                    .background(canvasBg),
            ) {
                items(
                    entries,
                    key = { it.id }) { entry ->
                    EntryTableRow(
                        entry = entry,
                        isSelected = entry.id == selectedEntryId,
                        revealedPassword = revealedPasswords[entry.id],
                        onSelect = { onSelectEntry(entry.id) },
                        onEdit = { onEditEntry(entry) },
                        onRestore = { onRestoreEntry(entry) },
                        onRemove = { onRemoveEntry(entry) },
                        onCopyUsername = { onCopyUsername(entry) },
                        onCopyPassword = { onCopyPassword(entry) },
                        onToggleReveal = { onToggleReveal(entry) },
                    )
                }
            }
        }
    }
}

@Composable
private fun EntryGridCard(
    entry: VaultEntry,
    isSelected: Boolean,
    revealedPassword: String?,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
) {
    (val readOnlyBg, val rowSelectedBg, val border, val focusBorder, val textPrimary, val textMuted) = LocalMiniPassPalette.current
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier = Modifier.fillMaxWidth()
            .clip(shape)
            .background(
                if (isSelected) rowSelectedBg else readOnlyBg,
                shape
            )
            .border(
                if (isSelected) 1.5.dp else 1.dp,
                if (isSelected) focusBorder else border,
                shape
            )
            .combinedClickable(
                onClick = onSelect,
                onDoubleClick = {
                    onSelect()
                    if (!entry.isTrashed) onEdit()
                },
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = categoryIconFor(entry.categoryName),
                contentDescription = null,
                tint = focusBorder,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = entry.title,
                color = textPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = entry.username.ifBlank { "No username" },
            color = textMuted,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = revealedPassword ?: "••••••••",
            color = textMuted,
            fontSize = 13.sp,
            fontFamily = MiniPassMonoFontFamily,
            maxLines = 1,
        )
    }
}

@Composable
private fun RowScope.TableHeaderCell(
    title: String,
    weight: Float,
    sortState: Boolean?,
    onClick: (() -> Unit)?,
) {
    val palette = LocalMiniPassPalette.current
    val suffix = when (sortState) {
        true  -> " ▲"
        false -> " ▼"
        null  -> ""
    }
    Box(
        modifier = Modifier.weight(weight)
            .fillMaxHeight()
            .let { mod -> if (onClick != null) mod.clickable(onClick = onClick) else mod }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = "$title$suffix",
            color = palette.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EntryTableRow(
    entry: VaultEntry,
    isSelected: Boolean,
    revealedPassword: String?,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onRestore: () -> Unit,
    onRemove: () -> Unit,
    onCopyUsername: () -> Unit,
    onCopyPassword: () -> Unit,
    onToggleReveal: () -> Unit,
) {
    (val canvasBg, val buttonBg, val rowHoverBg, val rowSelectedBg, val border, val divider, val primaryBg, val onPrimary, val textPrimary, val textMuted, val danger, val addIcon, val editIcon) = LocalMiniPassPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    var contextMenuExpanded by remember { mutableStateOf(false) }

    val rowBg = when {
        isSelected -> rowSelectedBg
        hovered    -> rowHoverBg
        else       -> canvasBg
    }

    Box {
        Row(
            modifier = Modifier.fillMaxWidth()
                .height(36.dp)
                .background(rowBg)
                .hoverable(interactionSource)
                .combinedClickable(
                    onClick = onSelect,
                    onDoubleClick = {
                        onSelect()
                        if (!entry.isTrashed) onEdit()
                    },
                )
                .pointerInput(entry.id) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                                onSelect()
                                contextMenuExpanded = true
                            }
                        }
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.width(42.dp)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier.size(15.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (isSelected) primaryBg else canvasBg)
                        .border(
                            width = 1.2.dp,
                            color = if (isSelected) primaryBg else border,
                            shape = RoundedCornerShape(3.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = MiniPassIcons.Check,
                            contentDescription = null,
                            tint = onPrimary,
                            modifier = Modifier.size(11.dp),
                        )
                    }
                }
            }
            TableDataCell(
                text = entry.title,
                weight = 1.05f
            )
            TableDataCell(
                text = entry.username,
                weight = 1.05f
            )
            TableDataCell(
                text = entry.url,
                weight = 1.05f
            )
            TableDataCell(
                text = revealedPassword ?: "********",
                weight = 0.95f,
                monospace = revealedPassword != null,
            )
            TableDataCell(
                text = entry.categoryName,
                weight = 0.90f
            )
        }

        DropdownMenu(
            expanded = contextMenuExpanded,
            onDismissRequest = { contextMenuExpanded = false },
            containerColor = buttonBg,
        ) {
            if (entry.isTrashed) {
                DropdownMenuItem(
                    text = {
                        Text(
                            "Restore Entry",
                            color = textPrimary,
                            fontSize = 13.sp
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = MiniPassIcons.Restore,
                            contentDescription = null,
                            tint = addIcon,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = {
                        contextMenuExpanded = false
                        onRestore()
                    },
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            "Delete Forever",
                            color = danger,
                            fontSize = 13.sp
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = MiniPassIcons.Delete,
                            contentDescription = null,
                            tint = danger,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = {
                        contextMenuExpanded = false
                        onRemove()
                    },
                )
            } else {
                DropdownMenuItem(
                    text = {
                        Text(
                            "Edit Entry",
                            color = textPrimary,
                            fontSize = 13.sp
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = MiniPassIcons.Edit,
                            contentDescription = null,
                            tint = editIcon,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = {
                        contextMenuExpanded = false
                        onEdit()
                    },
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            "Copy Username",
                            color = textPrimary,
                            fontSize = 13.sp
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = MiniPassIcons.Copy,
                            contentDescription = null,
                            tint = textMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = {
                        contextMenuExpanded = false
                        onCopyUsername()
                    },
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            "Copy Password",
                            color = textPrimary,
                            fontSize = 13.sp
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = MiniPassIcons.Copy,
                            contentDescription = null,
                            tint = textMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = {
                        contextMenuExpanded = false
                        onCopyPassword()
                    },
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            "Show/Hide Password",
                            color = textPrimary,
                            fontSize = 13.sp
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = MiniPassIcons.Visibility,
                            contentDescription = null,
                            tint = textMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = {
                        contextMenuExpanded = false
                        onToggleReveal()
                    },
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            "Move to Trash",
                            color = danger,
                            fontSize = 13.sp
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = MiniPassIcons.Delete,
                            contentDescription = null,
                            tint = danger,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = {
                        contextMenuExpanded = false
                        onRemove()
                    },
                )
            }
        }
    }
    HorizontalDivider(color = divider.copy(alpha = 0.6f))
}

@Composable
private fun RowScope.TableDataCell(
    text: String,
    weight: Float,
    monospace: Boolean = false,
) {
    val palette = LocalMiniPassPalette.current
    Box(
        modifier = Modifier.weight(weight)
            .fillMaxHeight()
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = text,
            color = palette.textPrimary,
            fontSize = if (monospace) 13.sp else 14.sp,
            fontFamily = if (monospace) MiniPassMonoFontFamily else MiniPassFontFamily,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EntryDetailsPanel(
    entry: VaultEntry?,
    isPasswordRevealed: Boolean,
    onEdit: () -> Unit,
    onTrashOrDelete: () -> Unit,
    onRestore: () -> Unit,
    onCopyUsername: () -> Unit,
    onCopyPassword: () -> Unit,
    onCopyUrl: () -> Unit,
    onToggleReveal: () -> Unit,
    onCopyHistoryPassword: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    (val canvasBg, val readOnlyBg, val buttonBg, val border, val divider, val focusBorder, val primaryBg, val textPrimary, val textMuted, val danger) = LocalMiniPassPalette.current
    val cardShape = RoundedCornerShape(10.dp)
    val labelWidth = 68.dp

    if (entry == null) { // Empty "No entry selected" card matching MiniPass Vault Interface.png
        Box(
            modifier = modifier.clip(cardShape)
                .background(
                    canvasBg,
                    cardShape
                )
                .border(
                    1.dp,
                    border,
                    cardShape
                )
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier.size(64.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier.size(48.dp)
                            .offset(
                                x = (-6).dp,
                                y = (-4).dp
                            )
                            .background(
                                textMuted.copy(alpha = 0.14f),
                                RoundedCornerShape(8.dp)
                            ),
                    )
                    Box(
                        modifier = Modifier.size(48.dp)
                            .offset(
                                x = 4.dp,
                                y = 4.dp
                            )
                            .background(
                                readOnlyBg,
                                RoundedCornerShape(8.dp)
                            )
                            .border(
                                1.dp,
                                border,
                                RoundedCornerShape(8.dp)
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MiniPassIcons.Lock,
                            contentDescription = null,
                            tint = textMuted.copy(alpha = 0.7f),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "No entry selected",
                    color = textPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Select an entry from the list to view its details.",
                    color = textMuted,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }

    Column(
        modifier = modifier.clip(cardShape)
            .background(
                canvasBg,
                cardShape
            )
            .border(
                1.dp,
                border,
                cardShape
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { // Card header with Edit & Trash/Restore buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = MiniPassIcons.Info,
                    contentDescription = null,
                    tint = textMuted,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Entry Details",
                    color = textPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (entry.isTrashed) {
                    SmallHeaderIconButton(
                        icon = MiniPassIcons.Restore,
                        contentDescription = "Restore",
                        tint = primaryBg,
                        onClick = onRestore,
                    )
                    SmallHeaderIconButton(
                        icon = MiniPassIcons.Delete,
                        contentDescription = "Delete Forever",
                        tint = danger,
                        onClick = onTrashOrDelete,
                    )
                } else {
                    SmallHeaderIconButton(
                        icon = MiniPassIcons.Edit,
                        contentDescription = "Edit",
                        tint = textPrimary,
                        onClick = onEdit,
                    )
                    SmallHeaderIconButton(
                        icon = MiniPassIcons.Delete,
                        contentDescription = "Trash",
                        tint = danger,
                        onClick = onTrashOrDelete,
                    )
                }
            }
        }
        HorizontalDivider(color = divider)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            QuickActionButton(
                text = "Copy Pass",
                icon = MiniPassIcons.Copy,
                onClick = onCopyPassword,
                modifier = Modifier.weight(1f),
            )
            QuickActionButton(
                text = "Copy User",
                icon = MiniPassIcons.Copy,
                enabled = entry.username.isNotBlank(),
                onClick = onCopyUsername,
                modifier = Modifier.weight(1f),
            )
            QuickActionButton(
                text = if (isPasswordRevealed) "Hide" else "Reveal",
                icon = if (isPasswordRevealed) MiniPassIcons.VisibilityOff else MiniPassIcons.Visibility,
                onClick = onToggleReveal,
            )
        }

        DetailRow(
            label = "Category:",
            labelWidth = labelWidth
        ) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .height(32.dp)
                    .background(
                        readOnlyBg,
                        RoundedCornerShape(6.dp)
                    )
                    .border(
                        1.dp,
                        border,
                        RoundedCornerShape(6.dp)
                    )
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = entry.categoryName,
                    color = textPrimary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = MiniPassIcons.ChevronDown,
                    contentDescription = null,
                    tint = textMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        DetailRow(
            label = "URL:",
            labelWidth = labelWidth
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DesktopTextField(
                    value = entry.url,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    monospace = true,
                    minHeight = 32.dp,
                    cornerRadius = 6.dp,
                    modifier = Modifier.weight(1f),
                )
                if (entry.url.isNotBlank()) {
                    Box(
                        modifier = Modifier.size(32.dp)
                            .background(
                                buttonBg,
                                RoundedCornerShape(6.dp)
                            )
                            .border(
                                1.dp,
                                border,
                                RoundedCornerShape(6.dp)
                            )
                            .clickable(onClick = onCopyUrl),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MiniPassIcons.Copy,
                            contentDescription = "Copy URL",
                            tint = textMuted,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }

        DetailRow(
            label = "Created:",
            labelWidth = labelWidth
        ) {
            Text(
                text = RelativeTimeFormatter.format(entry.createdAt),
                color = textMuted,
                fontSize = 13.sp,
                fontStyle = FontStyle.Italic,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        DetailRow(
            label = "Updated:",
            labelWidth = labelWidth
        ) {
            Text(
                text = RelativeTimeFormatter.format(entry.updatedAt),
                color = textMuted,
                fontSize = 13.sp,
                fontStyle = FontStyle.Italic,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth()
                .weight(1f),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Notes:",
                color = textMuted,
                fontSize = 13.sp,
                textAlign = TextAlign.End,
                modifier = Modifier.width(labelWidth)
                    .padding(top = 6.dp),
            )
            Box(
                modifier = Modifier.weight(1f)
                    .fillMaxHeight()
                    .background(
                        readOnlyBg,
                        RoundedCornerShape(8.dp)
                    )
                    .border(
                        1.dp,
                        border,
                        RoundedCornerShape(8.dp)
                    )
                    .verticalScroll(rememberScrollState())
                    .padding(10.dp),
            ) {
                Text(
                    text = entry.notes,
                    color = textPrimary,
                    fontSize = 13.sp,
                )
            }
        }

        if (entry.passwordHistory.isNotEmpty()) {
            HorizontalDivider(color = divider)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Password History (${entry.passwordHistory.size})",
                    color = textMuted,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .heightIn(max = 100.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    entry.passwordHistory.forEach { (val id, val changedAt) ->
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .background(
                                    readOnlyBg,
                                    RoundedCornerShape(6.dp)
                                )
                                .border(
                                    1.dp,
                                    divider,
                                    RoundedCornerShape(6.dp)
                                )
                                .padding(
                                    horizontal = 8.dp,
                                    vertical = 4.dp
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Changed ${RelativeTimeFormatter.format(changedAt)}",
                                color = textMuted,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "Copy",
                                color = focusBorder,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable { onCopyHistoryPassword(id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallHeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
) {
    (val buttonBg, val border) = LocalMiniPassPalette.current
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = Modifier.size(28.dp)
            .clip(shape)
            .background(
                buttonBg,
                shape
            )
            .border(
                1.dp,
                border,
                shape
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(15.dp),
        )
    }
}

@Composable
private fun QuickActionButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    (val buttonBg, val border, val textPrimary, val textMuted) = LocalMiniPassPalette.current
    val shape = RoundedCornerShape(6.dp)
    Row(
        modifier = modifier.height(28.dp)
            .clip(shape)
            .background(
                if (enabled) buttonBg else buttonBg.copy(alpha = 0.5f),
                shape
            )
            .border(
                1.dp,
                border,
                shape
            )
            .clickable(
                enabled = enabled,
                onClick = onClick
            )
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(
            4.dp,
            Alignment.CenterHorizontally
        ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) textPrimary else textMuted,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = text,
            color = if (enabled) textPrimary else textMuted,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DetailRow(
    label: String,
    labelWidth: androidx.compose.ui.unit.Dp,
    content: @Composable () -> Unit,
) {
    val palette = LocalMiniPassPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            color = palette.textMuted,
            fontSize = 13.sp,
            textAlign = TextAlign.End,
            modifier = Modifier.width(labelWidth),
        )
        Box(modifier = Modifier.weight(1f)) {
            content()
        }
    }
}

private fun chooseSaveFile(title: String, defaultFileName: String): Path? {
    val dialog = FileDialog(
        null as Frame?,
        title,
        FileDialog.SAVE
    )
    dialog.file = defaultFileName
    dialog.isVisible = true
    val dir = dialog.directory ?: return null
    val file = dialog.file ?: return null
    return Path.of(
        dir,
        file
    )
}

private fun chooseOpenFile(title: String): Path? {
    val dialog = FileDialog(
        null as Frame?,
        title,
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
