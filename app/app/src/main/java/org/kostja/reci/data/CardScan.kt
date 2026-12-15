package org.kostja.reci.data

import java.io.ByteArrayOutputStream
import java.io.InputStream

// Finds the cards of the given keys in the JSON of a deck as the build writes it, an array of
// objects that each start with {"key":"<key>", and gives the JSON of each, without parsing the
// others: the bytes are looked through for the starts of the cards, and the object of a key
// wanted is taken to its closing brace. Stops once every key is found.
internal class CardScan(private val wanted: Set<String>, private val found: (String, String) -> Unit) {
    private val start = "{\"key\":\"".toByteArray()
    private val out = ByteArrayOutputStream(4096)
    private val key = ByteArrayOutputStream(64)
    private var left = wanted.size

    // Where the scan is: looking for a start (matched: how much of it), reading a key, or taking
    // an object (depth of its braces, in a string, after a backslash in it).
    private var matched = 0
    private var inKey = false
    private var taking = false
    private var depth = 0
    private var inString = false
    private var escaped = false

    fun run(input: InputStream) {
        val buf = ByteArray(256 * 1024)
        val brace = start[0]
        while (left > 0) {
            val n = input.read(buf)
            if (n < 0) break
            var i = 0
            while (i < n) {
                // Between cards and in those not wanted, on to the next brace in a tight loop.
                if (matched == 0 && !inKey && !taking) {
                    while (i < n && buf[i] != brace) i++
                    if (i == n) break
                }
                if (step(buf[i])) return
                i++
            }
        }
    }

    // True once every key is found.
    private fun step(b: Byte): Boolean {
        when {
            taking -> {
                out.write(b.toInt())
                if (inString) {
                    if (escaped) escaped = false
                    else if (b == '\\'.code.toByte()) escaped = true
                    else if (b == '"'.code.toByte()) inString = false
                } else when (b) {
                    '"'.code.toByte() -> inString = true
                    '{'.code.toByte() -> depth++
                    '}'.code.toByte() -> if (--depth == 0) {
                        taking = false
                        found(key.toString(Charsets.UTF_8.name()), out.toString(Charsets.UTF_8.name()))
                        if (--left == 0) return true
                    }
                }
            }
            inKey -> if (b == '"'.code.toByte()) {
                inKey = false
                if (key.toString(Charsets.UTF_8.name()) in wanted) {
                    taking = true
                    depth = 1
                    inString = false
                    escaped = false
                    out.reset()
                    out.write(start)
                    key.writeTo(out)
                    out.write(b.toInt())
                }
            } else {
                key.write(b.toInt())
            }
            else -> {
                // The start has no repeated prefix to fall back on but its first byte.
                matched = if (b == start[matched]) matched + 1 else if (b == start[0]) 1 else 0
                if (matched == start.size) {
                    matched = 0
                    inKey = true
                    key.reset()
                }
            }
        }
        return false
    }
}
