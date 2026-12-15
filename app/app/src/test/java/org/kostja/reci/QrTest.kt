package org.kostja.reci

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ResultMetadataType
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Qr
import org.kostja.reci.ui.QR_QUIET
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// The QR codes of "Поделиться приложением" read back as their links, and tests/qr.json, which the
// web version's encoder is checked against, still holds what ZXing makes:
// ./gradlew testDebugUnitTest --tests org.kostja.reci.QrTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class QrTest {
    private val links = JSONObject(File("../../tests/share-app.json").readText()).getJSONArray("links").let { a ->
        (0 until a.length()).map { a.getJSONObject(it).getString("url") }
    }
    private val fixture = File("../../tests/qr.json")
    private val codes = JSONObject(fixture.readText()).getJSONArray("codes").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }

    // The code as a picture: `scale` pixels a module, the quiet zone around, black on white.
    private fun picture(m: Array<BooleanArray>, scale: Int = 4, quiet: Int = QR_QUIET): RGBLuminanceSource {
        val side = (m.size + 2 * quiet) * scale
        val px = IntArray(side * side) { i ->
            val x = i % side / scale - quiet
            val y = i / side / scale - quiet
            if (y in m.indices && x in m.indices && m[y][x]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        return RGBLuminanceSource(side, side, px)
    }

    // ZXing's reader, which finds the code in the picture as a camera's would.
    private fun read(m: Array<BooleanArray>, scale: Int = 4) =
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(picture(m, scale))), mapOf(DecodeHintType.TRY_HARDER to true))

    @Test
    fun eachLinkReadsBackFromItsCode() {
        for (url in links) {
            val m = Qr.encode(url)
            val r = read(m)
            assertEquals(url, r.text)
            assertEquals("M", r.resultMetadata[ResultMetadataType.ERROR_CORRECTION_LEVEL])
        }
    }

    // A camera sees a code at any size: the smallest modules the screen may draw read too.
    @Test
    fun theCodesReadAtTwoPixelsAModule() {
        for (url in links) assertEquals(url, read(Qr.encode(url), scale = 2).text)
    }

    @Test
    fun aCodeIsASquareOfItsVersion() {
        for (url in links) {
            val m = Qr.encode(url)
            assertTrue(m.all { it.size == m.size })
            assertEquals("$url: 17 + 4 × version modules", 0, (m.size - 17) % 4)
            // The finder patterns: dark corners top left, top right and bottom left, light bottom right.
            val n = m.size - 1
            assertTrue(m[0][0] && m[0][n] && m[n][0])
            assertTrue(m[6][6] && m[6][n - 6] && m[n - 6][6])
            // The links are short: a small code, easy for a camera across a table.
            assertTrue("$url: version ${(m.size - 17) / 4}", m.size <= 17 + 4 * 5)
        }
    }

    // The links go in ISO-8859-1 without an ECI header, which needs them in plain ASCII.
    @Test
    fun theLinksArePlainAscii() {
        for (url in links) assertTrue(url, url.all { it.code in 0x21..0x7e })
    }

    // tests/qr.json: ZXing's version, mask and modules of every link and a few more texts (the
    // alphanumeric and numeric modes, a version with the version blocks). When ZXing changes,
    // build/qr.json holds what it makes now: copy it over tests/qr.json and run the web tests.
    @Test
    fun theSharedCodesAreZxings() {
        val now = JSONArray()
        var differs = false
        for (c in codes) {
            val code = Encoder.encode(c.getString("text"), ErrorCorrectionLevel.M, emptyMap<EncodeHintType, Any>())
            val rows = JSONArray()
            for (y in 0 until code.matrix.height) {
                rows.put((0 until code.matrix.width).joinToString("") { x -> code.matrix.get(x, y).toString() })
            }
            val entry = JSONObject().put("text", c.getString("text")).put("version", code.version.versionNumber)
                .put("mask", code.maskPattern).put("rows", rows)
            now.put(entry)
            if (entry.toString() != JSONObject(c.toString()).toString()) differs = true
        }
        if (differs) {
            val out = File("build/qr.json")
            out.writeText(JSONObject().put("_comment", COMMENT).put("codes", now).toString(1).replace("\\/", "/") + "\n")
            fail("tests/qr.json is not what ZXing makes now: see ${out.absolutePath}")
        }
        assertTrue("every link is in tests/qr.json", codes.map { it.getString("text") }.containsAll(links))
        assertTrue("a version with the version blocks", codes.any { it.getInt("version") >= 7 })
    }

    @Test
    fun theSharedCodesReadBack() {
        for (c in codes) {
            val rows = c.getJSONArray("rows")
            val m = Array(rows.length()) { y -> rows.getString(y).map { it == '1' }.toBooleanArray() }
            assertEquals(c.getString("text"), read(m).text)
        }
    }

    private companion object {
        const val COMMENT = "QR codes of ZXing at error correction level M, for the web version's encoder to match " +
            "(web/tests/qr.test.mjs): the version, the mask and the modules row by row, 1 for dark, without the quiet " +
            "zone. QrTest.kt checks that ZXing still makes them."
    }
}
