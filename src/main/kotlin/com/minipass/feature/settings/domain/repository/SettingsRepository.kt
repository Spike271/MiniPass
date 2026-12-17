package com.minipass.feature.settings.domain.repository

import com.minipass.feature.vault.domain.model.AutoLockTimeout
import com.minipass.feature.vault.domain.model.ThemePreference
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    fun observeTheme(): Flow<ThemePreference>
    suspend fun setTheme(preference: ThemePreference)

    fun observeAutoLockTimeout(): Flow<AutoLockTimeout>
    suspend fun setAutoLockTimeout(timeout: AutoLockTimeout)

    fun observeCloseToTray(): Flow<Boolean>
    suspend fun setCloseToTray(enabled: Boolean)
}
