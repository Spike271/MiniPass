package com.minipass.feature.vault.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minipass.core.platform.ClipboardController
import com.minipass.core.security.CryptoEngine
import com.minipass.feature.settings.domain.repository.SettingsRepository
import com.minipass.feature.unlock.presentation.UnlockViewModel
import com.minipass.feature.vault.domain.model.AutoLockTimeout
import com.minipass.feature.vault.domain.model.Category
import com.minipass.feature.vault.domain.model.EntryDraft
import com.minipass.feature.vault.domain.model.PasswordOptions
import com.minipass.feature.vault.domain.model.PasswordStrength
import com.minipass.feature.vault.domain.model.ThemePreference
import com.minipass.feature.vault.domain.model.VaultEntry
import com.minipass.feature.vault.domain.repository.VaultRepository
import java.nio.file.Path
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

enum class SortColumn {
    TITLE,
    USERNAME,
    URL,
    CATEGORY,
}

data class VaultUiState(
    val entries: List<VaultEntry> = emptyList(),
    val filteredEntries: List<VaultEntry> = emptyList(),
    val categories: List<Category> = emptyList(),
    val trashedCount: Int = 0,
    val showingTrash: Boolean = false,
    val selectedEntryId: Int? = null,
    val selectedCategoryId: Int? = null,
    val searchQuery: String = "",
    val sortColumn: SortColumn? = null,
    val sortAscending: Boolean = true,
    val revealedPasswords: Map<Int, String> = emptyMap(),
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val autoLockTimeout: AutoLockTimeout = AutoLockTimeout.FIVE_MINUTES,
    val closeToTray: Boolean = true,
    val vaultPathDisplay: String = "",
    val statusMessage: String = "Vault loaded. Total entries: 0",
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val editorDraft: EntryDraft? = null,
    val showPasswordGenerator: Boolean = false,
    val showSettingsDialog: Boolean = false,
    val showChangeMasterPasswordDialog: Boolean = false,
    val changePasswordError: String? = null,
    val isChangingPassword: Boolean = false,
    val pendingPermanentDeleteEntry: VaultEntry? = null,
    val showEmptyTrashConfirm: Boolean = false,
) {
    val selectedEntry: VaultEntry?
        get() = filteredEntries.firstOrNull { it.id == selectedEntryId }
            ?: entries.firstOrNull { it.id == selectedEntryId }
}

