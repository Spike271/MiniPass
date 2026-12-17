package com.minipass.feature.unlock.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.minipass.core.security.CryptoEngine
import com.minipass.feature.vault.domain.model.PasswordStrength
import com.minipass.feature.vault.domain.model.PasswordStrengthLevel
import com.minipass.feature.vault.domain.repository.UnlockResult
import com.minipass.feature.vault.domain.repository.VaultRepository
import java.nio.file.Path
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

data class UnlockUiState(
    val isCreateMode: Boolean = false,
    val vaultPathDisplay: String = "",
    val password: String = "",
    val confirmPassword: String = "",
    val passwordStrength: PasswordStrength = PasswordStrength(
        0,
        PasswordStrengthLevel.WEAK,
        0
    ),
    val isPasswordVisible: Boolean = false,
    val isSubmitting: Boolean = false,
    val lockoutRemainingSeconds: Int = 0,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val isCorruptedError: Boolean = false,
) {
    val isLockedOut: Boolean get() = lockoutRemainingSeconds > 0
}

class UnlockViewModel(
    private val vaultRepository: VaultRepository,
    private val cryptoEngine: CryptoEngine,
): ViewModel() {
    private val _uiState = MutableStateFlow(
        UnlockUiState(
            isCreateMode = !vaultRepository.vaultExists(),
            vaultPathDisplay = vaultRepository.vaultLocation.toString(),
        ),
    )
    val uiState: StateFlow<UnlockUiState> = _uiState.asStateFlow()

    private var lockoutJob: Job? = null

    fun refreshVaultPresence() {
        val createMode = !vaultRepository.vaultExists()
        _uiState.update {
            it.copy(
                isCreateMode = createMode,
                vaultPathDisplay = vaultRepository.vaultLocation.toString(),
            )
        }
    }

    fun onPasswordChanged(value: String) {
        val strength = if (_uiState.value.isCreateMode) {
            cryptoEngine.evaluatePasswordStrength(value)
        } else {
            _uiState.value.passwordStrength
        }
        _uiState.update {
            it.copy(
                password = value,
                passwordStrength = strength,
                errorMessage = null,
            )
        }
    }

    fun onConfirmPasswordChanged(value: String) {
        _uiState.update {
            it.copy(
                confirmPassword = value,
                errorMessage = null
            )
        }
    }

    fun onClearPassword() {
        _uiState.update {
            it.copy(
                password = "",
                confirmPassword = "",
                passwordStrength = PasswordStrength(
                    0,
                    PasswordStrengthLevel.WEAK,
                    0
                ),
                errorMessage = null,
            )
        }
    }

    fun onTogglePasswordVisibility() {
        _uiState.update { it.copy(isPasswordVisible = !it.isPasswordVisible) }
    }

    fun onRestoreBackupSelected(source: Path) {
        if (_uiState.value.isSubmitting) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSubmitting = true,
                    errorMessage = null,
                    infoMessage = null,
                    isCorruptedError = false,
                )
            }
            vaultRepository.restoreEncryptedBackup(source)
                .fold(
                    onSuccess = {
                        _uiState.update {
                            it.copy(
                                isCreateMode = false,
                                isSubmitting = false,
                                password = "",
                                confirmPassword = "",
                                errorMessage = null,
                                infoMessage = "Backup restored from ${source.fileName}. Enter its master password to unlock.",
                                isCorruptedError = false,
                            )
                        }
                    },
                    onFailure = { error ->
                        _uiState.update {
                            it.copy(
                                isSubmitting = false,
                                errorMessage = error.message ?: "Selected file is not a valid MiniPass backup.",
                            )
                        }
                    },
                )
        }
    }

    fun onSubmitClicked() {
        val state = _uiState.value
        if (state.isSubmitting || state.isLockedOut) return

        if (state.isCreateMode) {
            createNewVault(state)
        } else {
            unlockExistingVault(state)
        }
    }

    private fun createNewVault(state: UnlockUiState) {
        if (state.password.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Master password cannot be empty.") }
            return
        }
        if (state.password.length < MIN_MASTER_PASSWORD_LENGTH) {
            _uiState.update {
                it.copy(errorMessage = "Master password must be at least $MIN_MASTER_PASSWORD_LENGTH characters.")
            }
            return
        }
        if (state.password != state.confirmPassword) {
            _uiState.update { it.copy(errorMessage = "Passwords do not match.") }
            return
        }

        val chars = state.password.toCharArray()
        _uiState.update {
            it.copy(
                password = "",
                confirmPassword = "",
                isSubmitting = true,
                errorMessage = null,
                infoMessage = null,
            )
        }

        viewModelScope.launch {
            try {
                vaultRepository.createVault(chars)
                    .fold(
                        onSuccess = {
                            _uiState.update {
                                it.copy(
                                    isCreateMode = false,
                                    isSubmitting = false,
                                    errorMessage = null,
                                )
                            }
                        },
                        onFailure = { error ->
                            _uiState.update {
                                it.copy(
                                    isSubmitting = false,
                                    errorMessage = error.message ?: "Failed to create vault.",
                                )
                            }
                        },
                    )
            } finally {
                chars.fill('\u0000')
            }
        }
    }

    private fun unlockExistingVault(state: UnlockUiState) {
        if (state.password.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Password cannot be empty.") }
            return
        }

        val chars = state.password.toCharArray()
        _uiState.update {
            it.copy(
                password = "",
                isSubmitting = true,
                errorMessage = null,
                infoMessage = null,
                isCorruptedError = false,
            )
        }

        viewModelScope.launch {
            try {
                when (val result = vaultRepository.unlock(chars)) {
                    UnlockResult.Success           -> {
                        _uiState.update {
                            it.copy(
                                isSubmitting = false,
                                lockoutRemainingSeconds = 0,
                                errorMessage = null,
                                isCorruptedError = false,
                            )
                        }
                    }

                    is UnlockResult.WrongPassword  -> {
                        _uiState.update {
                            it.copy(
                                isSubmitting = false,
                                errorMessage = "Incorrect master password.",
                            )
                        }
                        if (result.lockoutSeconds > 0) {
                            startLockoutCountdown(result.lockoutSeconds)
                        }
                    }

                    UnlockResult.VaultNotFound     -> {
                        _uiState.update {
                            it.copy(
                                isCreateMode = true,
                                isSubmitting = false,
                                errorMessage = "Vault file was not found. Create a new vault or restore a backup.",
                            )
                        }
                    }

                    is UnlockResult.CorruptedVault -> {
                        _uiState.update {
                            it.copy(
                                isSubmitting = false,
                                isCorruptedError = true,
                                errorMessage = "Vault file appears corrupted: ${result.reason}",
                            )
                        }
                    }

                    is UnlockResult.IoError        -> {
                        _uiState.update {
                            it.copy(
                                isSubmitting = false,
                                errorMessage = "Storage error: ${result.reason}",
                            )
                        }
                    }
                }
            } finally {
                chars.fill('\u0000')
            }
        }
    }

    private fun startLockoutCountdown(seconds: Int) {
        lockoutJob?.cancel()
        lockoutJob = viewModelScope.launch {
            var remaining = seconds
            while (remaining > 0) {
                _uiState.update { it.copy(lockoutRemainingSeconds = remaining) }
                delay(1_000L.milliseconds)
                remaining--
            }
            _uiState.update { it.copy(lockoutRemainingSeconds = 0) }
        }
    }

    companion object {
        const val MIN_MASTER_PASSWORD_LENGTH = 8
    }
}
