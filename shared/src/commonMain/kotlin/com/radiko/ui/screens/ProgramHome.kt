package com.radiko.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.radiko.content.Chapter
import com.radiko.content.ProgramRecord
import com.radiko.content.Season
import com.radiko.i18n.appStrings
import com.radiko.i18n.savedStrings
import com.radiko.library.LaterItem
import com.radiko.library.LibraryState
import com.radiko.library.Reminder
import com.radiko.library.nextWeek
import com.radiko.people.CastMember
import com.radiko.people.guestPart
import com.radiko.people.hostPart
import com.radiko.people.showTitle
import com.radiko.platform.openUrl
import com.radiko.program.ProgramStatus
import com.radiko.program.broadcastClock
import com.radiko.i18n.podcastStrings
import com.radiko.library.minutes
import com.radiko.podcast.isSameShow
import com.radiko.podcast.podcastsSupported
import com.radiko.program.broadcastDayKey
import com.radiko.program.replayExpiresAt
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.programStatus
import com.radiko.program.replayDaysLeft
import com.radiko.program.replayExpiresAt
import com.radiko.program.statusAt
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.search.SearchResults
import com.radiko.station.OnAirSong
import com.radiko.station.ProgramEntry
import com.radiko.station.StationRegistry
import com.radiko.subtitles.TranslateKind
import com.radiko.text.nfkc
import com.radiko.translate.TextFormat
import com.radiko.translate.translateStrings
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

internal class ProgramHomeActions(
    val onPlayLive: (stationId: String) -> Unit,
    /** 从头回听，或者从 [Instant] 那一刻开始。 */
    val onReplay: (ProgramEntry, Instant?) -> Unit,
    val onRemind: (ProgramEntry) -> Unit,
    /** 每期提醒：打开时是每个播出日各一条每周的提醒，关掉时是要删的那几条。 */
    val onRemindEvery: (List<Reminder>, Boolean) -> Unit,
    val onToggleFavorite: (DetailTarget) -> Unit,
)

/** 节目主页先列这么多期。 */
private const val SHOWN_EPISODES = 7
private const val SHOWN_SONGS = 8
private const val MIN_SONGS = 4

/** 环节播客至少这么多个还在更新、回听至少这么多期时，回听收成一排日期，地方让给下面的播客。 */
private const val MIN_SEGMENTS = 3
private const val MIN_REPLAY_CHIPS = 3
private val ACTIVE_FOR = 30.days

/** 收起的一期只看得到一行，这么多字的日文就够了。 */
private const val LINE_CHARS = 40

/** 节目表到了以后，各期的资料最多再等这么久，到时有什么先显示什么。 */
private const val READY_MS = 1_500L

/** 投稿方式、电话、账号、「本日のゲスト」：不是节目的介绍，也不说这一期聊什么。 */
private val NOTICE = Regex("メール|mail|FAX|ファックス|ハッシュタグ|アカウント|フォーム|ホームページ|Webサイト|番組HP|公式|twitter|旧Twitter|LINE|電話|受付|番号|〒|宛|募集|プレゼント|応募|詳しくは|こちら|@|＠|#|＃", RegexOption.IGNORE_CASE)
private val TODAY = Regex("本日|今日|今週|今回|今夜|今月|ゲスト|第\\d+回|\\d+月\\d+日")
internal val SLOT_END = Regex("–\\d+:\\d+$")
private val OWN_HEAD = Regex("^\\s*[-–~〜:：]?\\s*")
private val OWN_PART = Regex("^\\((?:\\d+|\\d+時台)\\)$")

