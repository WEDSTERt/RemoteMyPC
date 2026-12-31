package ru.pult.android.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CertificatePinTest {

    private val valid = "3f8dd8c68a3e9b487c55a0165bbdefe01bbe4eba789a84128625b556dad63dab"

    @Test
    fun normalizesPlainHex() {
        assertEquals(valid, CertificatePin.normalize(valid))
    }

    @Test
    fun normalizesColonsSpacesAndUppercase() {
        val withSeparators = valid.uppercase().chunked(2).joinToString(":")
        assertEquals(valid, CertificatePin.normalize(withSeparators))
        assertEquals(valid, CertificatePin.normalize(valid.chunked(4).joinToString(" ")))
    }

    @Test
    fun rejectsWrongLength() {
        assertNull(CertificatePin.normalize("abcd"))
        assertNull(CertificatePin.normalize(valid + "0"))
    }

    @Test
    fun rejectsNonHex() {
        assertNull(CertificatePin.normalize(valid.replaceRange(0, 1, "z")))
    }

    @Test
    fun rejectsEmpty() {
        assertNull(CertificatePin.normalize(""))
    }
}
