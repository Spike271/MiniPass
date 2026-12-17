package com.minipass.core.platform

interface ClipboardController {
    fun copyWithAutoClear(
        value: String,
        concealed: Boolean = true,
        clearAfterMillis: Long = DEFAULT_CLEAR_MILLIS,
        onCleared: () -> Unit = {},
    )

    /**
     * Immediately clears the clipboard if it still holds the last value copied by MiniPass,
     * cancelling any pending auto-clear timer. Returns true if the clipboard was cleared.
     */
    fun clearIfOwned(): Boolean

    companion object {
        const val DEFAULT_CLEAR_MILLIS = 20_000L
    }
}
