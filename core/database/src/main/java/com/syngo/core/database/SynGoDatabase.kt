package com.syngo.core.database

import android.content.Context
import android.util.Base64
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.syngo.core.database.dao.AppBindingDao
import com.syngo.core.database.dao.TotpDao
import com.syngo.core.database.entity.AppBindingEntity
import com.syngo.core.database.entity.TotpAccountEntity
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.security.SecureRandom
import javax.inject.Singleton

@Database(
    entities = [TotpAccountEntity::class, AppBindingEntity::class],
    version = 3,
    exportSchema = false
)
abstract class SynGoDatabase : RoomDatabase() {
    abstract fun totpDao(): TotpDao
    abstract fun appBindingDao(): AppBindingDao
}

object DatabasePassphraseProvider {
    private const val PREF_FILE = "syngo_db_key_prefs"
    private const val KEY_PASSPHRASE = "sqlcipher_passphrase_v1"

    fun getOrCreatePassphrase(context: Context): ByteArray {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        val prefs = EncryptedSharedPreferences.create(
            context,
            PREF_FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )

        val existing = prefs.getString(KEY_PASSPHRASE, null)
        if (existing != null) {
            return Base64.decode(existing, Base64.NO_WRAP)
        }

        val generated = ByteArray(32).also { SecureRandom().nextBytes(it) }
        prefs.edit()
            .putString(KEY_PASSPHRASE, Base64.encodeToString(generated, Base64.NO_WRAP))
            .apply()
        return generated
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): SynGoDatabase {
        System.loadLibrary("sqlcipher")
        val passphrase = DatabasePassphraseProvider.getOrCreatePassphrase(context)
        val factory = SupportOpenHelperFactory(passphrase)
        return Room.databaseBuilder(
            context,
            SynGoDatabase::class.java,
            "syngo_vault.db"
        )
            .openHelperFactory(factory)
            .fallbackToDestructiveMigration()
            .build()
    }

    @Provides
    fun provideTotpDao(db: SynGoDatabase): TotpDao = db.totpDao()

    @Provides
    fun provideAppBindingDao(db: SynGoDatabase): AppBindingDao = db.appBindingDao()
}
