package com.vaultreel.app.ui.common

import com.vaultreel.app.domain.model.SortOption
import com.vaultreel.app.domain.model.VideoItem
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.log10
import kotlin.math.pow

object Formatters {
    fun formatDuration(durationMs: Long): String {
        if (durationMs <= 0L) return "00:00"
        val totalSeconds = TimeUnit.MILLISECONDS.toSeconds(durationMs)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceIn(0, units.lastIndex)
        val value = bytes / 1024.0.pow(digitGroups.toDouble())
        return String.format(Locale.US, if (digitGroups >= 2) "%.1f %s" else "%.0f %s", value, units[digitGroups])
    }

    fun formatTimestampSeconds(epochSeconds: Long): String {
        if (epochSeconds <= 0L) return "Unknown"
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            .format(Date(epochSeconds * 1000L))
    }

    fun formatCountdown(ms: Long): String {
        val totalSec = ((ms + 999L) / 1000L).coerceAtLeast(0L)
        val min = totalSec / 60
        val sec = totalSec % 60
        return String.format(Locale.US, "%02d:%02d", min, sec)
    }
}

object VideoSorter {
    fun filterAndSort(
        videos: List<VideoItem>,
        query: String,
        sortOption: SortOption
    ): List<VideoItem> {
        val trimmed = query.trim()
        val filtered = if (trimmed.isEmpty()) {
            videos
        } else {
            videos.filter { it.displayName.contains(trimmed, ignoreCase = true) }
        }
        return when (sortOption) {
            SortOption.NAME_ASC -> filtered.sortedBy { it.displayName.lowercase(Locale.ROOT) }
            SortOption.NAME_DESC -> filtered.sortedByDescending { it.displayName.lowercase(Locale.ROOT) }
            SortOption.DATE_DESC -> filtered.sortedByDescending { it.dateModifiedSeconds }
            SortOption.DATE_ASC -> filtered.sortedBy { it.dateModifiedSeconds }
            SortOption.SIZE_DESC -> filtered.sortedByDescending { it.sizeBytes }
            SortOption.SIZE_ASC -> filtered.sortedBy { it.sizeBytes }
            SortOption.DURATION_DESC -> filtered.sortedByDescending { it.durationMs }
            SortOption.DURATION_ASC -> filtered.sortedBy { it.durationMs }
        }
    }
}
