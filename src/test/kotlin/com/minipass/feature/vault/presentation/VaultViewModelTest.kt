package com.minipass.feature.vault.presentation

import com.minipass.core.platform.ClipboardController
import com.minipass.core.security.Argon2Params
import com.minipass.core.security.JvmCryptoEngine
import com.minipass.feature.settings.domain.repository.SettingsRepository
import com.minipass.feature.vault.domain.model.AutoLockTimeout
import com.minipass.feature.vault.domain.model.Category
import com.minipass.feature.vault.domain.model.EntryDraft
import com.minipass.feature.vault.domain.model.PasswordHistoryItem
import com.minipass.feature.vault.domain.model.ThemePreference
import com.minipass.feature.vault.domain.model.VaultEntry
import com.minipass.feature.vault.domain.repository.UnlockResult
import com.minipass.feature.vault.domain.repository.VaultRepository
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class VaultViewModelTest {
    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun searchFilterSortRevealAutoHideTrashAndWallClockSleepAutoLockWork() = runTest(testDispatcher) {
        val fakeClock = MutableClock(Instant.parse("2026-12-14T10:00:00Z"))
        val repo = FakeVaultRepository()
        val settings = FakeSettingsRepository(AutoLockTimeout.ONE_MINUTE)
        val clipboard = FakeClipboardController()
        val crypto = JvmCryptoEngine(Argon2Params(memoryKiB = 4096, iterations = 1, parallelism = 1))
        val viewModel = VaultViewModel(repo, settings, clipboard, crypto, clock = fakeClock)

        runCurrent()
        assertEquals(2, viewModel.uiState.value.filteredEntries.size)

        // Category filter
        viewModel.onCategoryFilterSelected(2)
        assertEquals(1, viewModel.uiState.value.filteredEntries.size)
        assertEquals("Work Mail", viewModel.uiState.value.filteredEntries.first().title)

        // Search
        viewModel.onCategoryFilterSelected(null)
        viewModel.onSearchQueryChanged("bank")
        assertEquals(1, viewModel.uiState.value.filteredEntries.size)

        // Reveal + auto-hide after 30s
        val bankEntry = viewModel.uiState.value.filteredEntries.first()
        viewModel.onToggleRevealPassword(bankEntry)
        runCurrent()
        assertEquals("bank-pass-1", viewModel.uiState.value.revealedPasswords[bankEntry.id])

        advanceTimeBy(VaultViewModel.REVEAL_AUTO_HIDE_MILLIS.milliseconds)
        runCurrent()
        assertNull(viewModel.uiState.value.revealedPasswords[bankEntry.id])

        // Concealed password copy, history copy, and URL copy
        viewModel.onCopyPassword(bankEntry)
        runCurrent()
        assertEquals("bank-pass-1", clipboard.lastCopied)
        assertEquals(true, clipboard.lastConcealed)

        viewModel.onCopyHistoryPassword(bankEntry.id, "hist-1")
        runCurrent()
        assertEquals("old-bank-pass", clipboard.lastCopied)
        assertEquals(true, clipboard.lastConcealed)

        viewModel.onCopyUrl(bankEntry)
        assertEquals("https://bank.example", clipboard.lastCopied)
        assertEquals(false, clipboard.lastConcealed)

        // Soft-delete moves to Trash and Trash view filters correctly
        viewModel.onSearchQueryChanged("")
        viewModel.onRequestRemove(bankEntry)
        runCurrent()
        assertEquals(1, viewModel.uiState.value.trashedCount)
        assertEquals(1, viewModel.uiState.value.filteredEntries.size)

        viewModel.onSelectTrashView()
        assertEquals(1, viewModel.uiState.value.filteredEntries.size)
        assertEquals("My Bank", viewModel.uiState.value.filteredEntries.first().title)

        viewModel.onRestoreFromTrash(viewModel.uiState.value.filteredEntries.first())
        runCurrent()
        assertEquals(0, viewModel.uiState.value.trashedCount)

        // Back to All + sorting
        viewModel.onCategoryFilterSelected(null)
        viewModel.onSortBy(SortColumn.TITLE)
        assertEquals(listOf("My Bank", "Work Mail"), viewModel.uiState.value.filteredEntries.map { it.title })
        viewModel.onSortBy(SortColumn.TITLE)
        assertEquals(listOf("Work Mail", "My Bank"), viewModel.uiState.value.filteredEntries.map { it.title })

        // Reveal + hide to tray clears revealed passwords & clipboard without locking vault
        viewModel.onToggleRevealPassword(bankEntry)
        runCurrent()
        assertEquals("bank-pass-1", viewModel.uiState.value.revealedPasswords[bankEntry.id])
        viewModel.onHiddenToTray()
        assertTrue(viewModel.uiState.value.revealedPasswords.isEmpty())
        assertTrue(clipboard.clearIfOwnedCalls >= 1)
        assertEquals(0, repo.lockCalls)

        // Simulate laptop sleep: wall clock jumps 2 hours even without coroutine delay advancing!
        fakeClock.now += 120.minutes
        assertTrue(viewModel.checkAutoLockNow())
        runCurrent()
        assertTrue(repo.lockCalls >= 1)
        assertTrue(clipboard.clearIfOwnedCalls >= 1)
    }

    private class MutableClock(var now: Instant) : Clock {
        override fun now(): Instant = now
    }

    private class FakeVaultRepository : VaultRepository {
        var lockCalls = 0
        override val isUnlocked: StateFlow<Boolean> = MutableStateFlow(true)
        override val vaultLocation: Path = Path.of("vault.mpass")
        override val categories: StateFlow<List<Category>> = MutableStateFlow(
            listOf(Category(1, "Personal"), Category(2, "Work"), Category(3, "Banking")),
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
                    notes = "",
                    createdAt = "2026-12-14 09:00:00",
                    passwordHistory = listOf(PasswordHistoryItem("hist-1", "2026-12-13 09:00:00")),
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

        override fun vaultExists(): Boolean = true
        override suspend fun createVault(masterPassword: CharArray): Result<Unit> = Result.success(Unit)
        override suspend fun restoreEncryptedBackup(source: Path): Result<Unit> = Result.success(Unit)
        override suspend fun unlock(masterPassword: CharArray): UnlockResult = UnlockResult.Success
        override suspend fun lock() {
            lockCalls++
        }

        override suspend fun changeMasterPassword(currentPassword: CharArray, newPassword: CharArray): Result<Unit> =
            Result.success(Unit)

        override suspend fun decryptPassword(entryId: Int): String = "bank-pass-$entryId"
        override suspend fun decryptHistoryPassword(entryId: Int, historyId: String): String = "old-bank-pass"
        override suspend fun saveEntry(draft: EntryDraft): Result<Unit> = Result.success(Unit)
        override suspend fun moveToTrash(entryId: Int): Result<Unit> {
            _entries.value = _entries.value.map {
                if (it.id == entryId) it.copy(deletedAt = "2026-12-14 10:00:00") else it
            }
            return Result.success(Unit)
        }

        override suspend fun restoreFromTrash(entryId: Int): Result<Unit> {
            _entries.value = _entries.value.map {
                if (it.id == entryId) it.copy(deletedAt = null) else it
            }
            return Result.success(Unit)
        }

        override suspend fun deleteEntryPermanently(entryId: Int): Result<Unit> {
            _entries.value = _entries.value.filterNot { it.id == entryId }
            return Result.success(Unit)
        }

        override suspend fun emptyTrash(): Result<Int> {
            val count = _entries.value.count { it.isTrashed }
            _entries.value = _entries.value.filterNot { it.isTrashed }
            return Result.success(count)
        }

        override suspend fun addCategory(name: String): Result<Category> = Result.success(Category(9, name))
        override suspend fun renameCategory(categoryId: Int, newName: String): Result<Unit> = Result.success(Unit)
        override suspend fun deleteCategory(categoryId: Int): Result<Unit> = Result.success(Unit)
        override suspend fun exportEncryptedBackup(destination: Path): Result<Unit> = Result.success(Unit)
        override suspend fun exportPlaintextJson(destination: Path): Result<Unit> = Result.success(Unit)
        override suspend fun importPlaintextJson(source: Path): Result<Int> = Result.success(0)
    }

    private class FakeSettingsRepository(
        initialTimeout: AutoLockTimeout = AutoLockTimeout.FIVE_MINUTES,
    ) : SettingsRepository {
        private val theme = MutableStateFlow(ThemePreference.DARK)
        private val timeout = MutableStateFlow(initialTimeout)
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

    private class FakeClipboardController : ClipboardController {
        var lastCopied: String? = null
        var lastConcealed: Boolean? = null
        var clearIfOwnedCalls = 0

        override fun copyWithAutoClear(
            value: String,
            concealed: Boolean,
            clearAfterMillis: Long,
            onCleared: () -> Unit,
        ) {
            lastCopied = value
            lastConcealed = concealed
        }

        override fun clearIfOwned(): Boolean {
            clearIfOwnedCalls++
            return lastCopied != null
        }
    }
}
