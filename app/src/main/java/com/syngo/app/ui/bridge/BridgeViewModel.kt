package com.syngo.app.ui.bridge

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.autofill.AutofillManager
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.syngo.app.service.CapturedOtpHolder
import com.syngo.app.service.CapturedPin
import com.syngo.app.service.SynGoAccessibilityService
import com.syngo.domain.model.AppBinding
import com.syngo.domain.repository.BindingRepository
import com.syngo.domain.repository.TotpRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class BridgeUiState(
    val capturedPin: CapturedPin? = null,
    val pinsByPackage: Map<String, CapturedPin> = emptyMap(),
    val pinsByRule: Map<String, CapturedPin> = emptyMap(),
    val screenReadBlocked: Boolean = false,
    val bindings: List<AppBinding> = emptyList()
)

@HiltViewModel
class BridgeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val capturedOtpHolder: CapturedOtpHolder,
    private val bindingRepository: BindingRepository,
    private val totpRepository: TotpRepository
) : ViewModel() {

    val uiState: StateFlow<BridgeUiState> = combine(
        capturedOtpHolder.latestPin,
        capturedOtpHolder.pinsByPackage,
        capturedOtpHolder.pinsByRule,
        capturedOtpHolder.screenReadBlocked,
        bindingRepository.observeBindingsForAccount(BRIDGE_ACCOUNT_ID)
    ) { pin, byPkg, byRule, blocked, bindings ->
        BridgeUiState(
            capturedPin = pin,
            pinsByPackage = byPkg,
            pinsByRule = byRule,
            screenReadBlocked = blocked,
            bindings = bindings
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BridgeUiState()
    )

    fun isAccessibilityEnabled(): Boolean {
        val expected = ComponentName(context, SynGoAccessibilityService::class.java).flattenToString()
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabledServices.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    fun isAutofillEnabled(): Boolean {
        val manager = context.getSystemService(AutofillManager::class.java) ?: return false
        return manager.hasEnabledAutofillServices()
    }

    fun openAddTargetApp(onReady: (accountId: String) -> Unit) {
        viewModelScope.launch {
            val id = totpRepository.ensureBridgeAccount()
            onReady(id)
        }
    }

    fun deleteBinding(bindingId: String) {
        viewModelScope.launch {
            bindingRepository.deleteBinding(bindingId)
        }
    }

    fun clearCapturedPin() {
        capturedOtpHolder.clear()
    }

    private companion object {
        const val BRIDGE_ACCOUNT_ID = "syngo_bridge_default"
    }
}
