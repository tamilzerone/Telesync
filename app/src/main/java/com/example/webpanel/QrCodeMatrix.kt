package com.example.webpanel

/**
 * Pure-Kotlin ISO/IEC 18004 QR Code matrix generator (Versions 1..6, Byte mode, ECC Level L)
 * with zero external library dependencies. Encodes local PC Web Panel URLs up to 134 UTF-8 bytes
 * into a standards-compliant scannable boolean matrix (true = dark module).
 */
object QrCodeMatrix {

    private data class VersionSpec(
        val version: Int,
        val size: Int,
        val totalDataCodewords: Int,
        val ecCodewordsPerBlock: Int,
        val numBlocks: Int,
        val alignmentCoords: IntArray
    )

    // ISO/IEC 18004 Error Correction Level L specifications for Versions 1..6
    private val SPECS = listOf(
        VersionSpec(1, 21, 19, 7, 1, intArrayOf()),
        VersionSpec(2, 25, 34, 10, 1, intArrayOf(6, 18)),
        VersionSpec(3, 29, 55, 15, 1, intArrayOf(6, 22)),
        VersionSpec(4, 33, 80, 20, 1, intArrayOf(6, 26)),
        VersionSpec(5, 37, 108, 26, 1, intArrayOf(6, 30)),
        VersionSpec(6, 41, 136, 18, 2, intArrayOf(6, 34))
    )

    // Precomputed 15-bit BCH format info strings for ECC Level L (bits 01) + masks 0..7
    private val FORMAT_INFO_L = intArrayOf(
        0x77C4, 0x72F3, 0x7DAA, 0x789D, 0x662F, 0x6318, 0x6C41, 0x6976
    )

