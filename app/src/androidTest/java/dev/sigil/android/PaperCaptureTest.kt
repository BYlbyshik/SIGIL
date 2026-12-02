package dev.sigil.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.sigil.android.core.Envelope
import dev.sigil.android.core.OpticalFormat
import dev.sigil.android.core.VisualStyle
import dev.sigil.android.core.hex
import dev.sigil.android.visual.OpticalScanner
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Replays an optional private photo corpus through the real Android image import decoder. */
@RunWith(AndroidJUnit4::class)
class PaperCaptureTest {
    @Test fun replayLocalPrintPhotographs() {
        val directory = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "sigil-paper-replay")
        val photos = directory.listFiles().orEmpty().filter {
            it.isFile && it.name.matches(Regex("paper-[0-9]{2}\\.png"))
        }.sortedBy { it.name }
        assumeTrue("No local print photographs supplied", photos.isNotEmpty())
        val expectedNames = (1..10).map { "paper-" + it.toString().padStart(2, '0') + ".png" }
        assertEquals("Incomplete local print corpus", expectedNames, photos.map { it.name })
        val failures = mutableListOf<String>()
        val rows = mutableListOf("image,anchors,decoded,style,grid,repaired,id,scan_ms,verified")
        for ((index, photo) in photos.withIndex()) {
            val scanner = OpticalScanner()
            try {
                val result = scanner.scanEncoded(photo.readBytes())
                val page = result.page
                val expectedStyle = if (index in 4..7) VisualStyle.MAZE else VisualStyle.ASTER
                val verified = page != null && page.count == 1 && page.style == expectedStyle && runCatching {
                    Envelope.inspect(OpticalFormat.assemble(listOf(page)))
                }.isSuccess
                rows += listOf(photo.name, result.candidates, page != null, page?.style ?: "", page?.grid ?: "",
                    page?.repaired ?: "", page?.id?.hex() ?: "", result.milliseconds, verified).joinToString(",")
                if (!verified) failures += photo.name
            } finally { scanner.close() }
        }
        File(directory, "report.csv").writeText(rows.joinToString("\n", postfix = "\n"))
        assertTrue("Unverified photographs: " + failures.joinToString(", "), failures.isEmpty())
    }
}
