package com.syngo.app.ui.binding

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.syngo.domain.model.AppBinding
import com.syngo.domain.model.InputMode
import com.syngo.domain.model.InstalledAppInfo
import com.syngo.domain.repository.BindingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

@Immutable
data class BindingUiState(
    val isLoading: Boolean = true,
    val searchQuery: String = "",
    val apps: List<InstalledAppInfo> = emptyList(),
    val existingBindings: List<AppBinding> = emptyList(),
    val selectedMode: InputMode = InputMode.AUTOFILL,
    val autoSubmit: Boolean = false
)

@HiltViewModel
class AppBindingViewModel @Inject constructor(
    private val bindingRepository: BindingRepository
) : ViewModel() {

    private val accountIdFlow = MutableStateFlow("")
    private val queryFlow = MutableStateFlow("")
    private val installedAppsFlow = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val isLoadingFlow = MutableStateFlow(true)
    private val selectedModeFlow = MutableStateFlow(InputMode.AUTOFILL)
    private val autoSubmitFlow = MutableStateFlow(false)

    val uiState: StateFlow<BindingUiState> = combine(
        isLoadingFlow,
        queryFlow,
        installedAppsFlow,
        selectedModeFlow,
        autoSubmitFlow
    ) { loading, query, apps, mode, autoSubmit ->
        val filtered = if (query.isBlank()) {
            apps
        } else {
            apps.filter {
                it.label.contains(query, ignoreCase = true) ||
                    it.packageName.contains(query, ignoreCase = true)
            }
        }
        BindingUiState(
            isLoading = loading,
            searchQuery = query,
            apps = filtered,
            selectedMode = mode,
            autoSubmit = autoSubmit
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BindingUiState()
    )

    fun init(accountId: String) {
        if (accountIdFlow.value == accountId) return
        accountIdFlow.value = accountId
        viewModelScope.launch {
            isLoadingFlow.value = true
            installedAppsFlow.value = bindingRepository.getInstalledApps()
            isLoadingFlow.value = false
        }
    }

    fun onQueryChange(q: String) {
        queryFlow.value = q
    }

    fun onModeChange(mode: InputMode) {
        selectedModeFlow.value = mode
    }

    fun onAutoSubmitChange(enabled: Boolean) {
        autoSubmitFlow.value = enabled
    }

    fun bindToApp(app: InstalledAppInfo, onDone: () -> Unit) {
        val accId = accountIdFlow.value
        if (accId.isBlank()) return
        viewModelScope.launch {
            bindingRepository.upsertBinding(
                AppBinding(
                    id = UUID.randomUUID().toString(),
                    accountId = accId,
                    targetPackageName = app.packageName,
                    targetAppLabel = app.label,
                    inputMode = selectedModeFlow.value,
                    autoSubmit = autoSubmitFlow.value,
                    isEnabled = true
                )
            )
            onDone()
        }
    }
}
