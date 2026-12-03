package com.vaultreel.app.data.local.scanner

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.vaultreel.app.data.local.db.SafFolderEntity
import com.vaultreel.app.domain.model.VideoItem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DeviceVideoScanner @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val contentResolver: ContentResolver = context.contentResolver

    fun observeMediaStoreChanges(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        contentResolver.registerContentObserver(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            true,
            observer
        )
        trySend(Unit)
        awaitClose {
            contentResolver.unregisterContentObserver(observer)
        }
    }

    suspend fun queryMediaStoreVideos(): List<VideoItem> = withContext(Dispatchers.IO) {
        val videos = mutableListOf<VideoItem>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }

        val projection = buildList {
            add(MediaStore.Video.Media._ID)
            add(MediaStore.Video.Media.DISPLAY_NAME)
            add(MediaStore.Video.Media.BUCKET_ID)
            add(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            add(MediaStore.Video.Media.DURATION)
            add(MediaStore.Video.Media.SIZE)
            add(MediaStore.Video.Media.DATE_ADDED)
            add(MediaStore.Video.Media.DATE_MODIFIED)
            add(MediaStore.Video.Media.MIME_TYPE)
            add(MediaStore.Video.Media.WIDTH)
            add(MediaStore.Video.Media.HEIGHT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Video.Media.RELATIVE_PATH)
            } else {
                @Suppress("DEPRECATION")
                add(MediaStore.Video.Media.DATA)
            }
        }.toTypedArray()

        val sortOrder = "${MediaStore.Video.Media.DATE_MODIFIED} DESC"

        try {
            contentResolver.query(collection, projection, null, null, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val bucketIdCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_ID)
                val bucketNameCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                val durationCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
                val sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
                val addedCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_ADDED)
                val modifiedCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_MODIFIED)
                val mimeCol = cursor.getColumnIndex(MediaStore.Video.Media.MIME_TYPE)
                val widthCol = cursor.getColumnIndex(MediaStore.Video.Media.WIDTH)
                val heightCol = cursor.getColumnIndex(MediaStore.Video.Media.HEIGHT)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
                } else {
                    @Suppress("DEPRECATION")
                    cursor.getColumnIndex(MediaStore.Video.Media.DATA)
                }

                while (cursor.moveToNext()) {
                    val mediaId = cursor.getLong(idCol)
                    val sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    if (sizeBytes <= 0L) continue

                    val displayName = cursor.getString(nameCol) ?: "video_$mediaId"
                    val bucketId = if (bucketIdCol >= 0) cursor.getString(bucketIdCol) else null
                    val bucketName = if (bucketNameCol >= 0) cursor.getString(bucketNameCol) else null
                    val relPath = if (relPathCol >= 0) cursor.getString(relPathCol) ?: "" else ""

                    // Never expose anything inside our own app sandbox
                    if (relPath.contains(context.packageName, ignoreCase = true)) continue

                    val folderId = "ms_${bucketId ?: "root"}"
                    val folderName = bucketName?.takeIf { it.isNotBlank() } ?: "Device Storage"
                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        mediaId
                    )

                    videos.add(
                        VideoItem(
                            id = "ms_$mediaId",
                            uri = contentUri,
                            displayName = displayName,
                            folderId = folderId,
                            folderName = folderName,
                            durationMs = if (durationCol >= 0) cursor.getLong(durationCol).coerceAtLeast(0L) else 0L,
                            sizeBytes = sizeBytes,
                            dateAddedSeconds = if (addedCol >= 0) cursor.getLong(addedCol) else 0L,
                            dateModifiedSeconds = if (modifiedCol >= 0) cursor.getLong(modifiedCol) else 0L,
                            mimeType = (if (mimeCol >= 0) cursor.getString(mimeCol) else null) ?: "video/*",
                            width = if (widthCol >= 0) cursor.getInt(widthCol) else 0,
                            height = if (heightCol >= 0) cursor.getInt(heightCol) else 0,
                            relativePath = relPath,
                            isPrivate = false
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            // Storage permission not granted yet
        }
        videos
    }

    suspend fun querySafFolderVideos(safFolders: List<SafFolderEntity>): List<VideoItem> =
        withContext(Dispatchers.IO) {
            val result = mutableListOf<VideoItem>()
            for (folder in safFolders) {
                val treeUri = Uri.parse(folder.treeUri)
                try {
                    val docTree = DocumentFile.fromTreeUri(context, treeUri) ?: continue
                    if (!docTree.exists() || !docTree.canRead()) continue

                    val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
                    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
                    val projection = arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE,
                        DocumentsContract.Document.COLUMN_LAST_MODIFIED
                    )

                    contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                        val docIdCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                        val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                        val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                        val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                        while (cursor.moveToNext()) {
                            val mime = cursor.getString(mimeCol) ?: ""
                            if (!mime.startsWith("video/")) continue
                            val docId = cursor.getString(docIdCol) ?: continue
                            val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                            if (size <= 0L) continue
                            val name = cursor.getString(nameCol) ?: "video"
                            val lastModSec = if (modCol >= 0) cursor.getLong(modCol) / 1000L else 0L
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)

                            result.add(
                                VideoItem(
                                    id = "saf_${docUri.toString().hashCode().toUInt()}",
                                    uri = docUri,
                                    displayName = name,
                                    folderId = folder.folderId,
                                    folderName = folder.displayName,
                                    durationMs = 0L,
                                    sizeBytes = size,
                                    dateAddedSeconds = lastModSec,
                                    dateModifiedSeconds = lastModSec,
                                    mimeType = mime,
                                    relativePath = "SAF/${folder.displayName}",
                                    isPrivate = false
                                )
                            )
                        }
                    }
                } catch (_: Exception) {
                    // Skip inaccessible or revoked SAF folder gracefully
                }
            }
            result
        }

    suspend fun enrichVideoMetadata(uri: Uri): Triple<Long, Int, Int> = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            Triple(dur, w, h)
        } catch (_: Exception) {
            Triple(0L, 0, 0)
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    suspend fun isUriAccessible(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
    }
}
