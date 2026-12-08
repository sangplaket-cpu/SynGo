package com.syngo.domain.repository

import com.syngo.domain.model.AppBinding
import com.syngo.domain.model.AppPreferences
import com.syngo.domain.model.InstalledAppInfo
import com.syngo.domain.model.ParsedOtpSeed
import com.syngo.domain.model.TotpAccountWithBindings
import kotlinx.coroutines.flow.Flow

interface TotpRepository {
    fun observeAccountsWithBindings(): Flow<List<TotpAccountWithBindings>>
    suspend fun getAccountCount(): Int
    suspend fun ensureBridgeAccount(): String
    suspend fun saveImportedSeeds(seeds: List<ParsedOtpSeed>): List<String>
    suspend fun deleteAccount(accountId: String)
    suspend fun generateCodeForAccount(accountId: String, timestampMillis: Long = System.currentTimeMillis()): String?
}

interface BindingRepository {
    fun observeBindingsForAccount(accountId: String): Flow<List<AppBinding>>
    fun observeAllEnabledBindings(): Flow<List<AppBinding>>
    fun observeAllActivePackageNames(): Flow<Set<String>>
    suspend fun getActiveBindingsForPackage(packageName: String): List<AppBinding>
    suspend fun upsertBinding(binding: AppBinding)
    suspend fun deleteBinding(bindingId: String)
    suspend fun markBindingUsed(bindingId: String, timestampMillis: Long = System.currentTimeMillis())
    suspend fun getInstalledApps(): List<InstalledAppInfo>
}

interface PreferencesRepository {
    val preferences: Flow<AppPreferences>
    suspend fun updatePreferences(transform: (AppPreferences) -> AppPreferences)
}
