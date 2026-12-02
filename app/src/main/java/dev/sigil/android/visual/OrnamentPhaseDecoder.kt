package dev.sigil.android.visual

import dev.sigil.android.core.*
import java.util.PriorityQueue
import kotlin.math.*
import org.opencv.core.*
import org.opencv.imgproc.Imgproc

/**
 * A printed Truchet lattice can bend several cells between the four registration marks.
 * Track the lattice phase in two directions, then resolve the integer cell origin using
 * the public optical header. Only a packet that passes the ordinary decoder is returned.
 */
internal object OrnamentPhaseDecoder {
    private const val SIDE = 1024
    private const val START = 102
    private const val SPACING = 8
    private const val NODES = 104
    private const val TAU = 2 * PI

    private class Field(val displacement: DoubleArray) {
        fun at(x: Double, y: Double): Double {
            val col = ((x - START) / SPACING).coerceIn(0.0, NODES - 1.00001)
            val row = ((y - START) / SPACING).coerceIn(0.0, NODES - 1.00001)
            val ix = col.toInt(); val iy = row.toInt(); val i = iy * NODES + ix
            val dx = col - ix; val dy = row - iy
            return (1 - dy) * (displacement[i] * (1 - dx) + displacement[i + 1] * dx) +
                dy * (displacement[i + NODES] * (1 - dx) + displacement[i + NODES + 1] * dx)
        }
    }

    private data class Neighbor(val index: Int, val parent: Int, val confidence: Double)
    private data class Candidate(val rotation: Int, val dx: Int, val dy: Int, val correction: Correction, val errors: Int)

    /** Local axis projections find the pitch without assuming a fixed amount of foreshortening. */
    private fun strength(bytes: ByteArray, pitch: Double): Double {
        val radius = (2 * pitch).roundToInt()
        val wave = DoubleArray(radius * 2 + 1) { cos(TAU * (it - radius) / pitch) }
        val quadrature = DoubleArray(wave.size) { sin(TAU * (it - radius) / pitch) }
        var score = 0.0
        for (cy in 400..624 step 56) for (cx in 400..624 step 56) {
            var xr = 0.0; var xi = 0.0; var yr = 0.0; var yi = 0.0
            for (j in wave.indices) {
                var sx = 0; var sy = 0
                for (k in -radius..radius) {
                    sx += (bytes[(cy + k) * SIDE + cx + j - radius].toInt() and 255) - 128
                    sy += (bytes[(cy + j - radius) * SIDE + cx + k].toInt() and 255) - 128
                }
                xr += sx * wave[j]; xi += sx * quadrature[j]
                yr += sy * wave[j]; yi += sy * quadrature[j]
            }
            score += min(hypot(xr, xi), hypot(yr, yi)) / (wave.size * wave.size)
        }
        return score / 25
    }

    fun decode(image: Mat, deadline: Long): DecodedPage? {
        val original = ByteArray(SIDE * SIDE).also { image.get(0, 0, it) }
        val ranked = OpticalFormat.GRIDS.map { it to strength(original, 660.0 / (it - 1)) }.sortedByDescending { it.second }
        if (ranked.first().second < 1.8) return null
        val reduced = Mat()
        try {
            Imgproc.resize(image, reduced, Size(512.0, 512.0), 0.0, 0.0, Imgproc.INTER_AREA)
            for ((grid, score) in ranked.take(2)) {
                if (score < 1.8 || System.nanoTime() >= deadline || Thread.currentThread().isInterrupted) break
                val pitch = 660.0 / (grid - 1)
                val u = phase(reduced, pitch, true)
                val v = phase(reduced, pitch, false)
                decodeField(original, grid, u, v, deadline)?.let { return it }
            }
        } finally { reduced.release() }
        return null
    }

    private fun phase(image: Mat, pitch: Double, horizontal: Boolean): Field {
        val sigma = pitch / 2
        val radius = ceil(2.7 * sigma).toInt()
        val weight = DoubleArray(2 * radius + 1) { exp(-0.5 * ((it - radius) / sigma).pow(2)) }
        val sum = weight.sum()
        for (i in weight.indices) weight[i] /= sum
        val smooth = Mat(1, weight.size, CvType.CV_32F)
        val kernel = Mat(1, weight.size, CvType.CV_32F)
        val output = Mat()
        fun response(imaginary: Boolean): FloatArray {
            val w = DoubleArray(weight.size) { i ->
                val angle = -TAU * (i - radius) / sigma
                weight[i] * (if (imaginary) sin(angle) else cos(angle))
            }
            val dc = w.sum()
            kernel.put(0, 0, FloatArray(w.size) { (w[it] - weight[it] * dc).toFloat() })
            Imgproc.sepFilter2D(image, output, CvType.CV_32F, if (horizontal) kernel else smooth, if (horizontal) smooth else kernel)
            val full = FloatArray(512 * 512).also { output.get(0, 0, it) }
            return FloatArray(NODES * NODES) { i ->
                val row = (START + (i / NODES) * SPACING) / 2
                val col = (START + (i % NODES) * SPACING) / 2
                full[row * 512 + col]
            }
        }
        val measured = DoubleArray(NODES * NODES)
        val strength = DoubleArray(measured.size)
        try {
            smooth.put(0, 0, FloatArray(weight.size) { weight[it].toFloat() })
            val re = response(false); val im = response(true)
            for (i in measured.indices) {
                // INTER_AREA at half size measures the pair of source pixels at their mean position.
                val pos = START + SPACING * (if (horizontal) i % NODES else i / NODES) + 0.5
                val angle = atan2(-im[i].toDouble(), -re[i].toDouble()) - TAU * (pos - 512) / pitch
                measured[i] = atan2(sin(angle), cos(angle))
                strength[i] = hypot(re[i].toDouble(), im[i].toDouble())
            }
        } finally { smooth.release(); kernel.release(); output.release() }
        // Unwrap from the center across strong neighboring measurements before visiting the background.
        val known = BooleanArray(measured.size)
        val result = DoubleArray(measured.size)
        val center = (NODES / 2) * (NODES + 1)
        val queue = PriorityQueue<Neighbor>(compareByDescending { it.confidence })
        queue += Neighbor(center, center, Double.MAX_VALUE)
        while (queue.isNotEmpty()) {
            val next = queue.remove()
            val i = next.index
            if (known[i]) continue
            val base = measured[i]
            result[i] = if (i == center) base else base + TAU * round((result[next.parent] - base) / TAU)
            known[i] = true
            fun offer(j: Int) { if (!known[j]) queue += Neighbor(j, i, min(strength[i], strength[j])) }
            if (i % NODES > 0) offer(i - 1)
            if (i % NODES < NODES - 1) offer(i + 1)
            if (i >= NODES) offer(i - NODES)
            if (i + NODES < measured.size) offer(i + NODES)
        }
        return Field(DoubleArray(result.size) { result[it] * pitch / TAU })
    }

