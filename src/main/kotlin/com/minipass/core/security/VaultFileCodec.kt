package com.minipass.core.security

import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.AEADBadTagException

class VaultFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)

class VaultAuthenticationException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class VaultHeader(
    val version: Byte,
    val kdfId: Byte,
    val argon2Params: Argon2Params,
    val salt: ByteArray,
    val iv: ByteArray,
)

data class DecryptedVaultContainer(
    val header: VaultHeader,
    val payloadBytes: ByteArray,
)

/**
 * Pure-JVM authenticated binary vault container (`.mpass`).
 *
 * Binary layout:
 * - Magic:       5 bytes ("MPASS")
 * - Version:     1 byte  (0x01)
 * - KDF ID:      1 byte  (0x01 = Argon2id)
 * - Memory KiB:  4 bytes (big-endian int)
 * - Iterations:  4 bytes (big-endian int)
 * - Parallelism: 4 bytes (big-endian int)
 * - Salt:       16 bytes
 * - IV:         12 bytes
 * - Ciphertext:  variable + 16-byte AES-256-GCM tag
 *
 * The entire 47-byte header is authenticated as AES-GCM AAD.
 * Plaintext is length-prefixed and padded to 4,096-byte blocks to mask exact entry counts.
 */
class VaultFileCodec(
    private val crypto: CryptoEngine,
) {
    fun parseHeader(fileBytes: ByteArray): VaultHeader {
        if (fileBytes.size < HEADER_LEN + MIN_GCM_OVERHEAD) {
            throw VaultFormatException("Vault file is truncated or invalid.")
        }
        val magic = fileBytes.copyOfRange(0, MAGIC.size)
        if (!magic.contentEquals(MAGIC)) {
            throw VaultFormatException("File is not a valid MiniPass v2 vault.")
        }

        val buf = ByteBuffer.wrap(fileBytes, MAGIC.size, HEADER_LEN - MAGIC.size)
            .order(ByteOrder.BIG_ENDIAN)
        val version = buf.get()
        if (version != FORMAT_VERSION) {
            throw VaultFormatException("Unsupported vault format version: $version.")
        }
        val kdfId = buf.get()
        if (kdfId != KDF_ARGON2ID) {
            throw VaultFormatException("Unsupported vault KDF id: $kdfId.")
        }
        val memoryKiB = buf.int
        val iterations = buf.int
        val parallelism = buf.int
        val params = runCatching {
            Argon2Params(memoryKiB = memoryKiB, iterations = iterations, parallelism = parallelism)
        }.getOrElse { e ->
            throw VaultFormatException("Invalid Argon2 parameters in vault header.", e)
        }
        val salt = ByteArray(JvmCryptoEngine.SALT_LEN).also { buf.get(it) }
        val iv = ByteArray(JvmCryptoEngine.IV_LEN).also { buf.get(it) }
        return VaultHeader(
            version = version,
            kdfId = kdfId,
            argon2Params = params,
            salt = salt,
            iv = iv,
        )
    }

    fun encryptWithDerivedKey(
        payloadBytes: ByteArray,
        derivedKey: ByteArray,
        salt: ByteArray,
        argon2Params: Argon2Params,
    ): ByteArray {
        val iv = crypto.randomBytes(JvmCryptoEngine.IV_LEN)
        val headerBytes = encodeHeader(argon2Params, salt, iv)
        val padded = padPayload(payloadBytes)
        return try {
            val ciphertext = crypto.encryptAesGcm(
                plaintext = padded,
                key = derivedKey,
                iv = iv,
                aad = headerBytes,
            )
            ByteArray(headerBytes.size + ciphertext.size).also { out ->
                System.arraycopy(headerBytes, 0, out, 0, headerBytes.size)
                System.arraycopy(ciphertext, 0, out, headerBytes.size, ciphertext.size)
            }
        } finally {
            padded.fill(0)
        }
    }

    fun decryptWithDerivedKey(
        fileBytes: ByteArray,
        derivedKey: ByteArray,
    ): DecryptedVaultContainer {
        val header = parseHeader(fileBytes)
        val headerBytes = fileBytes.copyOfRange(0, HEADER_LEN)
        val ciphertext = fileBytes.copyOfRange(HEADER_LEN, fileBytes.size)
        val padded = try {
            crypto.decryptAesGcm(
                ciphertextWithTag = ciphertext,
                key = derivedKey,
                iv = header.iv,
                aad = headerBytes,
            )
        } catch (e: AEADBadTagException) {
            throw VaultAuthenticationException("Incorrect master password or tampered vault.", e)
        } catch (e: Exception) {
            throw VaultAuthenticationException("Failed to decrypt vault.", e)
        }
        return try {
            val payload = unpadPayload(padded)
            DecryptedVaultContainer(header = header, payloadBytes = payload)
        } finally {
            padded.fill(0)
        }
    }

    private fun encodeHeader(
        params: Argon2Params,
        salt: ByteArray,
        iv: ByteArray,
    ): ByteArray {
        val buf = ByteBuffer.allocate(HEADER_LEN).order(ByteOrder.BIG_ENDIAN)
        buf.put(MAGIC)
        buf.put(FORMAT_VERSION)
        buf.put(KDF_ARGON2ID)
        buf.putInt(params.memoryKiB)
        buf.putInt(params.iterations)
        buf.putInt(params.parallelism)
        buf.put(salt)
        buf.put(iv)
        return buf.array()
    }

    private fun padPayload(payload: ByteArray): ByteArray {
        val rawLen = 4 + payload.size
        val blocks = (rawLen + PADDING_BLOCK_BYTES - 1) / PADDING_BLOCK_BYTES
        val totalLen = (blocks.coerceAtLeast(1)) * PADDING_BLOCK_BYTES
        val out = ByteArray(totalLen)
        ByteBuffer.wrap(out, 0, 4).order(ByteOrder.BIG_ENDIAN).putInt(payload.size)
        System.arraycopy(payload, 0, out, 4, payload.size)
        if (totalLen > rawLen) {
            val randomPad = crypto.randomBytes(totalLen - rawLen)
            System.arraycopy(randomPad, 0, out, rawLen, randomPad.size)
        }
        return out
    }

    private fun unpadPayload(padded: ByteArray): ByteArray {
        if (padded.size < 4) {
            throw VaultFormatException("Decrypted payload is truncated.")
        }
        val len = ByteBuffer.wrap(padded, 0, 4).order(ByteOrder.BIG_ENDIAN).int
        if (len < 0 || 4 + len > padded.size) {
            throw VaultFormatException("Invalid payload length inside vault container.")
        }
        return padded.copyOfRange(4, 4 + len)
    }

    companion object {
        val MAGIC: ByteArray = byteArrayOf(0x4D, 0x50, 0x41, 0x53, 0x53) // "MPASS"
        const val FORMAT_VERSION: Byte = 0x01
        const val KDF_ARGON2ID: Byte = 0x01
        const val HEADER_LEN = 5 + 1 + 1 + 4 + 4 + 4 + JvmCryptoEngine.SALT_LEN + JvmCryptoEngine.IV_LEN // 47
        const val MIN_GCM_OVERHEAD = 16 + 4
        const val PADDING_BLOCK_BYTES = 4096
    }
}
