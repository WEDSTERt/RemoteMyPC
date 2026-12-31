package ru.pult.android.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {

    @Test
    fun parsesValidEnvelope() {
        val env = Envelope.parse(
            """{"type":"auth","requestId":"r1","payload":{"protocolVersion":"1.3"}}""",
        )
        assertEquals("auth", env.type)
        assertEquals("r1", env.requestId)
        assertEquals("1.3", env.payload["protocolVersion"].toString().trim('"'))
    }

    @Test
    fun missingPayloadBecomesEmptyObject() {
        val env = Envelope.parse("""{"type":"apps.list","requestId":"r2"}""")
        assertEquals(0, env.payload.size)
    }

    @Test
    fun rejectsInvalidJson() {
        assertThrows(IllegalArgumentException::class.java) { Envelope.parse("{не json") }
    }

    @Test
    fun rejectsMissingType() {
        assertThrows(IllegalArgumentException::class.java) {
            Envelope.parse("""{"requestId":"r","payload":{}}""")
        }
    }

    @Test
    fun rejectsMissingRequestId() {
        assertThrows(IllegalArgumentException::class.java) {
            Envelope.parse("""{"type":"auth","payload":{}}""")
        }
    }

    @Test
    fun rejectsBlankType() {
        assertThrows(IllegalArgumentException::class.java) {
            Envelope.parse("""{"type":"  ","requestId":"r","payload":{}}""")
        }
    }

    @Test
    fun rejectsNonObjectPayload() {
        assertThrows(IllegalArgumentException::class.java) {
            Envelope.parse("""{"type":"auth","requestId":"r","payload":[1]}""")
        }
    }

    @Test
    fun serializationRoundTrip() {
        val original = Envelope("result", "r3", kotlinx.serialization.json.JsonObject(emptyMap()))
        val parsed = Envelope.parse(original.toJson())
        assertEquals(original.type, parsed.type)
        assertEquals(original.requestId, parsed.requestId)
    }

    @Test
    fun versionParsesMajorMinor() {
        val v = ProtocolVersion.parse("1.3")
        assertEquals(1, v.major)
        assertEquals(3, v.minor)
        assertEquals("1.3", v.toString())
    }

    @Test
    fun sameMajorIsCompatible() {
        assertTrue(ProtocolVersion.parse("1.0").compatibleWith(ProtocolVersion.parse("1.9")))
    }

    @Test
    fun differentMajorIsIncompatible() {
        assertFalse(ProtocolVersion.parse("2.0").compatibleWith(ProtocolVersion.CURRENT))
    }

    @Test
    fun versionRejectsBadFormat() {
        assertThrows(IllegalArgumentException::class.java) { ProtocolVersion.parse("1") }
        assertThrows(IllegalArgumentException::class.java) { ProtocolVersion.parse("1.2.3") }
        assertThrows(IllegalArgumentException::class.java) { ProtocolVersion.parse("a.b") }
    }

    @Test
    fun currentIsOneThree() {
        assertEquals("1.3", ProtocolVersion.CURRENT.toString())
    }
}
