package dev.sigil.android.core

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class ProtocolTest {
    @Test fun textBudgetAlwaysFitsOneImageAndKeepsUnicodeIntact() {
        val unicode = "я".repeat(200) + "🌿"
        assertEquals(320, TextBudget.bytes(TextBudget.truncate(unicode, 320)))
        assertEquals("🌿", TextBudget.truncate("🌿🌿", 5))
        assertThrows(SigilError::class.java) { Envelope.createText("", "x".repeat(321), "", "", charArrayOf()) }
        val bytes = Envelope.createText("a".repeat(48), "b".repeat(80), "c".repeat(160), "d".repeat(32), "password123".toCharArray(), Protection.MOBILE, Compression.NONE, ByteArray(32) { it.toByte() })
        for (style in VisualStyle.entries) for (correction in Correction.entries) {
            assertEquals("$style/$correction", 1, SymbolPlan(bytes, VisualOptions(style = style, correction = correction)).count)
        }
    }
    @Test fun publicEnvelopeAndVersionedRoundTrip() {
        val bytes = Envelope.create("author", "Публичное сообщение", SecretContent(), charArrayOf(), created = 12345)
        val info = Envelope.inspect(bytes)
        assertEquals("author", info.author); assertEquals("Публичное сообщение", info.message)
        assertEquals(12345L, info.created); assertFalse(info.encrypted)
        assertTrue(Envelope.open(bytes, charArrayOf()).isEmpty)
        val legacy = bytes.copyOf(); legacy[4] = 2
        val changed = legacy.copyOfRange(0, legacy.size - 32)
        val error = assertThrows(SigilError::class.java) { Envelope.inspect(changed + sha256(changed)) }
        assertEquals(ErrorKind.VERSION, error.kind)
    }
    @Test fun encryptionFilesMetadataAndWrongPassword() {
        val secret = SecretContent("Закрытый текст", listOf(Attachment("../документ.txt", "text/plain", ByteArray(500) { it.toByte() })), mapOf("note" to "private"))
        val bytes = Envelope.create("@alice", "open", secret, "correct horse".toCharArray(), Protection.MOBILE)
        val opened = Envelope.open(bytes, "correct horse".toCharArray())
        assertEquals(secret.text, opened.text); assertEquals("документ.txt", opened.files.single().name)
        assertArrayEquals(secret.files.single().bytes, opened.files.single().bytes); assertEquals(secret.metadata, opened.metadata)
        assertEquals(ErrorKind.PASSWORD, assertThrows(SigilError::class.java) { Envelope.open(bytes, "incorrect".toCharArray()) }.kind)
    }
    @Test fun publicFieldsAreAuthenticatedEvenWithRecomputedChecksum() {
        val bytes = Envelope.create("alice", "public", SecretContent("secret"), "password123".toCharArray(), Protection.MOBILE)
        bytes[20] = (bytes[20].toInt() xor 1).toByte()
        val changed = bytes.copyOfRange(0, bytes.size - 32)
        assertEquals(ErrorKind.PASSWORD, assertThrows(SigilError::class.java) { Envelope.open(changed + sha256(changed), "password123".toCharArray()) }.kind)
    }
    @Test fun signaturesRejectForgery() {
        val bytes = Envelope.create("author", "signed", SecretContent(), charArrayOf(), signingSeed = ByteArray(32) { it.toByte() })
        assertNotNull(Envelope.inspect(bytes).fingerprint)
        bytes[20] = (bytes[20].toInt() xor 1).toByte()
        val changed = bytes.copyOfRange(0, bytes.size - 32)
        assertThrows(SigilError::class.java) { Envelope.inspect(changed + sha256(changed)) }
    }
    @Test fun everyGeometryDensityAndCorrectionRecoversData() {
        val bytes = Envelope.create("author", "SIGIL optical protocol compatibility", SecretContent(), charArrayOf(), created = 1000)
        for (style in VisualStyle.entries) for (grid in OpticalFormat.GRIDS) for (ecc in Correction.entries) {
            if (OpticalFormat.capacity(style, grid, ecc) <= 0) continue
            val plan = SymbolPlan(bytes, VisualOptions(style, grid, ecc))
            val pages = (0 until plan.count).map { index ->
                val bits = plan.bits(index)
                val decoded = OpticalFormat.decode(bits, style, grid, ecc)
                assertNotNull("$style/$grid/$ecc/$index", decoded)
                decoded!!
            }
            assertArrayEquals(bytes, OpticalFormat.assemble(pages.reversed()))
        }
    }
    @Test fun reedSolomonDamageAndFalseSuccessProtection() {
        val bytes = Envelope.create("", "Damage recovery", SecretContent(), charArrayOf())
        val plan = SymbolPlan(bytes, VisualOptions(grid = 65))
        val bits = plan.bits(0)
        repeat(12) { bits[it * 8] = !bits[it * 8] }
        val decoded = OpticalFormat.decode(bits, plan.options.style, plan.grid, plan.options.correction)!!
        assertTrue(decoded.repaired >= 12); assertArrayEquals(bytes, OpticalFormat.assemble(listOf(decoded)))
        repeat(20) {
            val randomBits = BooleanArray(bits.size) { Random(it * 79 + 17).nextBoolean() }
            assertNull(OpticalFormat.decode(randomBits, plan.options.style, plan.grid, plan.options.correction))
        }
    }
    @Test fun multipartIntegrityAndMissingPages() {
        val bytes = Envelope.create("author", "hello", SecretContent(files = listOf(Attachment("test.bin", "application/octet-stream", Random(5).nextBytes(12000)))), "test-password".toCharArray(), Protection.MOBILE, Compression.NONE)
        val plan = SymbolPlan(bytes, VisualOptions(grid = 65))
        val pages = List(plan.count, plan::page)
        assertTrue(pages.size > 10)
        assertEquals(ErrorKind.INCOMPLETE, assertThrows(SigilError::class.java) { OpticalFormat.assemble(pages.dropLast(1)) }.kind)
        assertArrayEquals(bytes, OpticalFormat.assemble(pages.shuffled(Random(2))))
    }
    @Test fun strictLimitsAndCorruption() {
        assertThrows(SigilError::class.java) { Envelope.inspect(ByteArray(1024)) }
        assertThrows(SigilError::class.java) { Envelope.create("x", "a".repeat(Limits.PUBLIC + 1), SecretContent(), charArrayOf()) }
        assertThrows(SigilError::class.java) { Envelope.create("x", "", SecretContent("secret"), charArrayOf('a')) }
    }
}
