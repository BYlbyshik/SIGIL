package dev.sigil.android.visual

import dev.sigil.android.core.*
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.*

/** Reconstructs lattice indices from local spacings when a printed sheet bends between fiducials. */
internal object DotGridDecoder {
    private data class Dot(val x: Double, val y: Double, val area: Int)
    private data class UV(val u: Double, val v: Double)
    private data class Link(val i: Int, val j: Int, val u: Double, val v: Double, val length: Double,
                            var du: Int = 0, var dv: Int = 0, var cost: Double = 0.0)
    private val styles = listOf(VisualStyle.ASTER, VisualStyle.PRISM, VisualStyle.FLOW)
    private val prefixes = ConcurrentHashMap<Pair<VisualStyle, Int>, BooleanArray>()

    fun decode(gray: Mat, deadline: Long): DecodedPage? {
        val dots = components(gray)
        if (dots.size !in 90..6200) return null
        val choices = styles.flatMap { style -> OpticalFormat.GRIDS.map { grid -> style to grid } }
            .sortedBy { (style, grid) -> abs(OpticalFormat.layout(style, grid).cells.size * .5 - dots.size) }
        for ((style, grid) in choices) {
            if (expired(deadline)) return null
            val layout = OpticalFormat.layout(style, grid)
            val pitch = layout.pitch
            val marks = dots.filter { it.area in (pitch*pitch*.065).toInt()..(pitch*pitch*.70).toInt() }
            if (marks.size !in (layout.cells.size*.31).toInt()..(layout.cells.size*.69).toInt()) continue
            for (turn in 0..1) {
                if (expired(deadline)) return null
                val oriented = if (turn == 0) marks else marks.map { Dot(1024-it.y, it.x, it.area) }
                val indexed = index(oriented, style, pitch, deadline) ?: continue
                recover(indexed, style, grid, layout, deadline)?.let { return it }
            }
        }
        return null
    }

    private fun expired(deadline: Long) = System.nanoTime() >= deadline || Thread.currentThread().isInterrupted

    private fun components(gray: Mat): List<Dot> {
        val binary = Mat(); val labels = Mat(); val stats = Mat(); val centers = Mat()
        try {
            // A generous local margin keeps ink fringes on adjacent printed dashes separate.
            Imgproc.adaptiveThreshold(gray, binary, 255.0, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, Imgproc.THRESH_BINARY_INV, 35, 30.0)
            val n = Imgproc.connectedComponentsWithStats(binary, labels, stats, centers)
            if (n > 24000) return emptyList()
            val xy = DoubleArray(n*2); centers.get(0, 0, xy)
            val boxes = IntArray(n*5); stats.get(0, 0, boxes)
            return buildList {
                for (i in 1 until n) {
                    val x = xy[i*2]; val y = xy[i*2+1]; val area = boxes[i*5+4]
                    if (area in 3..360 && hypot(x-512, y-512) < 395) add(Dot(x, y, area))
                }
            }
        } finally { binary.release(); labels.release(); stats.release(); centers.release() }
    }

    private fun lattice(style: VisualStyle, x: Double, y: Double, pitch: Double): UV {
        val a = (x - 512) / pitch; val b = (y - 512) / pitch
        return when (style) {
            VisualStyle.ASTER -> UV(a - .25 - .5*b/.93, b/.93)
            VisualStyle.PRISM -> UV((a+b)*.7071067811865476, (b-a)*.7071067811865476)
            else -> UV(a, b - sin((x-512)/75)*.36)
        }
    }

    /** A weighted disjoint-set forest stores two integer coordinate differences per edge. */
    private class Forest(size: Int) {
        val parent = IntArray(size) { it }; val weight = IntArray(size) { 1 }
        val u = IntArray(size); val v = IntArray(size)
        fun root(i: Int): Int {
            val p = parent[i]
            if (i == p) return i
            parent[i] = root(p); u[i] += u[p]; v[i] += v[p]
            return parent[i]
        }
        fun join(edge: Link) {
            val a = root(edge.i); val b = root(edge.j)
            if (a == b) return
            val du = edge.du + u[edge.i] - u[edge.j]
            val dv = edge.dv + v[edge.i] - v[edge.j]
            if (weight[a] >= weight[b]) {
                parent[b] = a; u[b] = du; v[b] = dv; weight[a] += weight[b]
            } else {
                parent[a] = b; u[a] = -du; v[a] = -dv; weight[b] += weight[a]
            }
        }
    }