class VaultViewModel(
    private val vaultRepository: VaultRepository,
    private val settingsRepository: SettingsRepository,
    private val clipboardController: ClipboardController,
    private val cryptoEngine: CryptoEngine,
    private val clock: Clock = Clock.System,
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        VaultUiState(vaultPathDisplay = vaultRepository.vaultLocation.toString()),
    )
    val uiState: StateFlow<VaultUiState> = _uiState.asStateFlow()

    @Volatile
    private var lastActivityInstant: Instant = clock.now()
    private var autoLockTickerJob: Job? = null
    private val revealHideJobs = mutableMapOf<Int, Job>()

    init {
        viewModelScope.launch {
            combine(
                vaultRepository.entries,
                vaultRepository.categories,
                settingsRepository.observeTheme(),
                settingsRepository.observeAutoLockTimeout(),
                settingsRepository.observeCloseToTray(),
            ) { entries, categories, theme, autoLock, closeToTray ->
                CombinedVaultData(entries, categories, theme, autoLock, closeToTray)
            }.collect { (val entries, val categories, val theme, val autoLock, val closeToTray) ->
                val activeCount = entries.count { !it.isTrashed }
                val trashCount = entries.count { it.isTrashed }
                _uiState.update { current ->
                    val filtered = applyFiltersAndSort(
                        entries = entries,
                        showingTrash = current.showingTrash,
                        query = current.searchQuery,
                        categoryId = current.selectedCategoryId,
                        sortColumn = current.sortColumn,
                        sortAscending = current.sortAscending,
                    )
                    val stillValidSelection = current.selectedEntryId?.takeIf { id ->
                        filtered.any { it.id == id }
                    }
                    val stillValidCategoryFilter = current.selectedCategoryId?.takeIf { cid ->
                        categories.any { it.id == cid }
                    }
                    val prunedRevealed = current.revealedPasswords.filterKeys { id ->
                        entries.any { it.id == id && !it.isTrashed }
                    }
                    current.copy(
                        entries = entries,
                        filteredEntries = filtered,
                        categories = categories,
                        trashedCount = trashCount,
                        selectedEntryId = stillValidSelection,
                        selectedCategoryId = stillValidCategoryFilter,
                        revealedPasswords = prunedRevealed,
                        themePreference = theme,
                        autoLockTimeout = autoLock,
                        closeToTray = closeToTray,
                        statusMessage = if (current.showingTrash) {
                            "Trash: $trashCount item${if (trashCount == 1) "" else "s"}"
                        } else {
                            "Vault loaded. Total entries: $activeCount"
                        },
                    )
                }
                ensureAutoLockTicker(autoLock)
            }
        }
    }

    fun onUserActivity() {
        lastActivityInstant = clock.now()
    }

    /**
     * Checks wall-clock elapsed time since last user activity. Unlike monotonic `delay()`,
     * this catches OS sleep/hibernation immediately upon wake or window focus gain.
     */
    fun checkAutoLockNow(): Boolean {
        val timeout = _uiState.value.autoLockTimeout
        val limitMillis = timeout.millis ?: return false
        val elapsedMillis = (clock.now() - lastActivityInstant).inWholeMilliseconds
        if (elapsedMillis >= limitMillis) {
            onLockClicked(reason = "Vault auto-locked after ${timeout.label} of inactivity.")
            return true
        }
        return false
    }

    fun onSelectEntry(entryId: Int?) {
        onUserActivity()
        _uiState.update { it.copy(selectedEntryId = entryId) }
    }

    fun onSelectAdjacentEntry(delta: Int) {
        onUserActivity()
        val list = _uiState.value.filteredEntries
        if (list.isEmpty()) return
        val currentIdx = list.indexOfFirst { it.id == _uiState.value.selectedEntryId }
        val nextIdx = when {
            currentIdx < 0 -> if (delta >= 0) 0 else list.lastIndex
            else -> (currentIdx + delta).coerceIn(0, list.lastIndex)
        }
        _uiState.update { it.copy(selectedEntryId = list[nextIdx].id) }
    }

    fun onSearchQueryChanged(query: String) {
        onUserActivity()
        _uiState.update { current ->
            current.copy(
                searchQuery = query,
                filteredEntries = applyFiltersAndSort(
                    entries = current.entries,
                    showingTrash = current.showingTrash,
                    query = query,
                    categoryId = current.selectedCategoryId,
                    sortColumn = current.sortColumn,
                    sortAscending = current.sortAscending,
                ),
            )
        }
    }

    fun onCategoryFilterSelected(categoryId: Int?) {
        onUserActivity()
        _uiState.update { current ->
            val filtered = applyFiltersAndSort(
                entries = current.entries,
                showingTrash = false,
                query = current.searchQuery,
                categoryId = categoryId,
                sortColumn = current.sortColumn,
                sortAscending = current.sortAscending,
            )
            current.copy(
                showingTrash = false,
                selectedCategoryId = categoryId,
                filteredEntries = filtered,
                selectedEntryId = current.selectedEntryId?.takeIf { id -> filtered.any { it.id == id } },
            )
        }
    }

    fun onSelectTrashView() {
        onUserActivity()
        _uiState.update { current ->
            val filtered = applyFiltersAndSort(
                entries = current.entries,
                showingTrash = true,
                query = current.searchQuery,
                categoryId = null,
                sortColumn = current.sortColumn,
                sortAscending = current.sortAscending,
            )
            current.copy(
                showingTrash = true,
                selectedCategoryId = null,
                filteredEntries = filtered,
                selectedEntryId = current.selectedEntryId?.takeIf { id -> filtered.any { it.id == id } },
                statusMessage = "Trash: ${current.trashedCount} item${if (current.trashedCount == 1) "" else "s"}",
            )
        }
    }

    fun onSortBy(column: SortColumn) {
        onUserActivity()
        _uiState.update { current ->
            val ascending = if (current.sortColumn == column) !current.sortAscending else true
            current.copy(
                sortColumn = column,
                sortAscending = ascending,
                filteredEntries = applyFiltersAndSort(
                    entries = current.entries,
                    showingTrash = current.showingTrash,
                    query = current.searchQuery,
                    categoryId = current.selectedCategoryId,
                    sortColumn = column,
                    sortAscending = ascending,
                ),
            )
        }
    }

    fun onSelectTheme(preference: ThemePreference) {
        onUserActivity()
        viewModelScope.launch {
            settingsRepository.setTheme(preference)
        }
    }

    fun onSelectAutoLockTimeout(timeout: AutoLockTimeout) {
        onUserActivity()
        viewModelScope.launch {
            settingsRepository.setAutoLockTimeout(timeout)
        }
    }

    fun onSelectCloseToTray(enabled: Boolean) {
        onUserActivity()
        viewModelScope.launch {
            settingsRepository.setCloseToTray(enabled)
        }
    }

    fun onHiddenToTray() {
        revealHideJobs.values.forEach { it.cancel() }
        revealHideJobs.clear()
        clipboardController.clearIfOwned()
        _uiState.update {
            it.copy(
                revealedPasswords = emptyMap(),
                statusMessage = "Running in system tray. Auto-lock: ${it.autoLockTimeout.label}",
            )
        }
    }

    fun onLockClicked(reason: String = "Vault locked.") {
        autoLockTickerJob?.cancel()
        autoLockTickerJob = null
        revealHideJobs.values.forEach { it.cancel() }
        revealHideJobs.clear()
        clipboardController.clearIfOwned()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    revealedPasswords = emptyMap(),
                    selectedEntryId = null,
                    editorDraft = null,
                    pendingPermanentDeleteEntry = null,
                    showEmptyTrashConfirm = false,
                    showPasswordGenerator = false,
                    showSettingsDialog = false,
                    showChangeMasterPasswordDialog = false,
                    statusMessage = reason,
                )
            }
            vaultRepository.lock()
        }
    }

    fun onOpenAddDialog() {
        onUserActivity()
        val defaultCategoryId = _uiState.value.selectedCategoryId
            ?: _uiState.value.categories.firstOrNull()?.id
            ?: 1
        _uiState.update {
            it.copy(
                editorDraft = EntryDraft(
                    id = null,
                    categoryId = defaultCategoryId,
                    title = "",
                    username = "",
                    password = "",
                    url = "",
                    notes = "",
                ),
            )
        }
    }

    fun onOpenEditDialog(entry: VaultEntry? = _uiState.value.selectedEntry) {
        onUserActivity()
        if (entry == null) {
            setStatus("Please select an entry to edit.")
            return
        }
        if (entry.isTrashed) {
            setStatus("Restore entry from Trash before editing.")
            return
        }
        viewModelScope.launch {
            val password = vaultRepository.decryptPassword(entry.id)
            if (password == null) {
                _uiState.update { it.copy(errorMessage = "Error retrieving password.") }
                return@launch
            }
            _uiState.update {
                it.copy(
                    editorDraft = EntryDraft(
                        id = entry.id,
                        categoryId = entry.categoryId ?: it.categories.firstOrNull()?.id ?: 1,
                        title = entry.title,
                        username = entry.username,
                        password = password,
                        url = entry.url,
                        notes = entry.notes,
                    ),
                )
            }
        }
    }

    fun onDismissEditor() {
        onUserActivity()
        _uiState.update { it.copy(editorDraft = null) }
    }

    fun onGenerateQuickPassword(): String =
        cryptoEngine.generatePassword(PasswordOptions(length = 20))

    fun evaluatePasswordStrength(password: String): PasswordStrength =
        cryptoEngine.evaluatePasswordStrength(password)

    fun onSaveDraft(draft: EntryDraft) {
        onUserActivity()
        if (draft.title.isBlank() || draft.password.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Title and password cannot be empty.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            vaultRepository.saveEntry(draft).fold(
                onSuccess = {
                    val isEdit = draft.id != null
                    if (draft.id != null) {
                        revealHideJobs.remove(draft.id)?.cancel()
                    }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            editorDraft = null,
                            showingTrash = isEdit && it.showingTrash,
                            revealedPasswords = if (draft.id != null) {
                                it.revealedPasswords - draft.id
                            } else {
                                it.revealedPasswords
                            },
                        )
                    }
                    setStatus(
                        if (isEdit) {
                            "Entry '${draft.title.trim()}' updated."
                        } else {
                            "Entry saved securely."
                        },
                    )
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = error.message ?: "Error saving entry.",
                        )
                    }
                },
            )
        }
    }

    fun onRequestRemove(entry: VaultEntry? = _uiState.value.selectedEntry) {
        onUserActivity()
        if (entry == null) {
            setStatus("Please select an entry to remove.")
            return
        }
        if (entry.isTrashed) {
            _uiState.update { it.copy(pendingPermanentDeleteEntry = entry) }
        } else {
            viewModelScope.launch {
                _uiState.update { it.copy(isLoading = true) }
                vaultRepository.moveToTrash(entry.id).fold(
                    onSuccess = {
                        revealHideJobs.remove(entry.id)?.cancel()
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                revealedPasswords = it.revealedPasswords - entry.id,
                            )
                        }
                        setStatus("Moved '${entry.title}' to Trash.")
                    },
                    onFailure = { error ->
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                errorMessage = error.message ?: "Failed to move entry to Trash.",
                            )
                        }
                    },
                )
            }
        }
    }

    fun onRestoreFromTrash(entry: VaultEntry? = _uiState.value.selectedEntry) {
        onUserActivity()
        if (entry == null || !entry.isTrashed) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            vaultRepository.restoreFromTrash(entry.id).fold(
                onSuccess = {
                    _uiState.update { it.copy(isLoading = false) }
                    setStatus("Restored '${entry.title}' from Trash.")
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = error.message ?: "Failed to restore entry.",
                        )
                    }
                },
            )
        }
    }

    fun onCancelPermanentDelete() {
        onUserActivity()
        _uiState.update { it.copy(pendingPermanentDeleteEntry = null) }
    }

    fun onConfirmPermanentDelete() {
        onUserActivity()
        (val id, val title) = _uiState.value.pendingPermanentDeleteEntry ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(pendingPermanentDeleteEntry = null, isLoading = true) }
            vaultRepository.deleteEntryPermanently(id).fold(
                onSuccess = {
                    revealHideJobs.remove(id)?.cancel()
                    _uiState.update { it.copy(isLoading = false) }
                    setStatus("Permanently deleted '$title'.")
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = error.message ?: "Failed to delete entry.",
                        )
                    }
                },
            )
        }
    }

    fun onRequestEmptyTrash() {
        onUserActivity()
        if (_uiState.value.trashedCount == 0) return
        _uiState.update { it.copy(showEmptyTrashConfirm = true) }
    }

    fun onCancelEmptyTrash() {
        onUserActivity()
        _uiState.update { it.copy(showEmptyTrashConfirm = false) }
    }

    fun onConfirmEmptyTrash() {
        onUserActivity()
        viewModelScope.launch {
            _uiState.update { it.copy(showEmptyTrashConfirm = false, isLoading = true) }
            vaultRepository.emptyTrash().fold(
                onSuccess = { count ->
                    _uiState.update { it.copy(isLoading = false) }
                    setStatus("Permanently deleted $count trashed item${if (count == 1) "" else "s"}.")
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = error.message ?: "Failed to empty Trash.",
                        )
                    }
                },
            )
        }
    }

    fun onCopyUsername(entry: VaultEntry) {
        onUserActivity()
        if (entry.username.isBlank()) {
            setStatus("Entry has no username to copy.")
            return
        }
        val seconds = ClipboardController.DEFAULT_CLEAR_MILLIS / 1000
        clipboardController.copyWithAutoClear(value = entry.username, concealed = false) {
            setStatus("Clipboard cleared.")
        }
        setStatus("Username copied! (clears in ${seconds}s)")
    }

    fun onCopyUrl(entry: VaultEntry) {
        onUserActivity()
        if (entry.url.isBlank()) {
            setStatus("Entry has no URL to copy.")
            return
        }
        val seconds = ClipboardController.DEFAULT_CLEAR_MILLIS / 1000
        clipboardController.copyWithAutoClear(value = entry.url, concealed = false) {
            setStatus("Clipboard cleared.")
        }
        setStatus("URL copied! (clears in ${seconds}s)")
    }

    fun onCopyPassword(entry: VaultEntry) {
        onUserActivity()
        viewModelScope.launch {
            val password = vaultRepository.decryptPassword(entry.id)
            if (password == null) {
                setStatus("Failed to retrieve password!")
                return@launch
            }
            val seconds = ClipboardController.DEFAULT_CLEAR_MILLIS / 1000
            clipboardController.copyWithAutoClear(value = password, concealed = true) {
                setStatus("Clipboard cleared.")
            }
            setStatus("Password copied securely! Clipboard clears in ${seconds}s.")
        }
    }

    fun onCopyHistoryPassword(entryId: Int, historyId: String) {
        onUserActivity()
        viewModelScope.launch {
            val password = vaultRepository.decryptHistoryPassword(entryId, historyId)
            if (password == null) {
                setStatus("Failed to retrieve previous password.")
                return@launch
            }
            val seconds = ClipboardController.DEFAULT_CLEAR_MILLIS / 1000
            clipboardController.copyWithAutoClear(value = password, concealed = true) {
                setStatus("Clipboard cleared.")
            }
            setStatus("Previous password copied! Clipboard clears in ${seconds}s.")
        }
    }

    fun onToggleRevealPassword(entry: VaultEntry) {
        onUserActivity()
        val currentlyRevealed = _uiState.value.revealedPasswords.containsKey(entry.id)
        if (currentlyRevealed) {
            revealHideJobs.remove(entry.id)?.cancel()
            _uiState.update { it.copy(revealedPasswords = it.revealedPasswords - entry.id) }
            return
        }
        viewModelScope.launch {
            val password = vaultRepository.decryptPassword(entry.id)
            if (password == null) {
                setStatus("Failed to retrieve password!")
                return@launch
            }
            _uiState.update { it.copy(revealedPasswords = it.revealedPasswords + (entry.id to password)) }
            revealHideJobs.remove(entry.id)?.cancel()
            revealHideJobs[entry.id] = viewModelScope.launch {
                delay(REVEAL_AUTO_HIDE_MILLIS.milliseconds)
                _uiState.update { it.copy(revealedPasswords = it.revealedPasswords - entry.id) }
                revealHideJobs.remove(entry.id)
            }
        }
    }

    fun onOpenPasswordGenerator() {
        onUserActivity()
        _uiState.update { it.copy(showPasswordGenerator = true) }
    }

    fun onDismissPasswordGenerator() {
        onUserActivity()
        _uiState.update { it.copy(showPasswordGenerator = false) }
    }

    fun onOpenSettings() {
        onUserActivity()
        _uiState.update { it.copy(showSettingsDialog = true) }
    }

    fun onDismissSettings() {
        onUserActivity()
        _uiState.update { it.copy(showSettingsDialog = false) }
    }

    fun onOpenChangeMasterPassword() {
        onUserActivity()
        _uiState.update {
            it.copy(
                showSettingsDialog = false,
                showChangeMasterPasswordDialog = true,
                changePasswordError = null,
            )
        }
    }

    fun onDismissChangeMasterPassword() {
        onUserActivity()
        _uiState.update {
            it.copy(
                showChangeMasterPasswordDialog = false,
                changePasswordError = null,
                isChangingPassword = false,
            )
        }
    }

    fun onSubmitChangeMasterPassword(current: String, next: String, confirm: String) {
        onUserActivity()
        if (current.isEmpty()) {
            _uiState.update { it.copy(changePasswordError = "Enter your current master password.") }
            return
        }
        if (next.length < UnlockViewModel.MIN_MASTER_PASSWORD_LENGTH) {
            _uiState.update {
                it.copy(
                    changePasswordError = "New password must be at least ${UnlockViewModel.MIN_MASTER_PASSWORD_LENGTH} characters.",
                )
            }
            return
        }
        if (next != confirm) {
            _uiState.update { it.copy(changePasswordError = "New passwords do not match.") }
            return
        }

        val currentChars = current.toCharArray()
        val nextChars = next.toCharArray()
        viewModelScope.launch {
            _uiState.update { it.copy(isChangingPassword = true, changePasswordError = null) }
            try {
                vaultRepository.changeMasterPassword(currentChars, nextChars).fold(
                    onSuccess = {
                        _uiState.update {
                            it.copy(
                                isChangingPassword = false,
                                showChangeMasterPasswordDialog = false,
                                changePasswordError = null,
                            )
                        }
                        setStatus("Master password updated and vault re-encrypted.")
                    },
                    onFailure = { error ->
                        _uiState.update {
                            it.copy(
                                isChangingPassword = false,
                                changePasswordError = error.message ?: "Failed to update master password.",
                            )
                        }
                    },
                )
            } finally {
                currentChars.fill('\u0000')
                nextChars.fill('\u0000')
            }
        }
    }

    fun onAddCategory(name: String) {
        onUserActivity()
        viewModelScope.launch {
            vaultRepository.addCategory(name).fold(
                onSuccess = { setStatus("Category '${it.name}' added.") },
                onFailure = { e -> _uiState.update { it.copy(errorMessage = e.message) } },
            )
        }
    }

    fun onRenameCategory(categoryId: Int, newName: String) {
        onUserActivity()
        viewModelScope.launch {
            vaultRepository.renameCategory(categoryId, newName).fold(
                onSuccess = { setStatus("Category renamed.") },
                onFailure = { e -> _uiState.update { it.copy(errorMessage = e.message) } },
            )
        }
    }

    fun onDeleteCategory(categoryId: Int) {
        onUserActivity()
        viewModelScope.launch {
            vaultRepository.deleteCategory(categoryId).fold(
                onSuccess = { setStatus("Category removed.") },
                onFailure = { e -> _uiState.update { it.copy(errorMessage = e.message) } },
            )
        }
    }

    fun onExportEncryptedBackup(destination: Path) {
        onUserActivity()
        viewModelScope.launch {
            vaultRepository.exportEncryptedBackup(destination).fold(
                onSuccess = { setStatus("Encrypted backup saved to ${destination.fileName}.") },
                onFailure = { e -> _uiState.update { it.copy(errorMessage = e.message ?: "Backup failed.") } },
            )
        }
    }

    fun onExportPlaintextJson(destination: Path) {
        onUserActivity()
        viewModelScope.launch {
            vaultRepository.exportPlaintextJson(destination).fold(
                onSuccess = { setStatus("JSON exported to ${destination.fileName}. Store or delete it carefully!") },
                onFailure = { e -> _uiState.update { it.copy(errorMessage = e.message ?: "Export failed.") } },
            )
        }
    }

    fun onImportPlaintextJson(source: Path) {
        onUserActivity()
        viewModelScope.launch {
            vaultRepository.importPlaintextJson(source).fold(
                onSuccess = { count -> setStatus("Imported $count entries from ${source.fileName}.") },
                onFailure = { e -> _uiState.update { it.copy(errorMessage = e.message ?: "Import failed.") } },
            )
        }
    }

    fun onExternalStatusMessage(message: String) {
        setStatus(message)
    }

    fun onDismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    private fun ensureAutoLockTicker(timeout: AutoLockTimeout) {
        if (timeout.millis == null) {
            autoLockTickerJob?.cancel()
            autoLockTickerJob = null
            return
        }
        if (autoLockTickerJob?.isActive == true) return
        autoLockTickerJob = viewModelScope.launch {
            while (isActive) {
                delay(AUTO_LOCK_CHECK_INTERVAL_MILLIS.milliseconds)
                if (checkAutoLockNow()) break
            }
        }
    }

    private fun setStatus(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    private fun applyFiltersAndSort(
        entries: List<VaultEntry>,
        showingTrash: Boolean,
        query: String,
        categoryId: Int?,
        sortColumn: SortColumn?,
        sortAscending: Boolean,
    ): List<VaultEntry> {
        val needle = query.trim().lowercase()
        val filtered = entries.filter { entry ->
            if (entry.isTrashed != showingTrash) return@filter false
            val matchesCategory = showingTrash || categoryId == null || entry.categoryId == categoryId
            val matchesQuery = needle.isEmpty() ||
                entry.title.lowercase().contains(needle) ||
                entry.username.lowercase().contains(needle) ||
                entry.url.lowercase().contains(needle) ||
                entry.notes.lowercase().contains(needle) ||
                entry.categoryName.lowercase().contains(needle)
            matchesCategory && matchesQuery
        }
        if (sortColumn == null) return filtered

        val comparator = when (sortColumn) {
            SortColumn.TITLE -> compareBy<VaultEntry> { it.title.lowercase() }
            SortColumn.USERNAME -> compareBy<VaultEntry> { it.username.lowercase() }
            SortColumn.URL -> compareBy<VaultEntry> { it.url.lowercase() }
            SortColumn.CATEGORY -> compareBy<VaultEntry> { it.categoryName.lowercase() }
        }
        return if (sortAscending) filtered.sortedWith(comparator) else filtered.sortedWith(comparator.reversed())
    }

    private data class CombinedVaultData(
        val entries: List<VaultEntry>,
        val categories: List<Category>,
        val theme: ThemePreference,
        val autoLock: AutoLockTimeout,
        val closeToTray: Boolean,
    )

    companion object {
        const val REVEAL_AUTO_HIDE_MILLIS = 30_000L
        const val AUTO_LOCK_CHECK_INTERVAL_MILLIS = 5_000L
    }
}