/**
 * 节目主页（canvas ⑦）：图、时段、官网和 X；一段介绍；收藏、每期提醒、分享；主持；
 * 「每一期」写嘉宾和一句话，最近一期展开，列 radiko 挑的三段看点，点了从那里听；还没播的是一排铃铛；音乐节目再列最近放过的歌。
 * 播出列表来自这个台的节目表（过去 7 天 + 之后几天），介绍、看点直接问 radiko。
 * 打开时图、名字、按钮、主持、「每一期」的标题马上就在，之后不再挪；节目表和各期的资料到了，下面那一块一次淡入。
 * Web 的 program/ProgramHome.tsx 是同一套设计。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProgramHome(target: DetailTarget, wide: Boolean, library: LibraryState, actions: ProgramHomeActions) {
    val strings = appStrings()
    val copy = savedStrings()
    val tcopy = translateStrings()
    val palette = radikoPalette()
    val app = LocalAppActions.current
    val haptic = rememberTouchHaptic()
    val translate = rememberTranslate()
    val now = rememberNow(30_000L)

    val week = remember { RadikoAppGraph.weeklyProgramCache }
    var programs by remember(target.stationId) { mutableStateOf(week.peek(target.stationId)) }
    var failed by remember(target.stationId) { mutableStateOf(false) }
    LaunchedEffect(target.stationId) {
        if (programs != null) return@LaunchedEffect
        runCatching { week.get(target.stationId) }.onSuccess { programs = it }.onFailure { if (it is CancellationException) throw it else failed = true }
    }
    val airings = remember(programs, target.title, now) { DetailAirings(programs.orEmpty(), target.title, now) }
    val upcoming = airings.upcoming
    val onAir = airings.onAir
    val latest = airings.replayable.firstOrNull()
    val ref = airings.reference
    val replays = airings.episodes.filter { it.statusAt(now) == ProgramStatus.Replayable }
    // 一天分几段播的，铃铛只留第一段。
    val soon = upcoming.distinctBy { broadcastDayKey(it.startAt) }
    val settled = programs != null || failed
    val title = showTitle(target.title)
    val seriesKey = remember(target.title) { SearchResults.seriesKey(target.title) }

    // 这档节目的播客：同一档的接在「每一期」下面，节目里剪出来的一个个环节单独列。节目编号从点进来的这一次来，没有登记时用列表里别的一期的。
    var otherSeason by remember { mutableStateOf<String?>(null) }
    val ownSeason = rememberRecords(listOf(target.stationId to target.startAt))[target.startAt]?.seasonId
    val podcastSeason = (ownSeason ?: otherSeason).takeIf { podcastsSupported }
    val channels = rememberSeasonChannels(podcastSeason)
    val samePodcast = channels.value?.singleOrNull()?.takeIf { isSameShow(it.title, title) }
    val segments = if (samePodcast == null) channels.value.orEmpty() else emptyList()
    val split = replays.size >= MIN_REPLAY_CHIPS && segments.count { channel -> channel.updatedAt?.let { now - it < ACTIVE_FOR } == true } >= MIN_SEGMENTS
    // 下面接着播客的，过了期、只能看不能听的那几期就不列了。
    val episodes = if (samePodcast == null) airings.episodes else airings.episodes.filter { it.statusAt(now) != ProgramStatus.NotReplayable || replayExpiresAt(it.startAt)?.let { until -> until > now } == true }
    var more by remember { mutableStateOf(false) }
    val shown = if (split) emptyList() else if (more) episodes else episodes.take(SHOWN_EPISODES)
    val about = if (settled) ref?.let { it.stationId to it.startAt } ?: (target.stationId to target.startAt) else null
    // 点进来的这一次的资料不用等节目表：介绍、官网、主持先从它来。
    val wanted = (listOf(target.stationId to target.startAt) + listOfNotNull(about) + if (settled) shown.map { it.stationId to it.startAt } else emptyList()).distinct()
    val records = rememberRecords(wanted)
    val own = records[target.startAt]
    val loaded = settled && wanted.all { it.second in records } && (podcastSeason == null || channels.done)
    val ready = rememberArrived(rememberReady(loaded, READY_MS, settled))
    val refRecord = about?.let { records[it.second] } ?: own ?: latest?.let { records[it.startAt] }
    // 它没有登记节目编号时，用列表里别的一期的。
    val seasonId = own?.seasonId ?: refRecord?.seasonId
    LaunchedEffect(refRecord?.seasonId) { if (ownSeason == null && refRecord?.seasonId != null) otherSeason = refRecord.seasonId }
    val season = rememberSeason(seasonId)
    val lines = remember(records.size, shown) { records.mapValues { (_, record) -> record?.lines().orEmpty() } }
    // 好几期都写着的话是在介绍节目：放到上面去，每一期只留自己的那几句。
    val samples = (listOfNotNull(ref) + shown).distinctBy { it.startAt }.map { lines[it.startAt].orEmpty() }.filter { it.isNotEmpty() }
    fun repeated(line: String) = samples.size > 1 && samples.count { line in it } >= maxOf(2, (samples.size + 1) / 2)
    fun ownLines(program: ProgramEntry): List<String> = lines[program.startAt].orEmpty().filter { !repeated(it) && !NOTICE.containsMatchIn(it) }
    val seasonReady = if (seasonId != null) season.done else target.startAt in records && ready
    val introLines = remember(season.value, seasonReady, samples) {
        val summary = season.value?.summary.orEmpty()
        when {
            !seasonReady -> emptyList()
            summary.isNotEmpty() -> summary.lines().map { it.trim() }.filter { it.isNotEmpty() }
            samples.size > 1 -> samples.first().distinct().filter { repeated(it) && it.length >= 12 && !NOTICE.containsMatchIn(it) && !TODAY.containsMatchIn(it) }
            else -> emptyList()
        }
    }

    val station = StationRegistry.getStation(target.stationId)?.name ?: target.stationId
    val imageUrl = target.imageUrl ?: ref?.imageUrl
    val performer = ref?.performer ?: target.performer
    val slot = ref?.let { weeklySlot(strings, airings.all, it) }?.replace(SLOT_END, "")
    val whenText = slot ?: dayAndClock(ref?.startAt ?: target.startAt).let { (day, clock) -> "$day $clock" }
    val website = season.value?.website ?: refRecord?.url ?: ref?.url?.takeIf { it.isNotBlank() }
    val todayKey = broadcastDayKey(now)
    fun dateOf(startAt: String): String = broadcastDayKey(startAt).let { if (it == todayKey) strings.todayLabel else "${it.substring(4, 6).toInt()}/${it.substring(6, 8)}" }

    // ───────────── 图、名字、时段、官网 ─────────────
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (imageUrl != null) {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.width(if (wide) 148.dp else 112.dp).aspectRatio(1.6f).clip(RoundedCornerShape(10.dp)).border(1.dp, palette.line, RoundedCornerShape(10.dp)),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = playerTextStyle(19, FontWeight.Bold, 1.37f), color = palette.ink)
            Text("$station · $whenText", style = playerTextStyle(13), color = palette.ink2, modifier = Modifier.padding(top = 3.dp))
            val account = season.value?.xAccount
            // 还不知道有没有官网时先占着这一行。
            if (website != null || account != null || !seasonReady) {
                Row(modifier = Modifier.padding(top = 4.dp).heightIn(min = 24.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    website?.let { url -> TextLink(tcopy.officialSite, trailing = PlayerIcons.ExternalLink, size = 13, height = 24.dp) { openUrl(url) } }
                    account?.let { TextLink("X @$it", size = 13, height = 24.dp) { openUrl("https://x.com/$it") } }
                }
            }
        }
    }

    SlideSwap(introLines.takeIf { it.isNotEmpty() }) { intro ->
        Column(modifier = Modifier.padding(top = 14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Excerpt(translate, TranslateKind.About, title, intro, Modifier.weight(1f))
                TranslateButton(translate, TranslateKind.About)
            }
            if (intro.sumOf { it.length } > 60) {
                TextLink(tcopy.readFull) { app.openReader(ReaderText(TranslateKind.About, title, "$station · $whenText", intro, refRecord.links(website, tcopy))) }
            }
        }
    }

    // ───────────── 收听、收藏、每期提醒、分享 ─────────────
    val every = library.reminders.filter { it.weekly && it.stationId == target.stationId && SearchResults.seriesKey(it.title) == seriesKey }
    fun toggleEvery() {
        haptic()
        if (every.isNotEmpty()) {
            actions.onRemindEvery(every, false)
            return
        }
        // 一周播几天，就每天各设一条每周的提醒：从还没播的开始找，没有的按上一次推一周。节目表取不到时只设点进来的这一次。
        val candidates = (upcoming + listOfNotNull(onAir) + airings.past).map { Triple(it.startAt, it.endAt, it.performer.orEmpty()) to it.title }
            .ifEmpty { listOf(Triple(target.startAt, target.endAt, target.performer) to target.title) }
        val reminders = candidates.distinctBy { (times, _) -> weekdayIndex(times.first) to broadcastClock(times.first) }.map { (times, name) ->
            Reminder(target.stationId, name, times.first, times.second, leadMinutes = 0, weekly = true, performer = times.third).nextWeek(now)
        }
        actions.onRemindEvery(reminders, true)
    }
    val favorite = library.favoritePrograms.any { it.stationId == target.stationId && it.title == target.title }
    val targetStatus = programStatus(target.startAt, target.endAt, now)
    // 节目表还没到时，先按点进来的这一次决定有哪些按钮。
    val live = onAir != null || (!settled && targetStatus == ProgramStatus.OnAir)
    val shareable = latest ?: if (!settled && targetStatus == ProgramStatus.Replayable) target.toProgramEntry() else null
    FlowRow(modifier = Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (live) Pill(null, strings.listenLive, onClick = { actions.onPlayLive(target.stationId) }, live = true)
        Pill(if (favorite) PlayerIcons.StarFilled else PlayerIcons.Star, if (favorite) strings.favoritedLabel else strings.favoriteAction, accent = favorite, onClick = {
            haptic()
            actions.onToggleFavorite(target.copy(performer = performer, imageUrl = imageUrl, startAt = ref?.startAt ?: target.startAt, endAt = ref?.endAt ?: target.endAt))
        })
        if (programs == null || airings.all.isNotEmpty()) {
            Pill(if (every.isNotEmpty()) PlayerIcons.BellFilled else PlayerIcons.Bell, tcopy.remindEvery, filled = every.isNotEmpty(), onClick = ::toggleEvery)
        }
        shareable?.let { program ->
            Pill(PlayerIcons.Share, copy.share, onClick = { app.share(Moment(program, parseTokyoCompactTimestamp(program.startAt) ?: now)) })
        }
    }

    // ───────────── 主持 ─────────────
    // 点进来的这一次没有登记主持（收藏了很久的节目，那一期的资料可能没了）：用最近的一次。
    val ownHosts = rememberHosts(target.stationId, target.startAt, target.performer)
    val otherHosts = if (ownHosts?.isEmpty() == true && ref != null && ref.startAt != target.startAt) rememberHosts(ref.stationId, ref.startAt, ref.performer.orEmpty()) else null
    val hosts = if (ownHosts?.isEmpty() == true && !settled) null else otherHosts ?: ownHosts
    HostsRow(hosts, written = hostPart(target.performer.ifBlank { performer }))

    // ───────────── 每一期 ─────────────
    val autoEpisodes = translate.auto(TranslateKind.Episode)
    var opened by remember { mutableStateOf<String?>(null) }
    var touched by remember { mutableStateOf(false) }
    val openStart = if (touched) opened else latest?.startAt
    fun linesShown(program: ProgramEntry) = firstLines(ownLines(program), if (openStart == program.startAt) EXCERPT_CHARS else LINE_CHARS)
    // 收起的只看得到一行，先翻开头；点开的多翻几行。等这几期的介绍都到了一起翻，不一期发一个请求。
    val wantedLines = if (loaded) shown.flatMap(::linesShown) else emptyList()
    WantTexts(translate, autoEpisodes, TextFormat.Text, title, wantedLines)

    // 一天里分两段播的（第一部、第二部），按天排，一天一行。
    val replayDays = replays.groupBy { broadcastDayKey(it.startAt) }.map { (day, parts) -> day to parts.sortedBy { it.startAt } }
    val wholeMinutes = replayDays.maxOfOrNull { (_, parts) -> parts.sumOf { it.toLater().minutes } } ?: 0
    SectionHead(if (split) strings.replayLabel else tcopy.episodes, Modifier.padding(top = 26.dp)) {
        Text(if (split) podcastStrings().wholeShow(copy.hoursMinutes(wholeMinutes)) else tcopy.episodesHint, style = playerTextStyle(12), color = palette.ink2, modifier = Modifier.padding(end = 10.dp))
        if (!split && (!ready || shown.any { ownLines(it).isNotEmpty() || records[it.startAt]?.hasChapter == true })) TranslateButton(translate, TranslateKind.Episode)
    }
    SlideSwap(Unit.takeIf { ready }) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (programs != null && airings.all.isEmpty()) Text(strings.noAiringsFound, style = playerTextStyle(13), color = palette.ink2, modifier = Modifier.padding(vertical = 14.dp))
            if (soon.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().bottomHairline(palette.line).padding(vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(tcopy.notYet, style = playerTextStyle(13), color = palette.ink2, modifier = Modifier.align(Alignment.CenterVertically))
                    soon.take(6).forEach { program ->
                        val clock = broadcastClock(program.startAt)
                        val guest = guestPart(program.performer.orEmpty())
                        val on = library.reminders.any { it.stationId == program.stationId && it.startAt == program.startAt }
                        DateChip(
                            icon = if (on) PlayerIcons.BellFilled else PlayerIcons.Bell,
                            text = dateOf(program.startAt),
                            note = guest.ifEmpty { clock },
                            label = tcopy.remindAt("${dateOf(program.startAt)} $clock $guest".trim()),
                            plain = true,
                            onClick = { actions.onRemind(program) },
                        )
                    }
                }
            }
            if (split) ReplayDays(replayDays, ::dateOf, library, onPlay = { actions.onReplay(it, null) }, onToggleLater = { app.toggleLater(it.toLater(imageUrl)) })
            shown.forEach { program ->
                val status = program.statusAt(now)
                val record = records[program.startAt]
                val item = program.toLater(imageUrl)
                val sameDay = airings.all.any { it !== program && broadcastDayKey(it.startAt) == broadcastDayKey(program.startAt) }
                EpisodeRow(
                    translate = translate,
                    title = title,
                    program = program,
                    status = status,
                    date = dateOf(program.startAt),
                    under = if (sameDay) broadcastClock(program.startAt) else dayAndClock(program.startAt).first.substringAfter(' '),
                    lines = linesShown(program),
                    open = openStart == program.startAt,
                    hasHighlights = status == ProgramStatus.Replayable && record?.hasChapter == true,
                    later = library.later.any { it.key == item.key },
                    now = now,
                    onToggle = {
                        opened = if (openStart == program.startAt) null else program.startAt
                        touched = true
                    },
                    onPlay = when (status) {
                        ProgramStatus.OnAir -> ({ actions.onPlayLive(program.stationId) })
                        ProgramStatus.Replayable -> ({ actions.onReplay(program, null) })
                        else -> null
                    },
                    onPlayAt = { actions.onReplay(program, Instant.fromEpochMilliseconds(it)) },
                    onRead = lines[program.startAt]?.takeIf { it.isNotEmpty() }?.let { all ->
                        val (day, clock) = dayAndClock(program.startAt)
                        val meta = "$day $clock–${broadcastClock(program.endAt, broadcastDayKey(program.startAt))}"
                        ({ app.openReader(ReaderText(TranslateKind.Episode, title, meta, all, record.links(website, tcopy))) })
                    },
                    onToggleLater = if (status == ProgramStatus.Replayable) ({ app.toggleLater(item) }) else null,
                )
            }
            if (!split && episodes.size > SHOWN_EPISODES) {
                TextLink(if (more) strings.hideAirings else strings.moreAirings(episodes.size - SHOWN_EPISODES), height = 44.dp) { more = !more }
            }
        }
    }

    val names = rememberEpisodeNames()
    SlideSwap(samePodcast.takeIf { ready }) { EarlierAsPodcast(names, it, before = replays.minOfOrNull { replay -> broadcastDayKey(replay.startAt) }, now) }
    SlideSwap(segments.takeIf { ready && it.isNotEmpty() }) { SegmentPodcasts(translate, title, it, now) }

    RecentSongs(tcopy.recentSongs, latest?.takeIf { ready && refRecord?.music == true })
}

internal fun DetailTarget.toProgramEntry() = ProgramEntry(stationId, title, "", performer.ifBlank { null }, startAt, endAt, null, imageUrl, null)

internal fun ProgramEntry.toDetailTarget() = DetailTarget(stationId, title, performer.orEmpty(), startAt, endAt, imageUrl)

internal fun ProgramEntry.toLater(fallbackImage: String? = null) = LaterItem(stationId, title, performer.orEmpty(), imageUrl ?: fallbackImage, startAt, endAt)

/** 回听收成一排日期：点了从头听，长按（电脑上右键）加到稍后听。一天里分几段播的，一天一行，写几点。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReplayDays(days: List<Pair<String, List<ProgramEntry>>>, dateOf: (String) -> String, library: LibraryState, onPlay: (ProgramEntry) -> Unit, onToggleLater: (ProgramEntry) -> Unit) {
    val strings = appStrings()
    val copy = savedStrings()
    val inParts = days.any { (_, parts) -> parts.size > 1 }
    val chip: @Composable (ProgramEntry) -> Unit = { program ->
        val date = dateOf(program.startAt)
        val clock = broadcastClock(program.startAt)
        val added = library.later.any { it.key == program.toLater().key }
        val face: @Composable () -> Unit = { DateChip(if (added) PlayerIcons.LaterAdded else PlayerIcons.Play, if (inParts) clock else date, strings.replayOn(date) + if (inParts) " $clock" else "", onClick = { onPlay(program) }) }
        Box(Modifier.rowMenu(lift = face, menu = {
            listOf(
                RowMenuItem(PlayerIcons.Play, copy.playFromStart) { onPlay(program) },
                RowMenuItem(if (added) PlayerIcons.LaterAdded else PlayerIcons.Later, if (added) copy.laterRemove else copy.laterProgram) { onToggleLater(program) },
            )
        })) { face() }
    }
    if (!inParts) {
        FlowRow(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { days.forEach { (_, parts) -> chip(parts.first()) } }
        return
    }
    Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        days.forEach { (_, parts) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(dateOf(parts.first().startAt), style = playerTextStyle(14, FontWeight.SemiBold), color = radikoPalette().ink, modifier = Modifier.width(74.dp))
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { parts.forEach { chip(it) } }
            }
        }
    }
}

/** 星期几（0–6）：每期提醒按它分。 */
private fun weekdayIndex(startAt: String): Long = (((parseTokyoCompactTimestamp(startAt) ?: Instant.fromEpochMilliseconds(0)) + 9.hours).epochSeconds / 86_400) % 7

