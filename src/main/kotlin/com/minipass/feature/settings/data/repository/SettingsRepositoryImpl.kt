package com.minipass.feature.settings.data.repository

import com.minipass.feature.settings.data.SettingsDataStore
import com.minipass.feature.settings.domain.repository.SettingsRepository
import com.minipass.feature.vault.domain.model.AutoLockTimeout
import com.minipass.feature.vault.domain.model.ThemePreference
import kotlinx.coroutines.flow.Flow

class SettingsRepositoryImpl(
    private val dataStore: SettingsDataStore,
) : SettingsRepository {
    override fun observeTheme(): Flow<ThemePreference> = dataStore.themePreference
    override suspend fun setTheme(preference: ThemePreference) = dataStore.setTheme(preference)

    override fun observeAutoLockTimeout(): Flow<AutoLockTimeout> = dataStore.autoLockTimeout
    override suspend fun setAutoLockTimeout(timeout: AutoLockTimeout) = dataStore.setAutoLockTimeout(timeout)

    override fun observeCloseToTray(): Flow<Boolean> = dataStore.closeToTray
    override suspend fun setCloseToTray(enabled: Boolean) = dataStore.setCloseToTray(enabled)
}
