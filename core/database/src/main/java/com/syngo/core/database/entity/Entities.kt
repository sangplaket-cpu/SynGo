package com.syngo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "totp_accounts")
data class TotpAccountEntity(
    @PrimaryKey
    val id: String,
    val issuer: String,
    @ColumnInfo(name = "account_name")
    val accountName: String,
    @ColumnInfo(name = "encrypted_secret", typeAffinity = ColumnInfo.BLOB)
    val encryptedSecret: ByteArray,
    val algorithm: String,
    val digits: Int,
    val period: Int,
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TotpAccountEntity) return false
        return id == other.id && encryptedSecret.contentEquals(other.encryptedSecret)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + encryptedSecret.contentHashCode()
        return result
    }
}

@Entity(
    tableName = "app_bindings",
    foreignKeys = [
        ForeignKey(
            entity = TotpAccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["account_id"]),
        Index(value = ["target_package_name", "is_enabled"], name = "idx_bindings_package")
    ]
)
data class AppBindingEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "account_id")
    val accountId: String,
    @ColumnInfo(name = "target_package_name")
    val targetPackageName: String,
    @ColumnInfo(name = "target_app_label")
    val targetAppLabel: String,
    @ColumnInfo(name = "auth_label_filter", defaultValue = "")
    val authLabelFilter: String,
    @ColumnInfo(name = "target_url_filter")
    val targetUrlFilter: String?,
    @ColumnInfo(name = "input_mode")
    val inputMode: String,
    @ColumnInfo(name = "auto_submit")
    val autoSubmit: Boolean,
    @ColumnInfo(name = "field_hint_regex")
    val fieldHintRegex: String?,
    @ColumnInfo(name = "is_enabled")
    val isEnabled: Boolean,
    @ColumnInfo(name = "last_used_at")
    val lastUsedAt: Long?
)
