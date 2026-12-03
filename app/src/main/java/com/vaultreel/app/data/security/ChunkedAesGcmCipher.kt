package com.vaultreel.app.data.security

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Seekable, chunk-authenticated AES-256-GCM stream cipher for large private video files.
 *
 * File layout (`VRENC001`):
 * - [0..7]   Magic ASCII "VRENC001"
 * - [8..11]  Format version (1)
 * - [12..15] Plaintext chunk size in bytes (default 524,288 = 512 KiB)
 * - [16..23] Total plaintext length (Long, big-endian)
 * - [24..31] Random 8-byte nonce prefix
 * - [32..]   Sequential chunks: ciphertext || 16-byte GCM authentication tag
 *
 * Each chunk `i` uses a unique 96-bit IV = `noncePrefix (8B) || chunkIndex (4B)` and
 * AAD = `chunkIndex (8B) || plaintextChunkLength (4B)`, preventing chunk reordering,
 * truncation, or splicing while allowing O(1) random-access seeking in ExoPlayer.
 */
object ChunkedAesGcmCipher {

    val MAGIC = "VRENC001".toByteArray(Charsets.US_ASCII)
    const val VERSION = 1
    const val DEFAULT_CHUNK_SIZE = 512 * 1024 // 512 KiB
    const val HEADER_SIZE = 32
    const val NONCE_PREFIX_SIZE = 8
    const val GCM_IV_SIZE = 12
    const val GCM_TAG_BITS = 128
    const val GCM_TAG_BYTES = 16
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private val secureRandom = SecureRandom()

    data class VideoHeader(
        val version: Int,
        val chunkSize: Int,
        val plaintextLength: Long,
        val noncePrefix: ByteArray
    ) {
        val chunkCount: Int
            get() = if (plaintextLength == 0L) 0 else ((plaintextLength + chunkSize - 1) / chunkSize).toInt()

        fun expectedEncryptedFileSize(): Long {
            if (plaintextLength <= 0L) return HEADER_SIZE.toLong()
            return HEADER_SIZE.toLong() + plaintextLength + chunkCount.toLong() * GCM_TAG_BYTES
        }
    }

    fun encryptStream(
        input: InputStream,
        outputFile: File,
        dek: ByteArray,
        chunkSize: Int = DEFAULT_CHUNK_SIZE,
        totalBytesHint: Long = -1L,
        onProgress: (Float) -> Unit = {}
    ): VideoHeader {
        require(dek.size == 32) { "DEK must be 256 bits (32 bytes)" }
        require(chunkSize >= 4096) { "Chunk size must be at least 4 KiB" }

        val noncePrefix = ByteArray(NONCE_PREFIX_SIZE).also { secureRandom.nextBytes(it) }
        val keySpec = SecretKeySpec(dek, "AES")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val plainBuffer = ByteArray(chunkSize)

        outputFile.parentFile?.mkdirs()
        var totalPlainBytes = 0L
        var chunkIndex = 0

        RandomAccessFile(outputFile, "rw").use { raf ->
            raf.setLength(0L)
            raf.write(ByteArray(HEADER_SIZE)) // Reserve header

            while (true) {
                var filled = 0
                while (filled < chunkSize) {
                    val read = input.read(plainBuffer, filled, chunkSize - filled)
                    if (read == -1) break
                    filled += read
                }
                if (filled == 0) break

                val iv = buildChunkIv(noncePrefix, chunkIndex)
                val aad = buildChunkAad(chunkIndex, filled)
                cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))
                cipher.updateAAD(aad)
                val encryptedChunk = cipher.doFinal(plainBuffer, 0, filled)
                raf.write(encryptedChunk)

                totalPlainBytes += filled
                chunkIndex++
                if (totalBytesHint > 0) {
                    onProgress((totalPlainBytes.toFloat() / totalBytesHint.toFloat()).coerceIn(0f, 1f))
                }
            }

            if (totalPlainBytes <= 0L) {
                throw IOException("Source video contains 0 bytes")
            }

