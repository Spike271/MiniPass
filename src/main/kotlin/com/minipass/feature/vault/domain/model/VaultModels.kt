package com.minipass.feature.vault.domain.model

data class Category(
    val id: Int,
    val name: String,
)

data class PasswordHistoryItem(
    val id: String,
    val changedAt: String,
)

data class VaultEntry(
    val id: Int,
    val categoryId: Int?,
    val categoryName: String,
    val title: String,
    val username: String,
    val url: String,
    val notes: String,
    val createdAt: String,
    val updatedAt: String = createdAt,
    val deletedAt: String? = null,
    val passwordHistory: List<PasswordHistoryItem> = emptyList(),
) {
    val isTrashed: Boolean get() = deletedAt != null
}

data class EntryDraft(
    val id: Int? = null,
    val categoryId: Int,
    val title: String,
    val username: String,
    val password: String,
    val url: String = "",
    val notes: String = "",
)

data class PasswordOptions(
    val length: Int = 16,
    val includeUppercase: Boolean = true,
    val includeLowercase: Boolean = true,
    val includeDigits: Boolean = true,
    val includeSymbols: Boolean = true,
    val excludeAmbiguous: Boolean = false,
)

enum class PasswordStrengthLevel(val label: String) {
    WEAK("Weak"), GOOD("Good"), EXCELLENT("Excellent"),
}

data class PasswordStrength(
    val score: Int,
    val level: PasswordStrengthLevel,
    val entropyBits: Int = 0,
)

enum class ThemePreference(val label: String) {
    SYSTEM("System"), LIGHT("Light"), DARK("Dark"),
}

enum class AutoLockTimeout(val label: String, val millis: Long?) {
    ONE_MINUTE(
        "1 min",
        60_000L
    ),
    FIVE_MINUTES(
        "5 min",
        5 * 60_000L
    ),
    FIFTEEN_MINUTES(
        "15 min",
        15 * 60_000L
    ),
    NEVER(
        "Never",
        null
    ),
}
