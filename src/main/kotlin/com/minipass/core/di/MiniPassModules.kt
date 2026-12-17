package com.minipass.core.di

import com.minipass.core.platform.ClipboardController
import com.minipass.core.platform.DesktopClipboardController
import com.minipass.core.security.CryptoEngine
import com.minipass.core.security.JvmCryptoEngine
import com.minipass.core.security.VaultFileCodec
import com.minipass.core.security.VaultSession
import com.minipass.feature.generator.presentation.PasswordGeneratorViewModel
import com.minipass.feature.settings.data.SettingsDataStore
import com.minipass.feature.settings.data.repository.SettingsRepositoryImpl
import com.minipass.feature.settings.domain.repository.SettingsRepository
import com.minipass.feature.unlock.presentation.UnlockViewModel
import com.minipass.feature.vault.data.local.FileVaultStorage
import com.minipass.feature.vault.data.local.VaultStorage
import com.minipass.feature.vault.data.repository.VaultRepositoryImpl
import com.minipass.feature.vault.domain.repository.VaultRepository
import com.minipass.feature.vault.presentation.VaultViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val miniPassModule = module {
    single<CryptoEngine> { JvmCryptoEngine() }
    single { VaultFileCodec(get()) }
    single<ClipboardController> { DesktopClipboardController() }
    single { VaultSession() }
    single { SettingsDataStore() }
    single<VaultStorage> { FileVaultStorage(crypto = get()) }

    single<SettingsRepository> { SettingsRepositoryImpl(get()) }
    single<VaultRepository> { VaultRepositoryImpl(get(), get(), get(), get()) }

    viewModel { UnlockViewModel(get(), get()) }
    viewModel { VaultViewModel(get(), get(), get(), get()) }
    viewModel { PasswordGeneratorViewModel(get(), get()) }
}
