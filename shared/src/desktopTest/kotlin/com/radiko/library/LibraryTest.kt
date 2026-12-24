package com.radiko.library

import com.radiko.podcast.LaterEntry
import com.radiko.podcast.PodcastLibrary
import com.radiko.later.LaterPlayer
import com.radiko.people.Person
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.songs.SongRef
import com.radiko.station.ProgramEntry
import com.radiko.ui.viewmodel.PlaybackMode
import com.radiko.ui.viewmodel.PlayerState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

class LibraryTest {
    private val now = parseTokyoCompactTimestamp("20261224200000")!!
    private val clock = object : Clock {
        override fun now(): Instant = now
    }
    private var stored = ""
    private fun repository() = LibraryRepository(load = { stored }, save = { stored = it }, clock = clock)

    private fun item(start: String, end: String, part: LaterPart? = null) = LaterItem("TBS", "番組$start", startAt = start, endAt = end, part = part)
    private val yesterday = item("20261223010000", "20261223030000")
    private val lastWeek = item("20261217173000", "20261217180000")
    private val expired = item("20261210173000", "20261210180000")
    private val upcoming = item("20261226170000", "20261226180000")

    @Test
    fun songsAreTheSameAcrossSpellingsAndRememberWhereTheyWereHeard() {
        val library = repository()
        val heard = HeardAt("FMT", "Songbook", "20261220140000", "20261220145500", "20261220144612")
        library.toggleSong(SongRef("Prema", "藤井 風"), heard)
        assertTrue(library.isSavedSong(SongRef("ＰＲＥＭＡ", "藤井風").key).not()) // 歌手里的空格算不同的键
        assertTrue(library.isSavedSong(SongRef("ＰＲＥＭＡ", "藤井　風").key))
        val again = heard.copy(at = "20261224130000")
        library.noteHeard(SongRef("Prema", "藤井 風").key, again)
        library.noteHeard(SongRef("Prema", "藤井 風").key, again)
        library.noteHeard(SongRef("別の曲", "誰か").key, again)
        // 重新打开还在，新的在前，同一次不记两遍。
        val reopened = repository().state.value.songs.single()
        assertEquals(listOf("20261224130000", "20261220144612"), reopened.heard.map { it.at })
        val index = library.removeSong(reopened)
        library.restoreSong(reopened, index)
        assertEquals(1, library.state.value.songs.size)
    }

    @Test
    fun oldSavedDataStillOpens() {
        stored = """{"favoriteStations":["TBS"],"history":[],"reminders":[],"recentSearches":["花澤"]}"""
        val state = repository().state.value
        assertEquals(listOf("TBS"), state.favoriteStations)
        assertTrue(state.laterAutoNext && state.songs.isEmpty())
    }

    @Test
    fun laterListPutsTheFirstToExpireOnTopAndDropsExpiredOnes() {
        val library = repository()
        listOf(upcoming, yesterday, expired, lastWeek).forEach(library::addLater)
        assertEquals(listOf(lastWeek, yesterday, upcoming), library.state.value.laterQueue(now))
        library.pruneLater()
        assertEquals(3, library.state.value.later.size)
        // 听到一半的从停下的地方接着放，只算剩下的时间。
        library.recordListen(HistoryEntry("TBS", yesterday.title, replay = true, programStartAt = yesterday.startAt, programEndAt = yesterday.endAt, positionAt = "20261223021500", listenedAtMillis = 0))
        assertEquals("20261223021500", library.state.value.laterResumeAt(yesterday, now))
        assertEquals(45, library.state.value.minutesToGo(yesterday, now))
        assertEquals(120, yesterday.minutes)
        assertNull(library.state.value.laterResumeAt(lastWeek, now))
    }

    @Test
    fun aGuestSpotIsRemindedOnlyOnce() {
        val library = repository()
        val person = Person("1", "竹内まりや")
        val reminder = Reminder("FMT", "Songbook", "20261227140000", "20261227145500", 5, performer = "竹内まりや")
        library.alertGuest(person.name, reminder)
        assertTrue(library.state.value.reminders.isEmpty()) // 没打开「做客时提醒我」
        library.setGuestAlerts(person, true)
        library.alertGuest(person.name, reminder)
        library.removeReminder(reminder.id)
        library.alertGuest(person.name, reminder)
        assertTrue(library.state.value.reminders.isEmpty())
        assertEquals(listOf(reminder.id), library.state.value.people.single().alerted)
    }

