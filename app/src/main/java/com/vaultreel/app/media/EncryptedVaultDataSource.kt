package com.vaultreel.app.media

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import com.vaultreel.app.data.security.ChunkedAesGcmCipher
import com.vaultreel.app.domain.repository.VaultRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.runBlocking
import java.io.EOFException
import java.io.IOException
import java.io.RandomAccessFile
import java.util.Arrays
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Custom seekable Media3 [DataSource] for encrypted private videos (`vault://media/<videoId>`).
 * Decrypts only the single requested 512 KiB chunk in RAM and zeroes all decrypted buffers on close.
 * Never writes unencrypted video data to disk.
 */
@UnstableApi
class EncryptedVaultDataSource(
    private val vaultRepository: VaultRepository
) : BaseDataSource(/* isNetwork = */ false) {

    private var uri: Uri? = null
    private var raf: RandomAccessFile? = null
    private var header: ChunkedAesGcmCipher.VideoHeader? = null
    private var dek: ByteArray? = null

    private var position: Long = 0L
    private var bytesRemaining: Long = 0L
    private var opened: Boolean = false

    private var cachedChunkIndex: Int = -1
    private var cachedChunkPlain: ByteArray? = null

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)

        val videoId = dataSpec.uri.lastPathSegment
            ?: throw IOException("Missing private video ID in URI: ${dataSpec.uri}")

        val resolvedDek = runBlocking { vaultRepository.getDecryptedFileKey(videoId) }
            ?: throw IOException("Vault is locked or video key unavailable for $videoId")
        val file = runBlocking { vaultRepository.getEncryptedMediaFile(videoId) }
            ?: throw IOException("Encrypted media file missing for $videoId")

        try {
            val accessFile = RandomAccessFile(file, "r")
            val parsedHeader = ChunkedAesGcmCipher.readHeader(accessFile)
            if (dataSpec.position < 0 || dataSpec.position > parsedHeader.plaintextLength) {
                accessFile.close()
                throw EOFException("Requested position ${dataSpec.position} exceeds length ${parsedHeader.plaintextLength}")
            }
            dek = resolvedDek
            raf = accessFile
            header = parsedHeader
            position = dataSpec.position
            val remainingInFile = parsedHeader.plaintextLength - position
            bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                minOf(dataSpec.length, remainingInFile)
            } else {
                remainingInFile
            }
            opened = true
            transferStarted(dataSpec)
            return bytesRemaining
        } catch (e: Exception) {
            Arrays.fill(resolvedDek, 0)
            closeQuietly()
            if (e is IOException) throw e
            throw IOException("Failed to open encrypted vault video", e)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

        val hdr = header ?: throw IOException("DataSource not opened")
        val key = dek ?: throw IOException("Vault key cleared")
        val accessFile = raf ?: throw IOException("File closed")

        val toRead = minOf(length.toLong(), bytesRemaining).toInt()
        val chunkIndex = (position / hdr.chunkSize).toInt()
        val offsetInChunk = (position % hdr.chunkSize).toInt()

        if (chunkIndex != cachedChunkIndex || cachedChunkPlain == null) {
            cachedChunkPlain?.let { Arrays.fill(it, 0) }
            cachedChunkPlain = ChunkedAesGcmCipher.readChunkPlaintext(accessFile, hdr, key, chunkIndex)
            cachedChunkIndex = chunkIndex
        }

        val chunkBytes = cachedChunkPlain!!
        val availableInChunk = chunkBytes.size - offsetInChunk
        if (availableInChunk <= 0) return C.RESULT_END_OF_INPUT

        val bytesToCopy = minOf(toRead, availableInChunk)
        System.arraycopy(chunkBytes, offsetInChunk, buffer, offset, bytesToCopy)

        position += bytesToCopy
        bytesRemaining -= bytesToCopy
        bytesTransferred(bytesToCopy)
        return bytesToCopy
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        closeQuietly()
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private fun closeQuietly() {
        cachedChunkPlain?.let { Arrays.fill(it, 0) }
        cachedChunkPlain = null
        cachedChunkIndex = -1
        dek?.let { Arrays.fill(it, 0) }
        dek = null
        header = null
        try {
            raf?.close()
        } catch (_: IOException) {
        } finally {
            raf = null
        }
    }
}

/**
 * Unified DataSource.Factory that routes `vault://` URIs to [EncryptedVaultDataSource]
 * and all standard device URIs (`content://`, `file://`) to [DefaultDataSource].
 */
@UnstableApi
@Singleton
class VaultRoutingDataSourceFactory @Inject constructor(
    @ApplicationContext private val context: Context,
    private val vaultRepository: VaultRepository
) : DataSource.Factory {

    private val defaultFactory = DefaultDataSource.Factory(context)

    override fun createDataSource(): DataSource {
        val standardDataSource = defaultFactory.createDataSource()
        val vaultDataSource = EncryptedVaultDataSource(vaultRepository)
        return object : DataSource {
            private var active: DataSource? = null

            override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
                standardDataSource.addTransferListener(transferListener)
                vaultDataSource.addTransferListener(transferListener)
            }

            override fun open(dataSpec: DataSpec): Long {
                active = if (dataSpec.uri.scheme == VAULT_SCHEME) {
                    vaultDataSource
                } else {
                    standardDataSource
                }
                return active!!.open(dataSpec)
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                return active?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
            }

            override fun getUri(): Uri? = active?.uri

            override fun close() {
                try {
                    active?.close()
                } finally {
                    active = null
                }
            }
        }
    }

    companion object {
        const val VAULT_SCHEME = "vault"
        fun buildVaultVideoUri(videoId: String): Uri = Uri.parse("$VAULT_SCHEME://media/$videoId")
    }
}
