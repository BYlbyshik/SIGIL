package dev.sigil.android.visual

import dev.sigil.android.core.*
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import kotlin.math.*

/** Recovers a smooth local sampling field from the bit-independent Truchet endpoints. */
internal object ElasticDecoder {
    private const val NODES = 17
    private const val STEP = 660.0 / (NODES - 1)
    private data class Vertex(val x: DoubleArray, val value: Double)
    private class Pixels(val bytes: ByteArray) {
        fun at(x: Double, y: Double): Double {
            if (x < 0 || y < 0 || x >= 1023 || y >= 1023) return 255.0
            val ix = x.toInt(); val iy = y.toInt(); val dx = x - ix; val dy = y - iy
            val i = iy * 1024 + ix
            return (bytes[i].toInt() and 255) * (1 - dx) * (1 - dy) +
                (bytes[i + 1].toInt() and 255) * dx * (1 - dy) +
                (bytes[i + 1024].toInt() and 255) * (1 - dx) * dy +
                (bytes[i + 1025].toInt() and 255) * dx * dy
        }
    }
    private class Field(val parameters: DoubleArray, val pixels: Pixels, val mesh: DoubleArray? = null) {
        fun point(x: Double, y: Double): Pair<Double, Double> {
            val nx = (x - 512) / 420; val ny = (y - 512) / 420; val g = nx * nx + ny * ny - 1
            return x + g * (parameters[0] + parameters[2] * nx + parameters[4] * ny) + parameters[6] * nx * ny to
                y + g * (parameters[1] + parameters[3] * nx + parameters[5] * ny) + parameters[7] * nx * ny
        }
        fun sample(x: Double, y: Double, rotation: Int = 0): Double {
            val px: Double; val py: Double
            when (rotation) {
                1 -> { px = y; py = 1024 - x }
                2 -> { px = 1024 - x; py = 1024 - y }
                3 -> { px = 1024 - y; py = x }
                else -> { px = x; py = y }
            }
            val nx = (px - 512) / 420; val ny = (py - 512) / 420; val g = nx * nx + ny * ny - 1
            var sx = px + g * (parameters[0] + parameters[2] * nx + parameters[4] * ny) + parameters[6] * nx * ny
            var sy = py + g * (parameters[1] + parameters[3] * nx + parameters[5] * ny) + parameters[7] * nx * ny
            if (mesh != null) {
                val fx = (px - 182) / STEP; val fy = (py - 182) / STEP
                val col = floor(fx).toInt().coerceIn(0, NODES - 2); val row = floor(fy).toInt().coerceIn(0, NODES - 2)
                val dx = fx - col; val dy = fy - row; val i = (row * NODES + col) * 2
                sx += mesh[i] * (1 - dx) * (1 - dy) + mesh[i + 2] * dx * (1 - dy) + mesh[i + NODES * 2] * (1 - dx) * dy + mesh[i + NODES * 2 + 2] * dx * dy
                sy += mesh[i + 1] * (1 - dx) * (1 - dy) + mesh[i + 3] * dx * (1 - dy) + mesh[i + NODES * 2 + 1] * (1 - dx) * dy + mesh[i + NODES * 2 + 3] * dx * dy
            }
            return pixels.at(sx, sy)
        }
    }

    fun decode(image: Mat, deadline: Long): DecodedPage? {
        OrnamentPhaseDecoder.decode(image, deadline)?.let { return it }
        val pixels = Pixels(ByteArray(1024 * 1024).also { image.get(0, 0, it) })
        val seed = ringSeed(image)
        for (grid in listOf(49, 65, 81, 97)) {
            if (System.nanoTime() > deadline) return null
            val layout = OpticalFormat.layout(VisualStyle.MAZE, grid)
            val ordered = layout.cells.sortedWith(compareBy<Cell> { it.y }.thenBy { it.x })
            val stride = max(1, ordered.size / 700)
            val centers = ordered.filter { (it.x - 512).pow(2) + (it.y - 512).pow(2) < 295.0.pow(2) }.filterIndexed { index, _ -> index % stride == 0 }
            val h = layout.pitch / 2
            val dark = anchors(centers, doubleArrayOf(0.0, -h, h, 0.0, 0.0, h, -h, 0.0))
            val white = anchors(centers, doubleArrayOf(0.0, 0.0, -h, -h, h, -h, h, h, -h, h))
            fun objective(p: DoubleArray): Double {
                if (p.any { abs(it) > 120 }) return 1e6
                return sampleAnchors(dark, p, pixels) - sampleAnchors(white, p, pixels)
            }
            val starts = listOf(DoubleArray(8), seed, DoubleArray(8) { seed[it] * .5 }, DoubleArray(8) { seed[it] * 1.5 })
            val start = starts.minBy(::objective)
            val fit = optimize(start, layout.pitch * .12, deadline, ::objective)
            if (fit.value > -48) continue
            val field = Field(fit.x, pixels)
            read(field, grid)?.let { return it }
            if (System.nanoTime() > deadline) return null
            val mesh = mesh(field, ordered, layout.pitch, deadline) ?: return null
            read(Field(fit.x, pixels, mesh), grid)?.let { return it }
        }
        return null
    }

