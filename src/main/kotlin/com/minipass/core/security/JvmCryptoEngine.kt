package com.minipass.core.security

import com.minipass.feature.vault.domain.model.PasswordOptions
import com.minipass.feature.vault.domain.model.PasswordStrength
import com.minipass.feature.vault.domain.model.PasswordStrengthLevel
import java.nio.CharBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.log2
import kotlin.math.roundToInt
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

class JvmCryptoEngine(
    override val defaultArgon2Params: Argon2Params = Argon2Params(),
) : CryptoEngine {
    private val rng = SecureRandom()

    override fun randomBytes(length: Int): ByteArray = ByteArray(length).also(rng::nextBytes)

    override fun deriveKeyArgon2id(
        masterPassword: CharArray,
        salt: ByteArray,
        params: Argon2Params,
    ): ByteArray {
        require(masterPassword.isNotEmpty()) { "Master password cannot be empty." }
        require(salt.size == SALT_LEN) { "Salt must be $SALT_LEN bytes." }

        val passwordBytes = charArrayToUtf8Bytes(masterPassword)
        val output = ByteArray(KEY_LEN_BYTES)
        return try {
            val argon2Params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withSalt(salt)
                .withMemoryAsKB(params.memoryKiB)
                .withIterations(params.iterations)
                .withParallelism(params.parallelism)
                .build()
            val generator = Argon2BytesGenerator()
            generator.init(argon2Params)
            generator.generateBytes(passwordBytes, output, 0, output.size)
            output
        } finally {
            passwordBytes.fill(0)
        }
    }

    override fun encryptAesGcm(
        plaintext: ByteArray,
        key: ByteArray,
        iv: ByteArray,
        aad: ByteArray,
    ): ByteArray {
        require(key.size == KEY_LEN_BYTES) { "AES-256 key must be $KEY_LEN_BYTES bytes." }
        require(iv.size == IV_LEN) { "GCM IV must be $IV_LEN bytes." }

        val cipher = Cipher.getInstance(CIPHER_ALG)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_LEN_BITS, iv))
        if (aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        return cipher.doFinal(plaintext)
    }

    override fun decryptAesGcm(
        ciphertextWithTag: ByteArray,
        key: ByteArray,
        iv: ByteArray,
        aad: ByteArray,
    ): ByteArray {
        require(key.size == KEY_LEN_BYTES) { "AES-256 key must be $KEY_LEN_BYTES bytes." }
        require(iv.size == IV_LEN) { "GCM IV must be $IV_LEN bytes." }

        val cipher = Cipher.getInstance(CIPHER_ALG)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_LEN_BITS, iv))
        if (aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        return cipher.doFinal(ciphertextWithTag)
    }

    override fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    override fun generatePassword(options: PasswordOptions): String {
        val classes = buildList {
            if (options.includeUppercase) add(filterAmbiguous(UPPER, options.excludeAmbiguous))
            if (options.includeLowercase) add(filterAmbiguous(LOWER, options.excludeAmbiguous))
            if (options.includeDigits) add(filterAmbiguous(DIGITS, options.excludeAmbiguous))
            if (options.includeSymbols) add(filterAmbiguous(SYMBOLS, options.excludeAmbiguous))
            if (isEmpty()) add(filterAmbiguous(LOWER, options.excludeAmbiguous))
        }
        val pool = classes.joinToString(separator = "")
        val length = options.length.coerceIn(4, 128)
        val chars = CharArray(length)

        // Guarantee at least one character from every selected character class.
        var idx = 0
        if (length >= classes.size) {
            for (charset in classes) {
                chars[idx++] = charset[rng.nextInt(charset.length)]
            }
        }
        while (idx < length) {
            chars[idx++] = pool[rng.nextInt(pool.length)]
        }

        // Unbiased Fisher-Yates shuffle.
        for (i in chars.lastIndex downTo 1) {
            val j = rng.nextInt(i + 1)
            val tmp = chars[i]
            chars[i] = chars[j]
            chars[j] = tmp
        }
        return String(chars)
    }

    override fun evaluateStrength(options: PasswordOptions): PasswordStrength {
        val poolSize = buildList {
            if (options.includeUppercase) add(filterAmbiguous(UPPER, options.excludeAmbiguous))
            if (options.includeLowercase) add(filterAmbiguous(LOWER, options.excludeAmbiguous))
            if (options.includeDigits) add(filterAmbiguous(DIGITS, options.excludeAmbiguous))
            if (options.includeSymbols) add(filterAmbiguous(SYMBOLS, options.excludeAmbiguous))
            if (isEmpty()) add(filterAmbiguous(LOWER, options.excludeAmbiguous))
        }.sumOf { it.length }

        val length = options.length.coerceIn(1, 128)
        val entropyBits = (length * log2(poolSize.coerceAtLeast(1).toDouble())).roundToInt()
        return strengthFromEntropy(entropyBits)
    }

    override fun evaluatePasswordStrength(password: String): PasswordStrength {
        if (password.isEmpty()) {
            return PasswordStrength(score = 0, level = PasswordStrengthLevel.WEAK, entropyBits = 0)
        }
        var poolSize = 0
        if (password.any { it in 'a'..'z' }) poolSize += 26
        if (password.any { it in 'A'..'Z' }) poolSize += 26
        if (password.any { it in '0'..'9' }) poolSize += 10
        if (password.any { !it.isLetterOrDigit() && !it.isWhitespace() }) poolSize += 32
        if (password.any { it.isWhitespace() }) poolSize += 1
        if (poolSize == 0) poolSize = 26

        // Penalize heavily repeated single-character strings like "aaaaaaaaaaaa".
        val uniqueRatio = password.toSet().size.toDouble() / password.length.toDouble()
        val effectiveLength = password.length * (0.35 + 0.65 * uniqueRatio)
        val entropyBits = (effectiveLength * log2(poolSize.toDouble())).roundToInt()
        return strengthFromEntropy(entropyBits)
    }

    private fun strengthFromEntropy(entropyBits: Int): PasswordStrength {
        val level = when {
            entropyBits < 50 -> PasswordStrengthLevel.WEAK
            entropyBits < 80 -> PasswordStrengthLevel.GOOD
            else -> PasswordStrengthLevel.EXCELLENT
        }
        val score = ((entropyBits / 100.0) * 100.0).roundToInt().coerceIn(0, 100)
        return PasswordStrength(score = score, level = level, entropyBits = entropyBits)
    }

    private fun filterAmbiguous(charset: String, excludeAmbiguous: Boolean): String =
        if (!excludeAmbiguous) charset else charset.filterNot { it in AMBIGUOUS }

    private fun charArrayToUtf8Bytes(chars: CharArray): ByteArray {
        val byteBuffer = StandardCharsets.UTF_8.encode(CharBuffer.wrap(chars))
        val bytes = ByteArray(byteBuffer.remaining())
        byteBuffer.get(bytes)
        if (byteBuffer.hasArray()) {
            byteBuffer.array().fill(0)
        }
        return bytes
    }

    companion object {
        const val CIPHER_ALG = "AES/GCM/NoPadding"
        const val KEY_LEN_BYTES = 32
        const val SALT_LEN = 16
        const val IV_LEN = 12
        const val TAG_LEN_BITS = 128

        private const val UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
        private const val LOWER = "abcdefghijklmnopqrstuvwxyz"
        private const val DIGITS = "0123456789"
        private const val SYMBOLS = "!@#\$%^&*()-_=+[]{}|;:,.<>?"
        private const val AMBIGUOUS = "0O1lI|`'\""
    }
}
