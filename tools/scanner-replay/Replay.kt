import dev.sigil.android.core.Envelope
import dev.sigil.android.core.OpticalFormat
import dev.sigil.android.core.hex
import dev.sigil.android.visual.OpticalScanner
import nu.pattern.OpenCV
import org.opencv.core.Core
import org.opencv.imgcodecs.Imgcodecs
import java.io.File

// Replay complete images through the production grayscale decoder; report no message content.
fun main(args: Array<String>) {
    require(args.isNotEmpty()) { "Pass one or more image files." }
    OpenCV.loadLocally()
    Core.setNumThreads(2)
    println("image,anchors,located,decoded,style,grid,repaired,id,scan_ms,verified")
    for (name in args) {
        val source = Imgcodecs.imread(name, Imgcodecs.IMREAD_GRAYSCALE)
        require(!source.empty()) { "Could not read " + File(name).name }
        val scanner = OpticalScanner()
        try {
            val aim = scanner.locateGray(source)
            val result = scanner.scanGray(source)
            val page = result.page
            val verified = page != null && page.count == 1 && runCatching {
                Envelope.inspect(OpticalFormat.assemble(listOf(page)))
            }.isSuccess
            println(listOf(File(name).name, result.candidates, aim.found, page != null,
                page?.style ?: "", page?.grid ?: "", page?.repaired ?: "", page?.id?.hex() ?: "",
                result.milliseconds, verified).joinToString(","))
        } finally {
            scanner.close()
            source.release()
        }
    }
}
