package com.syngo.data.repository

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.syngo.domain.model.AppPreferences
import com.syngo.domain.model.ThemeMode
import com.syngo.domain.repository.PreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PreferencesRepositoryImpl @Inject constructor(
    @ApplicationContext context: Context
) : PreferencesRepository {

    private val prefs by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "syngo_app_preferences",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private val _state = MutableStateFlow(loadFromPrefs())
    override val preferences: Flow<AppPreferences> = _state.asStateFlow()

    private fun loadFromPrefs(): AppPreferences = AppPreferences(
        biometricLockEnabled = prefs.getBoolean(KEY_BIOMETRIC, true),
        autoLockTimeoutSeconds = prefs.getInt(KEY_AUTO_LOCK, 30),
        clipboardClearSeconds = prefs.getInt(KEY_CLIPBOARD_CLEAR, 30),
        hapticFeedbackEnabled = prefs.getBoolean(KEY_HAPTIC, true),
        themeMode = runCatching {
            ThemeMode.valueOf(prefs.getString(KEY_THEME, ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name)
        }.getOrDefault(ThemeMode.SYSTEM),
        showFloatingPillFallback = prefs.getBoolean(KEY_FLOATING_PILL, false)
    )

    override suspend fun updatePreferences(transform: (AppPreferences) -> AppPreferences) {
        val updated = transform(_state.value)
        _state.value = updated
        withContext(Dispatchers.IO) {
            prefs.edit()
                .putBoolean(KEY_BIOMETRIC, updated.biometricLockEnabled)
                .putInt(KEY_AUTO_LOCK, updated.autoLockTimeoutSeconds)
                .putInt(KEY_CLIPBOARD_CLEAR, updated.clipboardClearSeconds)
                .putBoolean(KEY_HAPTIC, updated.hapticFeedbackEnabled)
                .putString(KEY_THEME, updated.themeMode.name)
                .putBoolean(KEY_FLOATING_PILL, updated.showFloatingPillFallback)
                .apply()
        }
    }

    private companion object {
        const val KEY_BIOMETRIC = "biometric_lock"
        const val KEY_AUTO_LOCK = "auto_lock_sec"
        const val KEY_CLIPBOARD_CLEAR = "clipboard_clear_sec"
        const val KEY_HAPTIC = "haptic_feedback"
        const val KEY_THEME = "theme_mode"
        const val KEY_FLOATING_PILL = "floating_pill"
    }
}
