package com.vaultreel.app.media

import android.media.MediaDataSource
import com.vaultreel.app.data.security.ChunkedAesGcmCipher
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.Arrays

/**
 * In-memory [MediaDataSource] implementation allowing [android.media.MediaMetadataRetriever]
 * to verify playback decodability and extract a thumbnail frame directly from an encrypted `.vrenc`
 * file without creating any unencrypted temporary file on disk.
 */
class EncryptedMediaDataSource(
    encryptedFile: File,
    dek: ByteArray
) : MediaDataSource() {

    private val raf = RandomAccessFile(encryptedFile, "r")
    private val header = ChunkedAesGcmCipher.readHeader(raf)
    private val keyCopy = dek.copyOf()

    private var cachedChunkIndex = -1
    private var cachedChunkPlain: ByteArray? = null
    private val lock = Any()

    override fun getSize(): Long = header.plaintextLength

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size <= 0) return 0
        if (position < 0 || position >= header.plaintextLength) return -1

        synchronized(lock) {
            var totalRead = 0
            var currentPos = position
            val maxToRead = minOf(size.toLong(), header.plaintextLength - position).toInt()

            while (totalRead < maxToRead) {
                val chunkIndex = (currentPos / header.chunkSize).toInt()
                val offsetInChunk = (currentPos % header.chunkSize).toInt()

                if (chunkIndex != cachedChunkIndex || cachedChunkPlain == null) {
                    cachedChunkPlain?.let { Arrays.fill(it, 0) }
                    cachedChunkPlain = try {
                        ChunkedAesGcmCipher.readChunkPlaintext(raf, header, keyCopy, chunkIndex)
                    } catch (e: Exception) {
                        throw IOException("Decryption failed at chunk $chunkIndex", e)
                    }
                    cachedChunkIndex = chunkIndex
                }

                val chunk = cachedChunkPlain!!
                val avail = chunk.size - offsetInChunk
                if (avail <= 0) break

                val copyLen = minOf(maxToRead - totalRead, avail)
                System.arraycopy(chunk, offsetInChunk, buffer, offset + totalRead, copyLen)
                totalRead += copyLen
                currentPos += copyLen
            }
            return if (totalRead == 0) -1 else totalRead
        }
    }

    override fun close() {
        synchronized(lock) {
            cachedChunkPlain?.let { Arrays.fill(it, 0) }
            cachedChunkPlain = null
            cachedChunkIndex = -1
            Arrays.fill(keyCopy, 0)
            try {
                raf.close()
            } catch (_: IOException) {
            }
        }
    }
}
