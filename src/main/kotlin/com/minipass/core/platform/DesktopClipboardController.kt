package com.minipass.core.platform

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

class DesktopClipboardController(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val clipboard: SystemClipboardAdapter = PlatformClipboardFactory.create(),
) : ClipboardController {
    private val lock = Any()
    private var clearJob: Job? = null
    private var lastCopiedHash: ByteArray? = null
    private var activeCopyToken: Long = 0L

    override fun copyWithAutoClear(
        value: String,
        concealed: Boolean,
        clearAfterMillis: Long,
        onCleared: () -> Unit,
    ) {
        val hash = sha256(value)
        val token: Long
        synchronized(lock) {
            clearJob?.cancel()
            activeCopyToken++
            token = activeCopyToken
            lastCopiedHash = hash
            clipboard.writeText(value, concealed = concealed)

            clearJob = scope.launch {
                delay(clearAfterMillis.milliseconds)
                val cleared = clearIfTokenMatches(expectedToken = token, expectedHash = hash)
                if (cleared) {
                    onCleared()
                }
            }
        }
    }

    override fun clearIfOwned(): Boolean {
        val ownedHash = synchronized(lock) {
            clearJob?.cancel()
            clearJob = null
            activeCopyToken++
            val hash = lastCopiedHash
            lastCopiedHash = null
            hash
        } ?: return false

        return clearClipboardIfHashMatches(ownedHash)
    }

    private fun clearIfTokenMatches(expectedToken: Long, expectedHash: ByteArray): Boolean {
        val shouldCheck = synchronized(lock) {
            if (activeCopyToken == expectedToken && lastCopiedHash != null) {
                lastCopiedHash = null
                clearJob = null
                true
            } else {
                false
            }
        }
        return if (shouldCheck) clearClipboardIfHashMatches(expectedHash) else false
    }

    private fun clearClipboardIfHashMatches(expectedHash: ByteArray): Boolean {
        val current = clipboard.readText() ?: return false
        return if (sha256(current).contentEquals(expectedHash)) {
            clipboard.clear()
            true
        } else {
            false
        }
    }

    private fun sha256(text: String): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(StandardCharsets.UTF_8))
}
