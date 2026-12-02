package dev.sigil.android.core

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.Deflater
import java.util.zip.Inflater
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer

data class EnvelopeInfo(
    val author: String, val message: String, val created: Long, val encrypted: Boolean,
    val compressed: Boolean, val protection: Protection, val publicKey: ByteArray?,
    val body: ByteArray, val aad: ByteArray, val salt: ByteArray, val nonce: ByteArray,
    val totalSize: Int
) {
    val fingerprint get() = publicKey?.let { sha256(it).copyOf(12).hex().chunked(4).joinToString(" ") }
}

object Envelope {
    private val random = SecureRandom()
    private const val MAGIC = 0x53474C45 // SGLE

    /** Current application writer: bounded text only, with no attachment parameter. */
    fun createText(author: String, message: String, text: String, note: String, password: CharArray,
                   protection: Protection = Protection.STANDARD, compression: Compression = Compression.BALANCED,
                   signingSeed: ByteArray? = null): ByteArray {
        checkInput(TextBudget.bytes(author, message, text, note) <= TextBudget.MAX_BYTES && TextBudget.bytes(author) <= TextBudget.AUTHOR_BYTES, ErrorKind.LIMIT)
        return create(author, message, SecretContent(text, metadata = if (note.isBlank()) emptyMap() else mapOf("note" to note)), password, protection, compression, signingSeed)
    }

    fun create(author: String, message: String, secret: SecretContent, password: CharArray,
               protection: Protection = Protection.STANDARD, compression: Compression = Compression.BALANCED,
               signingSeed: ByteArray? = null, created: Long = System.currentTimeMillis()): ByteArray {
        if (!secret.isEmpty) checkInput(password.size >= 8, ErrorKind.PASSWORD)
        var clear = packContent(secret)
        var compressed = false
        if (compression != Compression.NONE && clear.size > 64) {
            val candidate = deflate(clear, compression.level)
            if (candidate.size < clear.size) { clear.fill(0); clear = candidate; compressed = true }
        }
        val encrypted = !secret.isEmpty
        val salt = if (encrypted) randomBytes(16) else ByteArray(0)
        val nonce = if (encrypted) randomBytes(12) else ByteArray(0)
        val privateKey = signingSeed?.let { checkInput(it.size == 32, ErrorKind.INVALID); Ed25519PrivateKeyParameters(it, 0) }
        val publicKey = privateKey?.generatePublicKey()?.encoded
        val flags = (if (encrypted) 1 else 0) or (if (compressed) 2 else 0) or (if (privateKey != null) 4 else 0)
        val aad = encodeBytes {
            writeInt(MAGIC); writeByte(1); writeByte(flags); writeByte(protection.ordinal); writeByte(0)
            writeLong(created); string(author, 128); string(message, Limits.PUBLIC)
            write(salt); write(nonce); publicKey?.let(::write)
            writeInt(clear.size + if (encrypted) 16 else 0)
        }
        var key: ByteArray? = null
        val body = try {
            if (encrypted) {
                key = derive(password, salt, protection)
                Cipher.getInstance("AES/GCM/NoPadding").run {
                    init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
                    updateAAD(aad); doFinal(clear)
                }
            } else clear.copyOf()
        } finally { key?.fill(0); clear.fill(0) }
        val unsigned = aad + body
        val signed = if (privateKey != null) unsigned + Ed25519Signer().run {
            init(true, privateKey); update(unsigned, 0, unsigned.size); generateSignature()
        } else unsigned
        checkInput(signed.size + 32 <= Limits.ENVELOPE, ErrorKind.LIMIT)
        return signed + sha256(signed)
    }

    fun inspect(bytes: ByteArray): EnvelopeInfo = guarded {
        checkInput(bytes.size in 60..Limits.ENVELOPE)
        val signed = bytes.copyOfRange(0, bytes.size - 32)
        checkInput(MessageDigest.isEqual(sha256(signed), bytes.copyOfRange(bytes.size - 32, bytes.size)))
        val input = signed.reader()
        checkInput(input.readInt() == MAGIC)
        checkInput(input.readUnsignedByte() == 1, ErrorKind.VERSION)
        val flags = input.readUnsignedByte()
        checkInput(flags and 0xF8 == 0)
        val profile = Protection.entries.getOrNull(input.readUnsignedByte()) ?: fail(ErrorKind.CORRUPT)
        checkInput(input.readUnsignedByte() == 0)
        val created = input.readLong()
        val author = input.string(128); val message = input.string(Limits.PUBLIC)
        val encrypted = flags and 1 != 0; val compressed = flags and 2 != 0
        val salt = if (encrypted) input.bytes(16, 16) else ByteArray(0)
        val nonce = if (encrypted) input.bytes(12, 12) else ByteArray(0)
        val publicKey = if (flags and 4 != 0) input.bytes(32, 32) else null
        val bodySize = input.readInt()
        val aad = signed.copyOfRange(0, signed.size - input.available())
        val body = input.bytes(bodySize, Limits.ENVELOPE)
        if (publicKey != null) {
            val signature = input.bytes(64, 64)
            val signer = Ed25519Signer()
            signer.init(false, Ed25519PublicKeyParameters(publicKey, 0))
            signer.update(signed, 0, aad.size + body.size)
            checkInput(signer.verifySignature(signature))
        }
        checkInput(input.available() == 0)
        checkInput(!encrypted || body.size >= 16)
        EnvelopeInfo(author, message, created, encrypted, compressed, profile, publicKey, body, aad, salt, nonce, bytes.size)
    }

