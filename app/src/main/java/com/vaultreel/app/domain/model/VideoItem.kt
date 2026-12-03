package com.vaultreel.app.domain.model

import android.net.Uri

/**
 * Unified video item model representing both public device videos (MediaStore / SAF)
 * and encrypted private vault videos.
 */
data class VideoItem(
    val id: String,
    val uri: Uri,
    val displayName: String,
    val folderId: String,
    val folderName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedSeconds: Long,
    val dateModifiedSeconds: Long,
    val mimeType: String,
    val width: Int = 0,
    val height: Int = 0,
    val relativePath: String = "",
    val isPrivate: Boolean = false,
    val isFavorite: Boolean = false,
    val lastPositionMs: Long = 0L,
    val originalSourceUri: String? = null
) {
    val resolutionLabel: String
        get() = if (width > 0 && height > 0) "${width}x${height}" else "Unknown"

    val isPortrait: Boolean
        get() = height > width && width > 0
}
