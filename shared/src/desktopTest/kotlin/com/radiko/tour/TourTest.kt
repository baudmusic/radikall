package com.radiko.tour

import androidx.compose.ui.geometry.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 第七轮：新版导览的记录和「什么时候出哪张小纸条」。 */
class TourTest {
    private fun repository(initial: String = ""): Pair<TourRepository, () -> String> {
        var stored = initial
        val repo = TourRepository(load = { stored }, save = { stored = it })
        return repo to { stored }
    }

    @Test
    fun storesWhatWasSeen() {
        val (repo, stored) = repository()
        assertFalse(repo.state.value.welcomeSeen)
        repo.closeWelcome()
        repo.markTip(TipId.Log)
        repo.markTip(TipId.Scrub)
        repo.markDip()
        repo.dismissSearchHint()
        assertEquals("welcome;dip;search;tips=scrub,log", stored())
        val reloaded = TourRepository.decode(stored())
        assertEquals(TourState(true, setOf(TipId.Scrub, TipId.Log), dipSeen = true, searchHintSeen = true), reloaded)
    }

    @Test
    fun restartForgetsEverything() {
        val (repo, stored) = repository("welcome;tips=replay,mineHold")
        assertTrue(repo.state.value.welcomeSeen)
        assertEquals(setOf(TipId.Replay, TipId.MineHold), repo.state.value.tipsSeen)
        repo.restart()
        assertEquals(TourState(), repo.state.value)
        assertEquals("", stored())
    }

    @Test
    fun unknownTipsAreIgnored() {
        assertEquals(setOf(TipId.Log), TourRepository.decode("welcome;tips=log,somethingNew").tipsSeen)
    }

    @Test
    fun tipWaitsUntilTheTargetSettles() {
        val state = TourState(welcomeSeen = true)
        val since = mutableMapOf<TipId, Long>()
        assertNull(TourScheduler.pick(0, state, setOf(TipId.Scrub), since, 0))
        assertNull(TourScheduler.pick(1_100, state, setOf(TipId.Scrub), since, 0))
        assertEquals(TipId.Scrub, TourScheduler.pick(1_250, state, setOf(TipId.Scrub), since, 0))
    }

    @Test
    fun targetLeavingTheScreenStartsTheWaitAgain() {
        val state = TourState(welcomeSeen = true)
        val since = mutableMapOf<TipId, Long>()
        TourScheduler.pick(0, state, setOf(TipId.Log), since, 0)
        TourScheduler.pick(800, state, emptySet(), since, 0)
        assertNull(TourScheduler.pick(1_300, state, setOf(TipId.Log), since, 0))
        assertEquals(TipId.Log, TourScheduler.pick(2_600, state, setOf(TipId.Log), since, 0))
    }

    @Test
    fun noTipsBeforeTheWelcomeOrAfterBeingSeen() {
        val since = mutableMapOf<TipId, Long>()
        assertNull(TourScheduler.pick(5_000, TourState(), setOf(TipId.Scrub), since, 0))
        val seen = TourState(welcomeSeen = true, tipsSeen = setOf(TipId.Scrub))
        TourScheduler.pick(0, seen, setOf(TipId.Scrub), since, 0)
        assertNull(TourScheduler.pick(5_000, seen, setOf(TipId.Scrub), since, 0))
    }

    @Test
    fun atMostTwoPerLaunchExceptTheReplayTip() {
        val state = TourState(welcomeSeen = true)
        val since = mutableMapOf<TipId, Long>()
        TourScheduler.pick(0, state, setOf(TipId.Log, TipId.Replay), since, 2)
        // 已经出过两张：「从这首歌开始听」不再出，「红色就是回听」照样出（用户自己切进了回听）。
        assertEquals(TipId.Replay, TourScheduler.pick(1_300, state, setOf(TipId.Log, TipId.Replay), since, 2))
        val noReplay = mutableMapOf<TipId, Long>()
        TourScheduler.pick(0, state, setOf(TipId.Log), noReplay, 2)
        assertNull(TourScheduler.pick(1_300, state, setOf(TipId.Log), noReplay, 2))
    }

    @Test
    fun controllerShowsOneAtATimeAndPressOutsideDismisses() {
        val (repo, _) = repository("welcome")
        val tour = TourController(repo)
        tour.register(TipId.Scrub, "thumb", Rect(100f, 400f, 116f, 416f))
        tour.tick(0, setOf(TipId.Scrub, TipId.Log))
        tour.tick(1_300, setOf(TipId.Scrub, TipId.Log))
        assertEquals(TipId.Scrub, tour.active)
        // 一次只出一张：Log 等着。
        tour.tick(3_000, setOf(TipId.Scrub, TipId.Log))
        assertEquals(TipId.Scrub, tour.active)
        tour.tipBounds = Rect(40f, 430f, 340f, 560f)
        tour.onPress(androidx.compose.ui.geometry.Offset(200f, 500f))
        assertEquals(TipId.Scrub, tour.active)
        tour.onPress(androidx.compose.ui.geometry.Offset(200f, 100f))
        assertNull(tour.active)
        assertTrue(TipId.Scrub in repo.state.value.tipsSeen)
    }

    @Test
    fun doingTheActionMarksTheTipWithoutShowingIt() {
        val (repo, _) = repository("welcome")
        val tour = TourController(repo)
        tour.done(TipId.MineHold)
        assertTrue(TipId.MineHold in repo.state.value.tipsSeen)
        tour.tick(0, setOf(TipId.MineHold))
        tour.tick(2_000, setOf(TipId.MineHold))
        assertNull(tour.active)
    }

    @Test
    fun picksTheTopmostVisibleTarget() {
        val (repo, _) = repository("welcome")
        val tour = TourController(repo)
        val area = Rect(0f, 0f, 390f, 844f)
        tour.register(TipId.Log, "a", Rect(326f, 700f, 358f, 732f))
        tour.register(TipId.Log, "b", Rect(326f, 500f, 358f, 532f))
        tour.register(TipId.Log, "c", Rect(326f, 30f, 358f, 62f))
        assertEquals(500f, tour.targetIn(TipId.Log, area, topMargin = 56f, bottomMargin = 120f)?.rect?.top)
        tour.unregister(TipId.Log, "b")
        assertNull(tour.targetIn(TipId.Log, area, topMargin = 56f, bottomMargin = 120f))
    }

    @Test
    fun songPlayButtonWinsOverProgramPlayButton() {
        val (repo, _) = repository("welcome")
        val tour = TourController(repo)
        val area = Rect(0f, 0f, 390f, 844f)
        // 还没放过歌：只有节目旁的 ▶（备用目标），小纸条照样能出，换成「从这一档开头听」。
        tour.register(TipId.Log, "program", Rect(326f, 300f, 358f, 332f), secondary = true)
        val fallback = tour.targetIn(TipId.Log, area, topMargin = 56f, bottomMargin = 120f)
        assertEquals(true, fallback?.secondary)
        // 放过歌以后：歌旁的 ▶ 优先，哪怕它在下面。
        tour.register(TipId.Log, "song", Rect(326f, 520f, 358f, 552f))
        val target = tour.targetIn(TipId.Log, area, topMargin = 56f, bottomMargin = 120f)
        assertEquals(false, target?.secondary)
        assertEquals(520f, target?.rect?.top)
    }
}
