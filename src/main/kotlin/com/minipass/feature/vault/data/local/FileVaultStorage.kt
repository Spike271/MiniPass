package com.minipass.feature.vault.data.local

import com.minipass.core.platform.AppPaths
import com.minipass.core.security.CryptoEngine
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import kotlin.time.Clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

class FileVaultStorage(
    override val vaultPath: Path = AppPaths.vaultFile(),
    private val backupsDir: Path = vaultPath.parent?.resolve("backups") ?: AppPaths.backupsDir(),
    private val crypto: CryptoEngine,
    private val maxBackups: Int = 5,
    private val clock: Clock = Clock.System,
): VaultStorage {
    override fun exists(): Boolean = Files.isRegularFile(vaultPath)

    override suspend fun readRaw(): ByteArray = withContext(Dispatchers.IO) {
        Files.readAllBytes(vaultPath)
    }

    override suspend fun readExternalRaw(source: Path): ByteArray = withContext(Dispatchers.IO) {
        Files.readAllBytes(source)
    }

    override suspend fun writeAtomic(
        bytes: ByteArray,
        expectedPreviousSha256: ByteArray?,
        createBackup: Boolean,
    ): ByteArray = withContext(Dispatchers.IO) {
        val parent = vaultPath.parent
        if (parent != null) {
            AppPaths.ensureOwnerOnlyDir(parent)
        }

        if (Files.isRegularFile(vaultPath)) {
            val currentOnDisk = Files.readAllBytes(vaultPath)
            if (expectedPreviousSha256 != null) {
                val actualHash = crypto.sha256(currentOnDisk)
                if (!actualHash.contentEquals(expectedPreviousSha256)) {
                    throw VaultExternalModificationException(
                        "Vault file changed on disk outside MiniPass. Lock and unlock to reload before saving.",
                    )
                }
            }
            if (createBackup) {
                createRollingBackup(currentOnDisk)
            }
        }

        val tmpPath = vaultPath.resolveSibling("${vaultPath.fileName}.tmp")
        try {
            FileChannel.open(
                tmpPath,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE,
            )
                .use { channel ->
                    val buf = ByteBuffer.wrap(bytes)
                    while (buf.hasRemaining()) {
                        channel.write(buf)
                    }
                    channel.force(true)
                }
            AppPaths.applyOwnerOnlyFilePermissions(tmpPath)

            try {
                Files.move(
                    tmpPath,
                    vaultPath,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tmpPath,
                    vaultPath,
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
            AppPaths.applyOwnerOnlyFilePermissions(vaultPath)
        } catch (t: Throwable) {
            try {
                Files.deleteIfExists(tmpPath)
            } catch (_: Throwable) { // Best-effort cleanup of temp file.
            }
            throw t
        }

        crypto.sha256(bytes)
    }

    override suspend fun copyEncryptedVaultTo(destination: Path) = withContext(Dispatchers.IO) {
        destination.parent?.let(Files::createDirectories)
        Files.copy(
            vaultPath,
            destination,
            StandardCopyOption.REPLACE_EXISTING
        )
        AppPaths.applyOwnerOnlyFilePermissions(destination)
    }

    private fun createRollingBackup(existingBytes: ByteArray) {
        try {
            AppPaths.ensureOwnerOnlyDir(backupsDir)
            val now = clock.now()
                .toLocalDateTime(TimeZone.UTC)
            val stamp = buildString {
                append(
                    now.year.toString()
                        .padStart(
                            4,
                            '0'
                        )
                )
                append(
                    now.month.ordinal.plus(1)
                        .toString()
                        .padStart(
                            2,
                            '0'
                        )
                )
                append(
                    now.day.toString()
                        .padStart(
                            2,
                            '0'
                        )
                )
                append('-')
                append(
                    now.hour.toString()
                        .padStart(
                            2,
                            '0'
                        )
                )
                append(
                    now.minute.toString()
                        .padStart(
                            2,
                            '0'
                        )
                )
                append(
                    now.second.toString()
                        .padStart(
                            2,
                            '0'
                        )
                )
                append('-')
                append(
                    (now.nanosecond / 1_000_000).toString()
                        .padStart(
                            3,
                            '0'
                        )
                )
            }
            val backupFile = backupsDir.resolve("vault-$stamp.mpass")
            Files.write(
                backupFile,
                existingBytes
            )
            AppPaths.applyOwnerOnlyFilePermissions(backupFile)

            val allBackups = Files.list(backupsDir)
                .use { stream ->
                    stream.filter {
                            Files.isRegularFile(it) && it.fileName.toString()
                                .endsWith(".mpass")
                        }
                        .sorted(Comparator.comparing<Path, String> { it.fileName.toString() }
                                    .reversed())
                        .toList()
                }
            allBackups.drop(maxBackups)
                .forEach { old ->
                    try {
                        Files.deleteIfExists(old)
                    } catch (_: Throwable) { // Best-effort pruning of older backup files.
                    }
                }
        } catch (_: Throwable) { // Backup failure must not block atomic vault writes.
        }
    }
}
