package com.minipass.core.platform

import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SingleInstanceLockTest {
    @Test
    fun secondLaunchSignalsPrimaryOverUnixDomainSocketAndReleasesCleanlyOnClose() {
        val dir = createTempDirectory("minipass-ipc-test")
        val lockFile = dir.resolve("minipass.lock")
        val socketFile = dir.resolve("minipass.sock")
        try {
            val first = SingleInstanceLock.tryAcquireOrFocusExisting(lockFile, socketFile)
            val acquired = assertIs<InstanceAcquireResult.Acquired>(first)

            val focusReceived = CountDownLatch(1)
            acquired.lock.setOnFocusRequested { focusReceived.countDown() }

            // Note: Within the same JVM process, FileChannel.tryLock throws OverlappingFileLockException
            // (caught and treated as locked), triggering the Unix domain socket FOCUS signal.
            val second = SingleInstanceLock.tryAcquireOrFocusExisting(lockFile, socketFile)
            assertEquals(InstanceAcquireResult.FocusedExistingInstance, second)
            assertTrue(focusReceived.await(2, TimeUnit.SECONDS), "Primary instance did not receive FOCUS signal")

            // Closing primary removes socket and frees lock for a new instance
            acquired.lock.close()
            assertFalse(Files.exists(socketFile))

            val third = SingleInstanceLock.tryAcquireOrFocusExisting(lockFile, socketFile)
            val thirdAcquired = assertIs<InstanceAcquireResult.Acquired>(third)
            thirdAcquired.lock.close()
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
