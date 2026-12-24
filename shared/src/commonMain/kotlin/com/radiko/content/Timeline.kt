package com.radiko.content

import com.radiko.program.tokyoIsoTimestamp
import com.radiko.station.OnAirSong
import com.radiko.ui.screens.startInstant
import kotlinx.datetime.Instant

/** 时间轴的一条：一首歌，或者一段谈话。[start] 是绝对时刻（毫秒）。 */
internal sealed interface TimelineItem {
    val start: Long

    data class Song(override val start: Long, val song: OnAirSong) : TimelineItem
    data class Part(val chapter: Chapter) : TimelineItem {
        override val start: Long get() = chapter.start
    }
}

/**
 * 播出日志的歌和章节的谈话按时间排在一起。歌的时刻以播出日志为准：章节里的歌在有的台能差几十秒（12-23 对比过 126 首）。
 * 这个台没有播出日志时才用章节里的歌。
 */
internal fun buildTimeline(songs: List<OnAirSong>, chapters: List<Chapter>): List<TimelineItem> {
    val logged = songs.mapNotNull { song -> song.startInstant?.let { TimelineItem.Song(it.toEpochMilliseconds(), song) } }
    val rest = chapters.mapNotNull { chapter ->
        when {
            chapter.kind != ChapterKind.Music -> TimelineItem.Part(chapter)
            logged.isNotEmpty() || chapter.song == null -> null
            else -> TimelineItem.Song(
                chapter.start,
                OnAirSong(chapter.song.title, chapter.song.artist, chapter.song.imageUrl, tokyoIsoTimestamp(Instant.fromEpochMilliseconds(chapter.start))),
            )
        }
    }
    return (logged + rest).sortedWith(compareBy({ it.start }, { if (it is TimelineItem.Part) 0 else 1 }))
}
