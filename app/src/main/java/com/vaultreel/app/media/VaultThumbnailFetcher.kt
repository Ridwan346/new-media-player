package com.vaultreel.app.media

import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import com.vaultreel.app.domain.repository.VaultRepository
import okio.Buffer
import javax.inject.Inject

/**
 * Marker model passed to Coil when displaying an encrypted Private Vault thumbnail.
 */
data class VaultThumbnailModel(val videoId: String)

/**
 * Decrypts encrypted `.vrthumb` images purely in memory when the vault is unlocked.
 */
class VaultThumbnailFetcher(
    private val model: VaultThumbnailModel,
    private val options: Options,
    private val vaultRepository: VaultRepository
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
        val bytes = vaultRepository.getDecryptedThumbnailBytes(model.videoId) ?: return null
        val buffer = Buffer().write(bytes)
        return SourceResult(
            source = ImageSource(buffer, options.context),
            mimeType = "image/jpeg",
            dataSource = DataSource.MEMORY
        )
    }

    class Factory @Inject constructor(
        private val vaultRepository: VaultRepository
    ) : Fetcher.Factory<VaultThumbnailModel> {
        override fun create(
            data: VaultThumbnailModel,
            options: Options,
            imageLoader: ImageLoader
        ): Fetcher {
            return VaultThumbnailFetcher(data, options, vaultRepository)
        }
    }
}
