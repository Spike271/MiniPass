package com.minipass.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runComposeUiTest
import com.minipass.core.platform.ClipboardController
import com.minipass.core.security.Argon2Params
import com.minipass.core.security.JvmCryptoEngine
import com.minipass.core.security.VaultSession
import com.minipass.core.ui.components.*
import com.minipass.core.ui.icons.MiniPassIcons
import com.minipass.core.ui.theme.MiniPassTheme
import com.minipass.feature.generator.presentation.PasswordGeneratorDialog
import com.minipass.feature.generator.presentation.PasswordGeneratorViewModel
import com.minipass.feature.settings.domain.repository.SettingsRepository
import com.minipass.feature.unlock.presentation.UnlockScreen
import com.minipass.feature.unlock.presentation.UnlockViewModel
import com.minipass.feature.vault.domain.model.*
import com.minipass.feature.vault.domain.repository.UnlockResult
import com.minipass.feature.vault.domain.repository.VaultRepository
import com.minipass.feature.vault.presentation.VaultScreen
import com.minipass.feature.vault.presentation.VaultViewModel
import com.minipass.feature.vault.presentation.components.ChangeMasterPasswordDialog
import com.minipass.feature.vault.presentation.components.EntryEditorDialog
import com.minipass.feature.vault.presentation.components.VaultSettingsDialog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ScreensAndComponentsUiTest {
    private val fastCrypto = JvmCryptoEngine(
        Argon2Params(
            memoryKiB = 4096,
            iterations = 1,
            parallelism = 1
        )
    )

    @Test
    fun desktopComponentsRenderAndPasswordFieldHandlesBackspaceToInitialValue() = runComposeUiTest {
        var textValue by mutableStateOf("")
        var passwordValue by mutableStateOf("")
        var toolbarClicks = 0
        var dialogClicks = 0

        setContent {
            MiniPassTheme(themePreference = ThemePreference.DARK) {
                TitledBorderBox(
                    title = "Panel Title",
                    modifier = Modifier.fillMaxSize()
                ) {
                    HorizontalSplitPane(
                        left = {
                            Column {
                                DesktopTextField(
                                    value = textValue,
                                    onValueChange = { textValue = it },
                                    placeholder = "Enter text",
                                )
                                DesktopPasswordField(
                                    value = passwordValue,
                                    onValueChange = { passwordValue = it },
                                    visible = true,
                                )
                            }
                        },
                        right = {
                            Column {
                                DesktopToolbarButton(
                                    text = "ToolbarBtn",
                                    icon = MiniPassIcons.Add,
                                    iconTint = androidx.compose.ui.graphics.Color.Cyan,
                                    onClick = { toolbarClicks++ },
                                )
                                DesktopDialogButton(
                                    text = "DialogBtn",
                                    isPrimary = true,
                                    onClick = { dialogClicks++ },
                                )
                            }
                        },
                    )
                }
            }
        }

        onNodeWithText("Panel Title").assertIsDisplayed()
        onNodeWithText("ToolbarBtn").performClick()
        onNodeWithText("DialogBtn").performClick()
        assertEquals(
            1,
            toolbarClicks
        )
        assertEquals(
            1,
            dialogClicks
        )

        val inputs = onAllNodes(hasSetTextAction()) // First input: DesktopTextField; second input: DesktopPasswordField
        inputs[0].performTextInput("hi")
        waitForIdle()
        assertEquals(
            "hi",
            textValue
        )

        inputs[1].performTextInput("a")
        waitForIdle()
        assertEquals(
            "a",
            passwordValue
        )

        // Regression check: backspacing back to initial "" must still notify onValueChange("")
        inputs[1].performKeyInput { pressKey(Key.Backspace) }
        waitForIdle()
        assertEquals(
            "",
            passwordValue
        )
    }

    @Test
    fun unlockScreenCreateAndUnlockFlowsWork() = runComposeUiTest {
        val repo = UiFakeVaultRepository(
            exists = false,
            expectedPassword = "MasterPass#2026"
        )
        val viewModel = UnlockViewModel(
            repo,
            fastCrypto
        )

        setContent {
            MiniPassTheme(themePreference = ThemePreference.LIGHT) {
                UnlockScreen(
                    onCancel = {},
                    viewModel = viewModel
                )
            }
        }

        onNodeWithText("Create New Vault").assertIsDisplayed()
        onNodeWithText("Restore Backup...").assertIsDisplayed()

        // Mismatched passwords show validation error
        val fields = onAllNodes(hasSetTextAction())
        fields[0].performTextInput("MasterPass#2026")
        fields[1].performTextInput("DifferentPass#2026")
        onNodeWithText("Create Vault").performClick()
        waitForIdle()
        onNodeWithText("Passwords do not match.").assertIsDisplayed()

        // Matching passwords create and unlock vault
        fields[1].performTextReplacement("MasterPass#2026")
        onNodeWithText("Create Vault").performClick()
        waitUntil(timeoutMillis = 3_000) { repo.isUnlocked.value }
        assertTrue(repo.isUnlocked.value)

        // Switch to Unlock mode and test wrong -> right password
        val unlockRepo = UiFakeVaultRepository(
            exists = true,
            expectedPassword = "MasterPass#2026"
        )
        val unlockVm = UnlockViewModel(
            unlockRepo,
            fastCrypto
        )
        setContent {
            MiniPassTheme(themePreference = ThemePreference.DARK) {
                UnlockScreen(
                    onCancel = {},
                    viewModel = unlockVm
                )
            }
        }
        onNodeWithText("Enter Master Password").assertIsDisplayed()
        onNode(hasSetTextAction()).performTextInput("WrongPass")
        onNodeWithText("Unlock").performClick()
        waitUntil(timeoutMillis = 3_000) { unlockVm.uiState.value.errorMessage != null }
        onNodeWithText("Incorrect master password.").assertIsDisplayed()

        onNode(hasSetTextAction()).performTextInput("MasterPass#2026")
        onNodeWithText("Unlock").performClick()
        waitUntil(timeoutMillis = 3_000) { unlockRepo.isUnlocked.value }
        assertTrue(unlockRepo.isUnlocked.value)
    }

    @Test
    fun vaultScreenSearchCategoryTrashAndQuickCopyWork() = runComposeUiTest {
        val repo = UiFakeVaultRepository(
            exists = true,
            expectedPassword = "secret",
            unlocked = true
        )
        val settings = UiFakeSettingsRepository()
        val clipboard = UiFakeClipboardController()
        val viewModel = VaultViewModel(
            repo,
            settings,
            clipboard,
            fastCrypto
        )

        setContent {
            MiniPassTheme(themePreference = ThemePreference.DARK) {
                VaultScreen(viewModel = viewModel)
            }
        }

        waitUntil(timeoutMillis = 3_000) {
            onAllNodesWithText("My Bank").fetchSemanticsNodes()
                .isNotEmpty()
        }
        onNodeWithText("My Bank").assertIsDisplayed()
        onNodeWithText("Work Mail").assertIsDisplayed()
        onNodeWithText("All Entries").assertIsDisplayed()
        onNodeWithText("No entry selected").assertIsDisplayed()

        // Toggle Grid view and back to List view
        onNodeWithContentDescription("Grid view").performClick()
        waitForIdle()
        onNodeWithText("My Bank").assertIsDisplayed()
        onNodeWithContentDescription("List view").performClick()
        waitForIdle()

        // Select My Bank and verify EntryDetailsPanel + quick copy + reveal
        onNodeWithText("My Bank").performClick()
        waitForIdle()
        onNodeWithText("Copy Pass").assertIsDisplayed()
        onNodeWithText("Copy User").assertIsDisplayed()
        onNodeWithText("Reveal").assertIsDisplayed()

        onNodeWithText("Copy Pass").performClick()
        waitUntil(timeoutMillis = 2_000) { clipboard.lastCopied == "bank-pass-1" }
        assertEquals(
            true,
            clipboard.lastConcealed
        )

        onNodeWithText("Copy User").performClick()
        waitForIdle()
        assertEquals(
            "alice",
            clipboard.lastCopied
        )
        assertEquals(
            false,
            clipboard.lastConcealed
        )

        onNodeWithText("Reveal").performClick()
        waitUntil(timeoutMillis = 2_000) {
            onAllNodesWithText("bank-pass-1").fetchSemanticsNodes()
                .isNotEmpty()
        }
        onNodeWithText("Hide").performClick()
        waitForIdle()

        // Search filters down to Work Mail
        onNode(hasSetTextAction()).performTextInput("work")
        waitForIdle()
        onNodeWithText("Work Mail").assertIsDisplayed()
        assertTrue(
            onAllNodesWithText("My Bank").fetchSemanticsNodes()
                .isEmpty()
        )

        onNodeWithContentDescription("Clear search").performClick()
        waitForIdle()

        // Move My Bank to Trash via details header Trash icon, switch to Trash view in sidebar, then Restore
        onNodeWithText("My Bank").performClick()
        onNodeWithContentDescription("Trash").performClick()
        waitUntil(timeoutMillis = 2_000) {
            onAllNodesWithText("Trash (1)").fetchSemanticsNodes()
                .isNotEmpty()
        }

        onNodeWithText("Trash (1)").performClick()
        waitForIdle()
        onNodeWithText("My Bank").assertIsDisplayed()
        onNodeWithText("My Bank").performClick()
        waitForIdle()
        onNodeWithText("Restore").performClick()
        waitUntil(timeoutMillis = 2_000) { viewModel.uiState.value.trashedCount == 0 }

        // Open About dialog from sidebar
        onNodeWithText("About").performClick()
        waitForIdle()
        onNodeWithText("About MiniPass").assertIsDisplayed()
        onNodeWithText("OK").performClick()
    }

    @Test
    fun entryEditorDialogShowsExternalErrorGeneratesPasswordAndGuardsUnsavedChanges() = runComposeUiTest {
        var savedDraft: EntryDraft? = null
        var dismissedCount = 0
        var externalError by mutableStateOf<String?>("Disk conflict detected.")

        setContent {
            MiniPassTheme(themePreference = ThemePreference.DARK) {
                EntryEditorDialog(
                    initialDraft = EntryDraft(
                        id = null,
                        categoryId = 1,
                        title = "",
                        username = "",
                        password = "",
                    ),
                    categories = listOf(
                        Category(
                            1,
                            "Personal"
                        ),
                        Category(
                            2,
                            "Work"
                        )
                    ),
                    externalError = externalError,
                    onGeneratePassword = { "GeneratedStrong#2026" },
                    onEvaluateStrength = fastCrypto::evaluatePasswordStrength,
                    onSave = { savedDraft = it },
                    onDismiss = { dismissedCount++ },
                )
            }
        }

        // External save error is visible inside the dialog
        onNodeWithText("Disk conflict detected.").assertIsDisplayed()

        // Generate password via Dice icon
        onNodeWithContentDescription("Generate strong password").performClick()
        waitForIdle()

        // Dirty state triggers discard confirmation on Cancel
        onNodeWithText("Cancel").performClick()
        waitForIdle()
        onNodeWithText("Discard Unsaved Changes?").assertIsDisplayed()
        onNodeWithText("Keep Editing").performClick()
        waitForIdle()

        // Fill Title and Save
        val inputs = onAllNodes(hasSetTextAction())
        inputs[0].performTextInput("GitLab")
        onNodeWithText("Save Entry").performClick()
        waitForIdle()
        assertEquals(
            "GitLab",
            savedDraft?.title
        )
        assertEquals(
            "GeneratedStrong#2026",
            savedDraft?.password
        )
        assertEquals(
            0,
            dismissedCount
        )
    }

    @Test
    fun passwordGeneratorDialogRegeneratesAndCopiesConcealed() = runComposeUiTest {
        val clipboard = UiFakeClipboardController()
        val viewModel = PasswordGeneratorViewModel(
            fastCrypto,
            clipboard
        )
        var copiedStatus: String? = null
        var dismissed = false

        setContent {
            MiniPassTheme(themePreference = ThemePreference.DARK) {
                PasswordGeneratorDialog(
                    onDismiss = { dismissed = true },
                    onCopied = { copiedStatus = it },
                    onClipboardCleared = {},
                    viewModel = viewModel,
                )
            }
        }

        waitForIdle()
        val firstPassword = viewModel.uiState.value.generatedPassword
        onNodeWithContentDescription("Generate a new password").performClick()
        waitForIdle()
        val secondPassword = viewModel.uiState.value.generatedPassword
        assertNotEquals(
            firstPassword,
            secondPassword
        )

        onNodeWithText("Copy & Close").performClick()
        waitForIdle()
        assertEquals(
            secondPassword,
            clipboard.lastCopied
        )
        assertEquals(
            true,
            clipboard.lastConcealed
        )
        assertEquals(
            true,
            copiedStatus?.contains("Password copied")
)
        assertTrue(dismissed)
    }

    @Test
    fun settingsAndChangeMasterPasswordDialogsInteractCleanly() = runComposeUiTest {
        var selectedTheme: ThemePreference? = null
        var selectedAutoLock: AutoLockTimeout? = null
        var selectedCloseToTray: Boolean? = null
        var addedCategory: String? = null
        var renamedCategory: Pair<Int, String>? = null
        var openChangePwdCount = 0

        setContent {
            MiniPassTheme(themePreference = ThemePreference.DARK) {
                VaultSettingsDialog(
                    themePreference = ThemePreference.DARK,
                    autoLockTimeout = AutoLockTimeout.FIVE_MINUTES,
                    closeToTray = true,
                    categories = listOf(
                        Category(
                            1,
                            "Personal"
                        ),
                        Category(
                            2,
                            "Work"
                        )
                    ),
                    vaultPathDisplay = "C:\\Users\\test\\vault.mpass",
                    onSelectTheme = { selectedTheme = it },
                    onSelectAutoLockTimeout = { selectedAutoLock = it },
                    onSelectCloseToTray = { selectedCloseToTray = it },
                    onAddCategory = { addedCategory = it },
                    onRenameCategory = { id, name -> renamedCategory = id to name },
                    onDeleteCategory = {},
                    onOpenChangeMasterPassword = { openChangePwdCount++ },
                    onExportEncryptedBackup = {},
                    onExportPlaintextJson = {},
                    onImportPlaintextJson = {},
                    onDismiss = {},
                )
            }
        }

        onNodeWithText("Light").performClick()
        onNodeWithText("1 min").performClick()
        onNodeWithText("Close to System Tray (keep vault unlocked until auto-lock)").performClick()
        assertEquals(
            ThemePreference.LIGHT,
            selectedTheme
        )
        assertEquals(
            AutoLockTimeout.ONE_MINUTE,
            selectedAutoLock
        )
        assertEquals(
            false,
            selectedCloseToTray
        )

        onNode(hasSetTextAction()).performScrollTo()
            .performTextInput("Travel")
        onNodeWithContentDescription("Add category").performScrollTo()
            .performClick()
        assertEquals(
            "Travel",
            addedCategory
        )

        onNodeWithContentDescription("Rename Work").performScrollTo()
            .performClick()
        waitForIdle()
        val inputs = onAllNodes(hasSetTextAction())
        inputs[inputs.fetchSemanticsNodes().lastIndex].performScrollTo()
            .performTextInput(" Office")
        onNodeWithContentDescription("Save rename").performScrollTo()
            .performClick()
        assertEquals(
            2 to "Work Office",
            renamedCategory
        )

        onNodeWithText("Change Master Password").performClick()
        assertEquals(
            1,
            openChangePwdCount
        )

        // Also render and exercise ChangeMasterPasswordDialog
        var submitted: Triple<String, String, String>? = null
        setContent {
            MiniPassTheme(themePreference = ThemePreference.DARK) {
                ChangeMasterPasswordDialog(
                    isSaving = false,
                    errorMessage = null,
                    onEvaluateStrength = fastCrypto::evaluatePasswordStrength,
                    onSubmit = { c, n, cf ->
                        submitted = Triple(
                            c,
                            n,
                            cf
                        )
                    },
                    onDismiss = {},
                )
            }
        }

        val pwdInputs = onAllNodes(hasSetTextAction())
        pwdInputs[0].performTextInput("OldMaster#2026")
        pwdInputs[1].performTextInput("NewMaster#2027")
        pwdInputs[2].performTextInput("NewMaster#2027")
        onNodeWithText("Update Password").performClick()
        waitForIdle()
        assertEquals(
            Triple(
                "OldMaster#2026",
                "NewMaster#2027",
                "NewMaster#2027"
            ),
            submitted
        )
    }

    private class UiFakeVaultRepository(
        private var exists: Boolean,
        private var expectedPassword: String,
        unlocked: Boolean = false,
    ): VaultRepository {
        private var failures = 0
        private val _isUnlocked = MutableStateFlow(unlocked)
        override val isUnlocked: StateFlow<Boolean> = _isUnlocked
        override val vaultLocation: Path = Path.of("vault.mpass")
        override val categories: StateFlow<List<Category>> = MutableStateFlow(
            listOf(
                Category(
                    1,
                    "Personal"
                ),
                Category(
                    2,
                    "Work"
                ),
                Category(
                    3,
                    "Banking"
                )
            ),
        )
        private val _entries = MutableStateFlow(
            listOf(
                VaultEntry(
                    id = 1,
                    categoryId = 3,
                    categoryName = "Banking",
                    title = "My Bank",
                    username = "alice",
                    url = "https://bank.example",
                    notes = "Checking account",
                    createdAt = "2026-12-14 09:00:00",
                    passwordHistory = listOf(
                        PasswordHistoryItem(
                            "h1",
                            "2026-12-13 09:00:00"
                        )
                    ),
                ),
                VaultEntry(
                    id = 2,
                    categoryId = 2,
                    categoryName = "Work",
                    title = "Work Mail",
                    username = "alice@corp",
                    url = "https://mail.corp",
                    notes = "",
                    createdAt = "2026-12-14 09:05:00",
                ),
            ),
        )
        override val entries: StateFlow<List<VaultEntry>> = _entries

        override fun vaultExists(): Boolean = exists
        override suspend fun createVault(masterPassword: CharArray): Result<Unit> {
            expectedPassword = String(masterPassword)
            exists = true
            _isUnlocked.value = true
            return Result.success(Unit)
        }

        override suspend fun restoreEncryptedBackup(source: Path): Result<Unit> = Result.success(Unit)
        override suspend fun unlock(masterPassword: CharArray): UnlockResult {
            return if (String(masterPassword) == expectedPassword) {
                failures = 0
                _isUnlocked.value = true
                UnlockResult.Success
            } else {
                failures++
                UnlockResult.WrongPassword(VaultSession.computeLockoutSeconds(failures))
            }
        }

        override suspend fun lock() {
            _isUnlocked.value = false
        }

        override suspend fun changeMasterPassword(currentPassword: CharArray, newPassword: CharArray): Result<Unit> = Result.success(Unit)

        override suspend fun decryptPassword(entryId: Int): String = "bank-pass-$entryId"
        override suspend fun decryptHistoryPassword(entryId: Int, historyId: String): String = "old-pass"
        override suspend fun saveEntry(draft: EntryDraft): Result<Unit> = Result.success(Unit)
        override suspend fun moveToTrash(entryId: Int): Result<Unit> {
            _entries.value = _entries.value.map {
                if (it.id == entryId) it.copy(deletedAt = "2026-12-15 10:00:00") else it
            }
            return Result.success(Unit)
        }

        override suspend fun restoreFromTrash(entryId: Int): Result<Unit> {
            _entries.value = _entries.value.map {
                if (it.id == entryId) it.copy(deletedAt = null) else it
            }
            return Result.success(Unit)
        }

        override suspend fun deleteEntryPermanently(entryId: Int): Result<Unit> = Result.success(Unit)
        override suspend fun emptyTrash(): Result<Int> = Result.success(0)
        override suspend fun addCategory(name: String): Result<Category> = Result.success(
            Category(
                9,
                name
            )
        )

        override suspend fun renameCategory(categoryId: Int, newName: String): Result<Unit> = Result.success(Unit)
        override suspend fun deleteCategory(categoryId: Int): Result<Unit> = Result.success(Unit)
        override suspend fun exportEncryptedBackup(destination: Path): Result<Unit> = Result.success(Unit)
        override suspend fun exportPlaintextJson(destination: Path): Result<Unit> = Result.success(Unit)
        override suspend fun importPlaintextJson(source: Path): Result<Int> = Result.success(0)
    }

    private class UiFakeSettingsRepository: SettingsRepository {
        private val theme = MutableStateFlow(ThemePreference.DARK)
        private val timeout = MutableStateFlow(AutoLockTimeout.FIVE_MINUTES)
        private val closeToTray = MutableStateFlow(true)
        override fun observeTheme(): Flow<ThemePreference> = theme
        override suspend fun setTheme(preference: ThemePreference) {
            theme.value = preference
        }

        override fun observeAutoLockTimeout(): Flow<AutoLockTimeout> = timeout
        override suspend fun setAutoLockTimeout(timeout: AutoLockTimeout) {
            this.timeout.value = timeout
        }

        override fun observeCloseToTray(): Flow<Boolean> = closeToTray
        override suspend fun setCloseToTray(enabled: Boolean) {
            closeToTray.value = enabled
        }
    }

    private class UiFakeClipboardController: ClipboardController {
        var lastCopied: String? = null
        var lastConcealed: Boolean? = null

        override fun copyWithAutoClear(
            value: String,
            concealed: Boolean,
            clearAfterMillis: Long,
            onCleared: () -> Unit,
        ) {
            lastCopied = value
            lastConcealed = concealed
        }

        override fun clearIfOwned(): Boolean = false
    }
}