/** 一次次播出登记的资料；还没取到的键不在里面，没有登记、取不到的是 null。已经取过的第一次就有。 */
@Composable
private fun rememberRecords(programs: List<Pair<String, String>>): Map<String, ProgramRecord?> {
    val repository = remember { RadikoAppGraph.contentRepository }
    val records = remember { mutableStateMapOf<String, ProgramRecord?>() }
    programs.forEach { (station, start) -> if (start !in records) repository.knownRecord(station, start)?.let { records[start] = it } }
    LaunchedEffect(programs) {
        val missing = programs.filter { it.second !in records }
        if (missing.isEmpty()) return@LaunchedEffect
        // 一起取、一起显示。
        val found = coroutineScope {
            missing.map { (station, start) ->
                async {
                    start to try {
                        repository.record(station, start)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    }
                }
            }.awaitAll()
        }
        records.putAll(found)
    }
    return records
}

private class SeasonState(val value: Season?, val done: Boolean)

@Composable
private fun rememberSeason(id: String?): SeasonState {
    val repository = remember { RadikoAppGraph.contentRepository }
    var state by remember(id) { mutableStateOf(id?.let(repository::knownSeason)?.let { SeasonState(it, true) } ?: SeasonState(null, false)) }
    LaunchedEffect(id) {
        if (id == null || state.done) return@LaunchedEffect
        val season = runCatching { repository.season(id) }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        state = SeasonState(season, true)
    }
    return state
}

