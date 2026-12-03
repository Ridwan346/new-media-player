package com.vaultreel.app.data.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.security.SecureRandom
import javax.crypto.AEADBadTagException

class ChunkedAesGcmCipherTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun randomBytes(size: Int): ByteArray = ByteArray(size).also { SecureRandom().nextBytes(it) }

    @Test
    fun encryptVerifyAndRandomAccessRead_multiChunkRoundTrip() {
        val dek = randomBytes(32)
        // Use 16 KiB chunk size to span 4 chunks with uneven tail
        val chunkSize = 16 * 1024
        val original = randomBytes(chunkSize * 3 + 1234)
        val encFile = tempFolder.newFile("sample.vrenc")

        val header = ChunkedAesGcmCipher.encryptStream(
            input = ByteArrayInputStream(original),
            outputFile = encFile,
            dek = dek,
            chunkSize = chunkSize,
            totalBytesHint = original.size.toLong()
        )

        assertEquals(original.size.toLong(), header.plaintextLength)
        assertEquals(4, header.chunkCount)
        assertEquals(header.expectedEncryptedFileSize(), encFile.length())

        val verified = ChunkedAesGcmCipher.verifyEncryptedFile(encFile, dek)
        assertEquals(header.plaintextLength, verified.plaintextLength)

        // Random-access read chunks out of order (chunk 3, chunk 1, chunk 0, chunk 2)
        RandomAccessFile(encFile, "r").use { raf ->
            val c3 = ChunkedAesGcmCipher.readChunkPlaintext(raf, verified, dek, 3)
            assertArrayEquals(original.copyOfRange(chunkSize * 3, original.size), c3)

            val c1 = ChunkedAesGcmCipher.readChunkPlaintext(raf, verified, dek, 1)
            assertArrayEquals(original.copyOfRange(chunkSize, chunkSize * 2), c1)

            val c0 = ChunkedAesGcmCipher.readChunkPlaintext(raf, verified, dek, 0)
            assertArrayEquals(original.copyOfRange(0, chunkSize), c0)

            val c2 = ChunkedAesGcmCipher.readChunkPlaintext(raf, verified, dek, 2)
            assertArrayEquals(original.copyOfRange(chunkSize * 2, chunkSize * 3), c2)
        }
    }

    @Test
    fun verifyEncryptedFile_rejectsTamperedCiphertext() {
        val dek = randomBytes(32)
        val original = randomBytes(20_000)
        val encFile = tempFolder.newFile("tampered.vrenc")

        ChunkedAesGcmCipher.encryptStream(
            input = ByteArrayInputStream(original),
            outputFile = encFile,
            dek = dek,
            chunkSize = 8 * 1024
        )

        // Flip 1 bit inside chunk 1 payload
        RandomAccessFile(encFile, "rw").use { raf ->
            raf.seek(ChunkedAesGcmCipher.HEADER_SIZE.toLong() + 100L)
            val b = raf.readByte().toInt() xor 0x01
            raf.seek(ChunkedAesGcmCipher.HEADER_SIZE.toLong() + 100L)
            raf.writeByte(b)
        }

        assertThrows(AEADBadTagException::class.java) {
            ChunkedAesGcmCipher.verifyEncryptedFile(encFile, dek)
        }
    }

    @Test
    fun verifyEncryptedFile_rejectsWrongKey() {
        val dek = randomBytes(32)
        val wrongDek = randomBytes(32)
        val encFile = tempFolder.newFile("wrongkey.vrenc")

        ChunkedAesGcmCipher.encryptStream(
            input = ByteArrayInputStream(randomBytes(10_000)),
            outputFile = encFile,
            dek = dek,
            chunkSize = 4096
        )

        assertThrows(AEADBadTagException::class.java) {
            ChunkedAesGcmCipher.verifyEncryptedFile(encFile, wrongDek)
        }
    }

    @Test
    fun encryptStream_rejectsEmptyFile() {
        val dek = randomBytes(32)
        val encFile = tempFolder.newFile("empty.vrenc")
        assertThrows(IOException::class.java) {
            ChunkedAesGcmCipher.encryptStream(
                input = ByteArrayInputStream(ByteArray(0)),
                outputFile = encFile,
                dek = dek
            )
        }
    }

    @Test
    fun encryptBytes_enforcesAadAuthentication() {
        val key = randomBytes(32)
        val plain = "secret_video.mp4".toByteArray()
        val aad = "video-1".toByteArray()
        val encrypted = ChunkedAesGcmCipher.encryptBytes(plain, key, aad)

        assertArrayEquals(plain, ChunkedAesGcmCipher.decryptBytes(encrypted, key, aad))
        assertThrows(AEADBadTagException::class.java) {
            ChunkedAesGcmCipher.decryptBytes(encrypted, key, "video-2".toByteArray())
        }
    }
}
