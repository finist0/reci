package org.kostja.reci

import java.io.File
import java.security.MessageDigest
import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test
import org.kostja.reci.data.AnkiError
import org.kostja.reci.data.AnkiZstd

class AnkiZstdTest {
    private data class Frame(val file: String, val input: String?, val sha256: String?, val error: String?)

    @Test fun decodesExactlyOneBoundedFrame() {
        val folder = File("../../tests/anki/zstd")
        val rows = File(folder, "expected.json").bufferedReader().use {
            Gson().fromJson(it, Array<Frame>::class.java)
        }
        for (row in rows) {
            val name = row.file
            val decoder = AnkiZstd(File(folder, name).readBytes(), 128 * 1024 * 1024)
            if (row.error != null) {
                assertEquals(name, row.error, runCatching { decoder.decode() }.exceptionOrNull()?.message)
            } else {
                val bytes = try {
                    decoder.decode()
                } catch (e: AnkiError) {
                    throw AssertionError("$name: ${e.code}", e)
                }
                assertArrayEquals(name, File(folder, requireNotNull(row.input)).readBytes(), bytes)
                val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                assertEquals(name, row.sha256, sha)
            }
        }
    }
}
