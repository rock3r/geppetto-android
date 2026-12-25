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
    private val text = """{"geppetto":1,"name":"Séb’s Mac","user":"ada","model":"Mac13,1","id":"abc","code":"271828",""" +
        """"addresses":[{"address":"100.64.0.7","vpn":true},{"address":"192.168.1.5","vpn":false}]}"""

    @Test
    fun readsACode() {
        val code = MacCode("Séb’s Mac", "ada", "abc", "271828", listOf(MacAddress("192.168.1.5", false), MacAddress("100.64.0.7", true)), "Mac13,1")
        assertEquals("the address at home comes first", code, MacCode.parse(text))
    }

    @Test
    fun otherCodesAreNotForGeppetto() {
        for (other in listOf("", "https://example.com", "WIFI:S:home;;", "{}", """{"geppetto":1}""", text.replace("Séb’s Mac", " "), text.replace("abc", ""))) {
            assertNull(other, MacCode.parse(other))
        }
        // Only addresses, so that a code cannot send the phone to a name of its choice.
        assertNull(MacCode.parse(text.replace("100.64.0.7", "evil.example").replace("192.168.1.5", "x y")))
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
}
