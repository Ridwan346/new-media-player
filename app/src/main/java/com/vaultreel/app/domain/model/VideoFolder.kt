package com.vaultreel.app.domain.model

import android.net.Uri

/**
 * Represents a normal device video folder discovered via MediaStore or linked via SAF.
 */
data class VideoFolder(
    val id: String,
    val name: String,
    val videoCount: Int,
    val totalSizeBytes: Long,
    val latestModifiedSeconds: Long,
    val thumbnailVideoUri: Uri?,
    val isSafFolder: Boolean = false,
    val safTreeUri: Uri? = null,
    val lastWatchedVideoId: String? = null
)
