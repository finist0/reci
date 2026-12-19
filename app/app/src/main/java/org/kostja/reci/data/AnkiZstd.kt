package org.kostja.reci.data

// Zstandard decoding tables and algorithm adapted from fzstd by Arjun Barrett.
// MIT license: licenses/fzstd-0.1.1.txt. The package CRC covers the frame,
// so this decoder follows fzstd in skipping the optional content checksum.
internal class AnkiZstd(private val data: ByteArray, private val limit: Int) {
    private var pos = 0
    private var end = data.size
    private var output = ByteArray(minOf(8192, limit))
    private var used = 0
    private var window = 0
    private val offsets = intArrayOf(1, 4, 8)
    private data class Table(val bits: Int, val symbol: IntArray, val width: IntArray, val base: IntArray)
    private var previous: Array<Table>? = null
    private var huffman: Table? = null

    private fun byte(): Int {
        require(pos < end)
        return data[pos++].toInt() and 255
    }

    private fun little(n: Int): Int {
        var value = 0L
        repeat(n) { i ->
            val b = byte()
            require(i < 4 || b == 0) { "limit" }
            if (i < 4) value += b.toLong() shl (8 * i)
        }
        require(value <= Int.MAX_VALUE) { "limit" }
        return value.toInt()
    }

    private fun grow(n: Int) {
        require(n in 0..limit - used) { "limit" }
        if (used + n > output.size) output = output.copyOf(minOf(limit, maxOf(output.size * 2, used + n)))
    }

    fun decode(): ByteArray = try {
        frame()
    } catch (e: RuntimeException) {
        throw AnkiError(if (e.message == "limit") "limit" else "invalidCollection")
    }

    private fun frame(): ByteArray {
        require(byte() == 0x28 && byte() == 0xb5 && byte() == 0x2f && byte() == 0xfd)
        val flags = byte()
        require(flags and 11 == 0)
        val single = flags and 32 != 0
        if (!single) {
            val descriptor = byte()
            val base = 1L shl (10 + (descriptor ushr 3))
            val size = base + base / 8 * (descriptor and 7)
            require(size <= limit) { "limit" }
            window = size.toInt()
        }
        val width = intArrayOf(if (single) 1 else 0, 2, 4, 8)[flags ushr 6]
        val declared = little(width).toLong() + if (width == 2) 256 else 0
        require(declared <= limit) { "limit" }
        if (width > 0) output = ByteArray(declared.toInt())
        if (single) window = declared.toInt()
        do {
            val header = little(3)
            val size = header ushr 3
            require(size <= minOf(131072, window))
            when ((header ushr 1) and 3) {
                0 -> {
                    grow(size)
                    data.copyInto(output, used, pos, pos + size)
                    pos += size
                    used += size
                }
                1 -> {
                    grow(size)
                    output.fill(byte().toByte(), used, used + size)
                    used += size
                }
                2 -> {
                    end = pos + size
                    require(end <= data.size)
                    compressed()
                    pos = end
                    end = data.size
                }
                else -> error("invalidCollection")
            }
        } while (header and 1 == 0)
        if (flags and 4 != 0) pos += 4
        require(pos == data.size && (width == 0 || used.toLong() == declared))
        return if (output.size == used) output else output.copyOf(used)
    }

    private fun log2(v: Int) = 31 - Integer.numberOfLeadingZeros(v)

    private fun bits(at: Int, width: Int): Int {
        val start = at ushr 3
        val shift = at and 7
        var container = 0L
        val bytes = (shift + width + 7) ushr 3
        for (i in 0 until bytes) {
            if (start + i < end) container = container or ((data[start + i].toLong() and 255) shl (8 * i))
        }
        return ((container ushr shift) and ((1L shl width) - 1)).toInt()
    }

