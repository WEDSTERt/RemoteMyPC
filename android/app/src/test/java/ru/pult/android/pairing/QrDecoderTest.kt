package ru.pult.android.pairing

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Распознавание QR на кадре: генерируем код и читаем его, в том числе повёрнутым. */
class QrDecoderTest {

    private val text = "pult://pair?v=1&host=192.168.1.10&port=8765&code=123456"
    private val size = 260

    private fun luma(): Pair<ByteArray, Int> {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
        val out = ByteArray(size * size)
        for (y in 0 until size) for (x in 0 until size) {
            out[y * size + x] = if (matrix.get(x, y)) 0 else 255.toByte()
        }
        return out to size
    }

    @Test
    fun readsUprightCode() {
        val (data, _) = luma()
        assertEquals(text, QrDecoder.decode(data, size, size, 0))
    }

    @Test
    fun readsCodeRotatedByCamera() {
        val (data, _) = luma()
        // Сырой кадр камеры — нормальный кадр, повёрнутый на 270 градусов по часовой. Камера сообщает rotationDegrees = 90,
        // и декодер поворачивает кадр на 90 по часовой: получается нормальный кадр.
        val raw = QrDecoder.rotate(data, size, size, 270)
        assertEquals(text, QrDecoder.decode(raw, size, size, 90))
    }

    @Test
    fun readsCodeRotated180() {
        val (data, _) = luma()
        val upsideDown = QrDecoder.rotate(data, size, size, 180)
        assertEquals(text, QrDecoder.decode(upsideDown, size, size, 180))
    }

    @Test
    fun frameWithoutCodeGivesNull() {
        val blank = ByteArray(size * size) { 200.toByte() }
        assertNull(QrDecoder.decode(blank, size, size, 0))
    }
}