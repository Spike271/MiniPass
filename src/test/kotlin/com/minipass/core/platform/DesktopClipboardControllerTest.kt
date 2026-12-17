package com.minipass.core.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopClipboardControllerTest {
    private class FakeSystemClipboard(var contents: String? = null) : SystemClipboardAdapter {
        var lastConcealed: Boolean? = null
        var clearCalls = 0

        override fun readText(): String? = contents
        override fun writeText(text: String, concealed: Boolean) {
            contents = text
            lastConcealed = concealed
        }

        override fun clear() {
            clearCalls++
            contents = ""
        }
    }

    @Test
    fun autoClearsWhenClipboardStillHoldsCopiedSecretAndPassesConcealedFlag() = runTest {
        val systemClipboard = FakeSystemClipboard()
        val controller = DesktopClipboardController(scope = this, clipboard = systemClipboard)
        var clearedCallbackCount = 0

        controller.copyWithAutoClear("my-secret", concealed = true, clearAfterMillis = 20_000L) {
            clearedCallbackCount++
        }
        assertEquals("my-secret", systemClipboard.contents)
        assertEquals(true, systemClipboard.lastConcealed)

        advanceTimeBy(19_999L.milliseconds)
        runCurrent()
        assertEquals("my-secret", systemClipboard.contents)
        assertEquals(0, clearedCallbackCount)

        advanceTimeBy(1L.milliseconds)
        runCurrent()
        assertEquals("", systemClipboard.contents)
        assertEquals(1, systemClipboard.clearCalls)
        assertEquals(1, clearedCallbackCount)
    }

    @Test
    fun doesNotWipeClipboardIfUserCopiedSomethingElse() = runTest {
        val systemClipboard = FakeSystemClipboard()
        val controller = DesktopClipboardController(scope = this, clipboard = systemClipboard)
        var clearedCallbackCount = 0

        controller.copyWithAutoClear("secret-1", clearAfterMillis = 20_000L) {
            clearedCallbackCount++
        }
        systemClipboard.contents = "user-copied-url"

        advanceTimeBy(25_000L.milliseconds)
        runCurrent()

        assertEquals("user-copied-url", systemClipboard.contents)
        assertEquals(0, clearedCallbackCount)
    }

    @Test
    fun copyingSameValueAgainResetsTimerWithoutAbaRace() = runTest {
        val systemClipboard = FakeSystemClipboard()
        val controller = DesktopClipboardController(scope = this, clipboard = systemClipboard)

        controller.copyWithAutoClear("same-secret", clearAfterMillis = 10_000L)
        advanceTimeBy(7_000L.milliseconds)
        controller.copyWithAutoClear("same-secret", clearAfterMillis = 10_000L)

        // 4 seconds later (11s after first copy): second copy must still remain for 6 more seconds!
        advanceTimeBy(4_000L.milliseconds)
        runCurrent()
        assertEquals("same-secret", systemClipboard.contents)

        advanceTimeBy(6_000L.milliseconds)
        runCurrent()
        assertEquals("", systemClipboard.contents)
    }

    @Test
    fun clearIfOwnedClearsImmediatelyOnLockOrExitAndRespectsExternalChanges() = runTest {
        val systemClipboard = FakeSystemClipboard()
        val controller = DesktopClipboardController(scope = this, clipboard = systemClipboard)

        controller.copyWithAutoClear("exit-secret", clearAfterMillis = 20_000L)
        assertTrue(controller.clearIfOwned())
        assertEquals("", systemClipboard.contents)
        assertFalse(controller.clearIfOwned())

        controller.copyWithAutoClear("another-secret", clearAfterMillis = 20_000L)
        systemClipboard.contents = "keep-me"
        assertFalse(controller.clearIfOwned())
        assertEquals("keep-me", systemClipboard.contents)
    }

    @Test
    fun appPathsResolvePerOperatingSystem() {
        val winDir = AppPaths.dataDir(
            os = DesktopOs.WINDOWS,
            env = mapOf("APPDATA" to "C:\\Users\\Alice\\AppData\\Roaming"),
            userHome = "C:\\Users\\Alice",
        )
        assertTrue(winDir.toString().endsWith("MiniPass"))

        val macDir = AppPaths.dataDir(
            os = DesktopOs.MACOS,
            env = emptyMap(),
            userHome = "/Users/alice",
        )
        assertTrue(macDir.toString().replace('\\', '/').endsWith("Library/Application Support/MiniPass"))

        val linuxData = AppPaths.dataDir(
            os = DesktopOs.LINUX,
            env = mapOf("XDG_DATA_HOME" to "/home/alice/.xdg-data"),
            userHome = "/home/alice",
        )
        val linuxConfig = AppPaths.configDir(
            os = DesktopOs.LINUX,
            env = mapOf("XDG_CONFIG_HOME" to "/home/alice/.xdg-config"),
            userHome = "/home/alice",
        )
        assertTrue(linuxData.toString().replace('\\', '/').endsWith(".xdg-data/minipass"))
        assertTrue(linuxConfig.toString().replace('\\', '/').endsWith(".xdg-config/minipass"))
    }

    @Test
    fun nativeFfmClipboardAdapterInitializesOnWindowsAndMacOs() {
        val adapter = PlatformClipboardFactory.create()
        if (AppPaths.currentOs == DesktopOs.WINDOWS || AppPaths.currentOs == DesktopOs.MACOS) {
            assertTrue(adapter.supportsConcealedCopy, "Expected FFM concealed clipboard adapter on ${AppPaths.currentOs}")
        }
        if (AppPaths.currentOs == DesktopOs.WINDOWS) {
            assertTrue(NativeWindowTheme.isAvailableOnCurrentOs(), "Expected Windows DWM title bar bridge")
        }
    }
}