    private fun fse(maxLog: Int): Table {
        val log = bits(pos * 8, 4) + 5
        require(log <= maxLog)
        var bit = pos * 8 + 4
        val size = 1 shl log
        val freq = IntArray(256)
        val symbols = IntArray(size)
        var high = size
        var remaining = size
        var symbol = 0
        while (remaining > 0) {
            require(symbol < 256 && bit < end * 8)
            val width = log2(remaining + 1)
            val mask = (1 shl width) - 1
            var value = bits(bit, width + 1)
            val threshold = 2 * mask - remaining
            if ((value and mask) < threshold) {
                value = value and mask
                bit += width
            } else {
                if (value > mask) value -= threshold
                bit += width + 1
            }
            val n = value - 1
            freq[symbol] = n
            if (n == -1) symbols[--high] = symbol
            remaining -= kotlin.math.abs(n)
            symbol++
            if (n == 0) do {
                val skip = bits(bit, 2)
                bit += 2
                symbol += skip
                require(symbol <= 256 && bit <= end * 8)
            } while (skip == 3)
        }
        require(remaining == 0 && bit <= end * 8)
        pos = (bit + 7) / 8
        var at = 0
        val step = size / 2 + size / 8 + 3
        for (i in 0 until symbol) {
            if (freq[i] < 0) { freq[i] = 1; continue }
            repeat(freq[i]) {
                symbols[at] = i
                do { at = (at + step) and (size - 1) } while (at >= high)
            }
        }
        val widths = IntArray(size)
        val bases = IntArray(size)
        for (i in symbols.indices) {
            val state = freq[symbols[i]]++
            widths[i] = log - log2(state)
            bases[i] = (state shl widths[i]) - size
        }
        return Table(log, symbols, widths, bases)
    }

    // Entropy streams terminate with a high marker bit and are read backwards.
    private inner class Reverse(val start: Int, stop: Int) {
        init { require(stop > start && data[stop - 1].toInt() != 0) }
        var bit = (stop - 1) * 8 + log2(data[stop - 1].toInt() and 255)
        fun take(n: Int): Int {
            bit -= n
            require(bit >= start * 8)
            return bits(bit, n)
        }
        fun peek(n: Int): Int {
            val available = minOf(n, bit - start * 8)
            return bits(bit - available, available) shl (n - available)
        }
    }

    private fun huffmanTable(): Table {
        val header = byte()
        val weights = ArrayList<Int>()
        if (header >= 128) {
            val count = header - 127
            repeat((count + 1) / 2) {
                val b = byte()
                weights.add(b ushr 4)
                if (weights.size < count) weights.add(b and 15)
            }
        } else {
            val stop = pos + header
            require(stop <= end)
            val table = fse(6)
            val stream = Reverse(pos, stop)
            pos = stop
            val states = intArrayOf(0, 0)
            val widths = intArrayOf(table.bits, table.bits)
            var turn = 0
            while (stream.bit - widths[turn] >= stream.start * 8) {
                val state = states[turn] + stream.take(widths[turn])
                weights.add(table.symbol[state])
                require(weights.size <= 255)
                states[turn] = table.base[state]
                widths[turn] = table.width[state]
                turn = 1 - turn
            }
        }
        var sum = 0
        for (w in weights) {
            require(w <= 11)
            if (w > 0) sum += 1 shl (w - 1)
        }
        require(sum > 0)
        val log = log2(sum) + 1
        require(log <= 11)
        val rest = (1 shl log) - sum
        require(rest and (rest - 1) == 0)
        weights.add(log2(rest) + 1)
        val symbols = IntArray(1 shl log)
        val widths = IntArray(symbols.size)
        var at = 0
        for (w in 1..log) for (i in weights.indices) if (weights[i] == w) {
            val next = at + (1 shl (w - 1))
            symbols.fill(i, at, next)
            widths.fill(log + 1 - w, at, next)
            at = next
        }
        require(at == symbols.size)
        return Table(log, symbols, widths, IntArray(0))
    }

    private fun literals(): ByteArray {
        val b = byte()
        val kind = b and 3
        val format = (b ushr 2) and 3
        if (kind < 2) {
            val count = if (format and 1 == 0) b ushr 3 else (b ushr 4) + (little(if (format == 1) 1 else 2) shl 4)
            require(count <= 131072)
            if (kind == 1) { val value = byte().toByte(); return ByteArray(count) { value } }
            require(count <= end - pos)
            return data.copyOfRange(pos, pos + count).also { pos += count }
        }
        val width = intArrayOf(10, 10, 14, 18)[format]
        val count = bits((pos - 1) * 8 + 4, width)
        val compressed = bits((pos - 1) * 8 + 4 + width, width)
        pos += (4 + 2 * width) / 8 - 1
        val stop = pos + compressed
        require(stop <= end && count <= 131072)
        if (kind == 2) huffman = huffmanTable()
        val table = requireNotNull(huffman)
        val result = ByteArray(count)
        val lengths = if (format == 0) intArrayOf(stop - pos) else {
            val sizes = intArrayOf(little(2), little(2), little(2), 0)
            sizes[3] = stop - pos - sizes.sum()
            sizes
        }
        var at = 0
        for ((i, len) in lengths.withIndex()) {
            require(len > 0 && len <= stop - pos)
            val stream = Reverse(pos, pos + len)
            val next = if (i == lengths.lastIndex) count else at + (count + 3) / 4
            while (at < next) {
                val index = stream.peek(table.bits)
                result[at++] = table.symbol[index].toByte()
                stream.take(table.width[index])
            }
            require(stream.bit == pos * 8)
            pos += len
        }
        return result
    }

