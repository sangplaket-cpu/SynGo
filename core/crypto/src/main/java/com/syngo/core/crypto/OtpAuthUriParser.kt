package com.syngo.core.crypto

import android.net.Uri
import com.syngo.domain.model.OtpAlgorithm
import com.syngo.domain.model.ParsedOtpSeed

object OtpAuthUriParser {

    fun isOtpAuthUri(raw: String): Boolean =
        raw.trim().startsWith("otpauth://totp/", ignoreCase = true)

    fun parseUri(raw: String): ParsedOtpSeed {
        require(isOtpAuthUri(raw)) { "Only otpauth://totp/ URIs are supported" }
        val uri = Uri.parse(raw.trim())

        val secretParam = uri.getQueryParameter("secret")
            ?: throw IllegalArgumentException("Missing secret parameter")
        val secretBytes = TotpEngine.decodeBase32(secretParam)

        val rawLabel = uri.path?.removePrefix("/")?.trim().orEmpty()
        val labelIssuer = if (rawLabel.contains(':')) rawLabel.substringBefore(':').trim() else ""
        val accountName = if (rawLabel.contains(':')) {
            rawLabel.substringAfter(':').trim()
        } else {
            rawLabel.ifBlank { "Account" }
        }

        val issuer = uri.getQueryParameter("issuer")?.trim().orEmpty()
            .ifBlank { labelIssuer.ifBlank { accountName } }

        val algorithm = when (uri.getQueryParameter("algorithm")?.uppercase()) {
            "SHA256" -> OtpAlgorithm.SHA256
            "SHA512" -> OtpAlgorithm.SHA512
            else -> OtpAlgorithm.SHA1
        }

        val digits = uri.getQueryParameter("digits")?.toIntOrNull()?.takeIf { it in 6..8 } ?: 6
        val period = uri.getQueryParameter("period")?.toIntOrNull()?.takeIf { it > 0 } ?: 30

        return ParsedOtpSeed(
            issuer = issuer,
            accountName = accountName,
            secretBytes = secretBytes,
            algorithm = algorithm,
            digits = digits,
            period = period
        )
    }
}
