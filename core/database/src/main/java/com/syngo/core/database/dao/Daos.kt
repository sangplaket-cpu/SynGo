package com.syngo.core.database.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import com.syngo.core.database.entity.AppBindingEntity
import com.syngo.core.database.entity.TotpAccountEntity
import kotlinx.coroutines.flow.Flow

data class TotpAccountWithBindingsRelation(
    @Embedded val account: TotpAccountEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "account_id"
    )
    val bindings: List<AppBindingEntity>
)

@Dao
interface TotpDao {
    @Transaction
    @Query("SELECT * FROM totp_accounts ORDER BY sort_order ASC, created_at ASC")
    fun observeAccountsWithBindings(): Flow<List<TotpAccountWithBindingsRelation>>

    @Query("SELECT * FROM totp_accounts WHERE id = :accountId LIMIT 1")
    suspend fun getAccountById(accountId: String): TotpAccountEntity?

    @Query("SELECT COUNT(*) FROM totp_accounts")
    suspend fun getAccountCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAccounts(accounts: List<TotpAccountEntity>)

    @Query("DELETE FROM totp_accounts WHERE id = :accountId")
    suspend fun deleteAccount(accountId: String)
}

@Dao
interface AppBindingDao {
    @Query("SELECT * FROM app_bindings WHERE account_id = :accountId ORDER BY target_app_label ASC")
    fun observeBindingsForAccount(accountId: String): Flow<List<AppBindingEntity>>

    @Query("SELECT * FROM app_bindings WHERE is_enabled = 1 ORDER BY target_app_label ASC")
    fun observeAllEnabledBindings(): Flow<List<AppBindingEntity>>

    @Query("SELECT DISTINCT target_package_name FROM app_bindings WHERE is_enabled = 1")
    fun observeAllActivePackageNames(): Flow<List<String>>

    @Query("SELECT * FROM app_bindings WHERE target_package_name = :packageName AND is_enabled = 1")
    suspend fun getActiveBindingsForPackage(packageName: String): List<AppBindingEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBinding(binding: AppBindingEntity)

    @Query("DELETE FROM app_bindings WHERE id = :bindingId")
    suspend fun deleteBinding(bindingId: String)

    @Query("UPDATE app_bindings SET last_used_at = :timestampMillis WHERE id = :bindingId")
    suspend fun markBindingUsed(bindingId: String, timestampMillis: Long)
}
