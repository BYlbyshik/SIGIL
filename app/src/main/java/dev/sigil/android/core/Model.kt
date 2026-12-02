package dev.sigil.android.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

enum class ErrorKind { INVALID, VERSION, CORRUPT, PASSWORD, LIMIT, INCOMPLETE, CONFLICT, IMAGE, STORAGE, CAMERA }
class SigilError(val kind: ErrorKind) : Exception(kind.name)
fun fail(kind: ErrorKind): Nothing = throw SigilError(kind)
fun checkInput(condition: Boolean, kind: ErrorKind = ErrorKind.CORRUPT) { if (!condition) fail(kind) }
fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
fun ByteArray.hex(): String = joinToString("") { "%02x".format(it.toInt() and 255) }

object Limits {
    const val CONTENT = 8 * 1024 * 1024
    const val ENVELOPE = CONTENT + 512 * 1024
    const val PAGES = 16384
    const val FILES = 16
    const val TEXT = 256 * 1024
    const val PUBLIC = 4096
}

data class Attachment(val name: String, val mime: String, val bytes: ByteArray)
data class SecretContent(val text: String = "", val files: List<Attachment> = emptyList(), val metadata: Map<String, String> = emptyMap()) {
    val isEmpty get() = text.isEmpty() && files.isEmpty() && metadata.isEmpty()
}
enum class Protection(val memoryKiB: Int, val iterations: Int) { MOBILE(32768, 3), STANDARD(65536, 3), STRONG(131072, 4) }
enum class Compression(val level: Int) { NONE(0), BALANCED(6), MAXIMUM(9) }
enum class VisualStyle { ASTER, PRISM, FLOW, MAZE, WEAVE }
val VisualStyle.ornamental: Boolean get() = this == VisualStyle.MAZE || this == VisualStyle.WEAVE

object TextBudget {
    const val MAX_BYTES = 320
    const val AUTHOR_BYTES = 48
    fun bytes(vararg values: String): Int = values.sumOf { it.toByteArray(Charsets.UTF_8).size }
    fun truncate(value: String, maximum: Int): String {
        var offset = 0; var used = 0
        while (offset < value.length) {
            val end = offset + Character.charCount(value.codePointAt(offset))
            val length = value.substring(offset, end).toByteArray(Charsets.UTF_8).size
            if (used + length > maximum.coerceAtLeast(0)) break
            used += length; offset = end
        }
        return value.substring(0, offset)
    }
}
enum class Correction(val parity: Int) { STANDARD(24), ROBUST(48), MAXIMUM(72) }
data class VisualOptions(
    val style: VisualStyle = VisualStyle.ASTER,
    val grid: Int = 0,
    val correction: Correction = Correction.ROBUST,
    val palette: Int = 0,
    val weight: Float = 0.76f,
    val decoration: Int = 1,
    val resolution: Int = 1536
)

internal fun encodeBytes(write: DataOutputStream.() -> Unit): ByteArray = ByteArrayOutputStream().also { out -> DataOutputStream(out).use(write) }.toByteArray()
internal fun ByteArray.reader() = DataInputStream(ByteArrayInputStream(this))
internal fun DataOutputStream.string(value: String, maximum: Int) {
    val bytes = value.toByteArray(Charsets.UTF_8)
    checkInput(bytes.size <= maximum, ErrorKind.LIMIT)
    writeInt(bytes.size); write(bytes)
}
internal fun DataInputStream.bytes(length: Int, maximum: Int): ByteArray {
    checkInput(length in 0..maximum && length <= available())
    return ByteArray(length).also(::readFully)
}
internal fun DataInputStream.string(maximum: Int): String {
    val bytes = bytes(readInt(), maximum)
    return try { Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString() }
    catch (_: Exception) { fail(ErrorKind.CORRUPT) }
}
fun safeName(name: String): String = name.substringAfterLast('/').substringAfterLast('\\').filter { !it.isISOControl() }.take(120).ifBlank { "attachment.bin" }.let { if (it == "." || it == "..") "attachment.bin" else it }
