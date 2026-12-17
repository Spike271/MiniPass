package com.minipass.core.security

import com.minipass.feature.vault.domain.model.PasswordOptions
import com.minipass.feature.vault.domain.model.PasswordStrength

data class Argon2Params(
    val memoryKiB: Int = DEFAULT_MEMORY_KIB,
    val iterations: Int = DEFAULT_ITERATIONS,
    val parallelism: Int = DEFAULT_PARALLELISM,
) {
    init {
        require(memoryKiB >= 1024) { "Argon2 memory must be at least 1024 KiB." }
        require(iterations >= 1) { "Argon2 iterations must be at least 1." }
        require(parallelism in 1..16) { "Argon2 parallelism must be in 1..16." }
    }

    companion object {
        const val DEFAULT_MEMORY_KIB = 65_536 // 64 MiB
        const val DEFAULT_ITERATIONS = 3
        const val DEFAULT_PARALLELISM = 1
    }
}

interface CryptoEngine {
    val defaultArgon2Params: Argon2Params

    fun randomBytes(length: Int): ByteArray
    fun deriveKeyArgon2id(
        masterPassword: CharArray,
        salt: ByteArray,
        params: Argon2Params = defaultArgon2Params,
    ): ByteArray

    fun encryptAesGcm(
        plaintext: ByteArray,
        key: ByteArray,
        iv: ByteArray,
        aad: ByteArray = ByteArray(0),
    ): ByteArray

    fun decryptAesGcm(
        ciphertextWithTag: ByteArray,
        key: ByteArray,
        iv: ByteArray,
        aad: ByteArray = ByteArray(0),
    ): ByteArray

    fun sha256(bytes: ByteArray): ByteArray

    fun generatePassword(options: PasswordOptions): String
    fun evaluateStrength(options: PasswordOptions): PasswordStrength
    fun evaluatePasswordStrength(password: String): PasswordStrength
}
