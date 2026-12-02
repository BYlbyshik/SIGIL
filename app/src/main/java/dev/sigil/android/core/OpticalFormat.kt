package dev.sigil.android.core

import com.google.zxing.common.reedsolomon.GenericGF
import com.google.zxing.common.reedsolomon.ReedSolomonDecoder
import com.google.zxing.common.reedsolomon.ReedSolomonEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.CRC32
import kotlin.math.*

data class Cell(val x: Double, val y: Double)
data class Layout(val cells: List<Cell>, val pitch: Double, val rawBytes: Int)
data class DecodedPage(
    val id: ByteArray, val index: Int, val count: Int, val totalBytes: Int,
    val chunk: ByteArray, val style: VisualStyle, val grid: Int, val correction: Correction,
    val repaired: Int = 0
) { val key get() = "${id.hex()}:$index" }

class SymbolPlan(val envelope: ByteArray, val options: VisualOptions) {
    val grid: Int = if (options.grid != 0) options.grid else OpticalFormat.GRIDS.firstOrNull {
        OpticalFormat.capacity(options.style, it, options.correction) >= envelope.size
    } ?: 81
    val capacity = OpticalFormat.capacity(options.style, grid, options.correction)
    val count: Int
    val id = sha256(envelope).copyOf(16)
    init {
        checkInput(envelope.size in 1..Limits.ENVELOPE && grid in OpticalFormat.GRIDS, ErrorKind.LIMIT)
        checkInput(capacity > 0, ErrorKind.INVALID)
        count = (envelope.size + capacity - 1) / capacity
        checkInput(count in 1..Limits.PAGES, ErrorKind.LIMIT)
    }
    fun page(index: Int): DecodedPage {
        checkInput(index in 0 until count, ErrorKind.INVALID)
        return DecodedPage(id, index, count, envelope.size,
            envelope.copyOfRange(index * capacity, min(envelope.size, (index + 1) * capacity)),
            options.style, grid, options.correction)
    }
    fun bits(index: Int): BooleanArray = OpticalFormat.encode(page(index))
}

/** SIGIL Optical Format v1. Geometry and packet format are documented in docs/FORMAT.md. */
object OpticalFormat {
    val GRIDS = listOf(33, 49, 65, 81, 97)
    const val SIDE = 1024
    const val HEADER = 38 // 34-byte metadata + 4-byte CRC32
    private const val MAGIC = 0x53474631 // SGF1
    private val layouts = ConcurrentHashMap<String, Layout>()
    private val field = GenericGF.DATA_MATRIX_FIELD_256

    fun layout(style: VisualStyle, grid: Int): Layout {
        require(grid in GRIDS)
        return layouts.getOrPut("$style:$grid") {
            val pitch = 660.0 / (grid - 1)
            val points = ArrayList<Cell>()
            for (row in 0 until grid) for (col in 0 until grid) {
                val x = (col - (grid - 1) / 2.0) * pitch
                val y = (row - (grid - 1) / 2.0) * pitch
                val point = when (style) {
                    VisualStyle.ASTER -> Cell(x + if (row % 2 == 0) pitch * 0.25 else -pitch * 0.25, y * 0.93)
                    VisualStyle.PRISM -> Cell((x - y) / sqrt(2.0), (x + y) / sqrt(2.0))
                    VisualStyle.FLOW -> Cell(x, y + sin(x / 75.0) * pitch * 0.36)
                    VisualStyle.MAZE, VisualStyle.WEAVE -> Cell(x, y)
                }
                if (point.x * point.x + point.y * point.y <= 330.0.pow(2)) points += Cell(point.x + 512, point.y + 512)
            }
            var step = (points.size * 0.61803398875).toInt().coerceAtLeast(1)
            while (gcd(step, points.size) != 1) step++
            val distributed = List(points.size) { points[(it.toLong() * step % points.size).toInt()] }
            Layout(distributed, pitch, points.size / 8)
        }
    }
    private fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
    fun blockSizes(style: VisualStyle, grid: Int, correction: Correction): List<Int> {
        var remaining = layout(style, grid).rawBytes
        val result = mutableListOf<Int>()
        while (remaining > correction.parity + 8) {
            val block = min(255, remaining)
            result += block; remaining -= block
        }
        return result
    }
    fun capacity(style: VisualStyle, grid: Int, correction: Correction): Int =
        (blockSizes(style, grid, correction).sumOf { it - correction.parity } - HEADER).coerceAtLeast(0)