/** 主持（不含嘉宾）；还在取的时候是 null。 */
@Composable
private fun rememberHosts(stationId: String, startAt: String, performer: String): List<CastMember>? {
    val repository = remember { RadikoAppGraph.peopleRepository }
    var members by remember(stationId, startAt) { mutableStateOf(repository.peekCast(stationId, startAt)) }
    LaunchedEffect(stationId, startAt) {
        if (members == null) members = runCatching { repository.cast(stationId, startAt, performer) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())
    }
    return members?.filterNot { it.guest }
}

/** 主持：有人物资料的点了看这个人；没有登记的写节目表上的名字。还在取的时候这一行先空着，不先写一遍再换成带照片的。 */
@Composable
private fun HostsRow(hosts: List<CastMember>?, written: String) {
    val known = rememberArrived(rememberReady(hosts != null, READY_MS))
    if (written.isEmpty() && hosts.isNullOrEmpty()) return
    val label = savedStrings().host
    Box(Modifier.padding(top = 16.dp).peopleFrame(), contentAlignment = Alignment.CenterStart) {
        if (known) PeopleRow(listOf(PeopleGroup(label, hosts.orEmpty().map { it.person }, written)), Modifier.appear())
        else Text(label, style = playerTextStyle(13), color = radikoPalette().ink2)
    }
}

