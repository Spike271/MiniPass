package com.minipass.feature.vault.data

import com.minipass.core.security.Argon2Params
import com.minipass.core.security.JvmCryptoEngine
import com.minipass.core.security.VaultFileCodec
import com.minipass.core.security.VaultSession
import com.minipass.feature.vault.data.local.FileVaultStorage
import com.minipass.feature.vault.data.local.VaultExternalModificationException
import com.minipass.feature.vault.data.repository.VaultRepositoryImpl
import com.minipass.feature.vault.domain.model.EntryDraft
import com.minipass.feature.vault.domain.repository.UnlockResult
import kotlinx.coroutines.Dispatchers
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

class VaultRepositoryTest {
    private lateinit var tempDir: Path
    private lateinit var vaultPath: Path
    private lateinit var backupsDir: Path

    @BeforeTest
    fun setUp() {
        tempDir = createTempDirectory("minipass-v2-vault-test")
        vaultPath = tempDir.resolve("vault.mpass")
        backupsDir = tempDir.resolve("backups")
    }

    @AfterTest
    fun tearDown() {
        tempDir.toFile().deleteRecursively()
    }

    private fun newRepository(): VaultRepositoryImpl {
        val crypto = JvmCryptoEngine(Argon2Params(memoryKiB = 4096, iterations = 1, parallelism = 1))
        val codec = VaultFileCodec(crypto)
        val storage = FileVaultStorage(vaultPath = vaultPath, backupsDir = backupsDir, crypto = crypto)
        return VaultRepositoryImpl(storage, crypto, codec, VaultSession())
    }