    fun open(bytes: ByteArray, password: CharArray): SecretContent = guarded {
        val info = inspect(bytes)
        var key: ByteArray? = null
        var clear: ByteArray? = null
        try {
            clear = if (info.encrypted) {
                key = derive(password, info.salt, info.protection)
                try {
                    Cipher.getInstance("AES/GCM/NoPadding").run {
                        init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, info.nonce))
                        updateAAD(info.aad); doFinal(info.body)
                    }
                } catch (_: AEADBadTagException) { fail(ErrorKind.PASSWORD) }
            } else info.body.copyOf()
            if (info.compressed) {
                val decompressed = inflate(clear)
                clear.fill(0); clear = decompressed
            }
            unpackContent(clear)
        } finally { key?.fill(0); clear?.fill(0) }
    }

    fun publicKey(seed: ByteArray): ByteArray = Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().encoded
    fun randomBytes(size: Int) = ByteArray(size).also(random::nextBytes)

    private fun derive(password: CharArray, salt: ByteArray, profile: Protection): ByteArray {
        val parameters = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13).withSalt(salt)
            .withMemoryAsKB(profile.memoryKiB).withIterations(profile.iterations).withParallelism(1).build()
        return try {
            Argon2BytesGenerator().run { init(parameters); ByteArray(32).also { generateBytes(password, it) } }
        } finally { parameters.clear() }
    }

    private fun packContent(content: SecretContent): ByteArray {
        checkInput(content.files.size <= Limits.FILES && content.metadata.size <= 32, ErrorKind.LIMIT)
        checkInput(content.files.sumOf { it.bytes.size.toLong() } <= Limits.CONTENT, ErrorKind.LIMIT)
        val result = encodeBytes {
            writeByte(1); string(content.text, Limits.TEXT)
            writeByte(content.metadata.size)
            content.metadata.toSortedMap().forEach { (key, value) -> string(key, 128); string(value, 4096) }
            writeByte(content.files.size)
            content.files.forEach { file ->
                string(safeName(file.name), 512); string(file.mime.take(128), 256)
                writeInt(file.bytes.size); write(file.bytes)
            }
        }
        checkInput(result.size <= Limits.CONTENT, ErrorKind.LIMIT)
        return result
    }
    private fun unpackContent(bytes: ByteArray): SecretContent {
        val input = bytes.reader()
        checkInput(input.readUnsignedByte() == 1, ErrorKind.VERSION)
        val text = input.string(Limits.TEXT)
        val count = input.readUnsignedByte(); checkInput(count <= 32)
        val metadata = linkedMapOf<String, String>()
        repeat(count) { val key = input.string(128); checkInput(key !in metadata); metadata[key] = input.string(4096) }
        val fileCount = input.readUnsignedByte(); checkInput(fileCount <= Limits.FILES)
        val files = List(fileCount) { Attachment(safeName(input.string(512)), input.string(256), input.bytes(input.readInt(), Limits.CONTENT)) }
        checkInput(input.available() == 0)
        return SecretContent(text, files, metadata)
    }
    private fun deflate(bytes: ByteArray, level: Int): ByteArray {
        val compressor = Deflater(level)
        return try {
            compressor.setInput(bytes); compressor.finish()
            val output = ByteArrayOutputStream(); val buffer = ByteArray(8192)
            while (!compressor.finished()) { val size = compressor.deflate(buffer); output.write(buffer, 0, size) }
            output.toByteArray()
        } finally { compressor.end() }
    }
    private fun inflate(bytes: ByteArray): ByteArray {
        val inflater = Inflater()
        return try {
            inflater.setInput(bytes)
            val output = ByteArrayOutputStream(); val buffer = ByteArray(8192)
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                checkInput(count > 0 && output.size() + count <= Limits.CONTENT)
                output.write(buffer, 0, count)
            }
            checkInput(inflater.remaining == 0)
            output.toByteArray()
        } finally { inflater.end() }
    }
    private inline fun <T> guarded(block: () -> T): T = try { block() } catch (e: SigilError) { throw e } catch (_: Exception) { fail(ErrorKind.CORRUPT) }
}
