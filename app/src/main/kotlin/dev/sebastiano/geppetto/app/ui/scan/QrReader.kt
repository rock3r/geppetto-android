// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.scan

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/** Finds a QR code in a picture, however it is turned. */
internal class QrReader {
    private val reader = QRCodeReader()
    private val hints = mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.CHARACTER_SET to "UTF-8")

    /** From a camera. [rowStride] is how many bytes a row takes, which can be more than [width]. */
    fun read(brightness: ByteArray, rowStride: Int, width: Int, height: Int): String? =
        read(PlanarYUVLuminanceSource(brightness, rowStride, height, 0, 0, width, height, false))

    /** From a bitmap's [pixels], one after the other without gaps. */
    fun read(pixels: IntArray, width: Int, height: Int): String? = read(RGBLuminanceSource(width, height, pixels))

    private fun read(source: LuminanceSource): String? = try {
        reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text
    } catch (_: ReaderException) {
        null
    } finally {
        reader.reset()
    }
}
