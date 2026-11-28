package com.example.files

import com.example.files.core.common.FileCategoryClassifier
import com.example.files.core.common.FileFormatters
import com.example.files.core.common.NaturalOrderComparator
import com.example.files.domain.model.FileCategory
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class FileUtilsAndSortingTest {

    @Test
    fun `natural order comparator sorts numbers numerically`() {
        val list = listOf("file10.txt", "file2.txt", "file1.txt", "file20.txt")
        val sorted = list.sortedWith { a, b -> NaturalOrderComparator.compare(a, b) }

        assertEquals(listOf("file1.txt", "file2.txt", "file10.txt", "file20.txt"), sorted)
    }

    @Test
    fun `file category classifier categorizes common extensions correctly`() {
        assertEquals(FileCategory.IMAGES, FileCategoryClassifier.classify("photo.jpg"))
        assertEquals(FileCategory.IMAGES, FileCategoryClassifier.classify("banner.png"))
        assertEquals(FileCategory.VIDEOS, FileCategoryClassifier.classify("movie.mp4"))
        assertEquals(FileCategory.VIDEOS, FileCategoryClassifier.classify("clip.mkv"))
        assertEquals(FileCategory.AUDIO, FileCategoryClassifier.classify("song.mp3"))
        assertEquals(FileCategory.AUDIO, FileCategoryClassifier.classify("track.flac"))
        assertEquals(FileCategory.DOCUMENTS, FileCategoryClassifier.classify("report.pdf"))
        assertEquals(FileCategory.DOCUMENTS, FileCategoryClassifier.classify("sheet.xlsx"))
        assertEquals(FileCategory.ARCHIVES, FileCategoryClassifier.classify("backup.zip"))
        assertEquals(FileCategory.ARCHIVES, FileCategoryClassifier.classify("archive.7z"))
        assertEquals(FileCategory.ARCHIVES, FileCategoryClassifier.classify("archive.tar.gz"))
        assertEquals(FileCategory.APPS, FileCategoryClassifier.classify("base.apk"))
        assertEquals(FileCategory.TEXT, FileCategoryClassifier.classify("readme.md"))
        assertEquals(FileCategory.TEXT, FileCategoryClassifier.classify("code.kt"))
    }

    @Test
    fun `file size formatting formats bytes and gigabytes cleanly`() {
        assertEquals("0 B", FileFormatters.formatBytes(0L))
        assertEquals("512 B", FileFormatters.formatBytes(512L))
        assertEquals("1 KB", FileFormatters.formatBytes(1000L))
        assertEquals("1.5 MB", FileFormatters.formatBytes(1_500_000L))
        assertEquals("2 GB", FileFormatters.formatBytes(2_000_000_000L))
    }

    @Test
    fun `duration formatting formats seconds and minutes correctly`() {
        assertEquals("0:00", FileFormatters.formatDurationMmSs(0L))
        assertEquals("0:45", FileFormatters.formatDurationMmSs(45_000L))
        assertEquals("3:25", FileFormatters.formatDurationMmSs(205_000L))
        assertEquals("1:15:30", FileFormatters.formatDurationMmSs(4530_000L))
    }
}