    private class Playing(val program: ProgramEntry, val offset: Duration)

    private fun withPlayer(test: suspend (LibraryRepository, LaterPlayer, MutableStateFlow<PlayerState>, MutableSharedFlow<ProgramEntry>, MutableList<Playing>, MutableStateFlow<Boolean>, stops: () -> Int) -> Unit) = runBlocking {
        val library = repository()
        val state = MutableStateFlow(PlayerState())
        val ended = MutableSharedFlow<ProgramEntry>(extraBufferCapacity = 1)
        val played = mutableListOf<Playing>()
        val foreground = MutableStateFlow(true)
        var stops = 0
        val player = LaterPlayer(library, PodcastLibrary(load = { "" }, save = {}, clock = clock), state, ended, { program, offset -> played += Playing(program, offset) }, { stops++; state.value = state.value.copy(isPlaying = false) }, {}, clock, foreground)
        val scope = CoroutineScope(Dispatchers.Default + Job())
        player.start(scope)
        delay(80)
        try {
            test(library, player, state, ended, played, foreground) { stops }
        } finally {
            scope.cancel()
        }
    }

    private fun LaterItem.program() = ProgramEntry(stationId, title, "", null, startAt, endAt, null, null, null)

    @Test
    fun aFinishedProgramIsRemovedAndTheNextOneIsQueued() = withPlayer { library, player, _, ended, played, foreground, _ ->
        listOf(lastWeek, yesterday, upcoming).forEach(library::addLater)
        ended.emit(lastWeek.program())
        delay(80)
        val next = player.upNext.value!!
        assertEquals(yesterday, (next.entry as LaterEntry.Radio).item)
        assertEquals(listOf(yesterday, upcoming), library.state.value.later)
        assertTrue(played.isEmpty()) // 前台先倒数
        next.putBack()
        assertEquals(3, library.state.value.later.size)
        // 锁屏：不等倒数，马上播。
        foreground.value = false
        delay(80)
        assertEquals(yesterday.startAt, played.single().program.startAt)
        assertNull(player.upNext.value)
    }

    @Test
    fun aProgramThatIsNotOnTheListEndsQuietly() = withPlayer { library, player, _, ended, _, _, _ ->
        library.addLater(yesterday)
        ended.emit(lastWeek.program())
        delay(80)
        assertNull(player.upNext.value)
        assertEquals(1, library.state.value.later.size)
    }

    @Test
    fun aPartStopsAtItsOwnEnd() = withPlayer { library, player, state, _, played, _, stops ->
        val part = item("20261220140000", "20261220145500", LaterPart("絵本の時間", "20261220143540", "20261220143841"))
        library.addLater(part)
        library.setLaterAutoNext(false)
        player.play(part)
        assertEquals(35.minutes, played.single().offset - Duration.parse("40s"))
        fun at(stamp: String) = PlayerState(isPlaying = true, mode = PlaybackMode.Timefree(part.program(), parseTokyoCompactTimestamp(stamp)!!))
        state.value = at("20261220143800")
        delay(60)
        assertEquals(0, stops())
        state.value = at("20261220143842")
        delay(60)
        assertEquals(1, stops())
        assertTrue(library.state.value.later.isEmpty())
    }

    @Test
    fun draggingFarPastThePartKeepsPlaying() = withPlayer { library, player, state, _, _, _, stops ->
        val part = item("20261220140000", "20261220145500", LaterPart("絵本の時間", "20261220143540", "20261220143841"))
        library.addLater(part)
        player.play(part)
        state.value = PlayerState(isPlaying = true, mode = PlaybackMode.Timefree(part.program(), parseTokyoCompactTimestamp("20261220145000")!!))
        delay(60)
        assertEquals(0, stops())
        assertEquals(1, library.state.value.later.size)
    }
}
