package dev.sigil.android.visual

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import dev.sigil.android.core.*
import kotlin.math.*

data class InkPalette(val name: String, val ink: String, val paper: String)
object SymbolRenderer {
    val palettes = listOf(
        InkPalette("Graphite", "#10282C", "#F4F6EC"),
        InkPalette("Cobalt", "#152A61", "#F4F4EE"),
        InkPalette("Mulberry", "#4A1E38", "#FCF2E6"),
        InkPalette("Evergreen", "#164330", "#F0F7EA")
    )
    private val markers = listOf(512f to 92f, 932f to 512f, 512f to 932f, 92f to 512f)

    fun bitmap(plan: SymbolPlan, page: Int, size: Int = plan.options.resolution): Bitmap {
        checkInput(size in 256..4096, ErrorKind.INVALID)
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap)
            canvas.scale(size / 1024f, size / 1024f)
            draw(canvas, plan, page)
        }
    }
    fun draw(canvas: Canvas, plan: SymbolPlan, page: Int) {
        val palette = palettes.getOrElse(plan.options.palette) { palettes[0] }
        val paper = Color.parseColor(palette.paper); val ink = Color.parseColor(palette.ink)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; strokeCap = Paint.Cap.ROUND }
        canvas.drawColor(paper)
        if (plan.options.decoration > 0) {
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.8f
            canvas.drawCircle(512f, 512f, 472f, paint)
            if (plan.options.decoration > 1) {
                for (i in 0 until 72) {
                    val a = i * PI / 36
                    val r = if (i % 6 == 0) 460 else 466
                    canvas.drawLine((512 + cos(a) * r).toFloat(), (512 + sin(a) * r).toFloat(),
                        (512 + cos(a) * 471).toFloat(), (512 + sin(a) * 471).toFloat(), paint)
                }
            }
        }
        paint.style = Paint.Style.FILL
        val bits = plan.bits(page)
        val layout = OpticalFormat.layout(plan.options.style, plan.grid)
        val radius = (layout.pitch * plan.options.weight.coerceIn(0.65f, 0.90f) * 0.46).toFloat()
        for (i in bits.indices) if (bits[i] || plan.options.style.ornamental) {
            val x = layout.cells[i].x.toFloat(); val y = layout.cells[i].y.toFloat()
            when (plan.options.style) {
                VisualStyle.ASTER -> {
                    val path = Path()
                    repeat(6) { k ->
                        val a = k * PI / 3
                        val px = x + cos(a).toFloat() * radius; val py = y + sin(a).toFloat() * radius
                        if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    path.close(); canvas.drawPath(path, paint)
                }
                VisualStyle.PRISM -> {
                    val path = Path().apply { moveTo(x, y - radius * 1.12f); lineTo(x + radius * 1.12f, y); lineTo(x, y + radius * 1.12f); lineTo(x - radius * 1.12f, y); close() }
                    canvas.drawPath(path, paint)
                }
                VisualStyle.FLOW -> {
                    canvas.save(); canvas.rotate((cos((x - 512) / 75.0) * 12).toFloat(), x, y)
                    canvas.drawRoundRect(RectF(x - radius * 1.1f, y - radius * 0.58f, x + radius * 1.1f, y + radius * 0.58f), radius, radius, paint)
                    canvas.restore()
                }
                VisualStyle.MAZE, VisualStyle.WEAVE -> {
                    val h = (layout.pitch / 2).toFloat()
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = (layout.pitch * .26 * plan.options.weight / .76).toFloat()
                    paint.strokeJoin = Paint.Join.ROUND
                    if (plan.options.style == VisualStyle.MAZE) {
                        if (bits[i]) {
                            canvas.drawArc(RectF(x, y - 2 * h, x + 2 * h, y), 90f, 90f, false, paint)
                            canvas.drawArc(RectF(x - 2 * h, y, x, y + 2 * h), 270f, 90f, false, paint)
                        } else {
                            canvas.drawArc(RectF(x - 2 * h, y - 2 * h, x, y), 0f, 90f, false, paint)
                            canvas.drawArc(RectF(x, y, x + 2 * h, y + 2 * h), 180f, 90f, false, paint)
                        }
                    } else {
                        val s = if (bits[i]) 1 else -1
                        val path = Path().apply {
                            moveTo(x, y - h); lineTo(x + s * h * .5f, y - h * .5f); lineTo(x + s * h, y)
                            moveTo(x, y + h); lineTo(x - s * h * .5f, y + h * .5f); lineTo(x - s * h, y)
                        }
                        canvas.drawPath(path, paint)
                    }
                    paint.style = Paint.Style.FILL
                }
            }
        }
        for ((x, y) in markers) {
            if (plan.options.style.ornamental) {
                paint.color = ink
                repeat(8) { leaf ->
                    canvas.save(); canvas.rotate(leaf * 45f, x, y)
                    canvas.drawOval(RectF(x - 5f, y - 58f, x + 5f, y - 44f), paint); canvas.restore()
                }
            }
            val ornate = plan.options.style.ornamental
            paint.color = paper; canvas.drawCircle(x, y, if (ornate) 41f else 36f, paint)
            paint.color = ink; canvas.drawCircle(x, y, if (ornate) 33f else 29f, paint)
            paint.color = paper; canvas.drawCircle(x, y, if (ornate) 22f else 19f, paint)
            paint.color = ink; canvas.drawCircle(x, y, if (ornate) 10f else 9f, paint)
        }
    }

    fun svg(plan: SymbolPlan, page: Int): String {
        val palette = palettes.getOrElse(plan.options.palette) { palettes[0] }
        val layout = OpticalFormat.layout(plan.options.style, plan.grid)
        val bits = plan.bits(page)
        val radius = layout.pitch * plan.options.weight.coerceIn(0.65f, 0.9f) * 0.46
        fun f(value: Double) = "%.3f".format(java.util.Locale.US, value)
        return buildString {
            append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"${plan.options.resolution}\" height=\"${plan.options.resolution}\" viewBox=\"0 0 1024 1024\"><title>SIGIL ${plan.options.style} ${page + 1}/${plan.count}</title>")
            append("<rect width=\"1024\" height=\"1024\" fill=\"${palette.paper}\"/>")
            if (plan.options.decoration > 0) append("<circle cx=\"512\" cy=\"512\" r=\"472\" fill=\"none\" stroke=\"${palette.ink}\" stroke-width=\"1.8\"/>")
            if (plan.options.decoration > 1) repeat(72) { i ->
                val a = i * PI / 36; val r = if (i % 6 == 0) 460 else 466
                append("<path d=\"M${f(512 + cos(a) * r)} ${f(512 + sin(a) * r)}L${f(512 + cos(a) * 471)} ${f(512 + sin(a) * 471)}\" fill=\"none\" stroke=\"${palette.ink}\" stroke-width=\"1.8\" stroke-linecap=\"round\"/>")
            }
            append("<g fill=\"${palette.ink}\">")
            for (i in bits.indices) if (bits[i] || plan.options.style.ornamental) {
                val x = layout.cells[i].x; val y = layout.cells[i].y
                when (plan.options.style) {
                    VisualStyle.ASTER -> {
                        append("<polygon points=\"")
                        repeat(6) { k -> append("${f(x + cos(k * PI / 3) * radius)},${f(y + sin(k * PI / 3) * radius)} ") }
                        append("\"/>")
                    }
                    VisualStyle.PRISM -> append("<path d=\"M${f(x)} ${f(y - radius * 1.12)}l${f(radius * 1.12)} ${f(radius * 1.12)}l${f(-radius * 1.12)} ${f(radius * 1.12)}l${f(-radius * 1.12)} ${f(-radius * 1.12)}Z\"/>")
                    VisualStyle.FLOW -> append("<rect x=\"${f(x - radius * 1.1)}\" y=\"${f(y - radius * 0.58)}\" width=\"${f(radius * 2.2)}\" height=\"${f(radius * 1.16)}\" rx=\"${f(radius * 0.58)}\" transform=\"rotate(${f(cos((x - 512) / 75) * 12)} ${f(x)} ${f(y)})\"/>")
                    VisualStyle.MAZE, VisualStyle.WEAVE -> {
                        val h = layout.pitch / 2
                        val stroke = f(layout.pitch * .26 * plan.options.weight / .76)
                        if (plan.options.style == VisualStyle.MAZE) {
                            fun arc(cx: Double, cy: Double, start: Double) {
                                val a = start * PI / 180; val b = (start + 90) * PI / 180
                                append("<path d=\"M${f(cx + cos(a) * h)} ${f(cy + sin(a) * h)}A${f(h)} ${f(h)} 0 0 1 ${f(cx + cos(b) * h)} ${f(cy + sin(b) * h)}\" fill=\"none\" stroke=\"${palette.ink}\" stroke-width=\"$stroke\" stroke-linecap=\"round\"/>")
                            }
                            if (bits[i]) { arc(x + h, y - h, 90.0); arc(x - h, y + h, 270.0) }
                            else { arc(x - h, y - h, 0.0); arc(x + h, y + h, 180.0) }
                        } else {
                            val s = if (bits[i]) 1 else -1
                            append("<path d=\"M${f(x)} ${f(y - h)}L${f(x + s * h * .5)} ${f(y - h * .5)}L${f(x + s * h)} ${f(y)}M${f(x)} ${f(y + h)}L${f(x - s * h * .5)} ${f(y + h * .5)}L${f(x - s * h)} ${f(y)}\" fill=\"none\" stroke=\"${palette.ink}\" stroke-width=\"$stroke\" stroke-linecap=\"round\" stroke-linejoin=\"round\"/>")
                        }
                    }
                }
            }
            append("</g>")
            for ((x, y) in markers) {
                if (plan.options.style.ornamental) repeat(8) { leaf ->
                    append("<ellipse cx=\"$x\" cy=\"${y - 51}\" rx=\"5\" ry=\"7\" fill=\"${palette.ink}\" transform=\"rotate(${leaf * 45} $x $y)\"/>")
                }
                for ((r, color) in if (plan.options.style.ornamental) listOf(41 to palette.paper, 33 to palette.ink, 22 to palette.paper, 10 to palette.ink) else listOf(36 to palette.paper, 29 to palette.ink, 19 to palette.paper, 9 to palette.ink))
                    append("<circle cx=\"$x\" cy=\"$y\" r=\"$r\" fill=\"$color\"/>")
            }
            append("</svg>")
        }
    }
}
