package com.minipass.feature.settings.data

import com.minipass.core.platform.AppPaths
import com.minipass.feature.vault.domain.model.AutoLockTimeout
import com.minipass.feature.vault.domain.model.ThemePreference
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class SettingsPayload(
    val themePreference: String = ThemePreference.SYSTEM.name,
    val autoLockTimeout: String = AutoLockTimeout.FIVE_MINUTES.name,
    val closeToTray: Boolean = true,
)

class SettingsDataStore(
    private val settingsFile: Path = AppPaths.configDir()
        .resolve("settings.json"),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }
    private val writeMutex = Mutex()
    private val state = MutableStateFlow(loadInitial())

    val themePreference: Flow<ThemePreference> = state.map { payload ->
        ThemePreference.entries.firstOrNull { it.name == payload.themePreference } ?: ThemePreference.SYSTEM
    }

    val autoLockTimeout: Flow<AutoLockTimeout> = state.map { payload ->
        AutoLockTimeout.entries.firstOrNull { it.name == payload.autoLockTimeout } ?: AutoLockTimeout.FIVE_MINUTES
    }

    val closeToTray: Flow<Boolean> = state.map { it.closeToTray }

    suspend fun setTheme(preference: ThemePreference) {
        update { it.copy(themePreference = preference.name) }
    }

    suspend fun setAutoLockTimeout(timeout: AutoLockTimeout) {
        update { it.copy(autoLockTimeout = timeout.name) }
    }

    suspend fun setCloseToTray(enabled: Boolean) {
        update { it.copy(closeToTray = enabled) }
    }

    private suspend fun update(transform: (SettingsPayload) -> SettingsPayload) {
        writeMutex.withLock {
            val updated = transform(state.value)
            state.value = updated
            withContext(Dispatchers.IO) {
                writeAtomic(updated)
            }
        }
    }

    private fun loadInitial(): SettingsPayload {
        if (!Files.isRegularFile(settingsFile)) return SettingsPayload()
        return try {
            val raw = Files.readString(
                settingsFile,
                StandardCharsets.UTF_8
            )
            json.decodeFromString<SettingsPayload>(raw)
        } catch (_: Throwable) {
            SettingsPayload()
        }
    }

    private fun writeAtomic(payload: SettingsPayload) {
        settingsFile.parent?.let(AppPaths::ensureOwnerOnlyDir)
        val tmp = settingsFile.resolveSibling("${settingsFile.fileName}.tmp")
        val text = json.encodeToString(
            SettingsPayload.serializer(),
            payload
        )
        Files.writeString(
            tmp,
            text,
            StandardCharsets.UTF_8
        )
        AppPaths.applyOwnerOnlyFilePermissions(tmp)
        try {
            Files.move(
                tmp,
                settingsFile,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                tmp,
                settingsFile,
                StandardCopyOption.REPLACE_EXISTING
            )
        }
        AppPaths.applyOwnerOnlyFilePermissions(settingsFile)
    }
}
