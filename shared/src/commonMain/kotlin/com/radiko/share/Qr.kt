package com.radiko.share

import kotlin.math.abs
import kotlin.math.max

/*
 * 二维码（QR Code，字节模式，纠错等级 M，版本 1–10）。分享链接最长一百来个字符，够用。
 * 自己算，不把链接交给别的网站去生成图片。和 Web 端 share/qr.ts 是同一套算法。
 */

/** 一个版本（纠错等级 M）：每块的纠错码字数、[块数, 每块数据码字数]。 */
private class Blocks(val ecc: Int, vararg val groups: Pair<Int, Int>) {
    val capacity: Int get() = groups.sumOf { (count, size) -> count * size }
}

private val BLOCKS = listOf(
    Blocks(10, 1 to 16), Blocks(16, 1 to 28), Blocks(26, 1 to 44), Blocks(18, 2 to 32), Blocks(24, 2 to 43),
    Blocks(16, 4 to 27), Blocks(18, 4 to 31), Blocks(22, 2 to 38, 2 to 39), Blocks(22, 3 to 36, 2 to 37), Blocks(26, 4 to 43, 1 to 44),
)

/** 对齐图形的中心坐标。 */
private val ALIGNMENT = listOf(
    emptyList(), listOf(6, 18), listOf(6, 22), listOf(6, 26), listOf(6, 30), listOf(6, 34), listOf(6, 22, 38), listOf(6, 24, 42), listOf(6, 26, 46), listOf(6, 28, 50),
)

private val EXP = IntArray(512)
private val LOG = IntArray(256).also { log ->
    var x = 1
    for (i in 0 until 255) {
        EXP[i] = x
        log[x] = i
        x = x shl 1
        if (x and 0x100 != 0) x = x xor 0x11d
    }
    for (i in 255 until 512) EXP[i] = EXP[i - 255]
}

private fun multiply(a: Int, b: Int): Int = if (a == 0 || b == 0) 0 else EXP[LOG[a] + LOG[b]]

/** Reed–Solomon 纠错码字。 */
private fun correction(data: List<Int>, count: Int): List<Int> {
    var generator = intArrayOf(1)
    repeat(count) { i ->
        val next = IntArray(generator.size + 1)
        generator.forEachIndexed { j, value ->
            next[j] = next[j] xor value
            next[j + 1] = next[j + 1] xor multiply(value, EXP[i])
        }
        generator = next
    }
    val rest = data.toIntArray().copyOf(data.size + count)
    for (i in data.indices) {
        val factor = rest[i]
        if (factor != 0) generator.forEachIndexed { j, value -> rest[i + j] = rest[i + j] xor multiply(value, factor) }
    }
    return rest.drop(data.size)
}

/** 数据按版本排好：字节模式的头、内容、补齐，分块、算纠错、交错。 */
private fun codewords(bytes: ByteArray, version: Int): List<Int> {
    val spec = BLOCKS[version - 1]
    val bits = ArrayList<Int>()
    fun push(value: Int, length: Int) = (length - 1 downTo 0).forEach { bits += (value ushr it) and 1 }
    push(0b0100, 4)
    push(bytes.size, if (version < 10) 8 else 16)
    bytes.forEach { push(it.toInt() and 0xff, 8) }
    val total = spec.capacity * 8
    push(0, minOf(4, total - bits.size))
    while (bits.size % 8 != 0) bits += 0
    var pad = 0xec
    while (bits.size < total) {
        push(pad, 8)
        pad = pad xor (0xec xor 0x11)
    }
    val data = bits.chunked(8) { byte -> byte.fold(0) { value, bit -> (value shl 1) or bit } }
    var offset = 0
    val blocks = spec.groups.flatMap { (count, size) -> List(count) { data.subList(offset, offset + size).also { offset += size } } }
    val checks = blocks.map { correction(it, spec.ecc) }
    return (0 until blocks.maxOf { it.size }).flatMap { i -> blocks.mapNotNull { it.getOrNull(i) } } + (0 until spec.ecc).flatMap { i -> checks.map { it[i] } }
}

private val MASKS: List<(Int, Int) -> Boolean> = listOf(
    { x, y -> (x + y) % 2 == 0 },
    { _, y -> y % 2 == 0 },
    { x, _ -> x % 3 == 0 },
    { x, y -> (x + y) % 3 == 0 },
    { x, y -> (y / 2 + x / 3) % 2 == 0 },
    { x, y -> (x * y) % 2 + (x * y) % 3 == 0 },
    { x, y -> ((x * y) % 2 + (x * y) % 3) % 2 == 0 },
    { x, y -> ((x + y) % 2 + (x * y) % 3) % 2 == 0 },
)

