package dev.sigil.android

import android.graphics.*
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.sigil.android.core.*
import dev.sigil.android.data.*
import dev.sigil.android.visual.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.core.Point
import org.opencv.imgproc.Imgproc
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class OpticalDeviceTest {
    @Test fun realCurvedMonitorPhotographs() {
        val captures = listOf("maze-monitor.png" to "0eb5ee448be09bbecf25e8ea803f1f11", "weave-monitor.png" to "022b2d9851e8d4b5d9ee1c8d00c9efa0")
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val available = assets.list("real-captures").orEmpty().toSet()
        org.junit.Assume.assumeTrue("Local monitor photographs are optional", available.isNotEmpty())
        val report = StringBuilder("image,style,grid,milliseconds,repaired,id\n")
        for ((name, expected) in captures) {
            val bytes = assets.open("real-captures/$name").use { it.readBytes() }
            val scanner = OpticalScanner()
            try {
                val result = scanner.scanEncoded(bytes)
                assertNotNull("Real photograph $name; ${result.milliseconds}ms; ${result.candidates} anchors", result.page)
                val page = result.page!!
                assertEquals(expected, page.id.hex())
                Envelope.inspect(OpticalFormat.assemble(listOf(page)))
                report.append("$name,${page.style},${page.grid},${result.milliseconds},${page.repaired},${page.id.hex()}\n")
            } finally { scanner.close() }
        }
        File(directory, "real-captures.csv").writeText(report.toString())
    }
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory get() = File(context.getExternalFilesDir(null), "verification").apply { mkdirs() }
    private fun publicData(message: String = "Проверка SIGIL / image round trip") = Envelope.create("@sigil-test", message, SecretContent(), charArrayOf(), created = 1_800_000_000_000)

    @Test fun allStylesEncryptedImageToPlaintext() {
        assertTrue((context.applicationContext as SigilApplication).visionReady)
        val secret = SecretContent("Секретное сообщение · проверено на Pixel 11", metadata = mapOf("note" to "round-trip"))
        val bytes = Envelope.createText("@SIGIL", "Публичная часть — без пароля", secret.text, "round-trip", "sigil-demo-2026".toCharArray(), Protection.MOBILE, signingSeed = ByteArray(32) { it.toByte() })
        for (style in VisualStyle.entries) {
            val plan = SymbolPlan(bytes, VisualOptions(style = style, resolution = 1536))
            assertEquals(1, plan.count)
            val scanner = OpticalScanner()
            val pages = (0 until plan.count).map { index ->
                val bitmap = SymbolRenderer.bitmap(plan, index)
                try {
                    File(directory, "demo-${style.name.lowercase()}-${index + 1}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    val result = scanner.scan(bitmap)
                    assertNotNull("$style page $index; anchors=${result.candidates}; ${result.milliseconds}ms", result.page)
                    result.page!!
                } finally { bitmap.recycle() }
            }
            scanner.close()
            val recovered = OpticalFormat.assemble(pages)
            val content = Envelope.open(recovered, "sigil-demo-2026".toCharArray())
            assertEquals(secret.text, content.text); assertEquals(secret.metadata, content.metadata)
            assertTrue(content.files.isEmpty())
            File(directory, "demo-${style.name.lowercase()}.sigil").writeBytes(bytes)
        }
    }

    @Test fun rotationsDensitiesAndResolutions() {
        val bytes = publicData(); val results = StringBuilder()
        for (style in VisualStyle.entries) for (grid in listOf(49, 65, 81, 97)) for (side in listOf(640, 1024)) {
            val plan = SymbolPlan(bytes, VisualOptions(style, grid))
            val bitmap = SymbolRenderer.bitmap(plan, 0, side)
            val rotated = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            Canvas(rotated).apply { drawColor(Color.WHITE); rotate(23f, side / 2f, side / 2f); drawBitmap(bitmap, 0f, 0f, null) }
            val scanner = OpticalScanner()
            try {
                val result = scanner.scan(rotated)
                results.append("$style,$grid,$side,${result.milliseconds},${result.page != null}\n")
                if (result.page == null) File(directory, "failed-${style.name}-$grid-$side.png").outputStream().use { rotated.compress(Bitmap.CompressFormat.PNG, 100, it) }
                assertNotNull("rotation $style grid=$grid size=$side anchors=${result.candidates}", result.page)
                assertArrayEquals(plan.page(0).chunk, result.page!!.chunk)
            } finally { bitmap.recycle(); rotated.recycle(); scanner.close() }
        }
        File(directory, "optical-matrix.csv").writeText("style,grid,resolution,milliseconds,decoded\n$results")
    }

    @Test fun perspectiveLightingNoiseAndOcclusion() {
        for (style in VisualStyle.entries) {
            val bytes = publicData("Perspective, noise, gradients, mild occlusion")
            val plan = SymbolPlan(bytes, VisualOptions(style, 65, Correction.MAXIMUM))
            val bitmap = SymbolRenderer.bitmap(plan, 0, 1024)
            val source = Mat(); val warped = Mat()
            val from = MatOfPoint2f(Point(0.0, 0.0), Point(1023.0, 0.0), Point(1023.0, 1023.0), Point(0.0, 1023.0))
            val to = MatOfPoint2f(Point(68.0, 18.0), Point(1035.0, 95.0), Point(1012.0, 1045.0), Point(22.0, 970.0))
            val transform = Imgproc.getPerspectiveTransform(from, to)
            val distorted = Bitmap.createBitmap(1100, 1100, Bitmap.Config.ARGB_8888)
            try {
                Utils.bitmapToMat(bitmap, source)
                Imgproc.warpPerspective(source, warped, transform, Size(1100.0, 1100.0), Imgproc.INTER_LINEAR, Core.BORDER_CONSTANT, Scalar(255.0, 255.0, 255.0, 255.0))
                Utils.matToBitmap(warped, distorted)
                val pixels = IntArray(1100 * 1100); distorted.getPixels(pixels, 0, 1100, 0, 0, 1100, 1100)
                val random = Random(12)
                pixels.indices.forEach { i ->
                    val factor = .65 + .35 * (i % 1100) / 1100.0
                    val noise = random.nextInt(-5, 6)
                    val c = pixels[i]
                    pixels[i] = Color.rgb((Color.red(c) * factor + noise).toInt().coerceIn(0, 255), (Color.green(c) * factor + noise).toInt().coerceIn(0, 255), (Color.blue(c) * factor + noise).toInt().coerceIn(0, 255))
                }
                distorted.setPixels(pixels, 0, 1100, 0, 0, 1100, 1100)
                Canvas(distorted).drawRect(520f, 490f, 538f, 508f, Paint().apply { color = Color.WHITE })
                File(directory, "distorted-${style.name.lowercase()}.png").outputStream().use { distorted.compress(Bitmap.CompressFormat.PNG, 100, it) }
                val scanner = OpticalScanner()
                try {
                    val result = scanner.scan(distorted)
                    assertNotNull("perspective $style anchors=${result.candidates}", result.page)
                    assertArrayEquals(plan.page(0).chunk, result.page!!.chunk)
                } finally { scanner.close() }
            } finally { bitmap.recycle(); distorted.recycle(); source.release(); warped.release(); from.release(); to.release(); transform.release() }
        }
    }

    @Test fun multipartPngZipPdfAndRepositoryPersistence() = runBlocking {
        val bytes = Envelope.create("@sequence", "Несколько страниц", SecretContent(files = listOf(Attachment("sample.bin", "application/octet-stream", Random(9).nextBytes(1200)))), "demo-password".toCharArray(), Protection.MOBILE, Compression.NONE)
        val plan = SymbolPlan(bytes, VisualOptions(VisualStyle.PRISM, 65, resolution = 1024))
        assertTrue(plan.count > 1)
        val zip = File(directory, "multipart-demo.zip")
        zip.outputStream().use { Transfer.write(it, plan, ExportKind.PNG) { _, _ -> } }
        val pages = mutableListOf<DecodedPage>()
        Transfer.importUri(context, Uri.fromFile(zip), { fail("Expected images") }, { pages += it })
        assertArrayEquals(bytes, OpticalFormat.assemble(pages))
        val pdf = File(directory, "multipart-demo.pdf")
        pdf.outputStream().use { Transfer.write(it, plan, ExportKind.PDF) { _, _ -> } }
        val pdfPages = mutableListOf<DecodedPage>()
        Transfer.importUri(context, Uri.fromFile(pdf), { fail("Expected PDF pages") }, { pdfPages += it })
        assertArrayEquals(bytes, OpticalFormat.assemble(pdfPages))
        var result: CollectionProgress? = null
        val repository = SigilRepository(context)
        for ((index, page) in pages.reversed().withIndex()) {
            result = SigilRepository(context).accept(page)
            assertEquals(index + 1, result.received)
        }
        assertNotNull(result?.completed)
        assertArrayEquals(bytes, repository.load(result!!.completed!!))
        repository.delete(result.completed!!)
    }

    @Test fun invalidImagesAndMalformedInputsNeverSucceed() {
        val scanner = OpticalScanner()
        val empty = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888)
        try {
            empty.eraseColor(Color.WHITE); assertNull(scanner.scan(empty).page)
            val canvas = Canvas(empty); val paint = Paint()
            val random = Random(6)
            repeat(250) { paint.color = Color.rgb(random.nextInt(255), random.nextInt(255), random.nextInt(255)); canvas.drawCircle(random.nextInt(640).toFloat(), random.nextInt(640).toFloat(), random.nextInt(2, 15).toFloat(), paint) }
            assertNull(scanner.scan(empty).page)
        } finally { empty.recycle(); scanner.close() }
        assertThrows(SigilError::class.java) { Transfer.image(ByteArray(1024)) }
        assertThrows(SigilError::class.java) { Envelope.inspect(Random(2).nextBytes(4000)) }
        val identity = AuthorIdentity(context); val first = identity.seed(); val second = AuthorIdentity(context).seed()
        assertArrayEquals(first, second); first.fill(0); second.fill(0)
    }

    @Test fun focusMeasurementRejectsBlurAndOrnamentsSurviveWeightsAndPalettes() {
        for (style in listOf(VisualStyle.MAZE, VisualStyle.WEAVE)) for (weight in listOf(.65f, .9f)) for (palette in 0..3) {
            val plan = SymbolPlan(publicData(), VisualOptions(style, 65, palette = palette, weight = weight))
            val bitmap = SymbolRenderer.bitmap(plan, 0, 1024)
            val scanner = OpticalScanner()
            try {
                assertNotNull("$style weight=$weight palette=$palette", scanner.scan(bitmap).page)
                if (palette == 0 && weight == .65f) {
                    val rgba = Mat(); val gray = Mat(); val blurred = Mat()
                    try {
                        Utils.bitmapToMat(bitmap, rgba); Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
                        val sharp = scanner.locateGray(gray)
                        Imgproc.GaussianBlur(gray, blurred, org.opencv.core.Size(15.0, 15.0), 3.0)
                        val soft = scanner.locateGray(blurred)
                        assertTrue(sharp.found); assertTrue("Sharp frame must score higher", !soft.found || sharp.sharpness > soft.sharpness * 1.5)
                    } finally { rgba.release(); gray.release(); blurred.release() }
                }
            } finally { bitmap.recycle(); scanner.close() }
        }
    }
}
