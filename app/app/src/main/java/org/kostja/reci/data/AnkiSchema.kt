package org.kostja.reci.data

// Android cannot register Anki's name collation. As in web/js/anki/anki-schema.js,
// locate the schema cell in the private snapshot instead of searching user text.
internal object AnkiSchema {
    fun resolveFieldCollation(data: ByteArray) {
        fun u8(i: Int) = data[i].toInt() and 255
        fun u16(i: Int) = (u8(i) shl 8) + u8(i + 1)
        fun u32(i: Int) = (u16(i) shl 16) or u16(i + 2)
        val page = u16(16).let { if (it == 1) 65536 else it }
        require(page in 512..65536 && page and (page - 1) == 0 && data.size % page == 0)
        val pending = java.util.ArrayDeque<Int>().apply { add(1) }
        val visited = HashSet<Int>()
        val prefixes = listOf("tablefieldsfields".toByteArray(), "tabletemplatestemplates".toByteArray())
        val collation = "COLLATE unicase".toByteArray()
        while (!pending.isEmpty()) {
            val number = pending.removeLast()
            require(number in 1..data.size / page && visited.add(number))
            val base = (number - 1) * page
            val h = base + if (number == 1) 100 else 0
            val end = base + page
            val interior = u8(h) == 5
            require(interior || u8(h) == 13)
            val count = u16(h + 3)
            val pointers = h + if (interior) 12 else 8
            require(pointers + count * 2 <= end)
            if (interior) pending.add(u32(h + 8))
            repeat(count) { i ->
                var at = base + u16(pointers + i * 2)
                require(at in (pointers + count * 2) until end)
                if (interior) { pending.add(u32(at)); return@repeat }
                fun number(): Int {
                    var value = 0
                    for (j in 0..4) {
                        require(at < end && value <= (Int.MAX_VALUE ushr 7))
                        val b = u8(at++)
                        value = (value shl 7) or (b and 127)
                        if (b < 128) return value
                    }
                    error("invalidCollection")
                }
                val size = number()
                number()
                val start = at
                val header = number()
                if (header > end - start) return@repeat
                val body = start + header
                val prefix = prefixes.firstOrNull { p -> p.size <= end - body && p.indices.all { data[body + it] == p[it] } } ?: return@repeat
                require(size <= end - start && size <= 4096)
                for (k in body + prefix.size..start + size - collation.size) {
                    if (!collation.indices.all { data[k + it] == collation[it] }) continue
                    "COLLATE BINARY ".toByteArray().copyInto(data, k)
                    break
                }
            }
        }
    }
}