            val header = VideoHeader(
                version = VERSION,
                chunkSize = chunkSize,
                plaintextLength = totalPlainBytes,
                noncePrefix = noncePrefix
            )
            raf.seek(0L)
            raf.write(encodeHeader(header))
            raf.fd.sync()
            Arrays.fill(plainBuffer, 0)
            onProgress(1f)
            return header
        }
    }

    fun readHeader(raf: RandomAccessFile): VideoHeader {
        if (raf.length() < HEADER_SIZE) {
            throw IOException("Encrypted file is truncated or corrupt")
        }
        val headerBytes = ByteArray(HEADER_SIZE)
        raf.seek(0L)
        raf.readFully(headerBytes)
        return decodeHeader(headerBytes)
    }

    fun decodeHeader(bytes: ByteArray): VideoHeader {
        require(bytes.size == HEADER_SIZE) { "Invalid header length" }
        val buf = ByteBuffer.wrap(bytes)
        val magic = ByteArray(MAGIC.size)
        buf.get(magic)
        if (!magic.contentEquals(MAGIC)) {
            throw IOException("Invalid encrypted video magic header")
        }
        val version = buf.int
        if (version != VERSION) {
            throw IOException("Unsupported encrypted format version: $version")
        }
        val chunkSize = buf.int
        if (chunkSize <= 0) {
            throw IOException("Invalid chunk size: $chunkSize")
        }
        val plaintextLength = buf.long
        if (plaintextLength <= 0L) {
            throw IOException("Invalid plaintext length: $plaintextLength")
        }
        val noncePrefix = ByteArray(NONCE_PREFIX_SIZE)
        buf.get(noncePrefix)
        return VideoHeader(version, chunkSize, plaintextLength, noncePrefix)
    }

    fun encodeHeader(header: VideoHeader): ByteArray {
        return ByteBuffer.allocate(HEADER_SIZE)
            .put(MAGIC)
            .putInt(header.version)
            .putInt(header.chunkSize)
            .putLong(header.plaintextLength)
            .put(header.noncePrefix)
            .array()
    }

    /**
     * Verifies file integrity by checking header consistency, exact file length, and
     * authenticating every AES-256-GCM chunk tag across the entire encrypted file.
     */
    fun verifyEncryptedFile(file: File, dek: ByteArray): VideoHeader {
        require(dek.size == 32) { "DEK must be 256 bits" }
        if (!file.exists() || !file.isFile) {
            throw IOException("Encrypted file does not exist")
        }
        val keySpec = SecretKeySpec(dek, "AES")
        val cipher = Cipher.getInstance(TRANSFORMATION)

        RandomAccessFile(file, "r").use { raf ->
            val header = readHeader(raf)
            val expectedLen = header.expectedEncryptedFileSize()
            if (raf.length() != expectedLen) {
                throw IOException("Encrypted file size mismatch: expected $expectedLen, got ${raf.length()}")
            }
            val encryptedBuf = ByteArray(header.chunkSize + GCM_TAG_BYTES)
            for (chunkIndex in 0 until header.chunkCount) {
                val plainLen = chunkPlaintextLength(header, chunkIndex)
                val encLen = plainLen + GCM_TAG_BYTES
                raf.readFully(encryptedBuf, 0, encLen)
                val iv = buildChunkIv(header.noncePrefix, chunkIndex)
                val aad = buildChunkAad(chunkIndex, plainLen)
                cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))
                cipher.updateAAD(aad)
                val decrypted = cipher.doFinal(encryptedBuf, 0, encLen)
                Arrays.fill(decrypted, 0)
            }
            Arrays.fill(encryptedBuf, 0)
            return header
        }
    }

    fun readChunkPlaintext(
        raf: RandomAccessFile,
        header: VideoHeader,
        dek: ByteArray,
        chunkIndex: Int
    ): ByteArray {
        require(chunkIndex in 0 until header.chunkCount) { "Chunk index $chunkIndex out of bounds" }
        val plainLen = chunkPlaintextLength(header, chunkIndex)
        val encLen = plainLen + GCM_TAG_BYTES
        val fileOffset = HEADER_SIZE.toLong() + chunkIndex.toLong() * (header.chunkSize.toLong() + GCM_TAG_BYTES)

        val encrypted = ByteArray(encLen)
        raf.seek(fileOffset)
        raf.readFully(encrypted)

        val iv = buildChunkIv(header.noncePrefix, chunkIndex)
        val aad = buildChunkAad(chunkIndex, plainLen)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(dek, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(encrypted)
    }

    fun chunkPlaintextLength(header: VideoHeader, chunkIndex: Int): Int {
        val offset = chunkIndex.toLong() * header.chunkSize
        return minOf(header.chunkSize.toLong(), header.plaintextLength - offset).toInt()
    }

    fun encryptBytes(plaintext: ByteArray, key: ByteArray, aad: ByteArray? = null): ByteArray {
        require(key.size == 32) { "Key must be 256 bits" }
        val iv = ByteArray(GCM_IV_SIZE).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad != null) cipher.updateAAD(aad)
        val ct = cipher.doFinal(plaintext)
        return ByteArray(GCM_IV_SIZE + ct.size).apply {
            System.arraycopy(iv, 0, this, 0, GCM_IV_SIZE)
            System.arraycopy(ct, 0, this, GCM_IV_SIZE, ct.size)
        }
    }

    fun decryptBytes(blob: ByteArray, key: ByteArray, aad: ByteArray? = null): ByteArray {
        require(key.size == 32) { "Key must be 256 bits" }
        require(blob.size > GCM_IV_SIZE + GCM_TAG_BYTES) { "Encrypted payload too short" }
        val iv = blob.copyOfRange(0, GCM_IV_SIZE)
        val ct = blob.copyOfRange(GCM_IV_SIZE, blob.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad != null) cipher.updateAAD(aad)
        return cipher.doFinal(ct)
    }

    private fun buildChunkIv(noncePrefix: ByteArray, chunkIndex: Int): ByteArray {
        return ByteBuffer.allocate(GCM_IV_SIZE)
            .put(noncePrefix)
            .putInt(chunkIndex)
            .array()
    }

    private fun buildChunkAad(chunkIndex: Int, plaintextLen: Int): ByteArray {
        return ByteBuffer.allocate(12)
            .putLong(chunkIndex.toLong())
            .putInt(plaintextLen)
            .array()
    }
}
