package com.syngo.core.crypto

import com.google.protobuf.CodedOutputStream
import com.syngo.domain.model.OtpAlgorithm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.util.Base64

class MigrationPayloadParserTest {

    @Test
    fun parseUri_decodesSingleTotpAccount() {
        val secret = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
        val innerOut = ByteArrayOutputStream()
        val inner = CodedOutputStream.newInstance(innerOut)
        inner.writeByteArray(1, secret)
        inner.writeString(2, "user@example.com")
        inner.writeString(3, "SynGO Test")
        inner.writeEnum(4, 2) // SHA256
        inner.writeEnum(5, 1) // 6 digits
        inner.writeEnum(6, 2) // TOTP
        inner.flush()

        val outerOut = ByteArrayOutputStream()
        val outer = CodedOutputStream.newInstance(outerOut)
        outer.writeByteArray(1, innerOut.toByteArray())
        outer.writeInt32(2, 1)
        outer.flush()

        val encoded = URLEncoder.encode(Base64.getEncoder().encodeToString(outerOut.toByteArray()), "UTF-8")
        val uri = "otpauth-migration://offline?data=$encoded"

        assertTrue(MigrationPayloadParser.isMigrationUri(uri))
        val parsed = MigrationPayloadParser.parseUri(uri)
        assertEquals(1, parsed.size)
        assertEquals("SynGO Test", parsed[0].issuer)
        assertEquals("user@example.com", parsed[0].accountName)
        assertEquals(OtpAlgorithm.SHA256, parsed[0].algorithm)
        assertEquals(6, parsed[0].digits)
    }
}
