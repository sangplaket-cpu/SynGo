package com.syngo.core.crypto

import com.syngo.domain.model.OtpAlgorithm
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class TotpEngineTest {

    // Official RFC 6238 Appendix B test secrets
    private val secretSha1 = "12345678901234567890".toByteArray(Charsets.US_ASCII)
    private val secretSha256 = "12345678901234567890123456789012".toByteArray(Charsets.US_ASCII)
    private val secretSha512 = "1234567890123456789012345678901234567890123456789012345678901234".toByteArray(Charsets.US_ASCII)

    @Test
    fun rfc6238_sha1_vectors() {
        assertEquals(
            "94287082",
            TotpEngine.generateCode(secretSha1, 59_000L, 30, 8, OtpAlgorithm.SHA1)
        )
        assertEquals(
            "07081804",
            TotpEngine.generateCode(secretSha1, 1111111109_000L, 30, 8, OtpAlgorithm.SHA1)
        )
        assertEquals(
            "65353130",
            TotpEngine.generateCode(secretSha1, 20000000000_000L, 30, 8, OtpAlgorithm.SHA1)
        )
    }

    @Test
    fun rfc6238_sha256_vectors() {
        assertEquals(
            "46119246",
            TotpEngine.generateCode(secretSha256, 59_000L, 30, 8, OtpAlgorithm.SHA256)
        )
        assertEquals(
            "68084774",
            TotpEngine.generateCode(secretSha256, 1111111109_000L, 30, 8, OtpAlgorithm.SHA256)
        )
    }

    @Test
    fun rfc6238_sha512_vectors() {
        assertEquals(
            "90693936",
            TotpEngine.generateCode(secretSha512, 59_000L, 30, 8, OtpAlgorithm.SHA512)
        )
    }

    @Test
    fun base32_decode_standard_secret() {
        val decoded = TotpEngine.decodeBase32("JBSWY3DPEHPK3PXP")
        assertArrayEquals(
            byteArrayOf(0x48, 0x65, 0x6C, 0x6C, 0x6F, 0x21, 0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte()),
            decoded
        )
    }

    @Test
    fun remainingSeconds_calculatesWithinPeriod() {
        assertEquals(30, TotpEngine.remainingSeconds(0L, 30))
        assertEquals(25, TotpEngine.remainingSeconds(5_000L, 30))
        assertEquals(1, TotpEngine.remainingSeconds(29_000L, 30))
    }
}
