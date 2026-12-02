package dev.sigil.android.visual

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import dev.sigil.android.core.*
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import org.opencv.imgcodecs.Imgcodecs
import kotlin.math.*

data class ScanOutcome(val page: DecodedPage?, val corners: List<Pair<Float, Float>> = emptyList(), val candidates: Int = 0, val milliseconds: Long = 0)
data class Aiming(val found: Boolean = false, val corners: List<Pair<Float, Float>> = emptyList(), val sharpness: Double = 0.0, val contrast: Double = 0.0, val brightness: Double = 0.0, val coverage: Double = 0.0)

/** Detects concentric circular fiducials, rectifies perspective, and reads SIGIL optical v1. */
class OpticalScanner {
    private var previous: Mat? = null
    private var previousCorners: List<Point>? = null
    private var preferred: Triple<VisualStyle, Int, Correction>? = null
    private var deadline = Long.MAX_VALUE

    @Synchronized fun close() { previous?.release(); previous = null; previousCorners = null }

    fun scan(bitmap: Bitmap, temporal: Boolean = false): ScanOutcome {
        val rgba = Mat(); val gray = Mat()
        return try {
            Utils.bitmapToMat(bitmap, rgba); Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            scanGray(gray, temporal)
        } finally { rgba.release(); gray.release() }
    }
    fun scanEncoded(bytes: ByteArray): ScanOutcome {
        checkInput(bytes.size <= 32 * 1024 * 1024, ErrorKind.IMAGE)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        checkInput(bounds.outWidth > 0 && bounds.outHeight > 0 && bounds.outWidth.toLong() * bounds.outHeight <= 100_000_000, ErrorKind.IMAGE)
        val flags = when {
            bounds.outWidth.toLong() * bounds.outHeight > 25_000_000 -> Imgcodecs.IMREAD_REDUCED_GRAYSCALE_2
            else -> Imgcodecs.IMREAD_GRAYSCALE
        }
        val encoded = Mat(1, bytes.size, CvType.CV_8UC1).apply { put(0, 0, bytes) }
        val decoded = try { Imgcodecs.imdecode(encoded, flags) } finally { encoded.release() }
        try { checkInput(!decoded.empty(), ErrorKind.IMAGE); return scanGray(decoded) } finally { decoded.release() }
    }

    @Synchronized fun locateGray(source: Mat): Aiming {
        val gray = Mat(); val warped = Mat(); val laplacian = Mat(); val mean = MatOfDouble(); val std = MatOfDouble()
        val factor = min(1.0, 1200.0 / max(source.width(), source.height()))
        try {
            if (factor < 1) Imgproc.resize(source, gray, Size(), factor, factor, Imgproc.INTER_AREA) else source.copyTo(gray)
            for (adaptive in listOf(false, true)) {
                val candidates = detectMarkers(gray, adaptive)
                if (candidates.size < 4) continue
                val group = combinations(candidates).filter { plausible(order(it.map(Marker::point)), it, gray) }
                    .maxByOrNull { polygonArea(it.map(Marker::point)) } ?: continue
                val points = order(group.map(Marker::point))
                val from = MatOfPoint2f(*points.toTypedArray())
                val to = MatOfPoint2f(Point(256.0, 46.0), Point(466.0, 256.0), Point(256.0, 466.0), Point(46.0, 256.0))
                val transform = Imgproc.getPerspectiveTransform(from, to)
                try { Imgproc.warpPerspective(gray, warped, transform, Size(512.0, 512.0)) }
                finally { from.release(); to.release(); transform.release() }
                val roi = warped.submat(Rect(136, 136, 240, 240))
                try {
                    Core.meanStdDev(roi, mean, std)
                    val brightness = mean.toArray()[0]; val contrast = std.toArray()[0]
                    Imgproc.Laplacian(roi, laplacian, CvType.CV_64F, 3)
                    Core.meanStdDev(laplacian, mean, std)
                    return Aiming(true, points.map { (it.x / gray.width()).toFloat() to (it.y / gray.height()).toFloat() }, std.toArray()[0].pow(2), contrast, brightness, polygonArea(points) / gray.total())
                } finally { roi.release() }
            }
            return Aiming()
        } finally { gray.release(); warped.release(); laplacian.release(); mean.release(); std.release() }
    }

