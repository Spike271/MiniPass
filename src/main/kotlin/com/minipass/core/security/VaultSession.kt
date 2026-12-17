package com.minipass.core.security

import kotlin.math.min
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class SessionKeyMaterial(
    val vaultKey: ByteArray,
    val salt: ByteArray,
    val argon2Params: Argon2Params,
    val ephemeralRamKey: ByteArray,
) {
    fun zeroOut() {
        vaultKey.fill(0)
        ephemeralRamKey.fill(0)
    }
}

class VaultSession {
    private val mutex = Mutex()
    private var keyMaterial: SessionKeyMaterial? = null

    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    private val _failedAttempts = MutableStateFlow(0)
    val failedAttempts: StateFlow<Int> = _failedAttempts.asStateFlow()

    suspend fun unlock(
        vaultKey: ByteArray,
        salt: ByteArray,
        argon2Params: Argon2Params,
        ephemeralRamKey: ByteArray,
    ) = mutex.withLock {
        keyMaterial?.zeroOut()
        keyMaterial = SessionKeyMaterial(
            vaultKey = vaultKey.copyOf(),
            salt = salt.copyOf(),
            argon2Params = argon2Params,
            ephemeralRamKey = ephemeralRamKey.copyOf(),
        )
        _failedAttempts.value = 0
        _isUnlocked.value = true
    }

    suspend fun rotateVaultKey(
        newVaultKey: ByteArray,
        newSalt: ByteArray,
        newArgon2Params: Argon2Params,
    ) = mutex.withLock {
        val current = keyMaterial ?: error("Vault is locked.")
        val ramKeyCopy = current.ephemeralRamKey.copyOf()
        current.zeroOut()
        keyMaterial = SessionKeyMaterial(
            vaultKey = newVaultKey.copyOf(),
            salt = newSalt.copyOf(),
            argon2Params = newArgon2Params,
            ephemeralRamKey = ramKeyCopy,
        )
    }

    suspend fun recordFailedAttempt(): Int = mutex.withLock {
        val updated = _failedAttempts.value + 1
        _failedAttempts.value = updated
        computeLockoutSeconds(updated)
    }

    fun currentLockoutSeconds(): Int = computeLockoutSeconds(_failedAttempts.value)

    suspend fun <T> withKeyMaterial(block: suspend (SessionKeyMaterial) -> T): T? {
        val copy = mutex.withLock {
            (val vaultKey, val salt, val argon2Params, val ephemeralRamKey) = keyMaterial ?: return null
            SessionKeyMaterial(
                vaultKey = vaultKey.copyOf(),
                salt = salt.copyOf(),
                argon2Params = argon2Params,
                ephemeralRamKey = ephemeralRamKey.copyOf(),
            )
        }
        return try {
            block(copy)
        } finally {
            copy.zeroOut()
        }
    }

    suspend fun lock() = mutex.withLock {
        keyMaterial?.zeroOut()
        keyMaterial = null
        _isUnlocked.value = false
    }

    companion object {
        const val FREE_ATTEMPTS = 3
        const val MAX_LOCKOUT_SECONDS = 60

        fun computeLockoutSeconds(attempts: Int): Int {
            if (attempts < FREE_ATTEMPTS) return 0
            val power = attempts - FREE_ATTEMPTS
            val seconds = 1L shl min(power, 20)
            return min(seconds, MAX_LOCKOUT_SECONDS.toLong()).toInt()
        }
    }
}
