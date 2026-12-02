package dev.sigil.android.data

import android.content.Context
import android.util.AtomicFile
import dev.sigil.android.core.*
import org.json.JSONObject
import java.io.File

data class LibraryEntry(val id: String, val info: EnvelopeInfo, val visual: VisualOptions, val saved: Long)
data class CollectionProgress(val id: String, val received: Int, val count: Int, val completed: String? = null)

class SigilRepository(context: Context) {
    private val library = File(context.filesDir, "library").apply { mkdirs() }
    private val scans = File(context.filesDir, "scans").apply { mkdirs() }

    @Synchronized fun list(): List<LibraryEntry> = library.listFiles().orEmpty().filter { it.extension == "sigil" }.mapNotNull { file ->
        runCatching {
            checkInput(file.length() <= Limits.ENVELOPE)
            val info = Envelope.inspect(file.readBytes())
            val meta = File(library, "${file.nameWithoutExtension}.json")
            val options = if (meta.exists() && meta.length() < 4096) Settings.parseVisual(JSONObject(meta.readText())) else VisualOptions()
            LibraryEntry(file.nameWithoutExtension, info.copy(body = ByteArray(0), aad = ByteArray(0)), options, file.lastModified())
        }.getOrNull()
    }.sortedByDescending { it.saved }

    @Synchronized fun save(bytes: ByteArray, visual: VisualOptions): String {
        Envelope.inspect(bytes)
        val id = sha256(bytes).copyOf(16).hex()
        val target = entryFile(id)
        if (!target.exists()) {
            val files = library.listFiles().orEmpty().filter { it.extension == "sigil" }
            checkInput(files.size < 200 && files.sumOf { it.length() } + bytes.size <= 128L * 1024 * 1024, ErrorKind.STORAGE)
        }
        atomicWrite(target, bytes)
        atomicWrite(File(library, "$id.json"), Settings.visualJson(visual).toString().toByteArray())
        return id
    }
    @Synchronized fun load(id: String): ByteArray {
        val file = entryFile(id); checkInput(file.exists() && file.length() <= Limits.ENVELOPE, ErrorKind.STORAGE)
        return file.readBytes().also { Envelope.inspect(it) }
    }
    @Synchronized fun delete(id: String) {
        entryFile(id).delete(); File(library, "$id.json").delete()
    }
    @Synchronized fun sessions(): List<CollectionProgress> = scans.listFiles().orEmpty().filter(File::isDirectory).mapNotNull { directory ->
        runCatching {
            val metadata = JSONObject(File(directory, "info.json").readText())
            CollectionProgress(directory.name, directory.listFiles().orEmpty().count { it.extension == "part" }, metadata.getInt("count"))
        }.getOrNull()
    }
    @Synchronized fun clearSession(id: String) {
        checkId(id); val directory = File(scans, id)
        directory.listFiles().orEmpty().forEach { if (it.isFile) it.delete() }; directory.delete()
    }
    @Synchronized fun accept(page: DecodedPage): CollectionProgress {
        val id = page.id.hex(); checkId(id)
        if (entryFile(id).exists()) return CollectionProgress(id, page.count, page.count, id)
        val directory = File(scans, id)
        if (!directory.exists()) {
            checkInput(scans.listFiles().orEmpty().size < 16, ErrorKind.STORAGE)
            directory.mkdirs()
            val metadata = Settings.visualJson(VisualOptions(page.style, page.grid, page.correction))
                .put("count", page.count).put("total", page.totalBytes)
            atomicWrite(File(directory, "info.json"), metadata.toString().toByteArray())
        }
        val metadata = JSONObject(File(directory, "info.json").readText())
        val visual = Settings.parseVisual(metadata)
        checkInput(metadata.getInt("count") == page.count && metadata.getInt("total") == page.totalBytes &&
            visual.style == page.style && visual.grid == page.grid && visual.correction == page.correction, ErrorKind.CONFLICT)
        val part = File(directory, "${page.index}.part")
        if (part.exists()) checkInput(part.readBytes().contentEquals(page.chunk), ErrorKind.CONFLICT)
        else {
            val totalStored = scans.walkTopDown().filter(File::isFile).sumOf(File::length)
            checkInput(totalStored + page.chunk.size <= 32L * 1024 * 1024, ErrorKind.STORAGE)
            atomicWrite(part, page.chunk)
        }
        val received = directory.listFiles().orEmpty().count { it.extension == "part" }
        if (received != page.count) return CollectionProgress(id, received, page.count)
        val pages = List(page.count) { index ->
            val chunk = File(directory, "$index.part").readBytes()
            DecodedPage(page.id, index, page.count, page.totalBytes, chunk, page.style, page.grid, page.correction)
        }
        val envelope = OpticalFormat.assemble(pages)
        val saved = save(envelope, visual)
        clearSession(id)
        return CollectionProgress(id, received, page.count, saved)
    }
    private fun checkId(id: String) { checkInput(id.matches(Regex("[0-9a-f]{32}")), ErrorKind.INVALID) }
    private fun entryFile(id: String): File { checkId(id); return File(library, "$id.sigil") }
    private fun atomicWrite(file: File, bytes: ByteArray) {
        val atomic = AtomicFile(file); val stream = atomic.startWrite()
        try { stream.write(bytes); atomic.finishWrite(stream) } catch (e: Exception) { atomic.failWrite(stream); throw e }
    }
}