    fun encode(text: String): Array<BooleanArray>? {
        val dataBytes = text.toByteArray(Charsets.UTF_8)
        // Byte mode overhead: 4 bits mode + 8 bits length = 12 bits -> need (dataBytes.size + 2) codewords
        val spec = SPECS.firstOrNull { dataBytes.size <= it.totalDataCodewords - 2 } ?: return null

        val dataCodewords = buildDataCodewords(dataBytes, spec.totalDataCodewords)
        val finalCodewords = interleaveWithEc(dataCodewords, spec)
        val bits = toBitArray(finalCodewords)

        val size = spec.size
        val baseModules = Array(size) { BooleanArray(size) }
        val isFunction = Array(size) { BooleanArray(size) }

        placeFunctionPatterns(spec, baseModules, isFunction)
        placeDataBits(size, bits, baseModules, isFunction)

        var bestMatrix: Array<BooleanArray>? = null
        var bestPenalty = Int.MAX_VALUE
        for (mask in 0..7) {
            val candidate = Array(size) { r -> baseModules[r].copyOf() }
            applyMask(size, mask, candidate, isFunction)
            placeFormatBits(size, FORMAT_INFO_L[mask], candidate)
            val penalty = computePenalty(size, candidate)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestMatrix = candidate
            }
        }
        return bestMatrix
    }

    private fun buildDataCodewords(payload: ByteArray, capacityBytes: Int): IntArray {
        val bits = ArrayList<Int>(capacityBytes * 8)
        fun appendBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) {
                bits.add((value ushr i) and 1)
            }
        }
        // Mode indicator: 0100 (Byte mode)
        appendBits(0b0100, 4)
        // Character count indicator (8 bits for versions 1..9)
        appendBits(payload.size, 8)
        for (b in payload) {
            appendBits(b.toInt() and 0xFF, 8)
        }
        val maxBits = capacityBytes * 8
        // Terminator up to 4 zero bits
        val termLen = minOf(4, maxBits - bits.size)
        repeat(termLen) { bits.add(0) }
        // Pad to byte boundary
        while (bits.size % 8 != 0) bits.add(0)

        val codewords = IntArray(capacityBytes)
        var idx = 0
        var bitPos = 0
        while (bitPos < bits.size && idx < capacityBytes) {
            var v = 0
            for (k in 0 until 8) {
                v = (v shl 1) or bits[bitPos + k]
            }
            codewords[idx++] = v
            bitPos += 8
        }
        val padBytes = intArrayOf(0xEC, 0x11)
        var padIdx = 0
        while (idx < capacityBytes) {
            codewords[idx++] = padBytes[padIdx]
            padIdx = padIdx xor 1
        }
        return codewords
    }

    private fun interleaveWithEc(data: IntArray, spec: VersionSpec): IntArray {
        val numBlocks = spec.numBlocks
        val blockSize = data.size / numBlocks
        val dataBlocks = Array(numBlocks) { b ->
            IntArray(blockSize) { i -> data[b * blockSize + i] }
        }
        val ecBlocks = Array(numBlocks) { b ->
            reedSolomonRemainder(dataBlocks[b], spec.ecCodewordsPerBlock)
        }

        val out = IntArray(data.size + numBlocks * spec.ecCodewordsPerBlock)
        var pos = 0
        for (i in 0 until blockSize) {
            for (b in 0 until numBlocks) out[pos++] = dataBlocks[b][i]
        }
        for (i in 0 until spec.ecCodewordsPerBlock) {
            for (b in 0 until numBlocks) out[pos++] = ecBlocks[b][i]
        }
        return out
    }

    private fun reedSolomonRemainder(data: IntArray, degree: Int): IntArray {
        val generator = reedSolomonGenerator(degree)
        val result = IntArray(degree)
        for (b in data) {
            val factor = b xor result[0]
            System.arraycopy(result, 1, result, 0, degree - 1)
            result[degree - 1] = 0
            for (i in 0 until degree) {
                result[i] = result[i] xor gfMultiply(generator[i], factor)
            }
        }
        return result
    }

    private fun reedSolomonGenerator(degree: Int): IntArray {
        val poly = IntArray(degree)
        poly[degree - 1] = 1
        var root = 1
        for (i in 0 until degree) {
            for (j in 0 until degree) {
                poly[j] = gfMultiply(poly[j], root)
                if (j + 1 < degree) {
                    poly[j] = poly[j] xor poly[j + 1]
                }
            }
            root = gfMultiply(root, 0x02)
        }
        return poly
    }

    private fun gfMultiply(x: Int, y: Int): Int {
        var z = 0
        for (i in 7 downTo 0) {
            z = (z shl 1) xor ((z ushr 7) * 0x11D)
            if (((y ushr i) and 1) != 0) z = z xor x
        }
        return z
    }

    private fun toBitArray(codewords: IntArray): BooleanArray {
        val bits = BooleanArray(codewords.size * 8)
        var p = 0
        for (cw in codewords) {
            for (i in 7 downTo 0) {
                bits[p++] = ((cw ushr i) and 1) != 0
            }
        }
        return bits
    }

    private fun placeFunctionPatterns(
        spec: VersionSpec,
        modules: Array<BooleanArray>,
        isFunction: Array<BooleanArray>
    ) {
        val size = spec.size
        fun setFunc(r: Int, c: Int, dark: Boolean) {
            if (r in 0 until size && c in 0 until size) {
                modules[r][c] = dark
                isFunction[r][c] = true
            }
        }

        // 3 Finder patterns + separators
        fun drawFinder(top: Int, left: Int) {
            for (dr in -1..7) {
                for (dc in -1..7) {
                    val r = top + dr
                    val c = left + dc
                    if (r !in 0 until size || c !in 0 until size) continue
                    val dist = maxOf(kotlin.math.abs(dr - 3), kotlin.math.abs(dc - 3))
                    val dark = dist != 2 && dist != 4
                    setFunc(r, c, dark)
                }
            }
        }
        drawFinder(0, 0)
        drawFinder(0, size - 7)
        drawFinder(size - 7, 0)

        // Alignment patterns
        val coords = spec.alignmentCoords
        for (rCenter in coords) {
            for (cCenter in coords) {
                val overlapsFinder =
                    (rCenter == 6 && cCenter == 6) ||
                        (rCenter == 6 && cCenter == size - 7) ||
                        (rCenter == size - 7 && cCenter == 6)
                if (overlapsFinder) continue
                for (dr in -2..2) {
                    for (dc in -2..2) {
                        val dist = maxOf(kotlin.math.abs(dr), kotlin.math.abs(dc))
                        setFunc(rCenter + dr, cCenter + dc, dist != 1)
                    }
                }
            }
        }

        // Timing patterns
        for (i in 8 until size - 8) {
            setFunc(6, i, i % 2 == 0)
            setFunc(i, 6, i % 2 == 0)
        }

        // Reserve format info areas + fixed dark module
        for (i in 0..8) {
            if (!isFunction[8][i]) setFunc(8, i, false)
            if (!isFunction[i][8]) setFunc(i, 8, false)
        }
        for (i in size - 8 until size) {
            if (!isFunction[8][i]) setFunc(8, i, false)
            if (!isFunction[i][8]) setFunc(i, 8, false)
        }
        setFunc(size - 8, 8, true)
    }

    private fun placeDataBits(
        size: Int,
        bits: BooleanArray,
        modules: Array<BooleanArray>,
        isFunction: Array<BooleanArray>
    ) {
        var bitIdx = 0
        var upward = true
        var col = size - 1
        while (col >= 1) {
            if (col == 6) col-- // Skip vertical timing column
            for (step in 0 until size) {
                val row = if (upward) size - 1 - step else step
                for (dc in 0..1) {
                    val c = col - dc
                    if (!isFunction[row][c]) {
                        modules[row][c] = if (bitIdx < bits.size) bits[bitIdx++] else false
                    }
                }
            }
            upward = !upward
            col -= 2
        }
    }

    private fun applyMask(
        size: Int,
        mask: Int,
        modules: Array<BooleanArray>,
        isFunction: Array<BooleanArray>
    ) {
        for (r in 0 until size) {
            for (c in 0 until size) {
                if (isFunction[r][c]) continue
                val invert = when (mask) {
                    0 -> (r + c) % 2 == 0
                    1 -> r % 2 == 0
                    2 -> c % 3 == 0
                    3 -> (r + c) % 3 == 0
                    4 -> ((r / 2) + (c / 3)) % 2 == 0
                    5 -> ((r * c) % 2) + ((r * c) % 3) == 0
                    6 -> (((r * c) % 2) + ((r * c) % 3)) % 2 == 0
                    7 -> (((r + c) % 2) + ((r * c) % 3)) % 2 == 0
                    else -> false
                }
                if (invert) modules[r][c] = !modules[r][c]
            }
        }
    }

    private fun placeFormatBits(size: Int, formatBits: Int, modules: Array<BooleanArray>) {
        // Bit 0 is LSB, bit 14 is MSB
        fun bit(i: Int): Boolean = ((formatBits ushr i) and 1) != 0

        // Copy 1 (around top-left finder)
        for (i in 0..5) modules[i][8] = bit(i)
        modules[7][8] = bit(6)
        modules[8][8] = bit(7)
        modules[8][7] = bit(8)
        for (i in 9..14) modules[8][14 - i] = bit(i)

        // Copy 2 (top-right and bottom-left)
        for (i in 0..7) modules[8][size - 1 - i] = bit(i)
        for (i in 8..14) modules[size - 15 + i][8] = bit(i)
        modules[size - 8][8] = true // Always dark
    }

    private fun computePenalty(size: Int, m: Array<BooleanArray>): Int {
        var score = 0
        // Horizontal & vertical runs
        for (r in 0 until size) {
            var run = 1
            for (c in 1 until size) {
                if (m[r][c] == m[r][c - 1]) {
                    run++
                    if (run == 5) score += 3 else if (run > 5) score += 1
                } else {
                    run = 1
                }
            }
        }
        for (c in 0 until size) {
            var run = 1
            for (r in 1 until size) {
                if (m[r][c] == m[r - 1][c]) {
                    run++
                    if (run == 5) score += 3 else if (run > 5) score += 1
                } else {
                    run = 1
                }
            }
        }
        // 2x2 blocks
        for (r in 0 until size - 1) {
            for (c in 0 until size - 1) {
                val color = m[r][c]
                if (color == m[r][c + 1] && color == m[r + 1][c] && color == m[r + 1][c + 1]) {
                    score += 3
                }
            }
        }
        return score
    }
}
