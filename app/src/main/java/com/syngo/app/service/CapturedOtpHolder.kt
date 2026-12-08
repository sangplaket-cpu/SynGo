package com.syngo.app.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class CapturedPin(
    val pin: String,
    val capturedAtMs: Long,
    val source: String
)

@Singleton
class CapturedOtpHolder @Inject constructor() {

    private val _latestPin = MutableStateFlow<CapturedPin?>(null)
    val latestPin: StateFlow<CapturedPin?> = _latestPin.asStateFlow()

    fun updateFromRawText(raw: String, source: String): String? {
        val digitsOnly = raw.filter { it.isDigit() }
        if (digitsOnly.length !in 6..8) return null
        _latestPin.value = CapturedPin(
            pin = digitsOnly,
            capturedAtMs = System.currentTimeMillis(),
            source = source
        )
        return digitsOnly
    }

    fun getValidPin(maxAgeMs: Long = 45_000L): String? {
        val current = _latestPin.value ?: return null
        return if (System.currentTimeMillis() - current.capturedAtMs <= maxAgeMs) {
            current.pin
        } else {
            null
        }
    }

    fun clear() {
        _latestPin.value = null
    }
}
