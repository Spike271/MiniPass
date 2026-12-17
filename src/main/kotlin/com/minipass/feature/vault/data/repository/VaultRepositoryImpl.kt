package com.minipass.feature.vault.data.repository

import com.minipass.core.platform.AppPaths
import com.minipass.core.security.*
import com.minipass.feature.vault.data.local.*
import com.minipass.feature.vault.domain.model.Category
import com.minipass.feature.vault.domain.model.EntryDraft
import com.minipass.feature.vault.domain.model.PasswordHistoryItem
import com.minipass.feature.vault.domain.model.VaultEntry
import com.minipass.feature.vault.domain.repository.UnlockResult
import com.minipass.feature.vault.domain.repository.VaultRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.*
import kotlin.time.Clock

class VaultRepositoryImpl(
    private val storage: VaultStorage,
    private val crypto: CryptoEngine,
    private val codec: VaultFileCodec,
    private val session: VaultSession,
    private val clock: Clock = Clock.System,
): VaultRepository {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val writeMutex = Mutex()

    override val isUnlocked: StateFlow<Boolean> = session.isUnlocked
    override val vaultLocation: Path = storage.vaultPath

    private val _entries = MutableStateFlow<List<VaultEntry>>(emptyList())
    override val entries: StateFlow<List<VaultEntry>> = _entries.asStateFlow()

    private val _categories = MutableStateFlow<List<Category>>(emptyList())
    override val categories: StateFlow<List<Category>> = _categories.asStateFlow()

    private var nextCategoryId: Int = 5
    private var nextEntryId: Int = 1
    private var lastKnownFileSha256: ByteArray? = null

    private val sealedEntryPasswords = LinkedHashMap<Int, SealedSecret>()
    private val sealedHistoryPasswords = LinkedHashMap<String, SealedSecret>()

    override fun vaultExists(): Boolean = storage.exists()

    override suspend fun createVault(masterPassword: CharArray): Result<Unit> = runCatching {
        if (masterPassword.isEmpty()) error("Master password cannot be empty.")
        if (storage.exists()) error("A vault already exists at ${storage.vaultPath}.")

        writeMutex.withLock {
            val copy = masterPassword.copyOf()
            val salt = crypto.randomBytes(JvmCryptoEngine.SALT_LEN)
            val params = crypto.defaultArgon2Params
            val ramKey = crypto.randomBytes(JvmCryptoEngine.KEY_LEN_BYTES)
            var vaultKey: ByteArray? = null
            try {
                val derived = withContext(Dispatchers.Default) {
                    crypto.deriveKeyArgon2id(
                        copy,
                        salt,
                        params
                    )
                }
                vaultKey = derived
                val initialDoc = VaultDocument()
                val rawBytes = serializeAndEncrypt(
                    initialDoc,
                    derived,
                    salt,
                    params
                )
                val sha = storage.writeAtomic(
                    bytes = rawBytes,
                    expectedPreviousSha256 = null,
                    createBackup = false,
                )
                session.unlock(
                    derived,
                    salt,
                    params,
                    ramKey
                )
                loadDocumentIntoMemory(
                    initialDoc,
                    ramKey,
                    sha
                )
            } finally {
                copy.fill('\u0000')
                vaultKey?.fill(0)
                ramKey.fill(0)
            }
        }
    }

    override suspend fun restoreEncryptedBackup(source: Path): Result<Unit> = runCatching {
        val candidateBytes = storage.readExternalRaw(source) // Validate MPASS header before overwriting the active vault file.
        codec.parseHeader(candidateBytes)
        writeMutex.withLock {
            clearInMemoryState()
            session.lock()
            storage.writeAtomic(
                bytes = candidateBytes,
                expectedPreviousSha256 = null,
                createBackup = storage.exists(),
            )
        }
    }

    override suspend fun unlock(masterPassword: CharArray): UnlockResult {
        if (!storage.exists()) return UnlockResult.VaultNotFound
        val copy = masterPassword.copyOf()
        var derivedKey: ByteArray? = null
        val ramKey = crypto.randomBytes(JvmCryptoEngine.KEY_LEN_BYTES)
        return try {
            val rawFileBytes = storage.readRaw()
            val fileSha = crypto.sha256(rawFileBytes)
            (val argon2Params, val salt) = codec.parseHeader(rawFileBytes)

            val derived = withContext(Dispatchers.Default) {
                crypto.deriveKeyArgon2id(
                    copy,
                    salt,
                    argon2Params
                )
            }
            derivedKey = derived
            val decrypted = withContext(Dispatchers.Default) {
                codec.decryptWithDerivedKey(
                    rawFileBytes,
                    derived
                )
            }
            val doc = try {
                val payloadText = String(
                    decrypted.payloadBytes,
                    StandardCharsets.UTF_8
                )
                json.decodeFromString<VaultDocument>(payloadText)
            } catch (e: Exception) {
                throw VaultFormatException(
                    "Vault payload JSON is corrupted.",
                    e
                )
            } finally {
                decrypted.payloadBytes.fill(0)
            }

            writeMutex.withLock {
                session.unlock(
                    derived,
                    salt,
                    argon2Params,
                    ramKey
                )
                loadDocumentIntoMemory(
                    doc,
                    ramKey,
                    fileSha
                )
            }
            UnlockResult.Success
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: VaultAuthenticationException) {
            val lockoutSeconds = session.recordFailedAttempt()
            UnlockResult.WrongPassword(lockoutSeconds)
        } catch (e: VaultFormatException) {
            UnlockResult.CorruptedVault(e.message ?: "Vault file is corrupted.")
        } catch (e: IOException) {
            UnlockResult.IoError(e.message ?: "Unable to read vault file.")
        } catch (e: Exception) {
            UnlockResult.IoError(e.message ?: "Unexpected error unlocking vault.")
        } finally {
            copy.fill('\u0000')
            derivedKey?.fill(0)
            ramKey.fill(0)
        }
    }

    override suspend fun lock() {
        writeMutex.withLock {
            clearInMemoryState()
            session.lock()
        }
    }

    override suspend fun changeMasterPassword(
        currentPassword: CharArray,
        newPassword: CharArray,
    ): Result<Unit> = runCatching {
        if (currentPassword.isEmpty() || newPassword.isEmpty()) {
            error("Passwords cannot be empty.")
        }
        writeMutex.withLock {
            val currentCopy = currentPassword.copyOf()
            val newCopy = newPassword.copyOf()
            var candidateOldKey: ByteArray? = null
            var newVaultKey: ByteArray? = null
            try {
                session.withKeyMaterial { (val vaultKey, val salt, val argon2Params, val ephemeralRamKey) ->
                    val oldKey = withContext(Dispatchers.Default) {
                        crypto.deriveKeyArgon2id(
                            currentCopy,
                            salt,
                            argon2Params
                        )
                    }
                    candidateOldKey = oldKey
                    if (!constantTimeEquals(
                            oldKey,
                            vaultKey
                        )) {
                        error("Current master password is incorrect.")
                    }

                    val newSalt = crypto.randomBytes(JvmCryptoEngine.SALT_LEN)
                    val newParams = crypto.defaultArgon2Params
                    val derivedNewKey = withContext(Dispatchers.Default) {
                        crypto.deriveKeyArgon2id(
                            newCopy,
                            newSalt,
                            newParams
                        )
                    }
                    newVaultKey = derivedNewKey

                    val doc = buildDocumentFromMemory(ephemeralRamKey)
                    val encryptedBytes = serializeAndEncrypt(
                        doc,
                        derivedNewKey,
                        newSalt,
                        newParams
                    )
                    lastKnownFileSha256 = storage.writeAtomic(
                        bytes = encryptedBytes,
                        expectedPreviousSha256 = lastKnownFileSha256,
                        createBackup = true,
                    )
                    session.rotateVaultKey(
                        derivedNewKey,
                        newSalt,
                        newParams
                    )
                } ?: error("Vault is locked.")
            } finally {
                currentCopy.fill('\u0000')
                newCopy.fill('\u0000')
                candidateOldKey?.fill(0)
                newVaultKey?.fill(0)
            }
        }
    }

    override suspend fun decryptPassword(entryId: Int): String? = session.withKeyMaterial { keys ->
        val sealed = writeMutex.withLock { sealedEntryPasswords[entryId] } ?: return@withKeyMaterial null
        unsealSecret(
            sealed,
            keys.ephemeralRamKey
        )
    }

    override suspend fun decryptHistoryPassword(entryId: Int, historyId: String): String? = session.withKeyMaterial { keys ->
        val sealed = writeMutex.withLock {
            val entryExists = _entries.value.any { (val id, val passwordHistory) -> id == entryId && passwordHistory.any { h -> h.id == historyId } }
            if (!entryExists) null else sealedHistoryPasswords[historyId]
        } ?: return@withKeyMaterial null
        unsealSecret(
            sealed,
            keys.ephemeralRamKey
        )
    }

    override suspend fun saveEntry(draft: EntryDraft): Result<Unit> = runCatching {
        val cleanTitle = draft.title.trim()
        if (cleanTitle.isEmpty() || draft.password.isEmpty()) {
            error("Title and password cannot be empty.")
        }
        writeMutex.withLock {
            session.withKeyMaterial { keys ->
                val now = utcNowString()
                val categoryName = _categories.value.firstOrNull { it.id == draft.categoryId }?.name ?: "Uncategorised"
                val existingList = _entries.value.toMutableList()

                if (draft.id == null) {
                    val assignedId = nextEntryId++
                    sealedEntryPasswords[assignedId] = sealSecret(
                        draft.password,
                        keys.ephemeralRamKey
                    )
                    val newEntry = VaultEntry(
                        id = assignedId,
                        categoryId = draft.categoryId,
                        categoryName = categoryName,
                        title = cleanTitle,
                        username = draft.username.trim(),
                        url = draft.url.trim(),
                        notes = draft.notes,
                        createdAt = now,
                        updatedAt = now,
                        deletedAt = null,
                        passwordHistory = emptyList(),
                    )
                    existingList.add(
                        0,
                        newEntry
                    )
                } else {
                    val index = existingList.indexOfFirst { it.id == draft.id }
                    if (index < 0) error("Entry #${draft.id} no longer exists.")
                    val previous = existingList[index]
                    val previousPassword = sealedEntryPasswords[draft.id]?.let {
                        unsealSecret(
                            it,
                            keys.ephemeralRamKey
                        )
                    }
                    val updatedHistory = previous.passwordHistory.toMutableList()
                    if (previousPassword != null && previousPassword != draft.password) {
                        val historyId = UUID.randomUUID()
                            .toString()
                        sealedHistoryPasswords[historyId] = sealSecret(
                            previousPassword,
                            keys.ephemeralRamKey
                        )
                        updatedHistory.add(
                            0,
                            PasswordHistoryItem(
                                id = historyId,
                                changedAt = now
                            )
                        )
                        while (updatedHistory.size > MAX_PASSWORD_HISTORY) {
                            val removed = updatedHistory.removeAt(updatedHistory.lastIndex)
                            sealedHistoryPasswords.remove(removed.id)
                        }
                    }
                    sealedEntryPasswords[draft.id] = sealSecret(
                        draft.password,
                        keys.ephemeralRamKey
                    )
                    existingList[index] = previous.copy(
                        categoryId = draft.categoryId,
                        categoryName = categoryName,
                        title = cleanTitle,
                        username = draft.username.trim(),
                        url = draft.url.trim(),
                        notes = draft.notes,
                        updatedAt = now,
                        passwordHistory = updatedHistory,
                    )
                }

                persistUpdatedState(
                    keys,
                    _categories.value,
                    existingList
                )
            } ?: error("Vault is locked.")
        }
    }

    override suspend fun moveToTrash(entryId: Int): Result<Unit> = runCatching {
        writeMutex.withLock {
            session.withKeyMaterial { keys ->
                val now = utcNowString()
                var found = false
                val updated = _entries.value.map { entry ->
                    if (entry.id == entryId) {
                        found = true
                        entry.copy(
                            deletedAt = now,
                            updatedAt = now
                        )
                    } else {
                        entry
                    }
                }
                if (!found) error("Entry #$entryId not found.")
                persistUpdatedState(
                    keys,
                    _categories.value,
                    updated
                )
            } ?: error("Vault is locked.")
        }
    }

    override suspend fun restoreFromTrash(entryId: Int): Result<Unit> = runCatching {
        writeMutex.withLock {
            session.withKeyMaterial { keys ->
                val now = utcNowString()
                var found = false
                val updated = _entries.value.map { entry ->
                    if (entry.id == entryId) {
                        found = true
                        entry.copy(
                            deletedAt = null,
                            updatedAt = now
                        )
                    } else {
                        entry
                    }
                }
                if (!found) error("Entry #$entryId not found.")
                persistUpdatedState(
                    keys,
                    _categories.value,
                    updated
                )
            } ?: error("Vault is locked.")
        }
    }

    override suspend fun deleteEntryPermanently(entryId: Int): Result<Unit> = runCatching {
        writeMutex.withLock {
            session.withKeyMaterial { keys ->
                val target = _entries.value.firstOrNull { it.id == entryId } ?: error("Entry #$entryId not found.")
                val remaining = _entries.value.filterNot { it.id == entryId }
                val previousSealed = sealedEntryPasswords.remove(entryId)
                val previousHistory = target.passwordHistory.mapNotNull { item ->
                    sealedHistoryPasswords.remove(item.id)
                        ?.let { item.id to it }
                }
                try {
                    persistUpdatedState(
                        keys,
                        _categories.value,
                        remaining
                    )
                } catch (t: Throwable) {
                    if (previousSealed != null) sealedEntryPasswords[entryId] = previousSealed
                    previousHistory.forEach { [id, secret] -> sealedHistoryPasswords[id] = secret }
                    throw t
                }
            } ?: error("Vault is locked.")
        }
    }

    override suspend fun emptyTrash(): Result<Int> = runCatching {
        writeMutex.withLock {
            session.withKeyMaterial { keys ->
                val trashed = _entries.value.filter { it.isTrashed }
                if (trashed.isEmpty()) return@withKeyMaterial 0
                val remaining = _entries.value.filterNot { it.isTrashed }
                val removedSealed = mutableMapOf<Int, SealedSecret>()
                val removedHistory = mutableMapOf<String, SealedSecret>()
                trashed.forEach { (val id, val passwordHistory) ->
                    sealedEntryPasswords.remove(id)
                        ?.let { removedSealed[id] = it }
                    passwordHistory.forEach { item ->
                        sealedHistoryPasswords.remove(item.id)
                            ?.let { removedHistory[item.id] = it }
                    }
                }
                try {
                    persistUpdatedState(
                        keys,
                        _categories.value,
                        remaining
                    )
                    trashed.size
                } catch (t: Throwable) {
                    removedSealed.forEach { [id, secret] -> sealedEntryPasswords[id] = secret }
                    removedHistory.forEach { [id, secret] -> sealedHistoryPasswords[id] = secret }
                    throw t
                }
            } ?: error("Vault is locked.")
        }
    }

    override suspend fun addCategory(name: String): Result<Category> = runCatching {
        val clean = name.trim()
        if (clean.isEmpty()) error("Category name cannot be empty.")
        writeMutex.withLock {
            session.withKeyMaterial { keys ->
                if (_categories.value.any {
                        it.name.equals(
                            clean,
                            ignoreCase = true
                        )
                    }) {
                    error("Category '$clean' already exists.")
                }
                val created = Category(
                    id = nextCategoryId++,
                    name = clean
                )
                val updatedCategories = _categories.value + created
                persistUpdatedState(
                    keys,
                    updatedCategories,
                    _entries.value
                )
                created
            } ?: error("Vault is locked.")
        }
    }

    override suspend fun renameCategory(categoryId: Int, newName: String): Result<Unit> = runCatching {
        val clean = newName.trim()
        if (clean.isEmpty()) error("Category name cannot be empty.")
        writeMutex.withLock {
            session.withKeyMaterial { keys ->
                if (_categories.value.any { (val id, val name) ->
                        id != categoryId && name.equals(
                            clean,
                            ignoreCase = true
                        )
                    }) {
                    error("Category '$clean' already exists.")
                }
                val updatedCategories = _categories.value.map { cat ->
                    if (cat.id == categoryId) cat.copy(name = clean) else cat
                }
                val updatedEntries = _entries.value.map { entry ->
                    if (entry.categoryId == categoryId) entry.copy(categoryName = clean) else entry
                }
                persistUpdatedState(
                    keys,
                    updatedCategories,
                    updatedEntries
                )
            } ?: error("Vault is locked.")
        }
    }

    override suspend fun deleteCategory(categoryId: Int): Result<Unit> = runCatching {
        writeMutex.withLock {
            session.withKeyMaterial { keys ->
                if (_categories.value.size <= 1) {
                    error("At least one category must remain.")
                }
                val updatedCategories = _categories.value.filterNot { it.id == categoryId }
                val updatedEntries = _entries.value.map { entry ->
                    if (entry.categoryId == categoryId) {
                        entry.copy(
                            categoryId = null,
                            categoryName = "Uncategorised"
                        )
                    } else {
                        entry
                    }
                }
                persistUpdatedState(
                    keys,
                    updatedCategories,
                    updatedEntries
                )
            } ?: error("Vault is locked.")
        }
    }

    override suspend fun exportEncryptedBackup(destination: Path): Result<Unit> = runCatching {
        if (!storage.exists()) error("Vault file does not exist.")
        storage.copyEncryptedVaultTo(destination)
    }

    override suspend fun exportPlaintextJson(destination: Path): Result<Unit> = runCatching {
        writeMutex.withLock {
            session.withKeyMaterial { keys ->
                (val categories1 = categories, val entries1 = entries) = buildDocumentFromMemory(keys.ephemeralRamKey)
                val export = VaultExportPayload(
                    exportedAt = utcNowString(),
                    categories = categories1,
                    entries = entries1.filter { it.deletedAt == null },
                )
                val text = json.encodeToString(
                    VaultExportPayload.serializer(),
                    export
                )
                withContext(Dispatchers.IO) {
                    destination.parent?.let(Files::createDirectories)
                    Files.writeString(
                        destination,
                        text,
                        StandardCharsets.UTF_8
                    )
                    AppPaths.applyOwnerOnlyFilePermissions(destination)
                }
            } ?: error("Vault is locked.")
        }
    }

    override suspend fun importPlaintextJson(source: Path): Result<Int> = runCatching {
        writeMutex.withLock {
            session.withKeyMaterial { keys ->
                val raw = withContext(Dispatchers.IO) {
                    Files.readString(
                        source,
                        StandardCharsets.UTF_8
                    )
                }
                (val categories1 = categories, val entries1 = entries) = json.decodeFromString<VaultExportPayload>(raw)
                val categories = _categories.value.toMutableList()
                val categoryNameToId = categories.associate { (val id, val name) -> name.lowercase() to id }
                    .toMutableMap()
                val importedCatIdMap = mutableMapOf<Int, Int>()

                for ((val id, val name) in categories1) {
                    val existingId = categoryNameToId[name.trim()
                        .lowercase()]
                    if (existingId != null) {
                        importedCatIdMap[id] = existingId
                    } else {
                        val created = Category(
                            id = nextCategoryId++,
                            name = name.trim()
                        )
                        categories.add(created)
                        categoryNameToId[created.name.lowercase()] = created.id
                        importedCatIdMap[id] = created.id
                    }
                }

                val entries = _entries.value.toMutableList()
                var importedCount = 0
                val now = utcNowString()

                for ((val categoryId, val title, val username, val password1 = password, val url, val notes, val createdAt, val updatedAt, val deletedAt, val passwordHistory) in entries1) {
                    if (title.isBlank() || password1.isEmpty()) continue
                    val mappedCategoryId = categoryId?.let { importedCatIdMap[it] } ?: categories.firstOrNull()?.id
                    val mappedCategoryName = categories.firstOrNull { it.id == mappedCategoryId }?.name ?: "Uncategorised"
                    val newId = nextEntryId++
                    sealedEntryPasswords[newId] = sealSecret(
                        password1,
                        keys.ephemeralRamKey
                    )
                    val historyItems = passwordHistory.map { (val password, val changedAt) ->
                        val hid = UUID.randomUUID()
                            .toString()
                        sealedHistoryPasswords[hid] = sealSecret(
                            password,
                            keys.ephemeralRamKey
                        )
                        PasswordHistoryItem(
                            id = hid,
                            changedAt = changedAt
                        )
                    }
                    entries.add(
                        0,
                        VaultEntry(
                            id = newId,
                            categoryId = mappedCategoryId,
                            categoryName = mappedCategoryName,
                            title = title.trim(),
                            username = username.trim(),
                            url = url.trim(),
                            notes = notes,
                            createdAt = createdAt.ifBlank { now },
                            updatedAt = updatedAt.ifBlank { now },
                            deletedAt = deletedAt,
                            passwordHistory = historyItems,
                        ),
                    )
                    importedCount++
                }

                persistUpdatedState(
                    keys,
                    categories,
                    entries
                )
                importedCount
            } ?: error("Vault is locked.")
        }
    }

    private suspend fun persistUpdatedState(
        keys: SessionKeyMaterial,
        newCategories: List<Category>,
        newEntries: List<VaultEntry>,
    ) {
        val doc = buildDocumentFromState(
            newCategories,
            newEntries,
            keys.ephemeralRamKey
        )
        val encrypted = serializeAndEncrypt(
            doc,
            keys.vaultKey,
            keys.salt,
            keys.argon2Params
        )
        lastKnownFileSha256 = storage.writeAtomic(
            bytes = encrypted,
            expectedPreviousSha256 = lastKnownFileSha256,
            createBackup = true,
        )
        _categories.value = newCategories
        _entries.value = newEntries
    }

    private fun loadDocumentIntoMemory(
        doc: VaultDocument,
        ramKey: ByteArray,
        fileSha: ByteArray,
    ) {
        clearInMemoryState()
        val categories = doc.categories.map { (val id, val name) ->
            Category(
                id = id,
                name = name
            )
        }
        val categoryMap = categories.associateBy { it.id }

        nextCategoryId = maxOf(
            doc.nextCategoryId,
                               (categories.maxOfOrNull { it.id } ?: 0) + 1)
        nextEntryId = maxOf(
            doc.nextEntryId,
                            (doc.entries.maxOfOrNull { it.id } ?: 0) + 1)

        val entries = doc.entries.map { (val id1 = id, val categoryId, val title, val username, val password1 = password, val url, val notes, val createdAt, val updatedAt, val deletedAt, val passwordHistory) ->
            sealedEntryPasswords[id1] = sealSecret(
                password1,
                ramKey
            )
            val historyItems = passwordHistory.map { (val id, val password, val changedAt) ->
                sealedHistoryPasswords[id] = sealSecret(
                    password,
                    ramKey
                )
                PasswordHistoryItem(
                    id = id,
                    changedAt = changedAt
                )
            }
            VaultEntry(
                id = id1,
                categoryId = categoryId,
                categoryName = categoryId?.let { categoryMap[it]?.name } ?: "Uncategorised",
                title = title,
                username = username,
                url = url,
                notes = notes,
                createdAt = createdAt,
                updatedAt = updatedAt,
                deletedAt = deletedAt,
                passwordHistory = historyItems,
            )
        }

        _categories.value = categories
        _entries.value = entries
        lastKnownFileSha256 = fileSha
    }

    private fun buildDocumentFromMemory(ramKey: ByteArray): VaultDocument = buildDocumentFromState(
        _categories.value,
        _entries.value,
        ramKey
    )

    private fun buildDocumentFromState(
        categories: List<Category>,
        entries: List<VaultEntry>,
        ramKey: ByteArray,
    ): VaultDocument {
        val entryRecords = entries.map { (val id, val categoryId, val title, val username, val url, val notes, val createdAt, val updatedAt, val deletedAt, val passwordHistory) ->
            val password = sealedEntryPasswords[id]?.let {
                unsealSecret(
                    it,
                    ramKey
                )
            } ?: error("Missing sealed password for entry #$id.")
            val historyRecords = passwordHistory.mapNotNull { (val id1 = id, val changedAt) ->
                sealedHistoryPasswords[id1]?.let { sealed ->
                    PasswordHistoryRecord(
                        id = id1,
                        password = unsealSecret(
                            sealed,
                            ramKey
                        ),
                        changedAt = changedAt,
                    )
                }
            }
            EntryRecord(
                id = id,
                categoryId = categoryId,
                title = title,
                username = username,
                password = password,
                url = url,
                notes = notes,
                createdAt = createdAt,
                updatedAt = updatedAt,
                deletedAt = deletedAt,
                passwordHistory = historyRecords,
            )
        }
        return VaultDocument(
            schemaVersion = VaultDocument.CURRENT_SCHEMA_VERSION,
            nextCategoryId = nextCategoryId,
            nextEntryId = nextEntryId,
            categories = categories.map { (val id, val name) ->
                CategoryRecord(
                    id = id,
                    name = name
                )
            },
            entries = entryRecords,
        )
    }

    private suspend fun serializeAndEncrypt(
        doc: VaultDocument,
        vaultKey: ByteArray,
        salt: ByteArray,
        params: Argon2Params,
    ): ByteArray = withContext(Dispatchers.Default) {
        val payloadBytes = json.encodeToString(
            VaultDocument.serializer(),
            doc
        )
            .toByteArray(StandardCharsets.UTF_8)
        try {
            codec.encryptWithDerivedKey(
                payloadBytes,
                vaultKey,
                salt,
                params
            )
        } finally {
            payloadBytes.fill(0)
        }
    }

    private fun sealSecret(secret: String, ramKey: ByteArray): SealedSecret {
        val iv = crypto.randomBytes(JvmCryptoEngine.IV_LEN)
        val plain = secret.toByteArray(StandardCharsets.UTF_8)
        return try {
            SealedSecret(
                iv = iv,
                ciphertext = crypto.encryptAesGcm(
                    plain,
                    ramKey,
                    iv
                )
            )
        } finally {
            plain.fill(0)
        }
    }

    private fun unsealSecret(sealed: SealedSecret, ramKey: ByteArray): String {
        val plain = crypto.decryptAesGcm(
            sealed.ciphertext,
            ramKey,
            sealed.iv
        )
        return try {
            String(
                plain,
                StandardCharsets.UTF_8
            )
        } finally {
            plain.fill(0)
        }
    }

    private fun clearInMemoryState() {
        _entries.value = emptyList()
        _categories.value = emptyList()
        sealedEntryPasswords.values.forEach { it.ciphertext.fill(0) }
        sealedEntryPasswords.clear()
        sealedHistoryPasswords.values.forEach { it.ciphertext.fill(0) }
        sealedHistoryPasswords.clear()
        lastKnownFileSha256 = null
    }

    private fun utcNowString(): String {
        val now = clock.now()
            .toLocalDateTime(TimeZone.UTC)
        val y = now.year.toString()
            .padStart(
                4,
                '0'
            )
        val mo = (now.month.ordinal + 1).toString()
            .padStart(
                2,
                '0'
            )
        val d = now.day.toString()
            .padStart(
                2,
                '0'
            )
        val h = now.hour.toString()
            .padStart(
                2,
                '0'
            )
        val mi = now.minute.toString()
            .padStart(
                2,
                '0'
            )
        val s = now.second.toString()
            .padStart(
                2,
                '0'
            )
        return "$y-$mo-$d $h:$mi:$s"
    }

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].toInt() xor b[i].toInt())
        }
        return diff == 0
    }

    private class SealedSecret(
        val iv: ByteArray,
        val ciphertext: ByteArray,
    )

    companion object {
        private const val MAX_PASSWORD_HISTORY = 10
    }
}
