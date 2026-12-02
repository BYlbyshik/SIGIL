package dev.sigil.android.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import dev.sigil.android.core.*
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** An Ed25519 seed, encrypted at rest by a non-exportable Android Keystore AES key. */
class AuthorIdentity(context: Context) {
    private val seedFile = File(context.filesDir, "author-key-v1.bin")
    private val alias = "sigil_author_wrap_v1"
    @Synchronized fun seed(): ByteArray {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (seedFile.exists()) {
            val key = store.getKey(alias, null) as? SecretKey ?: fail(ErrorKind.STORAGE)
            val data = seedFile.readBytes(); checkInput(data.size == 60, ErrorKind.STORAGE)
            return Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, data.copyOfRange(0, 12)))
                doFinal(data.copyOfRange(12, data.size))
            }
        }
        val key = (store.getKey(alias, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build()); generateKey()
        }
        val seed = Envelope.randomBytes(32)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
            val encrypted = cipher.iv + cipher.doFinal(seed)
            val atomic = AtomicFile(seedFile); val stream = atomic.startWrite()
            try { stream.write(encrypted); atomic.finishWrite(stream) } catch (e: Exception) { atomic.failWrite(stream); throw e }
            return seed
        } catch (e: Exception) { seed.fill(0); throw e }
    }
    fun fingerprint(): String {
        val seed = seed()
        return try { sha256(Envelope.publicKey(seed)).copyOf(12).hex().chunked(4).joinToString(" ") } finally { seed.fill(0) }
    }
}