@Composable
private fun EpisodeRow(
    translate: Translate,
    /** 节目名（去掉每期不同的部分）。 */
    title: String,
    program: ProgramEntry,
    status: ProgramStatus,
    date: String,
    /** 日期下面：星期，一天播几次时是几点。 */
    under: String,
    /** 这一期自己的介绍的开头（日文）；和别的期一样、没有时为空。 */
    lines: List<String>,
    open: Boolean,
    /** 有章节的才有看点。 */
    hasHighlights: Boolean,
    later: Boolean,
    now: Instant,
    onToggle: () -> Unit,
    onPlay: (() -> Unit)?,
    onPlayAt: (Long) -> Unit,
    onRead: (() -> Unit)?,
    onToggleLater: (() -> Unit)?,
) {
    val strings = appStrings()
    val copy = savedStrings()
    val tcopy = translateStrings()
    val palette = radikoPalette()
    val auto = translate.auto(TranslateKind.Episode)
    val guest = guestPart(program.performer.orEmpty())
    // 有的节目把这一期的题目写在节目名后面。
    val own = remember(program.title, title) {
        program.title.nfkc().let { full -> if (full.startsWith(title)) full.drop(title.length).replace(OWN_HEAD, "").replace(OWN_PART, "") else "" }
    }
    val translated = translatedLines(translate, auto, lines)
    val line = (translated ?: lines).joinToString(if (open) "\n" else " ")
    val name = if (guest.isNotEmpty()) "${copy.guest} $guest" else own
    val days = replayDaysLeft(program.startAt, now)
    val last = status == ProgramStatus.Replayable && (replayExpiresAt(program.startAt)?.let { it - now < 1.days } == true)
    Row(
        modifier = Modifier.fillMaxWidth().bottomHairline(palette.line).padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.width(50.dp).padding(top = 1.dp)) {
            Text(date, style = playerTextStyle(14, FontWeight.SemiBold), color = palette.ink, maxLines = 1)
            Text(under, style = playerTextStyle(12), color = palette.ink2, maxLines = 1)
        }
        Column(modifier = Modifier.weight(1f).animateContentSize(tween(durationMillis = 300, easing = RadikoMotion.EaseSlide))) {
            val interaction = remember { MutableInteractionSource() }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 36.dp)
                    .hoverIfSupported(interaction)
                    .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onToggle),
            ) {
                val ink = animatedHoverTint(interaction, rest = palette.ink)
                if (status == ProgramStatus.OnAir) Text("● ${strings.onAirNowTag}", style = playerTextStyle(12, FontWeight.SemiBold), color = palette.accent)
                if (name.isNotEmpty()) Text(name, style = playerTextStyle(15, FontWeight.SemiBold, 1.4f), color = ink, maxLines = if (open) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
                if (line.isNotEmpty()) {
                    Text(
                        line,
                        style = if (name.isEmpty()) playerTextStyle(14, lineHeight = 1.57f) else playerTextStyle(13, lineHeight = 1.54f),
                        color = if (name.isEmpty()) ink else palette.ink2,
                        maxLines = if (open) 3 else 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fadeInOnChange(translated != null),
                    )
                } else if (name.isEmpty()) {
                    Text("${broadcastClock(program.startAt)}–${broadcastClock(program.endAt, broadcastDayKey(program.startAt))}", style = playerTextStyle(14, lineHeight = 1.57f), color = ink)
                }
            }
            if (last) Text(expiresText(copy, now), style = playerTextStyle(12, lineHeight = 1.5f), color = palette.accent)
            if (open && status == ProgramStatus.Replayable && !last) {
                Row(modifier = Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    DayBlocks(days)
                    Text(copy.daysLeft(days), style = playerTextStyle(12, lineHeight = 1.5f), color = palette.ink2)
                }
            }
            if (open && hasHighlights) HighlightRows(translate, auto, title, program, onPlayAt = onPlayAt)
            if (open && (onRead != null || onToggleLater != null)) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(top = 2.dp)) {
                    onRead?.let { TextLink(tcopy.readFull, size = 13, onClick = it) }
                    onToggleLater?.let { toggle ->
                        TextLink(
                            if (later) copy.laterAdded else copy.laterAdd,
                            icon = if (later) PlayerIcons.LaterAdded else PlayerIcons.Later,
                            size = 13,
                            color = if (later) palette.accent else palette.info,
                            onClick = toggle,
                        )
                    }
                }
            }
        }
        if (onPlay != null) {
            val live = status == ProgramStatus.OnAir
            CircleActionButton(
                PlayerIcons.Play,
                if (live) strings.listenLive else strings.replayOn(date),
                onClick = onPlay,
                tint = if (live) palette.accent else palette.ink,
                borderColor = if (live) palette.accent else palette.lineStrong,
                iconSize = 14.dp,
            )
        } else {
            Text(strings.notReplayable, style = playerTextStyle(12), color = palette.ink3)
        }
    }
}

