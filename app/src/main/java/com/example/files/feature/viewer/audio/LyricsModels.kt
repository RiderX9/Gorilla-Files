package com.example.files.feature.viewer.audio

data class WordTimestamp(
    val word: String,
    val startMs: Long,
    val endMs: Long,
)

data class LyricsEntry(
    val timeMs: Long,
    val text: String,
    val wordTimings: List<WordTimestamp>? = null,
) : Comparable<LyricsEntry> {
    override fun compareTo(other: LyricsEntry): Int = timeMs.compareTo(other.timeMs)
}
