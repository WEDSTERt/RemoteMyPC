package ru.pult.android.pairing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Base64

class PairingQrTest {

    private fun uriFor(json: String): String =
        "pult://pair?d=" + Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())

    private val fp = "ab".repeat(32)

    @Test
    fun parsesAllFields() {
        val qr = PairingQr.parse(
            uriFor(
                """{"v":1,"host":"192.168.1.50","tailscaleHost":"desktop.ts.net","port":8765,""" +
                    """"fingerprint":"$fp","pairingCode":"482915","expiresAt":1767120000,"serverName":"DESKTOP"}""",
            ),
        )
        assertEquals("192.168.1.50", qr.host)
        assertEquals("desktop.ts.net", qr.tailscaleHost)
        assertEquals(8765, qr.port)
        assertEquals(fp, qr.fingerprint)
        assertEquals("482915", qr.pairingCode)
        assertEquals("DESKTOP", qr.serverName)
    }

    @Test
    fun primaryHostPrefersHomeAddress() {
        val qr = PairingQr.parse(uriFor("""{"v":1,"host":"10.0.0.2","tailscaleHost":"t.ts.net","port":8765,"fingerprint":"$fp"}"""))
        assertEquals("10.0.0.2", qr.primaryHost)
    }

    @Test
    fun primaryHostFallsBackToTailscale() {
        val qr = PairingQr.parse(uriFor("""{"v":1,"host":null,"tailscaleHost":"t.ts.net","port":8765,"fingerprint":"$fp"}"""))
        assertNull(qr.host)
        assertEquals("t.ts.net", qr.primaryHost)
    }

    @Test
    fun rejectsForeignScheme() {
        assertThrows(IllegalArgumentException::class.java) { PairingQr.parse("https://example.com") }
    }

    @Test
    fun rejectsUnsupportedVersion() {
        assertThrows(IllegalArgumentException::class.java) {
            PairingQr.parse(uriFor("""{"v":2,"port":8765,"fingerprint":"$fp"}"""))
        }
    }

    @Test
    fun rejectsMissingFingerprint() {
        assertThrows(IllegalArgumentException::class.java) {
            PairingQr.parse(uriFor("""{"v":1,"port":8765}"""))
        }
    }

    @Test
    fun rejectsBadPort() {
        assertThrows(IllegalArgumentException::class.java) {
            PairingQr.parse(uriFor("""{"v":1,"port":70000,"fingerprint":"$fp"}"""))
        }
    }

    @Test
    fun rejectsCorruptBase64() {
        assertThrows(IllegalArgumentException::class.java) {
            PairingQr.parse("pult://pair?d=!!!не-base64")
        }
    }
}