    private fun anchors(cells: List<Cell>, offsets: DoubleArray): DoubleArray {
        val result = DoubleArray(cells.size * offsets.size / 2 * 6); var i = 0
        for (cell in cells) for (j in offsets.indices step 2) {
            val x = cell.x + offsets[j]; val y = cell.y + offsets[j + 1]
            val nx = (x - 512) / 420; val ny = (y - 512) / 420; val g = nx * nx + ny * ny - 1
            result[i++] = x; result[i++] = y; result[i++] = g; result[i++] = g * nx; result[i++] = g * ny; result[i++] = nx * ny
        }
        return result
    }
    private fun sampleAnchors(a: DoubleArray, p: DoubleArray, pixels: Pixels): Double {
        var sum = 0.0
        for (i in a.indices step 6) sum += pixels.at(a[i] + a[i + 2] * p[0] + a[i + 3] * p[2] + a[i + 4] * p[4] + a[i + 5] * p[6],
            a[i + 1] + a[i + 2] * p[1] + a[i + 3] * p[3] + a[i + 4] * p[5] + a[i + 5] * p[7])
        return sum / (a.size / 6)
    }
    private fun optimize(start: DoubleArray, step: Double, deadline: Long, objective: (DoubleArray) -> Double): Vertex {
        val n = start.size
        val simplex = Array(n + 1) { i -> val x = start.copyOf(); if (i > 0) x[i - 1] += step; Vertex(x, objective(x)) }
        repeat(1000) { iteration ->
            simplex.sortBy { it.value }
            if (iteration % 16 == 0 && System.nanoTime() > deadline) return simplex[0]
            val best = simplex[0]
            val spread = simplex.drop(1).maxOf { v -> v.x.indices.maxOf { abs(v.x[it] - best.x[it]) } }
            if (spread < .03 && simplex.last().value - best.value < .01) return best
            val center = DoubleArray(n) { j -> (0 until n).sumOf { simplex[it].x[j] } / n }
            val reflected = DoubleArray(n) { center[it] * 2 - simplex[n].x[it] }
            val fr = objective(reflected)
            if (fr < best.value) {
                val expanded = DoubleArray(n) { center[it] + 2 * (reflected[it] - center[it]) }; val fe = objective(expanded)
                simplex[n] = if (fe < fr) Vertex(expanded, fe) else Vertex(reflected, fr)
            } else if (fr < simplex[n - 1].value) simplex[n] = Vertex(reflected, fr)
            else {
                val outside = fr < simplex[n].value
                val contracted = DoubleArray(n) { center[it] + .5 * ((if (outside) reflected[it] else simplex[n].x[it]) - center[it]) }
                val fc = objective(contracted)
                if (fc < if (outside) fr else simplex[n].value) simplex[n] = Vertex(contracted, fc)
                else for (i in 1..n) {
                    val x = DoubleArray(n) { best.x[it] + .5 * (simplex[i].x[it] - best.x[it]) }; simplex[i] = Vertex(x, objective(x))
                }
            }
        }
        return simplex.minBy { it.value }
    }
    private fun ringSeed(image: Mat): DoubleArray {
        val binary = Mat(); val hierarchy = Mat(); val contours = mutableListOf<MatOfPoint>()
        var selected: RotatedRect? = null; var distance = Double.MAX_VALUE
        try {
            Imgproc.threshold(image, binary, 0.0, 255.0, Imgproc.THRESH_BINARY_INV or Imgproc.THRESH_OTSU)
            Imgproc.findContours(binary, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_NONE)
            for (contour in contours) {
                if (contour.total() < 100 || abs(Imgproc.contourArea(contour)) !in 550000.0..850000.0) continue
                val points = MatOfPoint2f(*contour.toArray())
                val ellipse = try { Imgproc.fitEllipse(points) } finally { points.release() }
                if (max(abs(ellipse.center.x - 512), abs(ellipse.center.y - 512)) > 45 || min(ellipse.size.width, ellipse.size.height) < 850 || max(ellipse.size.width, ellipse.size.height) > 1050) continue
                val d = abs((ellipse.size.width + ellipse.size.height) / 2 - 944)
                if (d < distance) { selected = ellipse; distance = d }
            }
        } finally { binary.release(); hierarchy.release(); contours.forEach(Mat::release) }
        val e = selected ?: return DoubleArray(8)
        val angle = e.angle * PI / 180; val c = cos(angle); val s = sin(angle)
        val a = e.size.width / 944; val b = e.size.height / 944; val f = (472.0 / 420).pow(2) - 1
        val xy = c * s * (a - b)
        return doubleArrayOf((e.center.x - 512) / f, (e.center.y - 512) / f,
            (c * c * a + s * s * b - 1) * 420 / f, xy * 420 / f,
            xy * 420 / f, (s * s * a + c * c * b - 1) * 420 / f, 0.0, 0.0)
    }
    private fun mesh(field: Field, cells: List<Cell>, pitch: Double, deadline: Long): DoubleArray? {
        val result = DoubleArray(NODES * NODES * 2) { Double.NaN }; val h = pitch / 2
        val darkOffsets = doubleArrayOf(0.0, -h, h, 0.0, 0.0, h, -h, 0.0)
        val whiteOffsets = doubleArrayOf(0.0, 0.0, -h, -h, h, -h, h, h, -h, h)
        for (row in 0 until NODES) {
            if (System.nanoTime() > deadline) return null
            for (col in 0 until NODES) {
                val x = 182 + col * STEP; val y = 182 + row * STEP
                val patch = cells.filter { abs(it.x - x) < pitch * 2.5 && abs(it.y - y) < pitch * 2.5 }
                if (patch.size < 4) continue
                fun mapped(offsets: DoubleArray): DoubleArray {
                    val output = DoubleArray(patch.size * offsets.size); var i = 0
                    for (cell in patch) for (j in offsets.indices step 2) {
                        val p = field.point(cell.x + offsets[j], cell.y + offsets[j + 1]); output[i++] = p.first; output[i++] = p.second
                    }
                    return output
                }
                val dark = mapped(darkOffsets); val white = mapped(whiteOffsets)
                fun shifted(a: DoubleArray, dx: Double, dy: Double): Double { var sum = 0.0; for (j in a.indices step 2) sum += field.pixels.at(a[j] + dx, a[j + 1] + dy); return sum / (a.size / 2) }
                fun score(dx: Double, dy: Double) = shifted(white, dx, dy) - shifted(dark, dx, dy) - .3 * (dx * dx + dy * dy)
                var bx = 0.0; var by = 0.0; var best = -Double.MAX_VALUE
                var dx = -pitch * .28
                while (dx <= pitch * .28 + .1) {
                    var dy = -pitch * .28
                    while (dy <= pitch * .28 + .1) { val value = score(dx, dy); if (value > best) { best = value; bx = dx; by = dy }; dy += .5 }; dx += .5
                }
                for (ox in listOf(-.25, 0.0, .25)) for (oy in listOf(-.25, 0.0, .25)) {
                    val nx = bx + ox; val ny = by + oy; val value = score(nx, ny)
                    if (value > best) { best = value; bx = nx; by = ny }
                }
                val index = (row * NODES + col) * 2; result[index] = bx; result[index + 1] = by
            }
        }
        val valid = (0 until NODES * NODES).filter { result[it * 2].isFinite() }
        if (valid.isEmpty()) return null
        for (i in 0 until NODES * NODES) if (!result[i * 2].isFinite()) {
            val nearest = valid.minBy { (it / NODES - i / NODES).toDouble().pow(2) + (it % NODES - i % NODES).toDouble().pow(2) }
            result[i * 2] = result[nearest * 2]; result[i * 2 + 1] = result[nearest * 2 + 1]
        }
        val smoothed = DoubleArray(result.size); val weights = doubleArrayOf(exp(-.5 / (.65 * .65)), 1.0, exp(-.5 / (.65 * .65)))
        val denominator = weights.sum().pow(2)
        fun reflect(i: Int) = when { i < 0 -> -i; i >= NODES -> 2 * NODES - 2 - i; else -> i }
        for (row in 0 until NODES) for (col in 0 until NODES) for (channel in 0..1) {
            var sum = 0.0
            for (dy in -1..1) for (dx in -1..1) sum += result[(reflect(row + dy) * NODES + reflect(col + dx)) * 2 + channel] * weights[dy + 1] * weights[dx + 1]
            smoothed[(row * NODES + col) * 2 + channel] = sum / denominator
        }
        return smoothed
    }
    private fun read(field: Field, grid: Int): DecodedPage? {
        for (rotation in 0..3) for (style in listOf(VisualStyle.MAZE, VisualStyle.WEAVE)) {
            val layout = OpticalFormat.layout(style, grid); val h = layout.pitch / 2
            val zero = mutableListOf<Pair<Double, Double>>(); val one = mutableListOf<Pair<Double, Double>>()
            if (style == VisualStyle.MAZE) for (angle in listOf(30.0, 40.0, 50.0, 60.0)) {
                val a = angle * PI / 180; val x = -h + cos(a) * h; val y = -h + sin(a) * h
                zero += x to y; zero += -x to -y; one += -x to y; one += x to -y
            } else for (t in listOf(.35, .5, .65)) {
                val x = t * h; val y = -h + t * h
                one += x to y; one += -x to -y; zero += -x to y; zero += x to -y
            }
            val bits = BooleanArray(layout.cells.size) { i ->
                val c = layout.cells[i]
                one.sumOf { field.sample(c.x + it.first, c.y + it.second, rotation) } < zero.sumOf { field.sample(c.x + it.first, c.y + it.second, rotation) }
            }
            for (correction in Correction.entries) OpticalFormat.decode(bits, style, grid, correction)?.let { page ->
                if (page.count == 1) try { OpticalFormat.assemble(listOf(page)) } catch (_: Exception) { return@let }
                return page
            }
        }
        return null
    }
}
