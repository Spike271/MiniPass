package com.minipass.feature.settings.data

import com.minipass.feature.vault.domain.model.AutoLockTimeout
import com.minipass.feature.vault.domain.model.ThemePreference
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class SettingsDataStoreTest {
    @Test
    fun persistsThemeAndAutoLockTimeoutAtomicallyAcrossInstances() = runTest {
        val dir = createTempDirectory("minipass-settings-test")
        val file = dir.resolve("settings.json")
        try {
            val store = SettingsDataStore(file)
            assertEquals(ThemePreference.SYSTEM, store.themePreference.first())
            assertEquals(AutoLockTimeout.FIVE_MINUTES, store.autoLockTimeout.first())
            assertTrue(store.closeToTray.first())

            store.setTheme(ThemePreference.LIGHT)
            store.setAutoLockTimeout(AutoLockTimeout.ONE_MINUTE)
            store.setCloseToTray(false)

            assertEquals(ThemePreference.LIGHT, store.themePreference.first())
            assertEquals(AutoLockTimeout.ONE_MINUTE, store.autoLockTimeout.first())
            assertFalse(store.closeToTray.first())
            assertTrue(java.nio.file.Files.isRegularFile(file))

            // Reload from disk in a fresh SettingsDataStore instance
            val reloaded = SettingsDataStore(file)
            assertEquals(ThemePreference.LIGHT, reloaded.themePreference.first())
            assertEquals(AutoLockTimeout.ONE_MINUTE, reloaded.autoLockTimeout.first())
            assertFalse(reloaded.closeToTray.first())
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