/** 「明早 5 点到期」；0 点到 5 点之间，「明早」其实是今早。 */
internal fun expiresText(copy: com.radiko.i18n.SavedStrings, now: Instant): String =
    if (tokyoCompactTimestamp(now).substring(8, 10).toInt() < 5) copy.expiresToday else copy.expiresTomorrow

/** 这一期的三段看点：时刻和标题，点了从那里听。译文和播放页的时间轴共用。取之前先占着三行的地方，没有看点的再收起来。 */
@Composable
internal fun HighlightRows(translate: Translate, auto: Boolean, title: String, program: ProgramEntry, top: Dp = 6.dp, lines: Int = 1, onPlayAt: (Long) -> Unit) {
    val strings = appStrings()
    val tcopy = translateStrings()
    val palette = radikoPalette()
    val haptic = rememberTouchHaptic()
    val repository = remember { RadikoAppGraph.contentRepository }
    var parts by remember(program.startAt) { mutableStateOf(repository.knownHighlights(program.stationId, program.startAt)?.take(3)) }
    LaunchedEffect(program.startAt) {
        if (parts == null) parts = runCatching { repository.highlights(program.stationId, program.startAt) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList()).take(3)
    }
    val sources = remember(parts) { parts.orEmpty().filter { it.needsTranslation }.map { it.source } }
    WantTexts(translate, auto, TextFormat.Part, title, sources)
    if (parts?.isEmpty() == true) return
    Column(modifier = Modifier.padding(top = top).heightIn(min = 100.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        parts?.forEach { part: Chapter ->
            val translated = if (auto && part.needsTranslation) chapterText(translate.text(TextFormat.Part, part.source)) else null
            val label = part.song?.let { "♪ ${it.title}" } ?: chapterTitle(strings, part, translated)
            val time = calendarClock(tokyoCompactTimestamp(Instant.fromEpochMilliseconds(part.start)))
            val interaction = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .appear()
                    .fillMaxWidth()
                    .heightIn(min = 32.dp)
                    .hoverIfSupported(interaction)
                    .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                        haptic()
                        onPlayAt(part.start)
                    }
                    .semantics { contentDescription = tcopy.playFrom(time, label) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(time, style = playerTextStyle(13, FontWeight.Medium), color = palette.info, modifier = Modifier.width(40.dp))
                Text(label, style = playerTextStyle(13), color = animatedHoverTint(interaction, rest = palette.ink), maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(vertical = if (lines > 1) 3.dp else 0.dp).fadeInOnChange(translated != null))
            }
        }
    }
}