    @Test
    fun fullVaultLifecycleEncryptsAtRestTracksHistoryRotatesPasswordAndExports() = runTest {
        val repository = newRepository()
        val master = "VaultMaster#2026".toCharArray()

        // Missing file does not silently create a vault on unlock!
        assertFalse(repository.vaultExists())
        assertEquals(UnlockResult.VaultNotFound, repository.unlock(master))
        assertFalse(repository.vaultExists())

        // Explicit createVault initializes encrypted file
        assertTrue(repository.createVault(master).isSuccess)
        assertTrue(repository.vaultExists())
        assertTrue(repository.isUnlocked.value)
        assertEquals(
            listOf("Personal", "Work", "Banking", "Email"),
            repository.categories.value.map { it.name },
        )

        // Add entry
        val saveResult = repository.saveEntry(
            EntryDraft(
                categoryId = 2,
                title = "GitHub",
                username = "spike271",
                password = "Sup3rSecretPassword!",
                url = "https://github.com",
                notes = "2FA recovery codes stored offline",
            ),
        )
        assertTrue(saveResult.isSuccess)
        (val id, val categoryName, val title) = repository.entries.value.single()
        assertEquals("GitHub",
                     title
        )
        assertEquals("Work",
                     categoryName
        )
        assertEquals("Sup3rSecretPassword!", repository.decryptPassword(id))

        // Verify on-disk file is authenticated MPASS container with zero plaintext leakage
        val rawDiskBytes = withContext(Dispatchers.IO) {
            Files.readAllBytes(vaultPath)
        }
        assertContentEquals(VaultFileCodec.MAGIC, rawDiskBytes.copyOfRange(0, 5))
        val rawText = String(rawDiskBytes)
        assertFalse(rawText.contains("GitHub"))
        assertFalse(rawText.contains("Sup3rSecretPassword!"))
        assertFalse(rawText.contains("SQLite format 3"))

        // Update entry with a new password -> previous password must be recorded in history
        val updateResult = repository.saveEntry(
            EntryDraft(
                id = id,
                categoryId = 1,
                title = "GitHub Personal",
                username = "spike271",
                password = "UpdatedPassword#99",
                url = "https://github.com/Spike271",
                notes = "Updated notes",
            ),
        )
        assertTrue(updateResult.isSuccess)
        (val id1 = id, val title1 = title, val passwordHistory) = repository.entries.value.single()
        assertEquals("GitHub Personal",
                     title1
        )
        assertEquals("UpdatedPassword#99", repository.decryptPassword(id1))
        assertEquals(1, passwordHistory.size)
        assertEquals(
            "Sup3rSecretPassword!",
            repository.decryptHistoryPassword(id1, passwordHistory.first().id),
        )

        // Rolling backup created on overwrite
        assertTrue(Files.isDirectory(backupsDir))
        assertTrue(withContext(Dispatchers.IO) {
            Files.list(backupsDir)
        }.use { it.count() } >= 1L)

        // Custom category CRUD
        val createdCat = repository.addCategory("Crypto").getOrThrow()
        assertTrue(repository.categories.value.any { it.name == "Crypto" })
        assertTrue(repository.renameCategory(createdCat.id, "Hardware").isSuccess)
        assertTrue(repository.categories.value.any { it.name == "Hardware" })
        assertTrue(repository.deleteCategory(createdCat.id).isSuccess)
        assertFalse(repository.categories.value.any { it.id == createdCat.id })

        // Master password rotation
        val newMaster = "BrandNewMaster#2027".toCharArray()
        assertTrue(repository.changeMasterPassword("WrongCurrent".toCharArray(), newMaster).isFailure)
        assertTrue(repository.changeMasterPassword(master, newMaster).isSuccess)

        // Lock clears RAM state; old password fails, new password succeeds
        repository.lock()
        assertFalse(repository.isUnlocked.value)
        assertTrue(repository.entries.value.isEmpty())

        assertIs<UnlockResult.WrongPassword>(repository.unlock(master))
        assertEquals(UnlockResult.Success, repository.unlock(newMaster))
        assertEquals(1, repository.entries.value.size)
        assertEquals("UpdatedPassword#99", repository.decryptPassword(id1))

        // Export encrypted backup & plaintext JSON, then import into a second vault
        val backupDest = tempDir.resolve("exported-backup.mpass")
        val jsonDest = tempDir.resolve("export.json")
        assertTrue(repository.exportEncryptedBackup(backupDest).isSuccess)
        assertTrue(repository.exportPlaintextJson(jsonDest).isSuccess)
        assertEquals(1, repository.importPlaintextJson(jsonDest).getOrThrow())
        assertEquals(2, repository.entries.value.size)

        // Soft delete -> Trash -> Restore -> Empty Trash
        assertTrue(repository.moveToTrash(id1).isSuccess)
        assertTrue(repository.entries.value.first { it.id == id1 }.isTrashed)
        assertTrue(repository.restoreFromTrash(id1).isSuccess)
        assertFalse(repository.entries.value.first { it.id == id1 }.isTrashed)
        assertTrue(repository.moveToTrash(id1).isSuccess)
        assertEquals(1, repository.emptyTrash().getOrThrow())
        assertEquals(1, repository.entries.value.size)

        // Restore encrypted backup validates header and restores vault cleanly
        val invalidBackup = tempDir.resolve("bad.mpass")
        withContext(Dispatchers.IO) {
            Files.write(
                invalidBackup,
                "not-a-vault".toByteArray()
            )
        }
        assertTrue(repository.restoreEncryptedBackup(invalidBackup).isFailure)

        assertTrue(repository.restoreEncryptedBackup(backupDest).isSuccess)
        assertEquals(UnlockResult.Success, repository.unlock(newMaster))
        assertEquals(1, repository.entries.value.size)
    }

    @Test
    fun corruptedFileAndExternalModificationsAreReportedExplicitly() = runTest {
        val repository = newRepository()
        val master = "VaultMaster#2026".toCharArray()
        assertTrue(repository.createVault(master).isSuccess)

        // Simulate an external tool (e.g. Syncthing) modifying vault.mpass while unlocked
        val original = withContext(Dispatchers.IO) {
            Files.readAllBytes(vaultPath)
        }
        val modified = original.copyOf()
        modified[modified.lastIndex] = (modified[modified.lastIndex].toInt() xor 0x01).toByte()
        withContext(Dispatchers.IO) {
            Files.write(
                vaultPath,
                modified
            )
        }

        val saveResult = repository.saveEntry(
            EntryDraft(categoryId = 1, title = "Conflict", username = "u", password = "p"),
        )
        assertTrue(saveResult.isFailure)
        assertIs<VaultExternalModificationException>(saveResult.exceptionOrNull())

        // Corrupted file header reports CorruptedVault instead of WrongPassword
        repository.lock()
        withContext(Dispatchers.IO) {
            Files.write(
                vaultPath,
                "not-a-minipass-file".toByteArray()
            )
        }
        assertIs<UnlockResult.CorruptedVault>(repository.unlock(master))
    }
}
