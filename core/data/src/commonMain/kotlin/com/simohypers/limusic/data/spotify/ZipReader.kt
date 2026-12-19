package com.simohypers.limusic.data.spotify

/**
 * Minimal ZIP reader for Spotify's data export (Playlist*.json / YourLibrary.json): walks the
 * central directory and reads stored (0) or deflated (8) entries. Pure Kotlin so it works on
 * Kotlin/Native as well as on the JVM.
 */
internal object ZipReader {
    fun read(
        bytes: ByteArray,
        accept: (String) -> Boolean,
    ): LinkedHashMap<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        val eocd = findEocd(bytes) ?: return out
        val total = u16(bytes, eocd + 10)
        var p = u32(bytes, eocd + 16)
        val limit = bytes.size
        repeat(total) {
            if (p < 0 || p + 46 > limit || u32(bytes, p) != 0x02014b50) return out
            val method = u16(bytes, p + 10)
            val compSize = u32(bytes, p + 20)
            val nameLen = u16(bytes, p + 28)
            val extraLen = u16(bytes, p + 30)
            val commentLen = u16(bytes, p + 32)
            val localOff = u32(bytes, p + 42)
            if (p + 46 + nameLen > limit) return out
            val name = bytes.decodeToString(p + 46, p + 46 + nameLen)
            p += 46 + nameLen + extraLen + commentLen
            if (!accept(name)) return@repeat
            if (localOff < 0 || localOff + 30 > limit || u32(bytes, localOff) != 0x04034b50) return@repeat
            val lNameLen = u16(bytes, localOff + 26)
            val lExtraLen = u16(bytes, localOff + 28)
            val start = localOff + 30 + lNameLen + lExtraLen
            if (start > limit) return@repeat
            val end = minOf(start + compSize.toLong(), limit.toLong()).toInt()
            val data =
                when (method) {
                    0 -> bytes.copyOfRange(start, end)
                    8 -> runCatching { Inflate.deflate(bytes, start, end) }.getOrNull()
                    else -> null
                }
            if (data != null) out[name] = data
        }
        return out
    }

    private fun findEocd(b: ByteArray): Int? {
        val min = maxOf(0, b.size - 22 - 0xFFFF)
        var i = b.size - 22
        while (i >= min) {
            if (u32(b, i) == 0x06054b50) return i
            i--
        }
        return null
    }

    private fun u16(
        b: ByteArray,
        i: Int,
    ): Int = (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)

    private fun u32(
        b: ByteArray,
        i: Int,
    ): Int =
        (b[i].toInt() and 0xFF) or
            ((b[i + 1].toInt() and 0xFF) shl 8) or
            ((b[i + 2].toInt() and 0xFF) shl 16) or
            ((b[i + 3].toInt() and 0xFF) shl 24)

    /** Raw DEFLATE (RFC 1951) decoder: stored, fixed and dynamic Huffman blocks. */
    private object Inflate {
        private const val MAX_BITS = 15

        private val LEN_BASE = intArrayOf(3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31, 35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258)
        private val LEN_EXTRA = intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0)
        private val DIST_BASE = intArrayOf(1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193, 257, 385, 513, 769, 1025, 1537, 2049, 3073, 4097, 6145, 8193, 12289, 16385, 24577)
        private val DIST_EXTRA = intArrayOf(0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13)

        private val FIXED_LIT =
            run {
                val l = IntArray(288)
                for (i in 0..143) l[i] = 8
                for (i in 144..255) l[i] = 9
                for (i in 256..279) l[i] = 7
                for (i in 280..287) l[i] = 8
                Huffman(l)
            }
        private val FIXED_DIST = run { Huffman(IntArray(30) { 5 }) }

        fun deflate(
            src: ByteArray,
            offset: Int,
            end: Int,
        ): ByteArray {
            val br = BitReader(src, offset, end)
            val out = ByteWriter()
            do {
                val last = br.bits(1) == 1
                when (br.bits(2)) {
                    0 -> stored(br, out)
                    1 -> blocks(br, out, FIXED_LIT, FIXED_DIST)
                    2 -> dynamic(br, out)
                    else -> throw IllegalArgumentException("bad deflate block type")
                }
            } while (!last)
            return out.toByteArray()
        }

        private fun stored(
            br: BitReader,
            out: ByteWriter,
        ) {
            br.align()
            val len = br.bits(16)
            val nlen = br.bits(16)
            require((len xor 0xFFFF) == nlen) { "bad stored block length" }
            repeat(len) { out.write(br.byte()) }
        }

        private fun dynamic(
            br: BitReader,
            out: ByteWriter,
        ) {
            val nlen = br.bits(5) + 257
            val ndist = br.bits(5) + 1
            val ncode = br.bits(4) + 4
            val order = intArrayOf(16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15)
            val lengths = IntArray(19)
            for (i in 0 until ncode) lengths[order[i]] = br.bits(3)
            val lencode = Huffman(lengths)
            val all = IntArray(nlen + ndist)
            var i = 0
            while (i < all.size) {
                val sym = lencode.decode(br)
                when {
                    sym < 16 -> all[i++] = sym
                    sym == 16 -> {
                        require(i > 0)
                        val prev = all[i - 1]
                        val rep = 3 + br.bits(2)
                        require(i + rep <= all.size)
                        repeat(rep) { all[i++] = prev }
                    }
                    sym == 17 -> {
                        val rep = 3 + br.bits(3)
                        require(i + rep <= all.size)
                        i += rep
                    }
                    else -> {
                        val rep = 11 + br.bits(7)
                        require(i + rep <= all.size)
                        i += rep
                    }
                }
            }
            val lit = Huffman(all.copyOfRange(0, nlen))
            val dist = Huffman(all.copyOfRange(nlen, nlen + ndist))
            blocks(br, out, lit, dist)
        }

        private fun blocks(
            br: BitReader,
            out: ByteWriter,
            lit: Huffman,
            dist: Huffman,
        ) {
            while (true) {
                val sym = lit.decode(br)
                if (sym < 256) {
                    out.write(sym)
                    continue
                }
                if (sym == 256) return
                val li = sym - 257
                require(li in LEN_BASE.indices) { "bad length symbol $sym" }
                val len = LEN_BASE[li] + br.bits(LEN_EXTRA[li])
                val ds = dist.decode(br)
                require(ds in DIST_BASE.indices) { "bad distance symbol $ds" }
                val distance = DIST_BASE[ds] + br.bits(DIST_EXTRA[ds])
                out.copy(distance, len)
            }
        }

        private class Huffman(lengths: IntArray) {
            val count = IntArray(MAX_BITS + 1)
            val symbol: IntArray

            init {
                for (l in lengths) count[l]++
                count[0] = 0
                val offs = IntArray(MAX_BITS + 1)
                var sum = 0
                for (len in 1..MAX_BITS) {
                    offs[len] = sum
                    sum += count[len]
                }
                symbol = IntArray(sum)
                for (sym in lengths.indices) {
                    val l = lengths[sym]
                    if (l != 0) symbol[offs[l]++] = sym
                }
            }

            fun decode(br: BitReader): Int {
                var code = 0
                var first = 0
                var index = 0
                for (len in 1..MAX_BITS) {
                    code = code or br.bits(1)
                    val c = count[len]
                    if (code - c < first) return symbol[index + (code - first)]
                    index += c
                    first = (first + c) shl 1
                    code = code shl 1
                }
                throw IllegalArgumentException("bad huffman code")
            }
        }

        private class BitReader(
            private val src: ByteArray,
            private var pos: Int,
            private val end: Int,
        ) {
            private var bitBuf = 0
            private var bitCount = 0

            fun bits(n: Int): Int {
                var v = 0
                var shift = 0
                var need = n
                while (need > 0) {
                    if (bitCount == 0) {
                        require(pos < end) { "deflate stream ended" }
                        bitBuf = src[pos++].toInt() and 0xFF
                        bitCount = 8
                    }
                    val take = minOf(need, bitCount)
                    v = v or ((bitBuf and ((1 shl take) - 1)) shl shift)
                    bitBuf = bitBuf ushr take
                    bitCount -= take
                    shift += take
                    need -= take
                }
                return v
            }

            fun align() {
                bitBuf = 0
                bitCount = 0
            }

            fun byte(): Int {
                require(pos < end) { "deflate stream ended" }
                return src[pos++].toInt() and 0xFF
            }
        }

        private class ByteWriter {
            private var buf = ByteArray(4096)
            private var size = 0

            private fun ensure(n: Int) {
                if (size + n > buf.size) {
                    var c = buf.size
                    while (c < size + n) c *= 2
                    buf = buf.copyOf(c)
                }
            }

            fun write(b: Int) {
                ensure(1)
                buf[size++] = b.toByte()
            }

            fun copy(
                distance: Int,
                length: Int,
            ) {
                require(distance in 1..size) { "bad distance $distance" }
                ensure(length)
                var src = size - distance
                repeat(length) { buf[size++] = buf[src++] }
            }

            fun toByteArray(): ByteArray = buf.copyOf(size)
        }
    }
}
