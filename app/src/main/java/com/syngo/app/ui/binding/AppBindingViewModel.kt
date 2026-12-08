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
    val authLabelFilter: String = "",
    val apps: List<InstalledAppInfo> = emptyList(),
    val existingBindings: List<AppBinding> = emptyList(),
    val selectedMode: InputMode = InputMode.BOTH,
    val autoSubmit: Boolean = false
)

@HiltViewModel
class AppBindingViewModel @Inject constructor(
    private val bindingRepository: BindingRepository
) : ViewModel() {

    private val accountIdFlow = MutableStateFlow("")
    private val queryFlow = MutableStateFlow("")
    private val authFilterFlow = MutableStateFlow("")
    private val installedAppsFlow = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val isLoadingFlow = MutableStateFlow(true)
    private val selectedModeFlow = MutableStateFlow(InputMode.BOTH)
    private val autoSubmitFlow = MutableStateFlow(false)

    val uiState: StateFlow<BindingUiState> = combine(
        isLoadingFlow,
        queryFlow,
        authFilterFlow,
        installedAppsFlow,
        selectedModeFlow,
        autoSubmitFlow
    ) { values ->
        val loading = values[0] as Boolean
        val query = values[1] as String
        val authFilter = values[2] as String
        @Suppress("UNCHECKED_CAST")
        val apps = values[3] as List<InstalledAppInfo>
        val mode = values[4] as InputMode
        val autoSubmit = values[5] as Boolean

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
            authLabelFilter = authFilter,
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

    fun onAuthFilterChange(filter: String) {
        authFilterFlow.value = filter
    }

    fun onModeChange(mode: InputMode) {
        selectedModeFlow.value = mode
    }

    fun onAutoSubmitChange(enabled: Boolean) {
        autoSubmitFlow.value = enabled
    }

    fun isBrowserPackage(packageName: String): Boolean {
        val pkg = packageName.lowercase()
        return pkg in BROWSER_PACKAGES ||
            pkg.contains("browser") ||
            pkg.contains("chrome") ||
            pkg.contains("firefox")
    }

    fun isBankingPackage(packageName: String): Boolean {
        val pkg = packageName.lowercase()
        return BANKING_KEYWORDS.any { pkg.contains(it) }
    }

    fun bindToApp(
        app: InstalledAppInfo,
        targetUrlFilter: String? = null,
        onDone: () -> Unit
    ) {
        val accId = accountIdFlow.value
        if (accId.isBlank()) return
        viewModelScope.launch {
            val resolvedFilter = authFilterFlow.value.trim().ifBlank { app.label }
            val cleanedUrl = targetUrlFilter?.trim()?.takeIf { it.isNotBlank() }
            bindingRepository.upsertBinding(
                AppBinding(
                    id = UUID.randomUUID().toString(),
                    accountId = accId,
                    targetPackageName = app.packageName,
                    targetAppLabel = app.label,
                    authLabelFilter = resolvedFilter,
                    targetUrlFilter = cleanedUrl,
                    inputMode = selectedModeFlow.value,
                    autoSubmit = autoSubmitFlow.value,
                    isEnabled = true
                )
            )
            onDone()
        }
    }

    private companion object {
        val BROWSER_PACKAGES = setOf(
            "com.android.chrome",
            "com.chrome.beta",
            "com.chrome.dev",
            "com.brave.browser",
            "com.microsoft.emmx",
            "org.mozilla.firefox",
            "org.mozilla.fenix",
            "com.opera.browser",
            "com.opera.mini.native",
            "com.sec.android.app.sbrowser",
            "com.vivaldi.browser",
            "com.duckduckgo.mobile.android",
            "com.kiwibrowser.browser"
        )

        val BANKING_KEYWORDS = listOf(
            "bank", "mbanking", "mobilebanking", "bca", "bri", "mandiri",
            "bni", "cimb", "danamon", "permata", "jenius", "jago",
            "seabank", "livin", "brimo", "mybca", "bsi", "ovo",
            "dana", "gopay", "linkaja", "shopeepay", "kredivo", "akulaku"
        )
    }
}