/** BCH 校验：格式信息（15 位）、版本信息（18 位）。 */
private fun withCheck(value: Int, generator: Int, bits: Int): Int {
    fun length(number: Int) = 32 - number.countLeadingZeroBits()
    var rest = value shl bits
    while (rest != 0 && length(rest) >= length(generator)) rest = rest xor (generator shl (length(rest) - length(generator)))
    return (value shl bits) or rest
}

/** 四条规则的扣分：连成一片、2×2 同色、像定位图形、黑白不均。 */
private fun penalty(grid: List<BooleanArray>): Int {
    val size = grid.size
    var score = 0
    val lines = grid + List(size) { x -> BooleanArray(size) { grid[it][x] } }
    for (line in lines) {
        var run = 1
        for (i in 1..size) {
            if (i < size && line[i] == line[i - 1]) {
                run += 1
            } else {
                if (run >= 5) score += run - 2
                run = 1
            }
        }
        val text = line.joinToString("") { if (it) "1" else "0" }
        for (i in 0..size - 11) if (text.startsWith("10111010000", i) || text.startsWith("00001011101", i)) score += 40
    }
    var dark = 0
    for (y in 0 until size) for (x in 0 until size) {
        if (grid[y][x]) dark += 1
        if (x + 1 < size && y + 1 < size && grid[y][x] == grid[y][x + 1] && grid[y][x] == grid[y + 1][x] && grid[y][x] == grid[y + 1][x + 1]) score += 3
    }
    return score + (abs(dark * 100.0 / (size * size) - 50) / 5).toInt() * 10
}

private fun draw(words: List<Int>, version: Int, mask: Int): List<BooleanArray> {
    val size = version * 4 + 17
    val grid = List(size) { arrayOfNulls<Boolean>(size) }
    fun set(x: Int, y: Int, dark: Boolean) {
        if (x in 0 until size && y in 0 until size) grid[y][x] = dark
    }
    // 三个定位图形，连同外面一圈空白。
    for ((cx, cy) in listOf(3 to 3, size - 4 to 3, 3 to size - 4)) {
        for (dy in -4..4) for (dx in -4..4) max(abs(dx), abs(dy)).let { set(cx + dx, cy + dy, it != 2 && it != 4) }
    }
    val centers = ALIGNMENT[version - 1]
    for (cy in centers) for (cx in centers) {
        if (grid[cy][cx] != null) continue
        for (dy in -2..2) for (dx in -2..2) set(cx + dx, cy + dy, max(abs(dx), abs(dy)) != 1)
    }
    for (i in 8 until size - 8) {
        if (grid[6][i] == null) set(i, 6, i % 2 == 0)
        if (grid[i][6] == null) set(6, i, i % 2 == 0)
    }
    fun bit(value: Int, i: Int) = (value ushr i) and 1 == 1
    // 纠错等级 M 的编号是 00。
    val format = withCheck(mask, 0x537, 10) xor 0x5412
    for (i in 0 until 15) {
        val dark = bit(format, i)
        when {
            i < 6 -> set(8, i, dark)
            i < 8 -> set(8, i + 1, dark)
            else -> set(8, size - 15 + i, dark)
        }
        when {
            i < 8 -> set(size - 1 - i, 8, dark)
            i < 9 -> set(7, 8, dark)
            else -> set(14 - i, 8, dark)
        }
    }
    set(8, size - 8, true)
    if (version >= 7) {
        val info = withCheck(version, 0x1f25, 12)
        for (i in 0 until 18) {
            val a = size - 11 + i % 3
            val b = i / 3
            set(a, b, bit(info, i))
            set(b, a, bit(info, i))
        }
    }
    // 数据从右下角往上、两列一组蛇形填进去。
    var index = 0
    var right = size - 1
    while (right >= 1) {
        if (right == 6) right = 5
        for (step in 0 until size) {
            val y = if ((right + 1) and 2 == 0) size - 1 - step else step
            for (x in listOf(right, right - 1)) {
                if (grid[y][x] != null) continue
                val dark = index < words.size * 8 && (words[index ushr 3] ushr (7 - (index and 7))) and 1 == 1
                index += 1
                grid[y][x] = dark != MASKS[mask](x, y)
            }
        }
        right -= 2
    }
    return grid.map { row -> BooleanArray(size) { row[it] == true } }
}

/** 一格一格的黑白；内容太长时为 null。 */
internal fun qrMatrix(text: String): List<BooleanArray>? {
    val bytes = text.encodeToByteArray()
    val version = BLOCKS.withIndex().firstOrNull { (i, spec) -> bytes.size + (if (i + 1 < 10) 2 else 3) <= spec.capacity }?.let { it.index + 1 } ?: return null
    val words = codewords(bytes, version)
    return MASKS.indices.map { draw(words, version, it) }.minBy(::penalty)
}
