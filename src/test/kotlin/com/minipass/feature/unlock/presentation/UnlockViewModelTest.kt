package com.minipass.feature.unlock.presentation

import com.minipass.core.security.Argon2Params
import com.minipass.core.security.JvmCryptoEngine
import com.minipass.core.security.VaultSession
import com.minipass.feature.vault.domain.model.Category
import com.minipass.feature.vault.domain.model.EntryDraft
import com.minipass.feature.vault.domain.model.VaultEntry
import com.minipass.feature.vault.domain.repository.UnlockResult
import com.minipass.feature.vault.domain.repository.VaultRepository
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class UnlockViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val crypto = JvmCryptoEngine(Argon2Params(memoryKiB = 4096, iterations = 1, parallelism = 1))

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun createModeValidatesLengthAndConfirmationBeforeCreatingVault() = runTest(testDispatcher) {
        val repo = FakeVaultRepository(exists = false, expectedPassword = "secret")
        val viewModel = UnlockViewModel(repo, crypto)

        assertTrue(viewModel.uiState.value.isCreateMode)

        viewModel.onPasswordChanged("short")
        viewModel.onConfirmPasswordChanged("short")
        viewModel.onSubmitClicked()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.errorMessage!!.contains("at least"))

        viewModel.onPasswordChanged("StrongMaster#2026")
        viewModel.onConfirmPasswordChanged("DifferentMaster#2026")
        viewModel.onSubmitClicked()
        advanceUntilIdle()
        assertEquals("Passwords do not match.", viewModel.uiState.value.errorMessage)

        viewModel.onConfirmPasswordChanged("StrongMaster#2026")
        viewModel.onSubmitClicked()
        advanceUntilIdle()
        assertTrue(repo.isUnlocked.value)
        assertFalse(viewModel.uiState.value.isCreateMode)
    }

    @Test
    fun threeFailedAttemptsTriggerExponentialLockoutAndUnlockSucceedsAfterwards() = runTest(testDispatcher) {
        val repo = FakeVaultRepository(exists = true, expectedPassword = "secret")
        val viewModel = UnlockViewModel(repo, crypto)

        assertFalse(viewModel.uiState.value.isCreateMode)

        repeat(3) {
            viewModel.onPasswordChanged("wrong")
            viewModel.onSubmitClicked()
            advanceTimeBy(100.milliseconds)
        }

        assertTrue(viewModel.uiState.value.isLockedOut)
        assertEquals(1, viewModel.uiState.value.lockoutRemainingSeconds)

        advanceTimeBy(1_500.milliseconds)
        assertEquals(0, viewModel.uiState.value.lockoutRemainingSeconds)

        viewModel.onPasswordChanged("secret")
        viewModel.onSubmitClicked()
        advanceUntilIdle()

        assertTrue(repo.isUnlocked.value)
        assertEquals(null, viewModel.uiState.value.errorMessage)
    }

    private class FakeVaultRepository(
        private var exists: Boolean,
        private var expectedPassword: String,
    ) : VaultRepository {
        private var failures = 0
        private val unlocked = MutableStateFlow(false)

        override val isUnlocked: StateFlow<Boolean> = unlocked
        override val entries: StateFlow<List<VaultEntry>> = MutableStateFlow(emptyList())
        override val categories: StateFlow<List<Category>> = MutableStateFlow(emptyList())
        override val vaultLocation: Path = Path.of("vault.mpass")

        override fun vaultExists(): Boolean = exists

        override suspend fun createVault(masterPassword: CharArray): Result<Unit> {
            expectedPassword = String(masterPassword)
            exists = true
            unlocked.value = true
            return Result.success(Unit)
        }

        override suspend fun restoreEncryptedBackup(source: Path): Result<Unit> {
            exists = true
            return Result.success(Unit)
        }

        override suspend fun unlock(masterPassword: CharArray): UnlockResult {
            if (!exists) return UnlockResult.VaultNotFound
            return if (String(masterPassword) == expectedPassword) {
                failures = 0
                unlocked.value = true
                UnlockResult.Success
            } else {
                failures++
                UnlockResult.WrongPassword(VaultSession.computeLockoutSeconds(failures))
            }
        }

        override suspend fun lock() {
            unlocked.value = false
        }

        override suspend fun changeMasterPassword(currentPassword: CharArray, newPassword: CharArray): Result<Unit> =
            Result.success(Unit)

        override suspend fun decryptPassword(entryId: Int): String? = null
        override suspend fun decryptHistoryPassword(entryId: Int, historyId: String): String? = null
        override suspend fun saveEntry(draft: EntryDraft): Result<Unit> = Result.success(Unit)
        override suspend fun moveToTrash(entryId: Int): Result<Unit> = Result.success(Unit)
        override suspend fun restoreFromTrash(entryId: Int): Result<Unit> = Result.success(Unit)
        override suspend fun deleteEntryPermanently(entryId: Int): Result<Unit> = Result.success(Unit)
        override suspend fun emptyTrash(): Result<Int> = Result.success(0)
        override suspend fun addCategory(name: String): Result<Category> = Result.success(Category(9, name))
        override suspend fun renameCategory(categoryId: Int, newName: String): Result<Unit> = Result.success(Unit)
        override suspend fun deleteCategory(categoryId: Int): Result<Unit> = Result.success(Unit)
        override suspend fun exportEncryptedBackup(destination: Path): Result<Unit> = Result.success(Unit)
        override suspend fun exportPlaintextJson(destination: Path): Result<Unit> = Result.success(Unit)
        override suspend fun importPlaintextJson(source: Path): Result<Int> = Result.success(0)
    }
}
