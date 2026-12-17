package com.minipass.feature.vault.domain.repository

import com.minipass.feature.vault.domain.model.Category
import com.minipass.feature.vault.domain.model.EntryDraft
import com.minipass.feature.vault.domain.model.VaultEntry
import java.nio.file.Path
import kotlinx.coroutines.flow.StateFlow

sealed interface UnlockResult {
    data object Success : UnlockResult
    data class WrongPassword(val lockoutSeconds: Int) : UnlockResult
    data object VaultNotFound : UnlockResult
    data class CorruptedVault(val reason: String) : UnlockResult
    data class IoError(val reason: String) : UnlockResult
}

interface VaultRepository {
    val isUnlocked: StateFlow<Boolean>
    val entries: StateFlow<List<VaultEntry>>
    val categories: StateFlow<List<Category>>
    val vaultLocation: Path

    fun vaultExists(): Boolean
    suspend fun createVault(masterPassword: CharArray): Result<Unit>
    suspend fun restoreEncryptedBackup(source: Path): Result<Unit>
    suspend fun unlock(masterPassword: CharArray): UnlockResult
    suspend fun lock()
    suspend fun changeMasterPassword(currentPassword: CharArray, newPassword: CharArray): Result<Unit>

    suspend fun decryptPassword(entryId: Int): String?
    suspend fun decryptHistoryPassword(entryId: Int, historyId: String): String?
    suspend fun saveEntry(draft: EntryDraft): Result<Unit>
    suspend fun moveToTrash(entryId: Int): Result<Unit>
    suspend fun restoreFromTrash(entryId: Int): Result<Unit>
    suspend fun deleteEntryPermanently(entryId: Int): Result<Unit>
    suspend fun emptyTrash(): Result<Int>

    suspend fun addCategory(name: String): Result<Category>
    suspend fun renameCategory(categoryId: Int, newName: String): Result<Unit>
    suspend fun deleteCategory(categoryId: Int): Result<Unit>

    suspend fun exportEncryptedBackup(destination: Path): Result<Unit>
    suspend fun exportPlaintextJson(destination: Path): Result<Unit>
    suspend fun importPlaintextJson(source: Path): Result<Int>
}
