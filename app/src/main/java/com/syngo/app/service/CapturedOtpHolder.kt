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

    private val _pinsByPackage = MutableStateFlow<Map<String, CapturedPin>>(emptyMap())
    val pinsByPackage: StateFlow<Map<String, CapturedPin>> = _pinsByPackage.asStateFlow()

    private val _pinsByRule = MutableStateFlow<Map<String, CapturedPin>>(emptyMap())
    val pinsByRule: StateFlow<Map<String, CapturedPin>> = _pinsByRule.asStateFlow()

    private val _screenReadBlocked = MutableStateFlow(false)
    val screenReadBlocked: StateFlow<Boolean> = _screenReadBlocked.asStateFlow()

    fun setScreenReadBlocked(blocked: Boolean) {
        _screenReadBlocked.value = blocked
    }

    fun updatePinForRule(
        ruleId: String,
        targetPackage: String,
        rawPin: String,
        sourceLabel: String
    ): String? {
        val digitsOnly = rawPin.filter { it.isDigit() }
        if (digitsOnly.length !in 6..8) return null
        val entry = CapturedPin(
            pin = digitsOnly,
            capturedAtMs = System.currentTimeMillis(),
            source = sourceLabel
        )
        _pinsByRule.value = _pinsByRule.value + (ruleId to entry)
        _pinsByPackage.value = _pinsByPackage.value + (targetPackage to entry)
        _latestPin.value = entry
        return digitsOnly
    }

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

    fun getValidPinForRule(ruleId: String, targetPackage: String, maxAgeMs: Long = 45_000L): String? {
        val now = System.currentTimeMillis()
        val byRule = _pinsByRule.value[ruleId]
        if (byRule != null && now - byRule.capturedAtMs <= maxAgeMs) {
            return byRule.pin
        }
        val byPkg = _pinsByPackage.value[targetPackage]
        if (byPkg != null && now - byPkg.capturedAtMs <= maxAgeMs) {
            return byPkg.pin
        }
        return null
    }

    fun getValidPinForPackage(targetPackage: String, maxAgeMs: Long = 45_000L): String? {
        val now = System.currentTimeMillis()
        val specific = _pinsByPackage.value[targetPackage]
        if (specific != null && now - specific.capturedAtMs <= maxAgeMs) {
            return specific.pin
        }
        return null
    }

    fun getValidPin(maxAgeMs: Long = 45_000L): String? {
        val current = _latestPin.value ?: return null
        return if (System.currentTimeMillis() - current.capturedAtMs <= maxAgeMs) {
            current.pin
        } else {
            null
        }
    }

    fun invalidateRule(ruleId: String, targetPackage: String) {
        _pinsByRule.value = _pinsByRule.value - ruleId
        _pinsByPackage.value = _pinsByPackage.value - targetPackage
    }

    fun clear() {
        _latestPin.value = null
        _pinsByPackage.value = emptyMap()
        _pinsByRule.value = emptyMap()
    }
}
