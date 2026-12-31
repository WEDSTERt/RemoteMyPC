package ru.pult.android.pairing

import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.common.HybridBinarizer

/**
 * Распознавание QR-кода на кадре камеры (ZXing core). Кадр поворачивается до ориентации,
 * которую задаёт камера (rotationDegrees), и только потом декодируется.
 */
object QrDecoder {

    private val hints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
    )

    /** Текст QR-кода из кадра камеры или null, если кода нет. */
    fun decodeImage(image: ImageProxy): String? {
        val plane = image.planes[0]
        val buffer = plane.buffer.duplicate()
        val width = image.width
        val height = image.height
        val rowStride = plane.rowStride
        val luma = ByteArray(width * height)
        for (row in 0 until height) {
            buffer.position(row * rowStride)
            buffer.get(luma, row * width, width)
        }
        return decode(luma, width, height, image.imageInfo.rotationDegrees)
    }

    /** Декодирование яркостной матрицы кадра. rotation — поворот по часовой стрелке до ориентации. */
    fun decode(luma: ByteArray, width: Int, height: Int, rotation: Int): String? {
        val upright = rotate(luma, width, height, rotation)
        val w = if (rotation == 90 || rotation == 270) height else width
        val h = if (rotation == 90 || rotation == 270) width else height
        val source = PlanarYUVLuminanceSource(upright, w, h, 0, 0, w, h, false)
        return try {
            QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), hints).text
        } catch (e: Exception) {
            null
        }
    }

    /** Поворот яркостной матрицы по часовой стрелке на 0, 90, 180 или 270 градусов. */
    internal fun rotate(src: ByteArray, width: Int, height: Int, degrees: Int): ByteArray {
        val turn = ((degrees % 360) + 360) % 360
        if (turn == 0) return src
        val out = ByteArray(src.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val v = src[y * width + x]
                val index = when (turn) {
                    90 -> x * height + (height - 1 - y)
                    180 -> (height - 1 - y) * width + (width - 1 - x)
                    270 -> (width - 1 - x) * height + y
                    else -> y * width + x
                }
                out[index] = v
            }
        }
        return out
    }
}