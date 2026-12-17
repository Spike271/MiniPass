package com.minipass.feature.vault.data.local

import kotlinx.serialization.Serializable

@Serializable
data class VaultDocument(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val nextCategoryId: Int = 5,
    val nextEntryId: Int = 1,
    val categories: List<CategoryRecord> = defaultCategories(),
    val entries: List<EntryRecord> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1

        fun defaultCategories(): List<CategoryRecord> = listOf(
            CategoryRecord(
                id = 1,
                name = "Personal"
            ),
            CategoryRecord(
                id = 2,
                name = "Work"
            ),
            CategoryRecord(
                id = 3,
                name = "Banking"
            ),
            CategoryRecord(
                id = 4,
                name = "Email"
            ),
        )
    }
}

@Serializable
data class CategoryRecord(
    val id: Int,
    val name: String,
)

@Serializable
data class PasswordHistoryRecord(
    val id: String,
    val password: String,
    val changedAt: String,
)

@Serializable
data class EntryRecord(
    val id: Int,
    val categoryId: Int?,
    val title: String,
    val username: String,
    val password: String,
    val url: String = "",
    val notes: String = "",
    val createdAt: String,
    val updatedAt: String = createdAt,
    val deletedAt: String? = null,
    val passwordHistory: List<PasswordHistoryRecord> = emptyList(),
)

@Serializable
data class VaultExportPayload(
    val exportedAt: String,
    val schemaVersion: Int = VaultDocument.CURRENT_SCHEMA_VERSION,
    val categories: List<CategoryRecord>,
    val entries: List<EntryRecord>,
)
