package com.syngo.core.crypto

import com.google.protobuf.CodedInputStream
import com.google.protobuf.WireFormat
import com.syngo.domain.model.OtpAlgorithm
import com.syngo.domain.model.ParsedOtpSeed
import java.net.URLDecoder
import java.util.Base64

/**
 * Decodes Google Authenticator's `otpauth-migration://offline?data=<base64>` Protobuf payload.
 */
object MigrationPayloadParser {

    fun isMigrationUri(uri: String): Boolean =
        uri.trim().startsWith("otpauth-migration://", ignoreCase = true)

    fun parseUri(uri: String): List<ParsedOtpSeed> {
        require(isMigrationUri(uri)) { "Not a valid otpauth-migration URI" }
        val queryStart = uri.indexOf('?')
        require(queryStart >= 0) { "Missing query parameters" }

        val query = uri.substring(queryStart + 1)
        val dataParam = query.split('&')
            .firstNotNullOfOrNull { part ->
                val idx = part.indexOf('=')
                if (idx > 0 && part.substring(0, idx) == "data") {
                    part.substring(idx + 1)
                } else {
                    null
                }
            } ?: throw IllegalArgumentException("Missing data parameter in migration URI")

        val urlDecoded = URLDecoder.decode(dataParam, "UTF-8")
            .replace(' ', '+')
        val rawBytes = Base64.getDecoder().decode(urlDecoded)
        return parsePayloadBytes(rawBytes)
    }

    fun parsePayloadBytes(bytes: ByteArray): List<ParsedOtpSeed> {
        val results = mutableListOf<ParsedOtpSeed>()
        val input = CodedInputStream.newInstance(bytes)

        while (!input.isAtEnd) {
            val tag = input.readTag()
            if (tag == 0) break
            val fieldNumber = WireFormat.getTagFieldNumber(tag)
            when (fieldNumber) {
                1 -> {
                    val length = input.readRawVarint32()
                    val oldLimit = input.pushLimit(length)
                    parseOtpParameters(input)?.let { results.add(it) }
                    input.popLimit(oldLimit)
                }
                else -> input.skipField(tag)
            }
        }
        return results
    }

    private fun parseOtpParameters(input: CodedInputStream): ParsedOtpSeed? {
        var secret = ByteArray(0)
        var name = ""
        var issuer = ""
        var algorithm = OtpAlgorithm.SHA1
        var digits = 6
        var otpType = 2 // default TOTP

        while (!input.isAtEnd) {
            val tag = input.readTag()
            if (tag == 0) break
            when (WireFormat.getTagFieldNumber(tag)) {
                1 -> secret = input.readByteArray()
                2 -> name = input.readString()
                3 -> issuer = input.readString()
                4 -> algorithm = when (input.readEnum()) {
                    2 -> OtpAlgorithm.SHA256
                    3 -> OtpAlgorithm.SHA512
                    else -> OtpAlgorithm.SHA1
                }
                5 -> digits = when (input.readEnum()) {
                    2 -> 8
                    else -> 6
                }
                6 -> otpType = input.readEnum()
                else -> input.skipField(tag)
            }
        }

        // Only import TOTP (2) or unspecified (0) with non-empty secret
        if (secret.isEmpty() || otpType == 1) return null

        val resolvedIssuer = issuer.ifBlank {
            if (name.contains(':')) name.substringBefore(':').trim() else "Account"
        }
        val resolvedName = if (name.contains(':')) {
            name.substringAfter(':').trim()
        } else {
            name.ifBlank { resolvedIssuer }
        }

        return ParsedOtpSeed(
            issuer = resolvedIssuer,
            accountName = resolvedName,
            secretBytes = secret,
            algorithm = algorithm,
            digits = digits,
            period = 30
        )
    }
}
