package com.minipass.feature.vault.data.local

import java.nio.file.Path

class VaultExternalModificationException(message: String) : Exception(message)

interface VaultStorage {
    val vaultPath: Path

    fun exists(): Boolean
    suspend fun readRaw(): ByteArray
    suspend fun readExternalRaw(source: Path): ByteArray
    suspend fun writeAtomic(
        bytes: ByteArray,
        expectedPreviousSha256: ByteArray?,
        createBackup: Boolean = true,
    ): ByteArray

    suspend fun copyEncryptedVaultTo(destination: Path)
}
