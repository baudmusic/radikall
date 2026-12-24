package com.radiko.ui.screens

import androidx.compose.ui.unit.dp
import com.radiko.content.Chapter
import com.radiko.content.ChapterKind
import com.radiko.i18n.AppLocalizer
import com.radiko.program.ProgramStatus
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.settings.AppLanguage
import com.radiko.station.OnAirSong
import com.radiko.station.ProgramEntry
import com.radiko.subtitles.engine.MusicSpan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerPageModelTest {
    private fun program(start: String, end: String, title: String = "P$start", timefree: Boolean = true) = ProgramEntry(
        stationId = "FMJ",
        title = title,
        description = "",
        performer = null,
        startAt = start,
        endAt = end,
        info = null,
        imageUrl = null,
        url = null,
        timefreeAvailable = timefree,
    )

    private fun song(stamp: String, title: String = "S$stamp") =
        OnAirSong(title = title, artist = "A", imageUrl = null, stampDate = stamp)

    private fun at(compact: String) = parseTokyoCompactTimestamp(compact)!!

    @Test
    fun playerPageUsesCalendarClock() {
        assertEquals("14:34", calendarClock("20261122143400"))
        assertEquals("00:30", calendarClock("20261123003000"))
        assertEquals("20261122143400", song("2026-11-22T14:34:00+09:00").startCompact)
    }

    @Test
    fun songTicksAreStartPositionsInsideTheProgram() {
        val part2 = program("20261122140000", "20261122150000")
        val songs = listOf(
            song("2026-11-22T14:14:00+09:00"),
            song("2026-11-22T14:30:00+09:00"),
            song("2026-11-22T13:57:00+09:00"),
        )
        val inProgram = songsIn(part2, songs)
        assertEquals(listOf("20261122141400", "20261122143000"), inProgram.map { it.startCompact })
        val ticks = songTicks(part2, inProgram)
        assertEquals(2, ticks.size)
        assertEquals(14f / 60f, ticks[0], 0.001f)
        assertEquals(0.5f, ticks[1], 0.001f)
    }

    @Test
    fun songsThatHaveNotStartedYetAreLeftOut() {
        val part2 = program("20261122140000", "20261122150000")
        val songs = listOf(song("2026-11-22T14:14:00+09:00"), song("2026-11-22T14:40:00+09:00"))
        assertEquals(1, songsIn(part2, songs, now = at("20261122143800")).size)
    }

    @Test
    fun broadcastLogShowsOneBeforeAndTwoAfter() {
        val programs = listOf(
            program("20261122120000", "20261122130000"),
            program("20261122130000", "20261122140000"),
            program("20261122140000", "20261122150000"),
            program("20261122150000", "20261122160000"),
            program("20261122160000", "20261122170000"),
            program("20261122170000", "20261122180000"),
        )
        val songs = listOf(song("2026-11-22T13:02:00+09:00"), song("2026-11-22T14:14:00+09:00"))
        val log = broadcastLogPrograms(programs.shuffled(), songs, at("20261122143800"))

        assertEquals(listOf("1300", "1400", "1500", "1600"), log.map { it.program.startAt.substring(8, 12) })
        assertEquals(
            listOf(ProgramStatus.Replayable, ProgramStatus.OnAir, ProgramStatus.Upcoming, ProgramStatus.Upcoming),
            log.map { it.status },
        )
        assertEquals(1, log[0].songs.size)
        assertEquals(1, log[1].songs.size)
        assertTrue(log[2].songs.isEmpty())
    }

    @Test
    fun logMarksDaysAndDrawsNowOnlyWhereItBelongs() {
        fun rows(now: String, replaying: String?, vararg programs: ProgramEntry): List<String> =
            logRows(broadcastLogPrograms(programs.toList(), emptyList(), at(now), replayingStartAt = replaying), now, replaying != null).map { row ->
                when (row) {
                    is LogRow.Day -> "日 ${row.dayKey.drop(4)}"
                    is LogRow.Program -> row.entry.program.startAt.substring(8, 12)
                    LogRow.Now -> "现在"
                }
            }
        val night = arrayOf(program("20261122230000", "20261123000000"), program("20261123000000", "20261123010000"), program("20261123010000", "20261123020000"))
        assertEquals(listOf("日 1122", "2300", "日 1123", "0000", "现在", "0100"), rows("20261123003000", null, *night))
        // 回听昨天的：没有「现在」。
        assertEquals(listOf("日 1122", "2300", "日 1123", "0000", "0100"), rows("20261124120000", "20261122230000", *night))
        // 节目表有空档。
        assertEquals(listOf("1300", "现在", "1600"), rows("20261122150000", null, program("20261122130000", "20261122140000"), program("20261122160000", "20261122170000")))
    }

    @Test
    fun musicIsMatchedToTheSongThatIsActuallyPlaying() {
        val zero = at("20261122140000").toEpochMilliseconds()
        fun song(second: Int, title: String) = SongAt(OnAirSong(title, "A", null, ""), zero + second * 1000)
        fun chapter(from: Int, to: Int, kind: ChapterKind) = Chapter("$from", zero + from * 1000, zero + to * 1000, kind, "t")
        fun find(from: Int, position: Int, cut: Boolean, chapters: List<Chapter>? = null) =
            songOfMusic(listOf(song(100, "一"), song(600, "二")), chapters, MusicSpan(zero + from * 1000, zero + 900_000, cut), zero + position * 1000)?.song?.title
        assertEquals("一", find(from = 110, position = 120, cut = false))
        assertNull(find(from = 300, position = 310, cut = false))
        // 从歌的中间开始听。
        assertEquals("一", find(from = 300, position = 310, cut = true))
        // 点了紧挨着歌的那段谈话，歌还没放完；谈话说了一会儿以后是垫乐。
        val parts = listOf(chapter(95, 420, ChapterKind.Music), chapter(420, 590, ChapterKind.Talk))
        assertEquals("一", find(from = 425, position = 430, cut = true, chapters = parts))
        assertNull(find(from = 480, position = 485, cut = true, chapters = parts))
        assertEquals("二", find(from = 580, position = 590, cut = false, chapters = parts))
        assertEquals(listOf(95f / 3600, 420f / 3600), chapterBreaks(program("20261122140000", "20261122150000"), parts))
    }

    @Test
    fun tallerDesktopLogListsMoreFollowingPrograms() {
        // 手机（没量高度）照旧往后两档；桌面宽屏栏越高列得越多，有上限。
        assertEquals(2, logFollowingCount(0.dp))
        assertEquals(2, logFollowingCount(80.dp))
        assertEquals(9, logFollowingCount(480.dp))
        assertEquals(20, logFollowingCount(3000.dp))

        val programs = (8..20).map { hour ->
            val h = hour.toString().padStart(2, '0')
            val next = (hour + 1).toString().padStart(2, '0')
            program("20261122${h}0000", "20261122${next}0000")
        }
        val log = broadcastLogPrograms(programs, emptyList(), at("20261122103000"), after = logFollowingCount(480.dp))
        // 往前一档、正在播的、往后 9 档。
        assertEquals(11, log.size)
        assertEquals("0900", log.first().program.startAt.substring(8, 12))
        assertEquals("1900", log.last().program.startAt.substring(8, 12))
    }

    @Test
    fun wideColumnsGrowWithTheWindow() {
        // 刚够三栏时和原来一样（400 / 300），窗口越宽舞台卡片和地图越大，到上限为止。
        assertEquals(WideColumns(hero = 400.dp, areas = 300.dp, gap = 30.dp), wideColumns(1200.dp, threeColumns = true))
        assertEquals(WideColumns(hero = 440.dp, areas = 500.dp, gap = 40.dp), wideColumns(1600.dp, threeColumns = true))
        assertEquals(WideColumns(hero = 520.dp, areas = 560.dp, gap = 48.dp), wideColumns(2560.dp, threeColumns = true))
        assertEquals(360.dp, wideColumns(1000.dp, threeColumns = false).hero)
    }

    @Test
    fun broadcastLogInAGapAnchorsOnThePreviousProgram() {
        val programs = listOf(
            program("20261122120000", "20261122130000"),
            program("20261122130000", "20261122140000"),
            program("20261122150000", "20261122160000"),
            program("20261122160000", "20261122170000"),
            program("20261122170000", "20261122180000"),
        )
        val log = broadcastLogPrograms(programs, emptyList(), at("20261122143000"))
        assertEquals(listOf("1300", "1500", "1600"), log.map { it.program.startAt.substring(8, 12) })
    }

    @Test
    fun scheduleIsSplitIntoFourPartsOfTheBroadcastDay() {
        val day = "20261122"
        val sections = scheduleSections(
            day,
            listOf(
                program("20261122050000", "20261122060000"),
                program("20261122095000", "20261122100000"),
                program("20261122100000", "20261122130000"),
                program("20261122230000", "20261123000000"),
                program("20261123000000", "20261123010000"),
                program("20261123010000", "20261123030000", title = "放送休止"),
                program("20261123030000", "20261123050000", title = "放送休止"),
            ),
        )

        assertEquals(listOf(DayPart.Morning, DayPart.Daytime, DayPart.Evening, DayPart.LateNight), sections.map { it.part })
        assertEquals(2, sections[0].rows.size)
        assertEquals(1, sections[2].rows.size)
        val lateNight = sections[3].rows
        assertEquals(2, lateNight.size, "24:00 那档和合并后的一段停播")
        val offAir = assertIs<ScheduleRow.OffAir>(lateNight[1])
        assertEquals("20261123010000", offAir.startAt)
        assertEquals("20261123050000", offAir.endAt)
        assertEquals(25, broadcastHour(offAir.startAt, day))
    }

    @Test
    fun emptyPartsAreLeftOut() {
        val sections = scheduleSections("20261122", listOf(program("20261122140000", "20261122150000")))
        assertEquals(listOf(DayPart.Daytime), sections.map { it.part })
    }

    @Test
    fun offAirDetectionOnlyMatchesSuspensionTitles() {
        assertTrue(program("20261123010000", "20261123050000", title = "放送休止").isOffAir())
        assertTrue(program("20261123010000", "20261123050000", title = "休止中").isOffAir())
        assertTrue(program("20261123010000", "20261123050000", title = "（休止）").isOffAir())
        assertTrue(!program("20261123010000", "20261123050000", title = "休止符のラジオ").isOffAir())
    }

    @Test
    fun weekBlocksAreMinutesFromFiveInTheMorning() {
        val blocks = weekBlocks(
            "20261122",
            listOf(
                program("20261122140000", "20261122150000"),
                program("20261123030000", "20261123050000"),
            ),
        )
        assertEquals(9 * 60, blocks[0].startMinute)
        assertEquals(60, blocks[0].durationMinutes)
        assertEquals(22 * 60, blocks[1].startMinute)
        assertEquals(BROADCAST_DAY_MINUTES, blocks[1].startMinute + blocks[1].durationMinutes)
    }

    @Test
    fun weekBlocksMergeConsecutiveOffAir() {
        val blocks = weekBlocks(
            "20261122",
            listOf(
                program("20261123000000", "20261123010000", title = "GROWING REED"),
                program("20261123010000", "20261123030000", title = "休止中(PART1)"),
                program("20261123030000", "20261123050000", title = "休止中(PART2)"),
            ),
        )
        assertEquals(2, blocks.size)
        assertEquals(20 * 60, blocks[1].startMinute)
        assertEquals(4 * 60, blocks[1].durationMinutes)
    }

    @Test
    fun liveHeroShowsTimeLeftAndTheLatestSong() {
        val strings = AppLocalizer.strings(AppLanguage.SIMPLIFIED_CHINESE)
        val part2 = program("20261122140000", "20261122150000", title = "SAISON CARD TOKIO HOT 100(PART2)")
        val songs = listOf(
            song("2026-11-22T14:34:00+09:00", "KILLA"),
            song("2026-11-22T14:14:00+09:00", "EASY, NO WAY!!"),
        )
        val hero = liveHeroModel(part2, songs, at("20261122143800"), strings)

        assertEquals("直播 · 14:00 – 15:00 · 还剩 22 分钟", hero.meta)
        assertEquals("14:38 · 直播", hero.startLabel)
        assertEquals("15:00", hero.endLabel)
        assertEquals(hero.progress, hero.available)
        assertEquals("KILLA", hero.recentSong?.title)
        assertEquals(2, hero.ticks.size)
    }

    @Test
    fun liveHeroWithoutSongsHasNoStrip() {
        val strings = AppLocalizer.strings(AppLanguage.SIMPLIFIED_CHINESE)
        val talk = program("20261122140000", "20261122150000")
        assertNull(liveHeroModel(talk, emptyList(), at("20261122143800"), strings).recentSong)
    }

    @Test
    fun timeLeftWritesHoursWhenLong() {
        val strings = AppLocalizer.strings(AppLanguage.SIMPLIFIED_CHINESE)
        assertEquals("还剩 22 分钟", strings.timeLeft(22))
        assertEquals("还剩 1 小时 5 分钟", strings.timeLeft(65))
        assertEquals("4 小时 22 分钟后开始", strings.startsIn(262))
    }

    @Test
    fun replayHeroShowsThePositionAndTheSongPlayingThere() {
        val strings = AppLocalizer.strings(AppLanguage.SIMPLIFIED_CHINESE)
        val part1 = program("20261122130000", "20261122140000", title = "PART1")
        val songs = listOf(
            song("2026-11-22T13:02:00+09:00", "結び"),
            song("2026-11-22T13:09:00+09:00", "SOMEONE TO HOLD"),
            song("2026-11-22T13:15:00+09:00", "W1000"),
        )
        val hero = replayHeroModel(part1, songs, position = at("20261122131030"), now = at("20261122143800"), strings = strings)
        assertEquals("11/22 周日 · 13:00 – 14:00 · 回听", hero.meta)
        assertEquals("13:10:30", hero.startLabel)
        assertEquals("14:00", hero.endLabel)
        assertEquals(10.5f / 60f, hero.progress, 0.001f)
        // 已经播完的节目整档都能拖。
        assertEquals(1f, hero.available)
        assertEquals(3, hero.ticks.size)
        assertEquals("SOMEONE TO HOLD", hero.recentSong?.title)
        assertEquals("A · 13:09 起", hero.recentSongSubtitle)
    }

    @Test
    fun replayingTheOnAirProgramCanOnlyReachNow() {
        val strings = AppLocalizer.strings(AppLanguage.SIMPLIFIED_CHINESE)
        val part2 = program("20261122140000", "20261122150000")
        val hero = replayHeroModel(part2, emptyList(), position = at("20261122141500"), now = at("20261122143000"), strings = strings)
        assertEquals(0.25f, hero.progress, 0.001f)
        assertEquals(0.5f, hero.available, 0.001f)
        assertNull(hero.recentSong)
    }

    @Test
    fun songAtPicksTheLastSongThatHasStarted() {
        val songs = listOf(song("2026-11-22T13:02:00+09:00", "a"), song("2026-11-22T13:09:00+09:00", "b"))
        assertNull(songAt(songs, at("20261122130100")))
        assertEquals("a", songAt(songs, at("20261122130200"))?.title)
        assertEquals("b", songAt(songs, at("20261122135900"))?.title)
    }

    @Test
    fun replayLogStartsAtTheReplayedProgram() {
        val programs = listOf(
            program("20261122120000", "20261122130000"),
            program("20261122130000", "20261122140000"),
            program("20261122140000", "20261122150000"),
            program("20261122150000", "20261122160000"),
            program("20261122160000", "20261122170000"),
        )
        val now = at("20261122143800")
        val live = broadcastLogPrograms(programs, emptyList(), now)
        assertEquals(listOf("20261122130000", "20261122140000", "20261122150000", "20261122160000"), live.map { it.program.startAt })
        val replay = broadcastLogPrograms(programs, emptyList(), now, replayingStartAt = "20261122120000")
        assertEquals(listOf("20261122120000", "20261122130000", "20261122140000"), replay.map { it.program.startAt })
        assertEquals(ProgramStatus.OnAir, replay.last().status)
        // 往回拖正在播的这一档：和直播时列的一样，回到直播时日志不用动。
        val behind = broadcastLogPrograms(programs, emptyList(), now, replayingStartAt = "20261122140000")
        assertEquals(live.map { it.program.startAt }, behind.map { it.program.startAt })
    }

    @Test
    fun behindLiveIsWrittenInHoursAndMinutes() {
        val strings = AppLocalizer.strings(AppLanguage.SIMPLIFIED_CHINESE)
        assertEquals("比直播晚 7 分钟", strings.behindLive(7))
        assertEquals("比直播晚 1 小时 5 分钟", strings.behindLive(65))
    }
}
