package com.syngo.domain.model

enum class OtpAlgorithm {
    SHA1,
    SHA256,
    SHA512
}

enum class InputMode {
    AUTOFILL,
    ACCESSIBILITY,
    BOTH
}

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

data class TotpAccount(
    val id: String,
    val issuer: String,
    val accountName: String,
    val algorithm: OtpAlgorithm = OtpAlgorithm.SHA1,
    val digits: Int = 6,
    val period: Int = 30,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class AppBinding(
    val id: String,
    val accountId: String,
    val targetPackageName: String,
    val targetAppLabel: String,
    val authLabelFilter: String = "",
    val targetUrlFilter: String? = null,
    val inputMode: InputMode = InputMode.BOTH,
    val autoSubmit: Boolean = false,
    val fieldHintRegex: String? = null,
    val isEnabled: Boolean = true,
    val lastUsedAt: Long? = null
)

data class TotpAccountWithBindings(
    val account: TotpAccount,
    val bindings: List<AppBinding>
)

data class ParsedOtpSeed(
    val issuer: String,
    val accountName: String,
    val secretBytes: ByteArray,
    val algorithm: OtpAlgorithm = OtpAlgorithm.SHA1,
    val digits: Int = 6,
    val period: Int = 30
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParsedOtpSeed) return false
        return issuer == other.issuer &&
            accountName == other.accountName &&
            secretBytes.contentEquals(other.secretBytes) &&
            algorithm == other.algorithm &&
            digits == other.digits &&
            period == other.period
    }

    override fun hashCode(): Int {
        var result = issuer.hashCode()
        result = 31 * result + accountName.hashCode()
        result = 31 * result + secretBytes.contentHashCode()
        result = 31 * result + algorithm.hashCode()
        result = 31 * result + digits
        result = 31 * result + period
        return result
    }
}

data class InstalledAppInfo(
    val packageName: String,
    val label: String
)

data class AppPreferences(
    val biometricLockEnabled: Boolean = true,
    val autoLockTimeoutSeconds: Int = 30,
    val clipboardClearSeconds: Int = 30,
    val hapticFeedbackEnabled: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val showFloatingPillFallback: Boolean = false
)