    private fun decodeField(bytes: ByteArray, grid: Int, u: Field, v: Field, deadline: Long): DecodedPage? {
        val pitch = 660.0 / (grid - 1)
        val margin = min(9, max(3, grid / 8))
        val half = grid / 2 + margin
        val side = 2 * half + 1
        val bits = BooleanArray(side * side)
        fun sample(x: Double, y: Double): Double {
            var px = x; var py = y
            repeat(4) {
                val nx = x - u.at(px, py)
                val ny = y - v.at(px, py)
                px = nx; py = ny
            }
            if (px < 0 || px >= SIDE - 1 || py < 0 || py >= SIDE - 1) return 255.0
            val ix = px.toInt(); val iy = py.toInt(); val dx = px - ix; val dy = py - iy
            val i = iy * SIDE + ix
            return (1 - dy) * ((bytes[i].toInt() and 255) * (1 - dx) + (bytes[i + 1].toInt() and 255) * dx) +
                dy * ((bytes[i + SIDE].toInt() and 255) * (1 - dx) + (bytes[i + SIDE + 1].toInt() and 255) * dx)
        }
        val layout = OpticalFormat.layout(VisualStyle.MAZE, grid)
        val cellX = IntArray(layout.cells.size) { ((layout.cells[it].x - 512) / pitch).roundToInt() }
        val cellY = IntArray(layout.cells.size) { ((layout.cells[it].y - 512) / pitch).roundToInt() }
        val offsets = DoubleArray(8)
        for (style in listOf(VisualStyle.MAZE, VisualStyle.WEAVE)) {
            for (k in 0..3) {
                val t = (k + 3.0) / 9
                val angle = (30 + k * 10) * PI / 180
                offsets[2 * k] = if (style == VisualStyle.MAZE) (cos(angle) - 1) * pitch / 2 else -t * pitch / 2
                offsets[2 * k + 1] = if (style == VisualStyle.MAZE) (sin(angle) - 1) * pitch / 2 else (t - 1) * pitch / 2
            }
            for (row in 0 until side) {
                if (System.nanoTime() >= deadline || Thread.currentThread().isInterrupted) return null
                for (col in 0 until side) {
                    val x = 512 + (col - half) * pitch
                    val y = 512 + (row - half) * pitch
                    var difference = 0.0
                    for (k in 0..3) {
                        val dx = offsets[2 * k]; val dy = offsets[2 * k + 1]
                        difference += sample(x + dx, y + dy) + sample(x - dx, y - dy) -
                            sample(x - dx, y + dy) - sample(x + dx, y - dy)
                    }
                    bits[row * side + col] = difference > 0
                }
            }

            val header = intArrayOf(83, 71, 70, 49, style.ordinal, OpticalFormat.GRIDS.indexOf(grid), 0, 0)
            val candidates = mutableListOf<Candidate>()
            fun bit(i: Int, rotation: Int, dx: Int, dy: Int): Boolean {
                val x = cellX[i]; val y = cellY[i]
                val col = when (rotation) { 0 -> x; 1 -> y; 2 -> -x; else -> -y }
                val row = when (rotation) { 0 -> y; 1 -> -x; 2 -> -y; else -> x }
                return bits[(half + row + dy) * side + half + col + dx] xor (rotation % 2 == 1)
            }
            for (rotation in 0..3) for (dy in -margin..margin) for (dx in -margin..margin) {
                var errors = 0; var profileByte = 0
                for (b in header.indices) {
                    var value = 0
                    for (k in 0..7) value = value * 2 + if (bit(8 * b + k, rotation, dx, dy)) 1 else 0
                    value = value xor OpticalFormat.mask(b)
                    if (b == 6) profileByte = value else errors += Integer.bitCount(value xor header[b])
                    if (errors > 15) break
                }
                if (errors > 15) continue
                for (correction in Correction.entries) candidates += Candidate(rotation, dx, dy, correction,
                    errors + Integer.bitCount(profileByte xor correction.ordinal))
            }
            for (c in candidates.sortedBy { it.errors }.take(12)) {
                if (System.nanoTime() >= deadline || Thread.currentThread().isInterrupted) return null
                val ordered = BooleanArray(cellX.size) { bit(it, c.rotation, c.dx, c.dy) }
                val page = OpticalFormat.decode(ordered, style, grid, c.correction) ?: continue
                if (page.count == 1 && runCatching { OpticalFormat.assemble(listOf(page)) }.isFailure) continue
                return page
            }
        }
        return null
    }
}
