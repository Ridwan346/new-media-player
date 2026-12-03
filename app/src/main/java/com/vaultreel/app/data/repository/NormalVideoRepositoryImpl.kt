package com.vaultreel.app.data.repository

import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.vaultreel.app.data.local.db.FolderStateDao
import com.vaultreel.app.data.local.db.FolderStateEntity
import com.vaultreel.app.data.local.db.SafFolderDao
import com.vaultreel.app.data.local.db.SafFolderEntity
import com.vaultreel.app.data.local.db.VideoStateDao
import com.vaultreel.app.data.local.db.VideoStateEntity
import com.vaultreel.app.data.local.scanner.DeviceVideoScanner
import com.vaultreel.app.domain.model.VideoFolder
import com.vaultreel.app.domain.model.VideoItem
import com.vaultreel.app.domain.repository.SourceDeleteOutcome
import com.vaultreel.app.domain.repository.VideoRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(FlowPreview::class)
@Singleton
class NormalVideoRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val scanner: DeviceVideoScanner,
    private val videoStateDao: VideoStateDao,
    private val folderStateDao: FolderStateDao,
    private val safFolderDao: SafFolderDao
) : VideoRepository {

    private val contentResolver: ContentResolver = context.contentResolver
    private val manualRefreshTrigger = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    private val rawScannedVideosFlow: Flow<List<VideoItem>> = combine(
        scanner.observeMediaStoreChanges().debounce(300L),
        safFolderDao.observeAll(),
        manualRefreshTrigger.onStart { emit(Unit) }
    ) { _, safFolders, _ ->
        val mediaVideos = scanner.queryMediaStoreVideos()
        val safVideos = scanner.querySafFolderVideos(safFolders)
        mediaVideos + safVideos
    }

    private val enrichedNormalVideosFlow: Flow<List<VideoItem>> = combine(
        rawScannedVideosFlow,
        videoStateDao.observeAll()
    ) { rawVideos, states ->
        val stateMap = states.associateBy { it.videoId }
        rawVideos.map { item ->
            val st = stateMap[item.id]
            if (st != null) {
                item.copy(
                    isFavorite = st.isFavorite,
                    lastPositionMs = st.lastPositionMs
                )
            } else {
                item
            }
        }
    }

    override fun observeFolders(): Flow<List<VideoFolder>> = combine(
        enrichedNormalVideosFlow,
        safFolderDao.observeAll(),
        folderStateDao.observeAll()
    ) { videos, safFolders, folderStates ->
        val folderStateMap = folderStates.associateBy { it.folderId }
        val safById = safFolders.associateBy { it.folderId }
        val grouped = videos.groupBy { it.folderId }

        val foldersFromVideos = grouped.map { (folderId, folderVideos) ->
            val sortedLatest = folderVideos.sortedByDescending { it.dateModifiedSeconds }
            val safEntity = safById[folderId]
            VideoFolder(
                id = folderId,
                name = safEntity?.displayName ?: sortedLatest.first().folderName,
                videoCount = folderVideos.size,
                totalSizeBytes = folderVideos.sumOf { it.sizeBytes },
                latestModifiedSeconds = sortedLatest.firstOrNull()?.dateModifiedSeconds ?: 0L,
                thumbnailVideoUri = sortedLatest.firstOrNull()?.uri,
                isSafFolder = safEntity != null,
                safTreeUri = safEntity?.treeUri?.let(Uri::parse),
                lastWatchedVideoId = folderStateMap[folderId]?.lastWatchedVideoId
            )
        }

        // Also keep empty linked SAF folders visible so user knows they are linked
        val existingIds = foldersFromVideos.map { it.id }.toSet()
        val emptySafFolders = safFolders
            .filter { it.folderId !in existingIds }
            .map { saf ->
                VideoFolder(
                    id = saf.folderId,
                    name = saf.displayName,
                    videoCount = 0,
                    totalSizeBytes = 0L,
                    latestModifiedSeconds = saf.addedAtMs / 1000L,
                    thumbnailVideoUri = null,
                    isSafFolder = true,
                    safTreeUri = Uri.parse(saf.treeUri),
                    lastWatchedVideoId = folderStateMap[saf.folderId]?.lastWatchedVideoId
                )
            }

        (foldersFromVideos + emptySafFolders).sortedByDescending { it.latestModifiedSeconds }
    }

    override fun observeVideosInFolder(folderId: String): Flow<List<VideoItem>> {
        return enrichedNormalVideosFlow.map { list ->
            list.filter { it.folderId == folderId }
        }
    }

    override fun observeAllNormalVideos(): Flow<List<VideoItem>> = enrichedNormalVideosFlow

    override fun observeFavoriteVideos(): Flow<List<VideoItem>> {
        return enrichedNormalVideosFlow.map { list -> list.filter { it.isFavorite } }
    }

    override suspend fun refreshMediaCatalog() {
        manualRefreshTrigger.tryEmit(Unit)
    }

    override suspend fun addSafFolder(treeUri: Uri): Result<VideoFolder> = withContext(Dispatchers.IO) {
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            try {
                contentResolver.takePersistableUriPermission(treeUri, flags)
            } catch (_: SecurityException) {
                contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }

            val doc = DocumentFile.fromTreeUri(context, treeUri)
            val name = doc?.name?.takeIf { it.isNotBlank() } ?: "Linked Folder"
            val folderId = "saf_tree_${treeUri.toString().hashCode().toUInt()}"
            val entity = SafFolderEntity(
                folderId = folderId,
                treeUri = treeUri.toString(),
                displayName = name,
                addedAtMs = System.currentTimeMillis()
            )
            safFolderDao.upsert(entity)
            manualRefreshTrigger.tryEmit(Unit)

            VideoFolder(
                id = folderId,
                name = name,
                videoCount = 0,
                totalSizeBytes = 0L,
                latestModifiedSeconds = entity.addedAtMs / 1000L,
                thumbnailVideoUri = null,
                isSafFolder = true,
                safTreeUri = treeUri
            )
        }
    }

    override suspend fun removeSafFolder(folderId: String) {
        safFolderDao.deleteById(folderId)
        manualRefreshTrigger.tryEmit(Unit)
    }

    override suspend fun getVideoById(videoId: String): VideoItem? {
        val current = scanner.queryMediaStoreVideos() +
            scanner.querySafFolderVideos(safFolderDao.getAll())
        val item = current.find { it.id == videoId } ?: return null
        val state = videoStateDao.getById(videoId)
        return item.copy(
            isFavorite = state?.isFavorite ?: false,
            lastPositionMs = state?.lastPositionMs ?: 0L
        )
    }

    override suspend fun isVideoAccessible(uri: Uri): Boolean = scanner.isUriAccessible(uri)

    override suspend fun toggleFavorite(videoId: String) {
        val existing = videoStateDao.getById(videoId)
        val next = VideoStateEntity(
            videoId = videoId,
            isFavorite = !(existing?.isFavorite ?: false),
            lastPositionMs = existing?.lastPositionMs ?: 0L,
            lastWatchedAtMs = existing?.lastWatchedAtMs ?: System.currentTimeMillis()
        )
        videoStateDao.upsert(next)
    }

    override suspend fun savePlaybackPosition(videoId: String, positionMs: Long) {
        val existing = videoStateDao.getById(videoId)
        if (existing == null) {
            videoStateDao.upsert(
                VideoStateEntity(
                    videoId = videoId,
                    isFavorite = false,
                    lastPositionMs = positionMs,
                    lastWatchedAtMs = System.currentTimeMillis()
                )
            )
        } else {
            videoStateDao.updatePosition(videoId, positionMs, System.currentTimeMillis())
        }
    }

    override suspend fun getPlaybackPosition(videoId: String): Long {
        return videoStateDao.getById(videoId)?.lastPositionMs ?: 0L
    }

    override suspend fun saveFolderLastWatched(folderId: String, videoId: String) {
        folderStateDao.upsert(
            FolderStateEntity(
                folderId = folderId,
                lastWatchedVideoId = videoId,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    override suspend fun getFolderLastWatched(folderId: String): String? {
        return folderStateDao.getLastWatched(folderId)
    }

    override suspend fun prepareSourceDelete(uris: List<Uri>): SourceDeleteOutcome =
        withContext(Dispatchers.IO) {
            if (uris.isEmpty()) return@withContext SourceDeleteOutcome.DeletedDirectly(0)

            val mediaUris = uris.filter { it.authority == MediaStore.AUTHORITY }
            val otherUris = uris.filter { it.authority != MediaStore.AUTHORITY }
            var deletedCount = 0

            // Delete SAF / document URIs directly if writable
            for (uri in otherUris) {
                try {
                    if (DocumentsContract.isDocumentUri(context, uri) &&
                        DocumentsContract.deleteDocument(contentResolver, uri)
                    ) {
                        deletedCount++
                    } else if (contentResolver.delete(uri, null, null) > 0) {
                        deletedCount++
                    }
                } catch (_: Exception) {
                }
            }

            if (mediaUris.isEmpty()) {
                manualRefreshTrigger.tryEmit(Unit)
                return@withContext if (deletedCount > 0) {
                    SourceDeleteOutcome.DeletedDirectly(deletedCount)
                } else {
                    SourceDeleteOutcome.Failed("Source file permission does not allow deletion; please delete manually from your file manager.")
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                return@withContext try {
                    val pendingIntent = MediaStore.createDeleteRequest(contentResolver, mediaUris)
                    SourceDeleteOutcome.NeedsSystemConfirmation(pendingIntent.intentSender)
                } catch (e: Exception) {
                    SourceDeleteOutcome.Failed(e.localizedMessage ?: "Failed to create system delete request")
                }
            }

            // Android 8 - 10 fallback
            for (uri in mediaUris) {
                try {
                    deletedCount += contentResolver.delete(uri, null, null)
                } catch (sec: SecurityException) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
                        return@withContext SourceDeleteOutcome.NeedsSystemConfirmation(
                            sec.userAction.actionIntent.intentSender
                        )
                    }
                    return@withContext SourceDeleteOutcome.Failed(
                        sec.localizedMessage ?: "Storage delete permission required"
                    )
                }
            }

            manualRefreshTrigger.tryEmit(Unit)
            SourceDeleteOutcome.DeletedDirectly(deletedCount)
        }
}
