package com.syngo.data.repository

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.syngo.core.database.dao.AppBindingDao
import com.syngo.domain.model.AppBinding
import com.syngo.domain.model.InstalledAppInfo
import com.syngo.domain.repository.BindingRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BindingRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val bindingDao: AppBindingDao
) : BindingRepository {

    override fun observeBindingsForAccount(accountId: String): Flow<List<AppBinding>> =
        bindingDao.observeBindingsForAccount(accountId).map { list -> list.map { it.toDomain() } }

    override fun observeAllEnabledBindings(): Flow<List<AppBinding>> =
        bindingDao.observeAllEnabledBindings().map { list -> list.map { it.toDomain() } }

    override fun observeAllActivePackageNames(): Flow<Set<String>> =
        bindingDao.observeAllActivePackageNames().map { it.toSet() }

    override suspend fun getActiveBindingsForPackage(packageName: String): List<AppBinding> =
        withContext(Dispatchers.IO) {
            bindingDao.getActiveBindingsForPackage(packageName).map { it.toDomain() }
        }

    override suspend fun upsertBinding(binding: AppBinding) = withContext(Dispatchers.IO) {
        bindingDao.upsertBinding(binding.toEntity())
    }

    override suspend fun deleteBinding(bindingId: String) = withContext(Dispatchers.IO) {
        bindingDao.deleteBinding(bindingId)
    }

    override suspend fun markBindingUsed(bindingId: String, timestampMillis: Long) =
        withContext(Dispatchers.IO) {
            bindingDao.markBindingUsed(bindingId, timestampMillis)
        }

    override suspend fun getInstalledApps(): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val selfPkg = context.packageName
        pm.getInstalledApplications(PackageManager.GET_META_DATA)
            .asSequence()
            .filter { app ->
                app.packageName != selfPkg &&
                    (app.flags and ApplicationInfo.FLAG_SYSTEM) == 0 ||
                    pm.getLaunchIntentForPackage(app.packageName) != null
            }
            .filter { it.packageName != selfPkg }
            .map { app ->
                InstalledAppInfo(
                    packageName = app.packageName,
                    label = pm.getApplicationLabel(app).toString()
                )
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
            .toList()
    }
}
