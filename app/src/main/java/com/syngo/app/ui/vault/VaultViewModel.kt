package com.syngo.app.ui.vault

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.syngo.core.crypto.TotpEngine
import com.syngo.domain.repository.TotpRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class VaultAccountItem(
    val id: String,
    val issuer: String,
    val accountName: String,
    val formattedCode: String,
    val rawCode: String,
    val remainingSeconds: Int,
    val period: Int,
    val boundAppLabels: List<String>
)

@Immutable
sealed interface VaultUiState {
    data object Loading : VaultUiState
    data object Empty : VaultUiState
    data class Content(val items: List<VaultAccountItem>) : VaultUiState
}

@HiltViewModel
class VaultViewModel @Inject constructor(
    private val totpRepository: TotpRepository
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")

    private val tickerFlow = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(1_000L)
        }
    }

    val query: StateFlow<String> = searchQuery

    val uiState: StateFlow<VaultUiState> = combine(
        totpRepository.observeAccountsWithBindings(),
        tickerFlow,
        searchQuery
    ) { accounts, nowMs, q ->
        if (accounts.isEmpty()) {
            VaultUiState.Empty
        } else {
            val filtered = if (q.isBlank()) {
                accounts
            } else {
                accounts.filter {
                    it.account.issuer.contains(q, ignoreCase = true) ||
                        it.account.accountName.contains(q, ignoreCase = true)
                }
            }
            val items = filtered.map { entry ->
                val raw = totpRepository.generateCodeForAccount(entry.account.id, nowMs) ?: "------"
                val formatted = if (raw.length == 6) {
                    "${raw.substring(0, 3)} ${raw.substring(3, 6)}"
                } else {
                    raw
                }
                VaultAccountItem(
                    id = entry.account.id,
                    issuer = entry.account.issuer,
                    accountName = entry.account.accountName,
                    formattedCode = formatted,
                    rawCode = raw,
                    remainingSeconds = TotpEngine.remainingSeconds(nowMs, entry.account.period),
                    period = entry.account.period,
                    boundAppLabels = entry.bindings.filter { it.isEnabled }.map { it.targetAppLabel }
                )
            }
            VaultUiState.Content(items)
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = VaultUiState.Loading
    )

    fun onSearchQueryChange(newQuery: String) {
        searchQuery.value = newQuery
    }

    fun deleteAccount(accountId: String) {
        viewModelScope.launch {
            totpRepository.deleteAccount(accountId)
        }
    }
}
