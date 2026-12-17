package com.minipass.feature.generator.presentation

import androidx.lifecycle.ViewModel
import com.minipass.core.platform.ClipboardController
import com.minipass.core.security.CryptoEngine
import com.minipass.feature.vault.domain.model.PasswordOptions
import com.minipass.feature.vault.domain.model.PasswordStrength
import com.minipass.feature.vault.domain.model.PasswordStrengthLevel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update

data class PasswordGeneratorUiState(
    val options: PasswordOptions = PasswordOptions(),
    val generatedPassword: String = "",
    val strength: PasswordStrength = PasswordStrength(
        score = 0,
        level = PasswordStrengthLevel.WEAK,
        entropyBits = 0,
    ),
)

sealed interface PasswordGeneratorEvent {
    data class CopiedAndClosed(val message: String): PasswordGeneratorEvent
}

class PasswordGeneratorViewModel(
    private val cryptoEngine: CryptoEngine,
    private val clipboardController: ClipboardController,
): ViewModel() {
    private val _uiState = MutableStateFlow(buildState(PasswordOptions()))
    val uiState: StateFlow<PasswordGeneratorUiState> = _uiState.asStateFlow()

    private val _events = Channel<PasswordGeneratorEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    fun onLengthChanged(length: Int) {
        updateOptions(
            _uiState.value.options.copy(
                length = length.coerceIn(
                    8,
                    64
                )
            )
        )
    }

    fun onUppercaseChanged(enabled: Boolean) {
        updateOptions(_uiState.value.options.copy(includeUppercase = enabled))
    }

    fun onLowercaseChanged(enabled: Boolean) {
        updateOptions(_uiState.value.options.copy(includeLowercase = enabled))
    }

    fun onDigitsChanged(enabled: Boolean) {
        updateOptions(_uiState.value.options.copy(includeDigits = enabled))
    }

    fun onSymbolsChanged(enabled: Boolean) {
        updateOptions(_uiState.value.options.copy(includeSymbols = enabled))
    }

    fun onExcludeAmbiguousChanged(enabled: Boolean) {
        updateOptions(_uiState.value.options.copy(excludeAmbiguous = enabled))
    }

    fun onRegenerate() {
        _uiState.update { buildState(it.options) }
    }

    fun onCopyAndClose(onClipboardCleared: () -> Unit = {}) {
        val password = _uiState.value.generatedPassword
        clipboardController.copyWithAutoClear(
            value = password,
            concealed = true,
            onCleared = onClipboardCleared,
        )
        _events.trySend(
            PasswordGeneratorEvent.CopiedAndClosed(
                "Password copied! Clipboard clears in ${ClipboardController.DEFAULT_CLEAR_MILLIS / 1000}s.",
            ),
        )
    }

    private fun updateOptions(candidate: PasswordOptions) {
        val safe = if (!candidate.includeUppercase && !candidate.includeLowercase && !candidate.includeDigits && !candidate.includeSymbols) {
            candidate.copy(includeLowercase = true)
        } else {
            candidate
        }
        _uiState.value = buildState(safe)
    }

    private fun buildState(options: PasswordOptions): PasswordGeneratorUiState = PasswordGeneratorUiState(
        options = options,
        generatedPassword = cryptoEngine.generatePassword(options),
        strength = cryptoEngine.evaluateStrength(options),
    )
}
