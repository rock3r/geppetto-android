// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.data

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import dev.sebastiano.geppetto.app.ui.scan.QrReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MacCodeTest {
    private val text = """{"geppetto":1,"name":"Séb’s Mac","user":"ada","model":"Mac13,1","id":"0123456789abcdef0123456789abcdef","code":"271828",""" +
        """"addresses":[{"address":"100.64.0.7","vpn":true},{"address":"192.168.1.5","vpn":false}]}"""

    @Test
    fun readsACode() {
        val code = MacCode("Séb’s Mac", "ada", "0123456789abcdef0123456789abcdef", "271828", listOf(MacAddress("192.168.1.5", false), MacAddress("100.64.0.7", true)), "Mac13,1")
        assertEquals("the address at home comes first", code, MacCode.parse(text))
    }

    @Test
    fun otherCodesAreNotForGeppetto() {
        for (other in listOf("", "https://example.com", "WIFI:S:home;;", "{}", """{"geppetto":1}""", text.replace("Séb’s Mac", " "), text.replace("0123456789abcdef0123456789abcdef", "abc"), text.replace("271828", "27182"))) {
            assertNull(other, MacCode.parse(other))
        }
        // Only addresses, so that a code cannot send the phone to a name of its choice.
        assertNull(MacCode.parse(text.replace("100.64.0.7", "evil.example").replace("192.168.1.5", "x y")))
        assertNull("a name made of hex letters", MacCode.parse(text.replace("100.64.0.7", "cafe.de").replace("192.168.1.5", "fee.ac")))
        assertEquals(listOf("fd7a:115c::7"), MacCode.parse(text.replace("100.64.0.7", "fd7a:115c::7").replace("192.168.1.5", "dead.beef"))?.addresses?.map { it.address })
    }

    @Test
    fun theCameraPictureCanBeTurnedAndPadded() {
        val size = 400
        val stride = 416
        val code = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
        for (turned in listOf(false, true)) {
            val picture = ByteArray(stride * size) { 0x7F }
            for (y in 0 until size) for (x in 0 until size) picture[y * stride + x] = if (if (turned) code[y, size - 1 - x] else code[x, y]) 20 else 230.toByte()
            assertEquals("turned: $turned", text, QrReader().read(picture, stride, size, size))
        }
        assertNull(QrReader().read(ByteArray(stride * size), stride, size, size))
    }

    @Test
    fun aSmallCodeInALargePictureIsFound() {
        val (width, height) = 1440 to 3208
        val code = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 440, 440, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
        val picture = IntArray(width * height) { if ((it / width / 90 + it % width / 70) % 2 == 0) 0xFF5A96DC.toInt() else 0xFF14285A.toInt() }
        for (y in 0 until 440) for (x in 0 until 440) picture[(1200 + y) * width + 500 + x] = if (code[x, y]) 0xFF000000.toInt() else -1
        assertEquals(text, QrReader().read(picture, width, height))
    }
}