    @Synchronized fun scanGray(source: Mat, temporal: Boolean = false): ScanOutcome {
        val started = System.nanoTime()
        deadline = started + if (temporal) 1_000_000_000L else 10_000_000_000L
        val gray = Mat()
        val factor = min(1.0, 1600.0 / max(source.width(), source.height()))
        if (factor < 1) Imgproc.resize(source, gray, Size(), factor, factor, Imgproc.INTER_AREA) else source.copyTo(gray)
        var markers: List<Marker> = emptyList()
        var bestCorners = emptyList<Pair<Float, Float>>()
        var rectifications = 0
        try {
            for (adaptive in listOf(false, true)) {
                markers = detectMarkers(gray, adaptive)
                if (markers.size < 4) continue
                val groups = combinations(markers).sortedByDescending { polygonArea(it.map(Marker::point)) }.take(20)
                for (group in groups) {
                    if (System.nanoTime() > deadline) break
                    if (Thread.currentThread().isInterrupted) return ScanOutcome(null)
                    val ordered = order(group.map(Marker::point))
                    if (!plausible(ordered, group, gray)) continue
                    val corners = ordered.map { (it.x / gray.width()).toFloat() to (it.y / gray.height()).toFloat() }
                    bestCorners = corners
                    val from = MatOfPoint2f(*ordered.map { Point(it.x / factor, it.y / factor) }.toTypedArray())
                    val to = MatOfPoint2f(Point(512.0, 92.0), Point(932.0, 512.0), Point(512.0, 932.0), Point(92.0, 512.0))
                    val transform = Imgproc.getPerspectiveTransform(from, to)
                    val warped = Mat()
                    try {
                        Imgproc.warpPerspective(source, warped, transform, Size(1024.0, 1024.0), Imgproc.INTER_LINEAR, Core.BORDER_CONSTANT, Scalar(255.0))
                        var page = readWarped(warped, !temporal && rectifications++ < 2)
                        if (temporal) {
                            val old = previous
                            val oldCorners = previousCorners
                            if (page == null && old != null && oldCorners != null && oldCorners.indices.all {
                                hypot(oldCorners[it].x - ordered[it].x, oldCorners[it].y - ordered[it].y) < gray.width() * 0.045
                            }) {
                                Core.addWeighted(old, 0.5, warped, 0.5, 0.0, warped)
                                page = readWarped(warped)
                            }
                            previous?.release(); previous = warped.clone(); previousCorners = ordered
                        }
                        if (page != null) return ScanOutcome(page, corners, markers.size, (System.nanoTime() - started) / 1_000_000)
                    } finally { from.release(); to.release(); transform.release(); warped.release() }
                }
            }
            return ScanOutcome(null, bestCorners, markers.size, (System.nanoTime() - started) / 1_000_000)
        } finally { gray.release() }
    }