    private fun compressed() {
        val literal = literals()
        var count = byte()
        if (count >= 128) count = if (count == 255) little(2) + 0x7f00 else ((count - 128) shl 8) + byte()
        var copied = 0
        val blockStart = used
        if (count != 0) {
            val mode = byte()
            require(mode and 3 == 0)
            val tables = Array(3) { i ->
                when ((mode ushr (6 - i * 2)) and 3) {
                    0 -> defaults[i]
                    1 -> Table(0, intArrayOf(byte()), intArrayOf(0), intArrayOf(0))
                    2 -> fse(if (i == 1) 8 else 9)
                    else -> requireNotNull(previous)[i]
                }
            }
            previous = tables
            val stream = Reverse(pos, end)
            val states = IntArray(3) { stream.take(tables[it].bits) }
            repeat(count) { seq ->
                val ll = tables[0].symbol[states[0]]
                val of = tables[1].symbol[states[1]]
                val ml = tables[2].symbol[states[2]]
                require(of < 30)
                var distance = (1 shl of) + stream.take(of)
                val match = matchBase[ml] + stream.take(matchBits[ml])
                val len = literalBase[ll] + stream.take(literalBits[ll])
                if (seq + 1 < count) for (i in updateOrder) states[i] = tables[i].base[states[i]] + stream.take(tables[i].width[states[i]])
                if (distance > 3) {
                    distance -= 3
                    offsets[2] = offsets[1]; offsets[1] = offsets[0]; offsets[0] = distance
                } else {
                    val index = distance - if (len > 0) 1 else 0
                    distance = if (index == 3) offsets[0] - 1 else offsets[index]
                    if (index > 1) offsets[2] = offsets[1]
                    if (index > 0) { offsets[1] = offsets[0]; offsets[0] = distance }
                }
                require(len <= literal.size - copied && used - blockStart + len + match <= 131072)
                grow(len + match)
                literal.copyInto(output, used, copied, copied + len)
                used += len
                copied += len
                require(distance in 1..minOf(window, used))
                repeat(match) { output[used] = output[used - distance]; used++ }
            }
            require(stream.bit == pos * 8)
        } else require(pos == end)
        val tail = literal.size - copied
        require(used - blockStart + tail <= 131072)
        grow(tail)
        literal.copyInto(output, used, copied)
        used += tail
    }

    private companion object {
        val updateOrder = intArrayOf(0, 2, 1)
        val literalBits = IntArray(16) + intArrayOf(1,1,1,1,2,2,3,3,4,6,7,8,9,10,11,12,13,14,15,16)
        val matchBits = IntArray(32) + intArrayOf(1,1,1,1,2,2,3,3,4,4,5,7,8,9,10,11,12,13,14,15,16)
        fun bases(widths: IntArray, first: Int): IntArray {
            var base = first
            return IntArray(widths.size) { i -> base.also { base += 1 shl widths[i] } }
        }
        val literalBase = bases(literalBits, 0)
        val matchBase = bases(matchBits, 3)
        val defaults: List<Table> by lazy {
            listOf(
                intArrayOf(81,16,99,140,49,198,24,99,12,33,196,24,99,102,102,134,70,146,4),
                intArrayOf(32,132,16,66,102,70,68,68,68,68,36,73,2),
                intArrayOf(33,20,196,24,99,140,33,132,16,66,8,33,132,16,66,8,33,68,68,68,68,68,68,68,68,36,9)
            ).map { encoded ->
                // fzstd's packed constants omit trailing zero counts; JS
                // implicitly reads zero there. Archive tables remain bounded.
                val bytes = encoded.map(Int::toByte).toByteArray().copyOf(encoded.size + 2)
                AnkiZstd(bytes, 0).fse(9)
            }
        }
    }
}
