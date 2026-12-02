package dev.sigil.android.data

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.*
import android.print.pdf.PrintedPdfDocument
import dev.sigil.android.core.SymbolPlan
import dev.sigil.android.visual.SymbolRenderer
import java.io.FileOutputStream
import java.util.concurrent.Executors
import kotlin.math.min

object SigilPrinter {
    fun print(context: Context, plan: SymbolPlan, english: Boolean) {
        val manager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        val name = "SIGIL ${plan.options.style} ${plan.id.take(4).joinToString("") { "%02x".format(it.toInt() and 255) }}"
        val adapter = object : PrintDocumentAdapter() {
            private val executor = Executors.newSingleThreadExecutor()
            private var attributes: PrintAttributes? = null
            override fun onLayout(oldAttributes: PrintAttributes?, newAttributes: PrintAttributes, cancellationSignal: CancellationSignal, callback: LayoutResultCallback, extras: Bundle?) {
                attributes = newAttributes
                if (cancellationSignal.isCanceled) callback.onLayoutCancelled()
                else callback.onLayoutFinished(PrintDocumentInfo.Builder("$name.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(plan.count).build(), oldAttributes != newAttributes)
            }
            override fun onWrite(pages: Array<out PageRange>, destination: ParcelFileDescriptor, cancellationSignal: CancellationSignal, callback: WriteResultCallback) {
                executor.execute {
                    val selected = (0 until plan.count).filter { index -> pages.any { index in it.start..it.end } }
                    if (selected.size > 128) { callback.onWriteFailed(if (english) "Select up to 128 pages per print job." else "Выберите не более 128 страниц для одной печати."); return@execute }
                    val pdf = PrintedPdfDocument(context, attributes ?: PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
                    try {
                        for (index in selected) {
                            if (cancellationSignal.isCanceled) { callback.onWriteCancelled(); return@execute }
                            val page = pdf.startPage(index)
                            val rect = pdf.pageContentRect
                            val side = min(rect.width(), rect.height()).toFloat()
                            page.canvas.save()
                            page.canvas.translate(rect.left + (rect.width() - side) / 2, rect.top + (rect.height() - side) / 2)
                            page.canvas.clipRect(0f, 0f, side, side); page.canvas.scale(side / 1024, side / 1024)
                            SymbolRenderer.draw(page.canvas, plan, index)
                            page.canvas.restore(); pdf.finishPage(page)
                        }
                        FileOutputStream(destination.fileDescriptor).use(pdf::writeTo)
                        if (cancellationSignal.isCanceled) callback.onWriteCancelled() else callback.onWriteFinished(pages)
                    } catch (_: Exception) { callback.onWriteFailed(if (english) "Unable to prepare the print document." else "Не удалось подготовить документ для печати.") }
                    finally { pdf.close() }
                }
            }
            override fun onFinish() { executor.shutdown() }
        }
        manager.print(name, adapter, PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).setColorMode(PrintAttributes.COLOR_MODE_COLOR).build())
    }
}
