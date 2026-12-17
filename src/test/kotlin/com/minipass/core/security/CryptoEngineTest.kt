package com.minipass.core.security

import com.minipass.feature.vault.domain.model.PasswordOptions
import com.minipass.feature.vault.domain.model.PasswordStrengthLevel
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CryptoEngineTest {
    private val fastParams = Argon2Params(memoryKiB = 4096, iterations = 1, parallelism = 1)
    private val engine = JvmCryptoEngine(defaultArgon2Params = fastParams)
    private val codec = VaultFileCodec(engine)

    @Test
    fun argon2AndVaultContainerRoundTripAndAuthenticateHeaderAad() {
        val salt = engine.randomBytes(JvmCryptoEngine.SALT_LEN)
        val key = engine.deriveKeyArgon2id("MasterPass!2026".toCharArray(), salt, fastParams)
        val wrongKey = engine.deriveKeyArgon2id("WrongPass!2026".toCharArray(), salt, fastParams)

        val payload = "{\"entries\":[{\"title\":\"GitHub\"}]}".toByteArray()
        val container = codec.encryptWithDerivedKey(payload, key, salt, fastParams)

        // Header starts with MPASS magic and container is padded to 4096-byte payload blocks + 47 header + 16 GCM tag.
        assertContentEquals(VaultFileCodec.MAGIC, container.copyOfRange(0, 5))
        assertEquals(0, (container.size - VaultFileCodec.HEADER_LEN - 16) % VaultFileCodec.PADDING_BLOCK_BYTES)
        assertFalse(String(container).contains("GitHub"))

        val opened = codec.decryptWithDerivedKey(container, key)
        assertContentEquals(payload, opened.payloadBytes)

        // Wrong key fails authentication
        assertFailsWith<VaultAuthenticationException> {
            codec.decryptWithDerivedKey(container, wrongKey)
        }

        // Tampering with ciphertext fails authentication
        val tamperedBody = container.copyOf()
        tamperedBody[tamperedBody.lastIndex] = (tamperedBody[tamperedBody.lastIndex].toInt() xor 0xFF).toByte()
        assertFailsWith<VaultAuthenticationException> {
            codec.decryptWithDerivedKey(tamperedBody, key)
        }

        // Tampering with header metadata (valid iterations 1 -> 3) fails GCM AAD authentication
        val tamperedHeader = container.copyOf()
        tamperedHeader[14] = (tamperedHeader[14].toInt() xor 0x02).toByte()
        assertFailsWith<VaultAuthenticationException> {
            codec.decryptWithDerivedKey(tamperedHeader, key)
        }
    }

    @Test
    fun passwordGeneratorGuaranteesAllSelectedCharacterClassesAndAmbiguousFilter() {
        val options = PasswordOptions(
            length = 8,
            includeUppercase = true,
            includeLowercase = true,
            includeDigits = true,
            includeSymbols = true,
            excludeAmbiguous = true,
        )
        repeat(50) {
            val pwd = engine.generatePassword(options)
            assertEquals(8, pwd.length)
            assertTrue(pwd.any { it in 'A'..'Z' }, "Missing uppercase in $pwd")
            assertTrue(pwd.any { it in 'a'..'z' }, "Missing lowercase in $pwd")
            assertTrue(pwd.any { it in '0'..'9' }, "Missing digit in $pwd")
            assertTrue(pwd.any { !it.isLetterOrDigit() }, "Missing symbol in $pwd")
            assertTrue(pwd.none { it in "0O1lI|`'\"" }, "Ambiguous char in $pwd")
        }

        // Fallback to lowercase when all flags disabled
        val fallback = engine.generatePassword(
            PasswordOptions(
                length = 20,
                includeUppercase = false,
                includeLowercase = false,
                includeDigits = false,
                includeSymbols = false,
            ),
        )
        assertEquals(20, fallback.length)
        assertTrue(fallback.all { it in 'a'..'z' })
    }

    @Test
    fun entropyStrengthRanksLongLowercaseAboveShortMixed() {
        (val level, val entropyBits) = engine.evaluateStrength(
            PasswordOptions(
                length = 24,
                includeUppercase = false,
                includeLowercase = true,
                includeDigits = false,
                includeSymbols = false,
            ),
        )
        (val level1 = level, val entropyBits1 = entropyBits) = engine.evaluateStrength(
            PasswordOptions(
                length = 12,
                includeUppercase = true,
                includeLowercase = true,
                includeDigits = true,
                includeSymbols = true,
            ),
        )
        assertTrue(entropyBits > entropyBits1)
        assertEquals(PasswordStrengthLevel.EXCELLENT,
                     level
        )
        assertEquals(PasswordStrengthLevel.GOOD,
                     level1
        )

        val weakTyped = engine.evaluatePasswordStrength("aaaaaaaaaaaa")
        assertEquals(PasswordStrengthLevel.WEAK, weakTyped.level)
    }
}