    private fun index(dots: List<Dot>, style: VisualStyle, pitch: Double, deadline: Long): BooleanArray? {
        val marks = dots.sortedBy { it.x }
        val sites = marks.map { lattice(style, it.x, it.y, pitch) }
        val edges = ArrayList<Link>()
        val neighborhoods = Array(8*8) { ArrayList<Link>() }
        for ((i, dot) in marks.withIndex()) {
            if (i % 64 == 0 && expired(deadline)) return null
            for (j in i+1 until marks.size) {
                val dx = marks[j].x-dot.x
                if (dx > pitch*2.85) break
                val length = hypot(dx, marks[j].y-dot.y)/pitch
                if (length !in .48..2.85) continue
                val link = Link(i, j, sites[j].u-sites[i].u, sites[j].v-sites[i].v, length)
                // A noisy or highly clustered input cannot represent a uniformly spaced symbol.
                if (edges.size >= marks.size*32) return null
                edges.add(link)
                val col = ((dot.x-192)/80).toInt().coerceIn(0,7)
                val row = ((dot.y-192)/80).toInt().coerceIn(0,7)
                for (r in max(0,row-1)..min(7,row+1)) for (c in max(0,col-1)..min(7,col+1)) {
                    if (abs(dot.x-(232+c*80))<102 && abs(dot.y-(232+r*80))<102) neighborhoods[r*8+c].add(link)
                }
            }
        }
        val transforms = neighborhoods.map { neighbors ->
            if (expired(deadline)) return null
            fit(neighbors, true) to fit(neighbors, false)
        }
        val accepted = edges.filter { edge ->
            val dot = marks[edge.i]
            val col = ((dot.x-192)/80).toInt().coerceIn(0,7)
            val row = ((dot.y-192)/80).toInt().coerceIn(0,7)
            val (first, second) = transforms[row*8+col]
            val u = edge.u*first.u + edge.v*first.v
            val v = edge.u*second.u + edge.v*second.v
            edge.du = u.roundToInt(); edge.dv = v.roundToInt()
            val error = hypot(u-edge.du, v-edge.dv)
            edge.cost = error + .04*edge.length
            error < .28 && (edge.du != 0 || edge.dv != 0)
        }.sortedBy { it.cost }
        val forest = Forest(marks.size)
        for (edge in accepted) forest.join(edge)
        val largest = forest.weight.indices.maxBy { forest.weight[it] }
        if (forest.weight[largest] < marks.size*.72) return null
        val included = marks.indices.filter { forest.root(it) == largest }
        val um = included.map { sites[it].u-forest.u[it] }.sorted()[included.size/2].roundToInt()
        val vm = included.map { sites[it].v-forest.v[it] }.sorted()[included.size/2].roundToInt()
        val ink = BooleanArray(256*256)
        for (i in included) {
            val a = 128 + um + forest.u[i]; val b = 128 + vm + forest.v[i]
            if (a in 0..255 && b in 0..255) ink[b*256+a] = true
        }
        return ink
    }

    /** Estimate a local coordinate gradient by finding the slope that maps nearby spacings to integers. */
    private fun fit(edges: List<Link>, first: Boolean): UV {
        val baseA = if (first) 1.0 else 0.0; val baseB = 1-baseA
        if (edges.size < 12) return UV(baseA, baseB)
        val short = edges.filter { it.length < 2.35 }
        if (short.size < 8) return UV(baseA, baseB)
        val stride = max(1, short.size / 64)
        var best = Double.POSITIVE_INFINITY; var a = baseA; var b = baseB
        for (i in -3..3) for (j in -3..3) {
            val da = i*.16; val db = j*.16; val x = baseA+da; val y = baseB+db
            var cost = 0.0; var n = 0
            for (k in short.indices step stride) {
                val e = short[k]; val v = x*e.u + y*e.v; val err = v-round(v)
                cost += err*err; n++
            }
            cost = cost/n + .02*(da*da+db*db)
            if (cost < best) { best = cost; a = x; b = y }
        }
        repeat(3) {
            var xx = 0.0; var xy = 0.0; var yy = 0.0; var xz = 0.0; var yz = 0.0
            for (edge in edges) {
                val x = edge.u; val y = edge.v; val v = a*x+b*y; val z = round(v)
                if (abs(v-z) >= .27) continue
                xx += x*x; xy += x*y; yy += y*y; xz += x*z; yz += y*z
            }
            val det = xx*yy - xy*xy
            if (det > .1) { a = (xz*yy-yz*xy)/det; b = (yz*xx-xz*xy)/det }
        }
        return UV(a,b)
    }

    /** Use the public format prefix to rank candidate integer origins. Only the protocol decoder may accept a result. */
    private fun recover(ink: BooleanArray, style: VisualStyle, grid: Int, layout: Layout, deadline: Long): DecodedPage? {
        val prefix = prefixes.getOrPut(style to grid) {
            OpticalFormat.encode(DecodedPage(ByteArray(16), 0, 1, 1, byteArrayOf(0), style, grid, Correction.STANDARD)).copyOf(48)
        }
        val indices = layout.cells.map { lattice(style, it.x, it.y, layout.pitch) }
            .map { it.u.roundToInt() + 256*it.v.roundToInt() }.toIntArray()
        val candidates = ArrayList<Triple<Int, Int, Int>>()
        for (sign in intArrayOf(1,-1)) for (dy in -14..14) for (dx in -14..14) {
            val base = 128 + dx + 256*(128 + dy)
            var errors = 0
            for (i in prefix.indices) if (ink[base+sign*indices[i]] != prefix[i] && ++errors > 10) break
            if (errors <= 10) candidates.add(Triple(errors, sign, base))
        }
        for ((_, sign, base) in candidates.sortedBy { it.first }.take(12)) {
            if (expired(deadline)) return null
            val bits = BooleanArray(indices.size) { ink[base + sign*indices[it]] }
            for (correction in Correction.entries) OpticalFormat.decode(bits, style, grid, correction)?.let { return it }
        }
        return null
    }
}