/** 音乐节目最近一期放过的歌：点了打开歌曲卡。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecentSongs(label: String, program: ProgramEntry?) {
    val copy = savedStrings()
    val app = LocalAppActions.current
    var open by remember { mutableStateOf(false) }
    var songs by remember(program?.startAt) { mutableStateOf(emptyList<OnAirSong>()) }
    LaunchedEffect(program?.startAt) {
        val from = program?.startAt?.let(::parseTokyoCompactTimestamp) ?: return@LaunchedEffect
        val to = parseTokyoCompactTimestamp(program.endAt) ?: return@LaunchedEffect
        songs = songsIn(program, RadikoAppGraph.songsBetween(program.stationId, from, to))
    }
    val arrived = rememberArrived(songs.size >= MIN_SONGS)
    SlideSwap(program?.takeIf { arrived }) { played ->
        Column(modifier = Modifier.fillMaxWidth()) {
            SectionHead(label, Modifier.padding(top = 26.dp)) {
                if (songs.size > SHOWN_SONGS) TextLink(if (open) copy.less else copy.all(songs.size), size = 13, height = 24.dp) { open = !open }
            }
            SongTiles(songs.let { if (open) it else it.take(SHOWN_SONGS) }.map { it.ref }, columns = 4, showArtist = false, modifier = Modifier.padding(top = 14.dp)) { index ->
                val song = songs[index]
                app.openSong(song.ref, played.heardAt(song.startCompact))
            }
        }
    }
}
