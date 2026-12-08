package com.syngo.data.repository

import com.syngo.core.crypto.KeystoreCipher
import com.syngo.core.crypto.TotpEngine
import com.syngo.core.database.dao.TotpDao
import com.syngo.core.database.entity.AppBindingEntity
import com.syngo.core.database.entity.TotpAccountEntity
import com.syngo.domain.model.AppBinding
import com.syngo.domain.model.InputMode
import com.syngo.domain.model.OtpAlgorithm
import com.syngo.domain.model.ParsedOtpSeed
import com.syngo.domain.model.TotpAccount
import com.syngo.domain.model.TotpAccountWithBindings
import com.syngo.domain.repository.TotpRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TotpRepositoryImpl @Inject constructor(
    private val totpDao: TotpDao,
    private val keystoreCipher: KeystoreCipher
) : TotpRepository {

    override fun observeAccountsWithBindings(): Flow<List<TotpAccountWithBindings>> =
        totpDao.observeAccountsWithBindings().map { relations ->
            relations.map { rel ->
                TotpAccountWithBindings(
                    account = rel.account.toDomain(),
                    bindings = rel.bindings.map { it.toDomain() }
                )
            }
        }

    override suspend fun getAccountCount(): Int = withContext(Dispatchers.IO) {
        totpDao.getAccountCount()
    }

    override suspend fun saveImportedSeeds(seeds: List<ParsedOtpSeed>): List<String> =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val baseOrder = totpDao.getAccountCount()
            val entities = seeds.mapIndexed { idx, seed ->
                val id = UUID.randomUUID().toString()
                val sealed = keystoreCipher.encrypt(seed.secretBytes)
                TotpAccountEntity(
                    id = id,
                    issuer = seed.issuer,
                    accountName = seed.accountName,
                    encryptedSecret = sealed,
                    algorithm = seed.algorithm.name,
                    digits = seed.digits,
                    period = seed.period,
                    sortOrder = baseOrder + idx,
                    createdAt = now,
                    updatedAt = now
                )
            }
            totpDao.insertAccounts(entities)
            entities.map { it.id }
        }

    override suspend fun deleteAccount(accountId: String) = withContext(Dispatchers.IO) {
        totpDao.deleteAccount(accountId)
    }

    override suspend fun generateCodeForAccount(
        accountId: String,
        timestampMillis: Long
    ): String? = withContext(Dispatchers.Default) {
        val entity = withContext(Dispatchers.IO) { totpDao.getAccountById(accountId) }
            ?: return@withContext null
        val secretBytes = keystoreCipher.decrypt(entity.encryptedSecret)
        try {
            TotpEngine.generateCode(
                secretBytes = secretBytes,
                timestampMillis = timestampMillis,
                periodSeconds = entity.period,
                digits = entity.digits,
                algorithm = runCatching { OtpAlgorithm.valueOf(entity.algorithm) }
                    .getOrDefault(OtpAlgorithm.SHA1)
            )
        } finally {
            secretBytes.fill(0)
        }
    }
}

internal fun TotpAccountEntity.toDomain(): TotpAccount = TotpAccount(
    id = id,
    issuer = issuer,
    accountName = accountName,
    algorithm = runCatching { OtpAlgorithm.valueOf(algorithm) }.getOrDefault(OtpAlgorithm.SHA1),
    digits = digits,
    period = period,
    sortOrder = sortOrder,
    createdAt = createdAt,
    updatedAt = updatedAt
)

internal fun AppBindingEntity.toDomain(): AppBinding = AppBinding(
    id = id,
    accountId = accountId,
    targetPackageName = targetPackageName,
    targetAppLabel = targetAppLabel,
    inputMode = runCatching { InputMode.valueOf(inputMode) }.getOrDefault(InputMode.BOTH),
    autoSubmit = autoSubmit,
    fieldHintRegex = fieldHintRegex,
    isEnabled = isEnabled,
    lastUsedAt = lastUsedAt
)

internal fun AppBinding.toEntity(): AppBindingEntity = AppBindingEntity(
    id = id,
    accountId = accountId,
    targetPackageName = targetPackageName,
    targetAppLabel = targetAppLabel,
    inputMode = inputMode.name,
    autoSubmit = autoSubmit,
    fieldHintRegex = fieldHintRegex,
    isEnabled = isEnabled,
    lastUsedAt = lastUsedAt
)
