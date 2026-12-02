package dev.sigil.android.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import dev.sigil.android.core.*
import dev.sigil.android.visual.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.max

enum class ExportKind { PNG, SVG, PDF, CONTAINER }
data class ExportSpec(val filename: String, val mime: String)
object Transfer {
    fun spec(plan: SymbolPlan, kind: ExportKind): ExportSpec {
        val stem = "SIGIL-${plan.options.style}-${plan.id.copyOf(4).hex()}"
        return when {
            kind == ExportKind.CONTAINER -> ExportSpec("$stem.sigil", "application/octet-stream")
            kind == ExportKind.PDF -> ExportSpec("$stem.pdf", "application/pdf")
            plan.count > 1 -> ExportSpec("$stem-${plan.count}.zip", "application/zip")
            kind == ExportKind.SVG -> ExportSpec("$stem.svg", "image/svg+xml")
            else -> ExportSpec("$stem.png", "image/png")
        }
    }
    suspend fun write(output: OutputStream, plan: SymbolPlan, kind: ExportKind, progress: (Int, Int) -> Unit) {
        if (kind == ExportKind.CONTAINER) { currentCoroutineContext().ensureActive(); output.write(plan.envelope); return }
        if (kind == ExportKind.PDF) {
            checkInput(plan.count <= 128, ErrorKind.LIMIT)
            val document = PdfDocument()
            try {
                repeat(plan.count) { i ->
                    currentCoroutineContext().ensureActive()
                    val side = plan.options.resolution
                    val page = document.startPage(PdfDocument.PageInfo.Builder(side, side, i + 1).create())
                    page.canvas.scale(side / 1024f, side / 1024f)
                    SymbolRenderer.draw(page.canvas, plan, i)
                    document.finishPage(page); progress(i + 1, plan.count)
                }
                currentCoroutineContext().ensureActive(); document.writeTo(output)
            } finally { document.close() }
        } else if (plan.count == 1) writePage(output, plan, 0, kind)
        else {
            val zip = ZipOutputStream(output)
            // Do not close the caller's stream; finish the ZIP central directory explicitly.
            repeat(plan.count) { i ->
                currentCoroutineContext().ensureActive()
                zip.putNextEntry(ZipEntry("SIGIL-${(i + 1).toString().padStart(5, '0')}.${if (kind == ExportKind.SVG) "svg" else "png"}"))
                writePage(zip, plan, i, kind); zip.closeEntry(); progress(i + 1, plan.count)
            }
            zip.finish(); zip.flush()
        }
    }
    private fun writePage(output: OutputStream, plan: SymbolPlan, index: Int, kind: ExportKind) {
        if (kind == ExportKind.SVG) output.write(SymbolRenderer.svg(plan, index).toByteArray())
        else {
            val bitmap = SymbolRenderer.bitmap(plan, index)
            try { checkInput(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output), ErrorKind.STORAGE) }
            finally { bitmap.recycle() }
        }
    }
    fun displayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) return safeName(it.getString(0) ?: "file")
        }
        return safeName(uri.lastPathSegment ?: "file")
    }
    fun readLimited(input: InputStream, maximum: Int): ByteArray {
        val output = ByteArrayOutputStream(); val buffer = ByteArray(16384)
        while (true) {
            val count = input.read(buffer); if (count < 0) break
            checkInput(output.size().toLong() + count <= maximum, ErrorKind.LIMIT)
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }
    suspend fun importUri(context: Context, uri: Uri, onEnvelope: suspend (ByteArray) -> Unit, onPage: suspend (DecodedPage) -> Unit): Int {
        val name = displayName(context, uri).lowercase()
        val resolver = context.contentResolver
        val prefix = resolver.openInputStream(uri)?.use { val buffer = ByteArray(8); val count = it.read(buffer); buffer.take(max(0, count)).toByteArray() } ?: fail(ErrorKind.STORAGE)
        currentCoroutineContext().ensureActive()
        if (prefix.size >= 4 && prefix.copyOf(4).contentEquals(byteArrayOf(0x53, 0x47, 0x4c, 0x45))) {
            val bytes = resolver.openInputStream(uri)!!.use { readLimited(it, Limits.ENVELOPE) }; onEnvelope(bytes); return 1
        }
        val scanner = OpticalScanner()
        var detected = 0
        try {
            if (name.endsWith(".pdf") || prefix.take(4).toByteArray().contentEquals("%PDF".toByteArray())) {
                resolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                    PdfRenderer(descriptor).use { pdf ->
                        checkInput(pdf.pageCount in 1..128, ErrorKind.LIMIT)
                        repeat(pdf.pageCount) { i ->
                            currentCoroutineContext().ensureActive()
                            pdf.openPage(i).use { page ->
                                val scale = 2048.0 / max(page.width, page.height)
                                val bitmap = Bitmap.createBitmap(max(1, (page.width * scale).toInt()), max(1, (page.height * scale).toInt()), Bitmap.Config.ARGB_8888)
                                try {
                                    bitmap.eraseColor(Color.WHITE); page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    scanner.scan(bitmap).page?.let { onPage(it); detected++ }
                                } finally { bitmap.recycle() }
                            }
                        }
                    }
                } ?: fail(ErrorKind.IMAGE)
            } else if (prefix.size >= 2 && prefix[0] == 0x50.toByte() && prefix[1] == 0x4b.toByte()) {
                resolver.openInputStream(uri)!!.use { stream ->
                    ZipInputStream(stream).use { zip ->
                        var count = 0; var total = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val entry = zip.nextEntry ?: break
                            checkInput(++count <= Limits.PAGES + 32, ErrorKind.LIMIT)
                            checkInput(!entry.name.startsWith("/") && entry.name.split('/', '\\').none { it == ".." })
                            if (!entry.isDirectory) {
                                val bytes = readLimited(zip, 32 * 1024 * 1024)
                                total += bytes.size; checkInput(total <= 512L * 1024 * 1024, ErrorKind.LIMIT)
                                if (entry.name.endsWith(".sigil", true)) { onEnvelope(bytes); detected++ }
                                else if (entry.name.substringAfterLast('.').lowercase() in listOf("png", "jpg", "jpeg", "webp")) {
                                    scanner.scanEncoded(bytes).page?.let { onPage(it); detected++ }
                                }
                            }
                            zip.closeEntry()
                        }
                    }
                }
            } else {
                val bytes = resolver.openInputStream(uri)!!.use { readLimited(it, 32 * 1024 * 1024) }
                scanner.scanEncoded(bytes).page?.let { onPage(it); detected++ }
            }
        } finally { scanner.close() }
        if (detected == 0) fail(ErrorKind.IMAGE)
        return detected
    }
    fun image(bytes: ByteArray): Bitmap {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        checkInput(options.outWidth > 0 && options.outHeight > 0 && options.outWidth.toLong() * options.outHeight <= 100_000_000, ErrorKind.IMAGE)
        options.inJustDecodeBounds = false; options.inSampleSize = 1; options.inPreferredConfig = Bitmap.Config.ARGB_8888
        while (max(options.outWidth, options.outHeight) / options.inSampleSize > 2048) options.inSampleSize *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: fail(ErrorKind.IMAGE)
    }
}