    fun encode(page: DecodedPage): BooleanArray {
        validate(page)
        val packetWithoutCrc = encodeBytes {
            writeInt(MAGIC); writeByte(page.style.ordinal); writeByte(GRIDS.indexOf(page.grid))
            writeByte(page.correction.ordinal); writeByte(0); write(page.id)
            writeShort(page.index); writeShort(page.count); writeInt(page.totalBytes)
            writeShort(page.chunk.size); write(page.chunk)
        }
        val packet = packetWithoutCrc + encodeBytes { writeInt(crc(packetWithoutCrc)) }
        val sizes = blockSizes(page.style, page.grid, page.correction)
        val encoded = ArrayList<Int>()
        var dataIndex = 0
        for (size in sizes) {
            val dataSize = size - page.correction.parity
            val block = IntArray(size)
            repeat(dataSize) { i ->
                block[i] = ((packet.getOrNull(dataIndex)?.toInt() ?: 0) and 255) xor mask(dataIndex)
                dataIndex++
            }
            ReedSolomonEncoder(field).encode(block, page.correction.parity)
            block.forEach(encoded::add)
        }
        val bits = BooleanArray(layout(page.style, page.grid).cells.size)
        bits.indices.forEach { bit -> bits[bit] = if (bit / 8 < encoded.size) encoded[bit / 8] and (1 shl (7 - bit % 8)) != 0 else mask(bit) and 1 != 0 }
        return bits
    }

    fun decode(bits: BooleanArray, style: VisualStyle, grid: Int, correction: Correction): DecodedPage? {
        if (bits.size != layout(style, grid).cells.size || capacity(style, grid, correction) <= 0) return null
        return try {
            val sizes = blockSizes(style, grid, correction)
            val data = ArrayList<Byte>()
            var offset = 0; var repaired = 0
            for ((blockIndex, size) in sizes.withIndex()) {
                val block = IntArray(size) { byte ->
                    var value = 0
                    repeat(8) { bit -> if (bits[(offset + byte) * 8 + bit]) value = value or (1 shl (7 - bit)) }
                    value
                }
                val original = block.copyOf()
                ReedSolomonDecoder(field).decode(block, correction.parity)
                repaired += block.indices.count { block[it] != original[it] }
                repeat(size - correction.parity) { data += (block[it] xor mask(data.size)).toByte() }
                offset += size
                if (blockIndex == 0) {
                    if (data.size < 8) return null
                    val prefix = data.toByteArray().reader()
                    if (prefix.readInt() != MAGIC || prefix.readUnsignedByte() != style.ordinal ||
                        prefix.readUnsignedByte() != GRIDS.indexOf(grid) || prefix.readUnsignedByte() != correction.ordinal ||
                        prefix.readUnsignedByte() != 0) return null
                }
            }
            val bytes = data.toByteArray()
            val input = bytes.reader()
            if (input.readInt() != MAGIC) return null
            input.skipBytes(4)
            val id = input.bytes(16, 16)
            val index = input.readUnsignedShort(); val count = input.readUnsignedShort()
            val total = input.readInt(); val length = input.readUnsignedShort()
            val chunk = input.bytes(length, capacity(style, grid, correction))
            val expected = input.readInt()
            if (crc(bytes.copyOfRange(0, 34 + length)) != expected) return null
            DecodedPage(id, index, count, total, chunk, style, grid, correction, repaired).also(::validate)
        } catch (_: Exception) { null }
    }

    fun assemble(pages: List<DecodedPage>): ByteArray {
        checkInput(pages.isNotEmpty(), ErrorKind.INCOMPLETE)
        val first = pages.first(); validate(first)
        val distinct = pages.associateBy { it.index }
        checkInput(distinct.size == first.count, ErrorKind.INCOMPLETE)
        val output = java.io.ByteArrayOutputStream()
        repeat(first.count) { index ->
            val page = distinct[index] ?: fail(ErrorKind.INCOMPLETE)
            checkInput(page.id.contentEquals(first.id) && page.count == first.count && page.totalBytes == first.totalBytes, ErrorKind.CONFLICT)
            checkInput(output.size() + page.chunk.size <= first.totalBytes)
            output.write(page.chunk)
        }
        val bytes = output.toByteArray()
        checkInput(bytes.size == first.totalBytes && sha256(bytes).copyOf(16).contentEquals(first.id))
        Envelope.inspect(bytes)
        return bytes
    }
    private fun validate(page: DecodedPage) {
        checkInput(page.grid in GRIDS && page.id.size == 16)
        checkInput(page.count in 1..Limits.PAGES && page.index in 0 until page.count)
        checkInput(page.totalBytes in 1..Limits.ENVELOPE)
        val capacity = capacity(page.style, page.grid, page.correction)
        checkInput(capacity > 0)
        checkInput(page.count == (page.totalBytes + capacity - 1) / capacity)
        checkInput(page.chunk.size == min(capacity, page.totalBytes - page.index * capacity))
    }
    internal fun mask(index: Int): Int {
        var x = (index + 1) * 0x45d9f3b
        x = (x xor (x ushr 16)) * 0x45d9f3b
        return (x xor (x ushr 16) xor 0xA7) and 255
    }
    private fun crc(bytes: ByteArray): Int = CRC32().apply { update(bytes) }.value.toInt()
}
