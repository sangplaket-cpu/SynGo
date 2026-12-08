package com.syngo.core.crypto

import com.syngo.domain.model.OtpAlgorithm
import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.pow

object TotpEngine {

    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    fun generateCode(
        secretBytes: ByteArray,
        timestampMillis: Long = System.currentTimeMillis(),
        periodSeconds: Int = 30,
        digits: Int = 6,
        algorithm: OtpAlgorithm = OtpAlgorithm.SHA1
    ): String {
        require(secretBytes.isNotEmpty()) { "Secret cannot be empty" }
        require(periodSeconds > 0) { "Period must be positive" }
        require(digits in 6..8) { "Digits must be 6..8" }

        val timeStep = Math.floorDiv(timestampMillis / 1000L, periodSeconds.toLong())
        val counterBytes = ByteBuffer.allocate(8).putLong(timeStep).array()

        val jcaAlg = when (algorithm) {
            OtpAlgorithm.SHA1 -> "HmacSHA1"
            OtpAlgorithm.SHA256 -> "HmacSHA256"
            OtpAlgorithm.SHA512 -> "HmacSHA512"
        }

        val mac = Mac.getInstance(jcaAlg)
        mac.init(SecretKeySpec(secretBytes, jcaAlg))
        val hash = mac.doFinal(counterBytes)

        val offset = hash[hash.size - 1].toInt() and 0x0F
        val binary = ((hash[offset].toInt() and 0x7F) shl 24) or
            ((hash[offset + 1].toInt() and 0xFF) shl 16) or
            ((hash[offset + 2].toInt() and 0xFF) shl 8) or
            (hash[offset + 3].toInt() and 0xFF)

        val mod = 10.0.pow(digits).toInt()
        val otp = binary % mod
        return otp.toString().padStart(digits, '0')
    }

    fun remainingSeconds(
        timestampMillis: Long = System.currentTimeMillis(),
        periodSeconds: Int = 30
    ): Int {
        val elapsed = ((timestampMillis / 1000L) % periodSeconds).toInt()
        return periodSeconds - elapsed
    }

    fun decodeBase32(input: String): ByteArray {
        val cleaned = input.trim()
            .replace("=", "")
            .replace(" ", "")
            .replace("-", "")
            .uppercase()

        if (cleaned.isEmpty()) throw IllegalArgumentException("Base32 secret is empty")

        val output = ArrayList<Byte>((cleaned.length * 5) / 8)
        var buffer = 0
        var bitsLeft = 0

        for (ch in cleaned) {
            val value = BASE32_ALPHABET.indexOf(ch)
            if (value < 0) {
                throw IllegalArgumentException("Invalid Base32 character: $ch")
            }
            buffer = (buffer shl 5) or value
            bitsLeft += 5
            if (bitsLeft >= 8) {
                bitsLeft -= 8
                output.add(((buffer shr bitsLeft) and 0xFF).toByte())
            }
        }
        return output.toByteArray()
    }
}
