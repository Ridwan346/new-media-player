package com.vaultreel.app.ui.common

import android.net.Uri
import com.vaultreel.app.domain.model.SortOption
import com.vaultreel.app.domain.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VideoSorterAndFormattersTest {

    private fun sampleVideos(): List<VideoItem> = listOf(
        VideoItem(
            id = "1",
            uri = Uri.parse("content://media/external/video/media/1"),
            displayName = "zeta_clip.mp4",
            folderId = "f1",
            folderName = "Camera",
            durationMs = 15_000L,
            sizeBytes = 5_000_000L,
            dateAddedSeconds = 100L,
            dateModifiedSeconds = 100L,
            mimeType = "video/mp4"
        ),
        VideoItem(
            id = "2",
            uri = Uri.parse("content://media/external/video/media/2"),
            displayName = "alpha_movie.mkv",
            folderId = "f1",
            folderName = "Camera",
            durationMs = 90_000L,
            sizeBytes = 2_000_000L,
            dateAddedSeconds = 300L,
            dateModifiedSeconds = 300L,
            mimeType = "video/x-matroska"
        ),
        VideoItem(
            id = "3",
            uri = Uri.parse("content://media/external/video/media/3"),
            displayName = "beta_vlog.webm",
            folderId = "f1",
            folderName = "Camera",
            durationMs = 45_000L,
            sizeBytes = 12_000_000L,
            dateAddedSeconds = 200L,
            dateModifiedSeconds = 200L,
            mimeType = "video/webm"
        )
    )

    @Test
    fun filterAndSort_handlesSearchAndAllSortOptions() {
        val list = sampleVideos()

        assertEquals(
            listOf("alpha_movie.mkv", "beta_vlog.webm", "zeta_clip.mp4"),
            VideoSorter.filterAndSort(list, "", SortOption.NAME_ASC).map { it.displayName }
        )
        assertEquals(
            listOf("alpha_movie.mkv", "beta_vlog.webm", "zeta_clip.mp4"),
            VideoSorter.filterAndSort(list, "", SortOption.DATE_DESC).map { it.displayName }
        )
        assertEquals(
            listOf("beta_vlog.webm", "zeta_clip.mp4", "alpha_movie.mkv"),
            VideoSorter.filterAndSort(list, "", SortOption.SIZE_DESC).map { it.displayName }
        )
        assertEquals(
            listOf("alpha_movie.mkv", "beta_vlog.webm", "zeta_clip.mp4"),
            VideoSorter.filterAndSort(list, "", SortOption.DURATION_DESC).map { it.displayName }
        )

        val searched = VideoSorter.filterAndSort(list, "MKV", SortOption.NAME_ASC)
        assertEquals(1, searched.size)
        assertEquals("alpha_movie.mkv", searched.first().displayName)
    }

    @Test
    fun formatters_formatDurationsSizesAndCountdowns() {
        assertEquals("00:00", Formatters.formatDuration(0L))
        assertEquals("01:05", Formatters.formatDuration(65_000L))
        assertEquals("1:01:05", Formatters.formatDuration(3_665_000L))
        assertEquals("00:30", Formatters.formatCountdown(30_000L))
        assertEquals("2.0 MB", Formatters.formatFileSize(2L * 1024L * 1024L))
    }
}