    private data class Marker(val point: Point, val radius: Double, val score: Double)
    private fun detectMarkers(gray: Mat, adaptive: Boolean): List<Marker> {
        val contour = contourMarkers(gray, adaptive).toMutableList()
        fun merge(other: List<Marker>) {
            for (marker in other) if (contour.none { hypot(it.point.x - marker.point.x, it.point.y - marker.point.y) < max(it.radius, marker.radius) }) contour += marker
        }
        // A shadow may merge a single genuine contour with the page background.
        // Recover it with local contrast before trying circular Hough candidates.
        if (contour.size < 4) merge(contourMarkers(gray, !adaptive))
        if (adaptive) merge(radialMarkers(gray))
        return contour.sortedByDescending { it.score + min(it.radius, gray.width() * .05) * .015 }.take(20)
    }
    private fun radialContrast(gray: Mat, center: Point, radius: Double, radiusY: Double = radius, angle: Double = 0.0): Double {
        val ca = cos(angle); val sa = sin(angle)
        fun ring(scale: Double): Double {
            var sum = 0.0
            repeat(16) { i ->
                val a = i * PI / 8
                val u = cos(a) * radius * scale; val v = sin(a) * radiusY * scale
                val x = (center.x + ca*u - sa*v).roundToInt()
                val y = (center.y + sa*u + ca*v).roundToInt()
                if (x !in 0 until gray.width() || y !in 0 until gray.height()) return 0.0
                sum += gray.get(y, x)[0]
            }
            return sum / 16
        }
        val dot = ring(.12); val white = ring(.49); val dark = ring(.83); val outside = ring(1.17)
        if (white - dot < 28 || white - dark < 22 || outside - dark < 18) return 0.0
        return (white + outside - dot - dark) / 2
    }
    private fun radialMarkers(gray: Mat): List<Marker> {
        val filtered = Mat(); val circles = Mat(); val result = mutableListOf<Marker>()
        try {
            Imgproc.GaussianBlur(gray, filtered, Size(3.0, 3.0), .7)
            Imgproc.HoughCircles(filtered, circles, Imgproc.HOUGH_GRADIENT, 1.2, max(12.0, gray.width() * .035), 100.0, 21.0, 5, max(8, (min(gray.width(), gray.height()) * .085).toInt()))
            for (i in 0 until min(circles.cols(), 128)) {
                val circle = circles.get(0, i); val center = Point(circle[0], circle[1])
                var best: Marker? = null
                for (scale in listOf(1.0, 29.0 / 19, 19.0 / 29)) {
                    val r = circle[2] * scale; if (r < 4) continue
                    val score = radialContrast(gray, center, r)
                    if (score > 35 && (best == null || score > best!!.score * 150)) best = Marker(center, r, score / 150)
                }
                best?.let { if (result.none { other -> hypot(other.point.x - it.point.x, other.point.y - it.point.y) < it.radius }) result += it }
            }
            return result
        } finally { filtered.release(); circles.release() }
    }
    private fun contourMarkers(gray: Mat, adaptive: Boolean): List<Marker> {
        val binary = Mat(); val hierarchy = Mat(); val contours = mutableListOf<MatOfPoint>()
        try {
            if (adaptive) Imgproc.adaptiveThreshold(gray, binary, 255.0, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, Imgproc.THRESH_BINARY_INV, 51, 7.0)
            else Imgproc.threshold(gray, binary, 0.0, 255.0, Imgproc.THRESH_BINARY_INV or Imgproc.THRESH_OTSU)
            Imgproc.findContours(binary, contours, hierarchy, Imgproc.RETR_TREE, Imgproc.CHAIN_APPROX_SIMPLE)
            val found = mutableListOf<Marker>()
            for (i in contours.indices) {
                val h = hierarchy.get(0, i) ?: continue
                val child = h[2].toInt(); if (child !in contours.indices) continue
                val grandchild = hierarchy.get(0, child)?.get(2)?.toInt() ?: continue
                if (grandchild !in contours.indices) continue
                val area = abs(Imgproc.contourArea(contours[i])); if (area < 35 || area > gray.total() * 0.06) continue
                val rect = Imgproc.boundingRect(contours[i])
                if (rect.width.toDouble() / rect.height !in 0.38..2.6) continue
                val holeArea = abs(Imgproc.contourArea(contours[child])); val dotArea = abs(Imgproc.contourArea(contours[grandchild]))
                if (holeArea / area !in 0.20..0.78 || dotArea / area !in 0.025..0.25) continue
                val moments = Imgproc.moments(contours[i]); if (abs(moments.m00) < 0.01) continue
                val center = Point(moments.m10 / moments.m00, moments.m01 / moments.m00)
                val inner = Imgproc.moments(contours[grandchild]); if (abs(inner.m00) < 0.01) continue
                val distance = hypot(center.x - inner.m10 / inner.m00, center.y - inner.m01 / inner.m00)
                val radius = sqrt(area / PI)
                if (distance > radius * 0.35) continue
                val perimeterContour = MatOfPoint2f(*contours[i].toArray())
                val perimeter = try { Imgproc.arcLength(perimeterContour, true) } finally { perimeterContour.release() }
                val roundness = 4 * PI * area / (perimeter * perimeter)
                if (roundness < 0.40) continue
                val marker = Marker(center, radius, roundness - distance / radius)
                if (radialContrast(gray, center, radius) < 30) {
                    if (contours[i].total() < 5) continue
                    val samples = MatOfPoint2f(*contours[i].toArray())
                    val ellipse = try { Imgproc.fitEllipse(samples) } finally { samples.release() }
                    if (radialContrast(gray, center, ellipse.size.width/2, ellipse.size.height/2, ellipse.angle*PI/180) < 30) continue
                }
                if (found.none { hypot(it.point.x - center.x, it.point.y - center.y) < radius }) found += marker
            }
            return found.sortedByDescending { it.score + min(it.radius, gray.width() * .05) * .015 }.take(20)
        } finally { contours.forEach(Mat::release); binary.release(); hierarchy.release() }
    }
    private fun combinations(markers: List<Marker>): List<List<Marker>> = buildList {
        for (a in 0 until markers.size - 3) for (b in a + 1 until markers.size - 2)
            for (c in b + 1 until markers.size - 1) for (d in c + 1 until markers.size) add(listOf(markers[a], markers[b], markers[c], markers[d]))
    }
    private fun order(points: List<Point>): List<Point> {
        val cx = points.map { it.x }.average(); val cy = points.map { it.y }.average()
        val ordered = points.sortedBy { atan2(it.y - cy, it.x - cx) }
        val first = ordered.indices.minBy { ordered[it].y }
        return List(4) { ordered[(first + it) % 4] }
    }
    private fun polygonArea(points: List<Point>): Double {
        val p = order(points)
        return abs(p.indices.sumOf { p[it].x * p[(it + 1) % 4].y - p[it].y * p[(it + 1) % 4].x }) / 2
    }
    private fun plausible(points: List<Point>, markers: List<Marker>, gray: Mat): Boolean {
        if (polygonArea(points) < gray.total() * 0.012) return false
        if (markers.maxOf { it.radius } / markers.minOf { it.radius } > 3.5) return false
        val sides = points.indices.map { hypot(points[it].x - points[(it + 1) % 4].x, points[it].y - points[(it + 1) % 4].y) }
        if (sides.min() < markers.maxOf { it.radius } * 5 || sides.max() / sides.min() > 3.5) return false
        val cross = points.indices.map { i ->
            val a = points[i]; val b = points[(i + 1) % 4]; val c = points[(i + 2) % 4]
            (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
        }
        return cross.all { it > 0 } || cross.all { it < 0 }
    }

    private fun readWarped(gray: Mat, elastic: Boolean = false): DecodedPage? {
        val normalized = Mat(); val threshold = Mat(); val rotated = Mat(); val rotatedGray = Mat()
        val clahe = Imgproc.createCLAHE(2.0, Size(8.0, 8.0))
        try {
            Imgproc.GaussianBlur(gray, normalized, Size(3.0, 3.0), 0.55)
            clahe.apply(normalized, normalized)
            Imgproc.adaptiveThreshold(normalized, threshold, 255.0, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, Imgproc.THRESH_BINARY, 45, 6.0)
            for (rotation in 0..3) {
                if (rotation == 0) threshold.copyTo(rotated) else Core.rotate(threshold, rotated, when (rotation) { 1 -> Core.ROTATE_90_CLOCKWISE; 2 -> Core.ROTATE_180; else -> Core.ROTATE_90_COUNTERCLOCKWISE })
                val pixels = ByteArray(1024 * 1024); rotated.get(0, 0, pixels)
                if (rotation == 0) normalized.copyTo(rotatedGray) else Core.rotate(normalized, rotatedGray, when (rotation) { 1 -> Core.ROTATE_90_CLOCKWISE; 2 -> Core.ROTATE_180; else -> Core.ROTATE_90_COUNTERCLOCKWISE })
                val grayPixels = ByteArray(1024 * 1024); rotatedGray.get(0, 0, grayPixels)
                val candidates = buildList {
                    preferred?.let(::add)
                    for (grid in OpticalFormat.GRIDS) for (style in VisualStyle.entries) for (ecc in Correction.entries)
                        if (Triple(style, grid, ecc) != preferred) add(Triple(style, grid, ecc))
                }
                var lastGeometry: Pair<VisualStyle, Int>? = null
                var bits = BooleanArray(0)
                for ((style, grid, correction) in candidates) {
                    if (Thread.currentThread().isInterrupted || System.nanoTime() > deadline) return null
                    if (OpticalFormat.capacity(style, grid, correction) <= 0) continue
                    val geometry = style to grid
                    if (geometry != lastGeometry) {
                        val layout = OpticalFormat.layout(style, grid)
                        val radius = (layout.pitch * 0.085).roundToInt().coerceIn(0, 2)
                        val samplePixels = if (style.ornamental) grayPixels else pixels
                        val zeroOffsets = mutableListOf<Pair<Double, Double>>()
                        val oneOffsets = mutableListOf<Pair<Double, Double>>()
                        if (style.ornamental) {
                            val h = layout.pitch / 2
                            if (style == VisualStyle.MAZE) {
                                for (a in listOf(30.0, 40.0, 50.0, 60.0)) {
                                    val rad = a * PI / 180
                                    val x = -h + cos(rad) * h; val y = -h + sin(rad) * h
                                    zeroOffsets += x to y; zeroOffsets += -x to -y
                                    oneOffsets += -x to y; oneOffsets += x to -y
                                }
                            } else for (t in listOf(.35, .5, .65)) {
                                val x = t * h; val y = -h + t * h
                                oneOffsets += x to y; oneOffsets += -x to -y
                                zeroOffsets += -x to y; zeroOffsets += x to -y
                            }
                        }
                        fun pixel(x: Double, y: Double): Double {
                            val left = x.toInt(); val top = y.toInt(); val dx = x - left; val dy = y - top
                            return (samplePixels[top * 1024 + left].toInt() and 255) * (1 - dx) * (1 - dy) +
                                (samplePixels[top * 1024 + left + 1].toInt() and 255) * dx * (1 - dy) +
                                (samplePixels[(top + 1) * 1024 + left].toInt() and 255) * (1 - dx) * dy +
                                (samplePixels[(top + 1) * 1024 + left + 1].toInt() and 255) * dx * dy
                        }
                        bits = BooleanArray(layout.cells.size) { i ->
                            if (style.ornamental) {
                                val cell = layout.cells[i]
                                val zero = zeroOffsets.sumOf { (x, y) -> pixel(cell.x + x, cell.y + y) }
                                val one = oneOffsets.sumOf { (x, y) -> pixel(cell.x + x, cell.y + y) }
                                return@BooleanArray one < zero
                            }
                            val x = layout.cells[i].x.roundToInt(); val y = layout.cells[i].y.roundToInt()
                            var sum = 0; var count = 0
                            for (dy in -radius..radius) for (dx in -radius..radius) {
                                sum += pixels[(y + dy) * 1024 + x + dx].toInt() and 255; count++
                            }
                            sum < count * 128
                        }
                        lastGeometry = geometry
                    }
                    val page = OpticalFormat.decode(bits, style, grid, correction)
                    if (page != null) { preferred = Triple(style, grid, correction); return page }
                }
            }
            if (elastic && System.nanoTime() < deadline) {
                val page = DotGridDecoder.decode(gray, deadline) ?: ElasticDecoder.decode(gray, deadline)
                if (page != null) { preferred = Triple(page.style, page.grid, page.correction); return page }
            }
            return null
        } finally { normalized.release(); threshold.release(); rotated.release(); rotatedGray.release(); clahe.collectGarbage(); clahe.clear() }
    }
}
