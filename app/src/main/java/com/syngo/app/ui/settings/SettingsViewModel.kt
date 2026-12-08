package com.syngo.app.ui.settings

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.autofill.AutofillManager
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.syngo.app.service.SynGoAccessibilityService
import com.syngo.app.update.GitHubUpdateManager
import com.syngo.app.update.UpdateInfo
import com.syngo.domain.model.AppPreferences
import com.syngo.domain.model.ThemeMode
import com.syngo.domain.repository.PreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState
    data object Downloading : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    private val updateManager: GitHubUpdateManager
) : ViewModel() {

    val preferences: StateFlow<AppPreferences> = preferencesRepository.preferences.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppPreferences()
    )

    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    fun isAutofillEnabled(): Boolean {
        val manager = context.getSystemService(AutofillManager::class.java) ?: return false
        return manager.hasEnabledAutofillServices()
    }

    fun isAccessibilityEnabled(): Boolean {
        val expected = ComponentName(context, SynGoAccessibilityService::class.java).flattenToString()
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabledServices.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    fun setBiometricLock(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.updatePreferences { it.copy(biometricLockEnabled = enabled) }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            preferencesRepository.updatePreferences { it.copy(themeMode = mode) }
        }
    }

    fun checkForUpdate() {
        viewModelScope.launch {
            _updateState.value = UpdateUiState.Checking
            updateManager.checkForUpdate()
                .onSuccess { info ->
                    _updateState.value = if (info.isUpdateAvailable) {
                        UpdateUiState.Available(info)
                    } else {
                        UpdateUiState.UpToDate
                    }
                }
                .onFailure { err ->
                    _updateState.value = UpdateUiState.Error(err.message ?: "Update check failed")
                }
        }
    }

    fun downloadAndInstall(downloadUrl: String) {
        viewModelScope.launch {
            _updateState.value = UpdateUiState.Downloading
            updateManager.downloadAndInstall(downloadUrl)
                .onSuccess {
                    _updateState.value = UpdateUiState.Idle
                }
                .onFailure { err ->
                    _updateState.value = UpdateUiState.Error(err.message ?: "Download failed")
                }
        }
    }
}
