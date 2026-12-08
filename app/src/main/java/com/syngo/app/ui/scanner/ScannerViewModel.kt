package com.syngo.app.ui.scanner

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.syngo.core.crypto.MigrationPayloadParser
import com.syngo.core.crypto.OtpAuthUriParser
import com.syngo.core.crypto.TotpEngine
import com.syngo.domain.model.ParsedOtpSeed
import com.syngo.domain.repository.TotpRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class SelectableSeed(
    val seed: ParsedOtpSeed,
    val selected: Boolean = true
)

@Immutable
sealed interface ScannerUiState {
    data object Scanning : ScannerUiState
    data class BatchPreview(val seeds: List<SelectableSeed>) : ScannerUiState
    data class Error(val message: String) : ScannerUiState
    data object Imported : ScannerUiState
}

@HiltViewModel
class ScannerViewModel @Inject constructor(
    private val totpRepository: TotpRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow<ScannerUiState>(ScannerUiState.Scanning)
    val uiState: StateFlow<ScannerUiState> = _uiState.asStateFlow()

    fun onQrDecoded(rawText: String) {
        if (_uiState.value !is ScannerUiState.Scanning) return

        runCatching {
            when {
                MigrationPayloadParser.isMigrationUri(rawText) -> {
                    MigrationPayloadParser.parseUri(rawText)
                }
                OtpAuthUriParser.isOtpAuthUri(rawText) -> {
                    listOf(OtpAuthUriParser.parseUri(rawText))
                }
                else -> throw IllegalArgumentException("Unsupported QR format")
            }
        }.onSuccess { parsed ->
            if (parsed.isEmpty()) {
                _uiState.value = ScannerUiState.Error("No TOTP accounts found in QR")
            } else {
                _uiState.value = ScannerUiState.BatchPreview(
                    parsed.map { SelectableSeed(it, selected = true) }
                )
            }
        }.onFailure { err ->
            _uiState.value = ScannerUiState.Error(err.message ?: "Failed to parse QR")
        }
    }

    fun toggleSeedSelection(index: Int) {
        val current = _uiState.value as? ScannerUiState.BatchPreview ?: return
        val updated = current.seeds.mapIndexed { idx, item ->
            if (idx == index) item.copy(selected = !item.selected) else item
        }
        _uiState.value = ScannerUiState.BatchPreview(updated)
    }

    fun confirmImport() {
        val current = _uiState.value as? ScannerUiState.BatchPreview ?: return
        val chosen = current.seeds.filter { it.selected }.map { it.seed }
        if (chosen.isEmpty()) return

        viewModelScope.launch {
            totpRepository.saveImportedSeeds(chosen)
            _uiState.value = ScannerUiState.Imported
        }
    }

    fun saveManualAccount(issuer: String, accountName: String, base32Secret: String) {
        runCatching {
            val secretBytes = TotpEngine.decodeBase32(base32Secret)
            ParsedOtpSeed(
                issuer = issuer.trim().ifBlank { "Account" },
                accountName = accountName.trim().ifBlank { issuer.trim().ifBlank { "Account" } },
                secretBytes = secretBytes
            )
        }.onSuccess { seed ->
            viewModelScope.launch {
                totpRepository.saveImportedSeeds(listOf(seed))
                _uiState.value = ScannerUiState.Imported
            }
        }.onFailure { err ->
            _uiState.value = ScannerUiState.Error(err.message ?: "Invalid Base32 secret")
        }
    }

    fun resetToScanning() {
        _uiState.value = ScannerUiState.Scanning
    }
}
