package com.radiko.ui.screens

import com.radiko.station.ProgramEntry
import com.radiko.program.tokyoCompactTimestamp
import com.radiko.platform.PlatformReminderScheduler
import com.radiko.library.nextStart
import com.radiko.library.nextWeek
import com.radiko.library.Reminder
import com.radiko.library.FavoriteProgram
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.selection.toggleable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.radiko.discover.ChainEvent
import com.radiko.discover.ChainNow
import com.radiko.discover.Topic
import com.radiko.discover.isFresh
import com.radiko.discover.toProgram
import com.radiko.i18n.podcastStrings
import com.radiko.podcast.ChannelRef
import com.radiko.podcast.Episode
import com.radiko.podcast.LaterEntry
import com.radiko.podcast.PodcastError
import com.radiko.share.episodeLink
import com.radiko.share.podcastLink
import com.radiko.station.hasEventToday
import com.radiko.station.withEvents
import com.radiko.subtitles.TranslateKind
import com.radiko.translate.TextFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.map
import com.radiko.i18n.appStrings
import com.radiko.i18n.discoverStrings
import com.radiko.platform.ConnectionType
import com.radiko.platform.PlatformConnectionInfo
import com.radiko.platform.PlatformRuntimeInfo
import com.radiko.program.parseTokyoCompactTimestamp
import com.radiko.program.programAt
import com.radiko.program.progressAt
import com.radiko.station.ALL_AREAS_ID
import com.radiko.station.StationCatalog
import com.radiko.station.StationRegistry
import com.radiko.ui.components.LocalWindowChrome
import com.radiko.ui.components.WindowControls
import com.radiko.ui.components.windowDragArea
import com.radiko.ui.theme.radikoPalette
import com.radiko.ui.viewmodel.PlaybackMode
import com.radiko.ui.viewmodel.RadikoAppGraph
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.datetime.Clock
import org.jetbrains.compose.resources.painterResource
import radiko_app.shared.generated.resources.Res
import radiko_app.shared.generated.resources.logo1
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import kotlin.math.roundToInt
import androidx.compose.foundation.border
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.radiko.i18n.savedStrings
import com.radiko.library.HeardAt
import com.radiko.library.LaterItem
import com.radiko.library.SavedSong
import com.radiko.songs.SongRef
import com.radiko.tour.TipId
import kotlin.time.Duration
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.Instant
import com.radiko.translate.translateStrings

@Composable
fun HomeScreen(
    showHeader: Boolean = true,
    onOpenSettings: () -> Unit = {},
) {
    val playerViewModel = remember { RadikoAppGraph.playerViewModel }
    val stationListViewModel = remember { RadikoAppGraph.createStationListViewModel() }
    val nowPlayingViewModel = remember { RadikoAppGraph.nowPlayingViewModel }
    val settingsRepository = remember { RadikoAppGraph.settingsRepository }

    val playerState by playerViewModel.state.collectAsState()
    val stationState by stationListViewModel.state.collectAsState()
    val nowPlayingState by nowPlayingViewModel.state.collectAsState()
    val settingsState by settingsRepository.state.collectAsState()
    val appUpdateChecker = remember { RadikoAppGraph.appUpdateChecker }
    val pendingUpdate by appUpdateChecker.pendingUpdate.collectAsState()
    val stationGridState = rememberLazyGridState()
    val strings = appStrings()
    val drivingModeEnabled = settingsState.drivingModeEnabled

    // 第五轮：分区（电台 / 搜索 / 我的）、节目搜索、我的、开播提醒（canvas「第五轮」）。
    var tab by rememberSaveable { mutableStateOf(MainTab.Radio) }
    val searchViewModel = remember { RadikoAppGraph.searchViewModel }
    val searchState by searchViewModel.state.collectAsState()
    val libraryRepository = remember { RadikoAppGraph.libraryRepository }
    val library by libraryRepository.state.collectAsState()
    var reminderDraft by remember { mutableStateOf<ReminderDraft?>(null) }
    // 第六轮：节目详情、长按电台的菜单、「我的」的编辑、取消收藏后的「撤销」。
    val sheets = remember { SheetStackState() }
    var rowMenu by remember { mutableStateOf<RowMenuTarget?>(null) }
    var stationMenu by remember { mutableStateOf<StationMenuTarget?>(null) }
    var mineEditing by remember { mutableStateOf(false) }
    var undo by remember { mutableStateOf<UndoOffer?>(null) }
    // 第七轮：新版导览（欢迎页 + 第一次走到那里才出现的小纸条，canvas「第七轮」）。
    val tour = remember { RadikoAppGraph.tourController }
    val tourRepository = remember { RadikoAppGraph.tourRepository }
    val tourState by tourRepository.state.collectAsState()
    SideEffect {
        HomeBackNavigation.register(
            enabled = mineEditing || tab != MainTab.Radio,
        ) {
            // 菜单、弹层、提醒卡片各自登记在 BackLayers 里，先退它们。
            if (mineEditing) mineEditing = false else tab = MainTab.Radio
        }
    }
    val favoriteStationIds = remember(library.favoriteStations) { library.favoriteStations.toSet() }
    val reminderIds = remember(library.reminders) { library.reminders.map { it.id }.toSet() }
    val favoriteProgramKeys = remember(library.favoritePrograms) { library.favoritePrograms.map { it.key }.toSet() }
    // 一打开就预先取好「大家在回听」（换地区时重取），切到搜索页时整块直接出现。
    LaunchedEffect(playerState.currentAreaId) {
        searchViewModel.loadPopular(playerState.currentAreaId)
    }
    // 今日话题、连着听、飙升榜（发现页，canvas「第三步」）。
    val chainPlayer = remember { RadikoAppGraph.chainPlayer }
    val chain by chainPlayer.chain.collectAsState()
    val topicsRepository = remember { RadikoAppGraph.topicsRepository }
    val trendRepository = remember { RadikoAppGraph.trendRepository }
    val topicDays by topicsRepository.days.collectAsState()
    val trend by trendRepository.programs.collectAsState()
    val topicArea = playerState.currentAreaId.takeIf { it != ALL_AREAS_ID } ?: "JP13"
    var askedArea by remember { mutableStateOf<String?>(null) }
    var chartTab by rememberSaveable { mutableStateOf(ChartTab.Trend) }
    val discoverScroll = rememberScrollState()
    /** 发现页「按类型找节目」打开着的那一类。 */
    var genrePick by remember { mutableStateOf<GenrePick?>(null) }
    LaunchedEffect(tab, searchState.query.isBlank()) { if (tab != MainTab.Search || searchState.query.isNotBlank()) genrePick = null }
    // 打开着发现页才去取（第一次要几十个请求）。
    LaunchedEffect(tab == MainTab.Search, topicArea) {
        if (tab != MainTab.Search) return@LaunchedEffect
        trendRepository.refresh()
        topicsRepository.load(topicArea)
        askedArea = topicArea
    }
    // 以前打开过发现页的：先读出上次存的；不在用流量时，过几秒在后台取好当天的，切过去就是整块。
    LaunchedEffect(Unit) {
        if (!topicsRepository.restore() || PlatformConnectionInfo.currentConnectionType() == ConnectionType.CELLULAR) return@LaunchedEffect
        delay(5_000L)
        topicsRepository.load(topicArea)
    }
    /** 打开播放页。连着听时换来换去，不取每个台的节目表和歌。 */
    fun openPlayer(stationId: String) = nowPlayingViewModel.show(stationId, load = chainPlayer.chain.value == null)
    // 播客（canvas「Radikall 播客」）。
    val podcastPlayer = remember { RadikoAppGraph.podcastPlayer }
    val podcastLibrary = remember { RadikoAppGraph.podcastLibrary }
    val podcastState by podcastLibrary.state.collectAsState()
    /** 在听播客：底部播放条、播放页都换成播客的；广播这时停着。 */
    val podcastEpisode by remember { podcastPlayer.state.map { it.episode }.distinctUntilChanged() }.collectAsState(podcastPlayer.state.value.episode)
    var discoverSide by rememberSaveable { mutableStateOf(DiscoverSide.Radio) }
    val finderState = remember { PodcastFinderState() }
    val podcastScroll = rememberScrollState()
    val pcopy = podcastStrings()
    val episodeNames = rememberEpisodeNames()
    val podcastTitle = podcastEpisode?.let { episodeNames.of(it, plain = true).text }
    podcastEpisode?.let { WantTexts(episodeNames.translate, episodeNames.translate.auto(TranslateKind.Episode), TextFormat.Text, it.channelTitle, listOfNotNull(episodeNames.source(it))) }
    // 通知栏上写的、「听到哪里」记着的标题，和现在界面上写的一样。
    LaunchedEffect(podcastTitle, episodeNames) { podcastPlayer.titleOf = { episodeNames.of(it, plain = true).text } }
    // 没有标题的一集用看点当标题：没打开播放页时也要取。
    LaunchedEffect(podcastEpisode?.id) {
        val episode = podcastEpisode ?: return@LaunchedEffect
        if (episode.isUntitled && episode.hasChapters) runCatching { RadikoAppGraph.podcastRepository.chapters(episode.id) }.onFailure { if (it is CancellationException) throw it }
    }
    // 离开搜索（换分区、去播放页、设提醒）时先让搜索框失去焦点、收起键盘：
    // 不然输入框的光标小水滴会留在播放页上面，键盘收起时还会让播放页推上来的动画卡一下。
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    // 收起时输入法会把还没确认的字（拼音、假名）丢掉或换成候选词再交上来：这一下不当成用户改了搜索词，
    // 不然回来时搜索词没了、或者变成一个搜不到的词。
    val ignoreQueryUntil = remember { longArrayOf(0L) }
    fun leaveSearchField() {
        ignoreQueryUntil[0] = Clock.System.now().toEpochMilliseconds() + 600L
        keyboard?.hide()
        focusManager.clearFocus(force = true)
    }
    // 点进搜索框又去滑发现页：不搜了，收起键盘和最近搜索。
    LaunchedEffect(discoverScroll.isScrollInProgress) { if (discoverScroll.isScrollInProgress && tab == MainTab.Search) leaveSearchField() }
    // 全部电台的节目表（canvas「Radikall 节目表」）：选了哪天、滑到哪儿，切走再回来还在。
    val tableState = remember { TimetableState() }
    var tableLine by remember { mutableStateOf(emptyList<com.radiko.program.DayProgram>()) }
    fun selectTab(next: MainTab) {
        if (next != tab) leaveSearchField()
        tableState.picked = null
        genrePick = null
        if (next != tab) {
            mineEditing = false
            sheets.dismiss()
        }
        tab = next
    }
    /** [inside]：从弹层里点进去的，叠在上面，能退回来。 */
    fun openSheet(sheet: Sheet, inside: Boolean = false) {
        leaveSearchField()
        stationMenu = null
        rowMenu = null
        sheets.open(sheet, inside)
    }
    fun openDetail(target: DetailTarget) = openSheet(Sheet.Program(target))
    fun offerUndo(label: String, button: String? = null, more: Pair<String, () -> Unit>? = null, restore: (() -> Unit)?) {
        undo = UndoOffer(Clock.System.now().toEpochMilliseconds(), label, button, more, restore)
    }
    // 搜索框所在的页面还在不在屏幕上：手机上只在「搜索」分区，桌面上顶栏一直在（宽窄在下面量好后写进来）。
    var isWideLayout by remember { mutableStateOf(false) }
    fun openReminder(stationId: String, title: String, performer: String, startAt: String, endAt: String, defaultWeekly: Boolean = false) {
        leaveSearchField()
        PlatformReminderScheduler.requestPermission()
        reminderDraft = ReminderDraft(stationId, title, performer, startAt, endAt, libraryRepository.reminderFor(stationId, startAt), defaultWeekly)
    }
    /** 从头回听，或者从 [at] 那一刻开始；弹层都收起来，打开播放页。 */
    fun replay(program: ProgramEntry, at: Instant? = null) {
        leaveSearchField()
        sheets.dismiss()
        val start = parseTokyoCompactTimestamp(program.startAt)
        playerViewModel.playTimefree(program, offset = if (at != null && start != null) at - start else Duration.ZERO, autoPlay = true)
        openPlayer(program.stationId)
    }
    fun playStation(stationId: String) {
        leaveSearchField()
        sheets.dismiss()
        playerViewModel.playStation(stationId)
    }
    val saved = savedStrings()
    val laterPlayer = remember { RadikoAppGraph.laterPlayer }
    val upNext by laterPlayer.upNext.collectAsState()
    LaunchedEffect(saved) { laterPlayer.finished.collect { done -> offerUndo(saved.finished, saved.putBack, restore = done.putBack) } }
    /** 播客的播放页。 */
    fun openPodcastPage() {
        if (podcastPlayer.state.value.episode == null) return
        sheets.dismiss()
        nowPlayingViewModel.show("", load = false)
    }
    fun playEpisode(episode: Episode, list: List<Episode>?, at: Double?) {
        leaveSearchField()
        podcastPlayer.play(episode, list, at)
        openPodcastPage()
    }
    fun playLater(entry: LaterEntry) {
        leaveSearchField()
        sheets.dismiss()
        laterPlayer.play(entry)
        if (entry is LaterEntry.Radio) openPlayer(entry.item.stationId) else openPodcastPage()
    }
    /** 加到稍后听；已经在里面的移出去。都能撤销。 */
    fun toggleLater(item: LaterItem) {
        val index = libraryRepository.removeLater(item.key)
        if (index >= 0) {
            offerUndo(saved.removedFromLater) { libraryRepository.restoreLater(item, index) }
        } else {
            libraryRepository.addLater(item)
            offerUndo(saved.addedToLater, more = saved.goSee to { openSheet(Sheet.Later) }) { libraryRepository.removeLater(item.key) }
        }
    }
    fun toggleLater(episode: Episode) {
        val index = podcastLibrary.removeLater(episode.id)
        if (index >= 0) {
            offerUndo(saved.removedFromLater) { podcastLibrary.restoreLater(episode, index) }
        } else {
            podcastLibrary.addLater(episode)
            offerUndo(saved.addedToLater, more = saved.goSee to { openSheet(Sheet.Later) }) { podcastLibrary.removeLater(episode.id) }
        }
    }
    fun removeLater(entry: LaterEntry) = when (entry) {
        is LaterEntry.Radio -> {
            val index = libraryRepository.removeLater(entry.item.key)
            if (index >= 0) offerUndo(saved.removedFromLater) { libraryRepository.restoreLater(entry.item, index) }
            Unit
        }
        is LaterEntry.Podcast -> toggleLater(entry.episode)
    }
    fun unsavePodcast(id: String, title: String): Boolean {
        val (item, index) = podcastLibrary.unsave(id) ?: return false
        offerUndo(strings.removedFavorite(title)) { podcastLibrary.restoreSaved(item, index) }
        return true
    }
    fun removeSong(song: SavedSong) {
        val index = libraryRepository.removeSong(song)
        if (index >= 0) offerUndo(strings.removedFavorite(song.title)) { libraryRepository.restoreSong(song, index) }
    }
    /** 从「听到过」的那一刻开始放。 */
    fun playHeard(heard: HeardAt) = replay(ProgramEntry(heard.stationId, heard.programTitle, "", null, heard.startAt, heard.endAt, null, null, null), parseTokyoCompactTimestamp(heard.at))
    val clipboard = LocalClipboardManager.current
    val uiScope = rememberCoroutineScope()
    // 搜到的电台：和以前首页的电台搜索一样跨区（台名、台号、地区名）。
    val allMatches = remember(searchState.query) {
        if (searchState.query.isBlank()) emptyList() else StationCatalog.sections(ALL_AREAS_ID, searchState.query).flatMap { it.stations }
    }
    val searchActions = SearchActions(
        onQueryChange = { query ->
            // 切走分区时输入法会把还没确认的字（拼音、假名）当成别的候选词交上来：页面已经不在了就不理它，免得换成一个搜不到的词。
            val typing = Clock.System.now().toEpochMilliseconds() >= ignoreQueryUntil[0]
            if (typing && (isWideLayout || tab == MainTab.Search)) searchViewModel.onQueryChange(query, playerState.currentAreaId)
        },
        onSubmit = { query ->
            if (query.isNotBlank()) {
                tourRepository.dismissSearchHint()
                searchViewModel.submit(query, playerState.currentAreaId)
            }
        },
        onSearchOriginal = { searchViewModel.searchOriginalOnly(playerState.currentAreaId) },
        onFilter = searchViewModel::setFilter,
        onRemoveRecent = libraryRepository::removeRecentSearch,
        onClearRecent = libraryRepository::clearRecentSearches,
        onPlayLive = { stationId ->
            searchViewModel.remember(searchState.query)
            playStation(stationId)
        },
        onPlayStation = { stationId ->
            searchViewModel.remember(searchState.query)
            playStation(stationId)
        },
        onReplay = { program ->
            searchViewModel.remember(searchState.query)
            replay(program)
        },
        onRemind = { hit -> openReminder(hit.stationId, hit.title, hit.performer, hit.startAt, hit.endAt) },
        onToggleFavorite = { hit ->
            libraryRepository.toggleFavoriteProgram(FavoriteProgram(hit.stationId, hit.title, hit.performer, hit.startAt, hit.endAt, hit.imageUrl))
        },
        onOpenDetail = { target ->
            searchViewModel.remember(searchState.query)
            openDetail(target)
        },
        onStationMenu = { station, bounds ->
            leaveSearchField()
            tour.done(TipId.MineHold)
            stationMenu = StationMenuTarget(station, bounds, withArt = false)
        },
    )
    val mineActions = MineActions(
        onResume = { entry ->
            val start = entry.programStartAt?.let(::parseTokyoCompactTimestamp)
            val position = entry.positionAt?.let(::parseTokyoCompactTimestamp)
            if (entry.replay && entry.programStartAt != null && entry.programEndAt != null && start != null) {
                val program = ProgramEntry(entry.stationId, entry.title, "", entry.performer.ifBlank { null }, entry.programStartAt, entry.programEndAt, null, entry.imageUrl, null)
                playerViewModel.playTimefree(program, offset = position?.let { it - start } ?: Duration.ZERO, autoPlay = true)
                openPlayer(entry.stationId)
            } else {
                playerViewModel.playStation(entry.stationId)
            }
        },
        onPlayStation = { stationId -> playStation(stationId) },
        // 收藏的节目旁的铃铛：和搜索页一样打开提醒卡片。已经有这档的每周提醒时打开它（可以改、可以取消）；
        // 没有时停在下一次还来得及提醒的播出，「每周都提醒」默认开着。
        onBell = { program ->
            val existing = library.reminders.firstOrNull { it.weekly && it.stationId == program.stationId && it.title == program.title }
            if (existing != null) {
                openReminder(existing.stationId, existing.title, existing.performer, existing.startAt, existing.endAt)
            } else {
                val next = program.nextStart(Clock.System.now())
                val start = parseTokyoCompactTimestamp(program.startAt)
                val end = parseTokyoCompactTimestamp(program.endAt)
                if (next != null && start != null && end != null) {
                    val upcoming = Reminder(program.stationId, program.title, tokyoCompactTimestamp(next), tokyoCompactTimestamp(next + (end - start)), 5, true, program.performer)
                        .nextWeek(Clock.System.now())
                    openReminder(upcoming.stationId, upcoming.title, upcoming.performer, upcoming.startAt, upcoming.endAt, defaultWeekly = true)
                }
            }
        },
        onRemoveReminder = libraryRepository::removeReminder,
        onAddStation = { selectTab(MainTab.Radio) },
        onOpenSettings = onOpenSettings,
        onOpenDetail = ::openDetail,
        onRemoveStation = { station ->
            val index = libraryRepository.removeFavoriteStation(station.id)
            if (index >= 0) offerUndo(strings.removedFavorite(station.name)) { libraryRepository.restoreFavoriteStation(station.id, index) }
        },
        onRemoveProgram = { program ->
            val index = libraryRepository.removeFavoriteProgram(program)
            if (index >= 0) offerUndo(strings.removedFavorite(program.title)) { libraryRepository.restoreFavoriteProgram(program, index) }
        },
        onStationMenu = { station, bounds, withArt ->
            tour.done(TipId.MineHold)
            stationMenu = StationMenuTarget(station, bounds, withArt)
        },
        onToggleEdit = { mineEditing = !mineEditing },
        onRemoveHistory = { entry ->
            val index = libraryRepository.removeHistory(entry)
            if (index >= 0) offerUndo(strings.removedFromHistory) { libraryRepository.restoreHistory(entry, index) }
        },
        onPlayLater = ::playLater,
        onOpenLater = { entry ->
            when (entry) {
                is LaterEntry.Radio -> openDetail(entry.item.run { DetailTarget(stationId, title, performer, startAt, endAt, imageUrl) })
                is LaterEntry.Podcast -> openSheet(Sheet.Podcast(entry.episode.channel))
            }
        },
        onRemoveLater = ::removeLater,
        podcasts = PodcastMineActions(
            onForget = { item -> podcastLibrary.forget(item.id)?.let { gone -> offerUndo(pcopy.forgotten) { podcastLibrary.restoreHeard(gone) } } },
            onDismiss = { podcast, episode ->
                podcastLibrary.setNewSince(podcast.id, episode.publishedAt)
                offerUndo(pcopy.dismissed) { podcastLibrary.setNewSince(podcast.id, podcast.newSince) }
            },
            onRemoveSaved = { unsavePodcast(it.id, it.title) },
        ),
        onOpenSong = { openSheet(Sheet.Song(it.ref, null)) },
        onRemoveSong = ::removeSong,
        onOpenPerson = { openSheet(Sheet.Person(it.name, it.imageUrl)) },
        onRemovePerson = { person ->
            val index = libraryRepository.removePerson(person)
            if (index >= 0) offerUndo(strings.removedFavorite(person.name)) { libraryRepository.restorePerson(person, index) }
        },
        onOpenSongs = { openSheet(Sheet.Songs) },
        onOpenLaterList = { openSheet(Sheet.Later) },
    )
    val programActions = ProgramHomeActions(
        onPlayLive = ::playStation,
        onReplay = ::replay,
        onRemind = { program -> openReminder(program.stationId, program.title, program.performer.orEmpty(), program.startAt, program.endAt) },
        onRemindEvery = { reminders, on ->
            if (on) {
                PlatformReminderScheduler.requestPermission()
                reminders.forEach(libraryRepository::setReminder)
            } else {
                reminders.forEach { libraryRepository.removeReminder(it.id) }
            }
        },
        onToggleFavorite = { target ->
            libraryRepository.toggleFavoriteProgram(FavoriteProgram(target.stationId, target.title, target.performer, target.startAt, target.endAt, target.imageUrl))
        },
    )

    // 首页的唱片架（canvas「Radikall 首页海报 构思」）：回到电台这一页时看一次要不要更新，几小时才真的问一次。
    val posterRepository = remember { RadikoAppGraph.posterRepository }
    val shelf by posterRepository.shelf.collectAsState()
    LaunchedEffect(tab == MainTab.Radio) { if (tab == MainTab.Radio) posterRepository.refresh() }
    /** 特集打开特集页；播客直接打开播客；单集打开它所在的播客。 */
    fun openPoster(poster: com.radiko.posters.Poster) {
        when (poster.kind) {
            com.radiko.posters.PosterKind.Special -> openSheet(Sheet.Special(poster))
            com.radiko.posters.PosterKind.Channel -> openSheet(Sheet.Podcast(ChannelRef(poster.target, poster.spine, "", null)))
            com.radiko.posters.PosterKind.Episode -> uiScope.launch {
                runCatching { RadikoAppGraph.podcastRepository.episode(poster.target) }.getOrNull()?.let { openSheet(Sheet.Podcast(it.channel)) }
            }
        }
    }

    /** 弹层里点进去的叠在上面，页面上点的换掉原来那张。 */
    fun openTopic(topic: Topic, dayKey: String, areaId: String) = openSheet(Sheet.Topic(topic, dayKey, areaId), inside = sheets.pages.isNotEmpty())
    val chainNow = chain?.let { ChainNow(it.topic.id, it.talk.id, playerState.isPlaying || playerState.isLoading) }

    val personActions = PersonActions(
        onToggleSaved = libraryRepository::togglePerson,
        onGuestAlerts = { person, on ->
            if (on) PlatformReminderScheduler.requestPermission()
            libraryRepository.setGuestAlerts(person, on)
        },
        onReplay = { hit -> replay(hit.toProgramEntry()) },
        onPlayLive = ::playStation,
        onRemind = { hit -> openReminder(hit.stationId, hit.title, hit.performer, hit.startAt, hit.endAt) },
        onOpenProgram = { target -> openSheet(Sheet.Program(target), inside = true) },
    )
    /** 从歌曲卡分享：节目图、出演者要查节目表。最多等 0.4 秒，没到就先用记着的节目名和时间打开，到了再补上。 */
    fun shareSong(song: SongRef, heard: HeardAt) {
        val at = parseTokyoCompactTimestamp(heard.at) ?: return
        val about = MomentAbout.Song(song, at)
        uiScope.launch {
            val lookup = async { runCatching { RadikoAppGraph.weeklyProgramCache.get(heard.stationId) }.getOrNull()?.firstOrNull { it.startAt == heard.startAt } }
            val quick = withTimeoutOrNull(400L) { lookup.await() }
            val known = quick ?: ProgramEntry(heard.stationId, heard.programTitle, "", null, heard.startAt, heard.endAt, null, null, null)
            val first = Sheet.Share(Moment(known, at, about))
            if (sheets.pages.lastOrNull() !is Sheet.Song) return@launch
            sheets.open(first, inside = true)
            if (quick == null) lookup.await()?.let { sheets.replace(first, Sheet.Share(Moment(it, at, about))) }
        }
    }

    // 卡片上的当前节目：按地区批量取、有效期内复用（见 NowOnAirRepository），时钟每 30 秒走一格，整点自动切到下一档。
    val nowOnAirRepository = remember { RadikoAppGraph.nowOnAirRepository }
    val nowPrograms by nowOnAirRepository.programs.collectAsState()
    val settledStationIds by nowOnAirRepository.settledStationIds.collectAsState()
    val clockNow by produceState(initialValue = Clock.System.now()) {
        while (true) {
            delay(30_000L)
            value = Clock.System.now()
        }
    }
    // 活动频道平时不列，有活动的那天才出现。
    val eventOn = remember(nowPrograms, clockNow) { StationRegistry.allStations.filter { it.eventOnly && hasEventToday(nowPrograms[it.id], clockNow) }.map { it.id }.toSet() }
    val stationMatches = remember(allMatches, eventOn) { allMatches.withEvents { it.id in eventOn } }
    val stationSections = remember(stationState.sections, eventOn) {
        stationState.sections.map { section -> section.copy(stations = section.stations.withEvents { it.id in eventOn }) }.filter { it.stations.isNotEmpty() }
    }
    /** 表里总要有一个具体的地区：浏览的是「全国」时，用播放认证的那个。 */
    val tableArea = playerState.currentAreaId.takeIf { it != ALL_AREAS_ID } ?: playerState.playbackAreaId ?: "JP13"
    val tableStations = remember(tableArea, eventOn) { StationCatalog.sections(tableArea, "").flatMap { it.stations }.withEvents { it.id in eventOn } }
    val tableFavorites = remember(library.favoriteStations) { library.favoriteStations.mapNotNull(StationRegistry::getStation).filter { it.liveUrl == null } }
    val tableFavoriteAreas = remember(tableFavorites, tableArea) { StationCatalog.coveringAreas(tableFavorites, listOf(tableArea)) }
    val tableActions = TimetableActions(
        onLive = { station ->
            if (!isWideLayout) tableState.picked = null
            if (playerState.currentStation?.id == station.id && playerState.mode == PlaybackMode.Live && playerState.isPlaying) openPlayer(station.id) else playStation(station.id)
        },
        onReplay = { program ->
            if (!isWideLayout) tableState.picked = null
            playerViewModel.playTimefree(program, autoPlay = true)
        },
        onLater = { toggleLater(it.toLater()) },
        isLater = { program -> library.later.any { it.key == program.toLater().key } },
        onRemind = { program -> openReminder(program.stationId, program.title, program.performer.orEmpty(), program.startAt, program.endAt) },
        onDetail = { program -> openDetail(DetailTarget(program.stationId, program.title, program.performer.orEmpty(), program.startAt, program.endAt, program.imageUrl)) },
    )
    val gridPlaying = playerState.currentStation?.takeIf { podcastEpisode == null && (playerState.isPlaying || playerState.isLoading) }?.let { station ->
        val replay = playerState.mode as? PlaybackMode.Timefree
        GridPlaying(station.id, replay?.program?.startAt, replay?.run { (offset / (endAt - startAt).coerceAtLeast(Duration.parse("1s"))).toFloat().coerceIn(0f, 1f) } ?: 0f)
    }
    val topicDay = topicDays[topicArea]?.takeIf { askedArea == topicArea || it.isFresh(clockNow) }
    val discover = remember(topicDay, askedArea == topicArea, trend, searchState.popular, searchState.popularAreaId, topicArea, clockNow, chainNow, chartTab, strings, genrePick) {
        DiscoverModel(
            day = topicDay,
            settled = askedArea == topicArea,
            trend = trend,
            popular = searchState.popular,
            topicArea = strings.areaLabel(topicDay?.areaId ?: topicArea),
            popularArea = strings.areaLabel(searchState.popularAreaId ?: topicArea),
            nationwide = strings.areaLabel(ALL_AREAS_ID),
            now = clockNow,
            chain = chainNow,
            chartTab = chartTab,
            onChartTab = { chartTab = it },
            canPlayTopic = { chainPlayer.playable(it).isNotEmpty() },
            onOpenTopic = { topic -> topicDay?.let { openTopic(topic, it.dayKey, it.areaId) } },
            onPlayTopic = { topic ->
                val day = topicDay
                if (day != null) {
                    // 正在听的就是它：只是暂停、接着放，不打开播放页。
                    val fresh = chainPlayer.chain.value?.topic?.id != topic.id
                    leaveSearchField()
                    chainPlayer.play(topic, day.dayKey, day.areaId)
                    if (fresh) {
                        sheets.dismiss()
                        chainPlayer.chain.value?.let { openPlayer(it.talk.stationId) }
                    }
                }
            },
            onSeeAll = { openSheet(Sheet.Discover(it)) },
            chart = ChartActions(
                onReplay = { program, at -> program.toProgramEntry()?.let { replay(it, at) } },
                onOpenDetail = { openSheet(Sheet.Program(it), inside = sheets.pages.isNotEmpty()) },
            ),
            genreArea = topicArea,
            genre = genrePick,
            onGenre = { genrePick = it },
        )
    }
    val preferredAreaIds by rememberUpdatedState(
        listOfNotNull(playerState.currentAreaId.takeIf { it != ALL_AREAS_ID }, playerState.playbackAreaId),
    )

    // 每次启动查一次 GitHub 上有没有新版安装包（内部会等几秒、只查一次，iOS 不查）。
    LaunchedEffect(appUpdateChecker) {
        appUpdateChecker.checkOnLaunch()
    }

    // 只为屏幕上看得到的卡片取节目：滚动停下 150ms 后按可见的台请求，之后每 30 秒确认一次（有效期内不会真的发请求）。
    // 「全国」总表因此不会一打开就把 36 个地区全请求一遍。
    LaunchedEffect(stationGridState, nowOnAirRepository) {
        snapshotFlow { stationGridState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String } }
            .distinctUntilChanged()
            .collectLatest { visibleKeys ->
                delay(150L)
                val stations = visibleKeys.mapNotNull(StationRegistry::getStation)
                if (stations.isEmpty()) return@collectLatest
                while (true) {
                    nowOnAirRepository.ensureStations(stations, preferredAreaIds)
                    delay(30_000L)
                }
            }
    }

    LaunchedEffect(playerState.currentAreaId) {
        stationListViewModel.switchArea(playerState.currentAreaId)
    }

    // 「我的」的电台格子写着现在在播什么：收藏的台可能在别的地区，按台去取（会挑最少的地区一次取完），之后每 30 秒确认一次。
    LaunchedEffect(tab, library.favoriteStations, nowOnAirRepository) {
        if (tab != MainTab.Mine) return@LaunchedEffect
        val stations = library.favoriteStations.mapNotNull(StationRegistry::getStation)
        if (stations.isEmpty()) return@LaunchedEffect
        while (true) {
            nowOnAirRepository.ensureStations(stations, preferredAreaIds)
            delay(30_000L)
        }
    }
    LaunchedEffect(undo) {
        if (undo != null) {
            delay(4_000L)
            undo = null
        }
    }

    // 换地区或改搜索词后回到列表顶部。LazyGrid 默认按 key 锚住第一张可见的卡，
    // 不处理的话从东京切到「全国」会停在中间的「关东」分组里，看不到开头的「全国播出」。
    LaunchedEffect(stationState.currentAreaId, stationState.searchQuery) {
        stationGridState.scrollToItem(0)
    }

    LaunchedEffect(nowPlayingState.isVisible, playerState.currentStation?.id, chain == null) {
        val stationId = playerState.currentStation?.id
        // 不再连着听了：节目表和歌还没取，补上。
        if (nowPlayingState.isVisible && stationId != null && (stationId != nowPlayingState.stationId || nowPlayingState.isQuiet && chain == null)) {
            openPlayer(stationId)
        }
    }

    val haptic = rememberTouchHaptic()
    // 换地区、第一次有卡片时，前 8 张依次淡入（只在手机上，见 staggeredEnter）。
    val enterStartedAt = remember(stationState.currentAreaId, stationSections.isNotEmpty()) { TimeSource.Monotonic.markNow() }
    val enterIndex = remember(stationSections) {
        stationSections.flatMap { it.stations }.withIndex().associate { (index, station) -> station.id to index }
    }
    // 手机上播放页推上来时，主页退到后面缩小一点，跟着往下拖的距离慢慢回来（canvas「手机端动效」第 5 条）。
    val sheetDrag = remember { SheetDragState() }
    // 从节目表点了回听的节目：播放页回到最顶上（节目表还盖着的时候就回去，滑走时看到的是舞台）。
    val playerScrollToTop = remember { mutableIntStateOf(0) }
    val behind = animateFloatAsState(
        targetValue = if (nowPlayingState.isVisible) 1f else 0f,
        animationSpec = if (nowPlayingState.isVisible) RadikoMotion.sheetOpen() else RadikoMotion.sheetClose(),
        label = "home_behind",
    )
    val homeCovered = remember { derivedStateOf { behind.value >= 1f } }
    val page = radikoPalette().page
    val behindColor = if (page.luminance() < 0.5f) Color.Black else radikoPalette().ink

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        var rootOffset by remember { mutableStateOf(Offset.Zero) }
        var notice by remember { mutableStateOf<Notice?>(null) }
        val openSettings by rememberUpdatedState(onOpenSettings)
        val latestToggleLater by rememberUpdatedState<(LaterItem) -> Unit> { toggleLater(it) }
        val latestOpenSheet by rememberUpdatedState<(Sheet, Boolean) -> Unit>(::openSheet)
        /** 播客的动作：每次重组都是最新的，下面那两份一直记着的从这里转一道。 */
        val podcastDo by rememberUpdatedState(
            PodcastActions(
                playLatest = { channel -> if (podcastPlayer.playLatest(channel.id)?.also { if (it) openPodcastPage() } == false) notice = Notice(Clock.System.now().toEpochMilliseconds(), pcopy.loadFailed) },
                play = ::playEpisode,
                resume = { item ->
                    when (podcastPlayer.resume(item.id)) {
                        PodcastError.Gone -> notice = Notice(Clock.System.now().toEpochMilliseconds(), pcopy.goneError)
                        PodcastError.Network -> notice = Notice(Clock.System.now().toEpochMilliseconds(), pcopy.loadFailed)
                        null -> if (podcastPlayer.state.value.episode?.id == item.id) openPodcastPage()
                    }
                },
                toggleSaved = { channel -> if (!unsavePodcast(channel.id, channel.title)) podcastLibrary.save(channel) },
                setAlerts = { channel, on ->
                    if (on) {
                        PlatformReminderScheduler.requestPermission()
                        podcastLibrary.save(channel)
                        notice = Notice(Clock.System.now().toEpochMilliseconds(), pcopy.alertsNote)
                    }
                    podcastLibrary.setAlerts(channel.id, on)
                },
                toggleLater = { toggleLater(it) },
                shareChannel = { id ->
                    clipboard.setText(AnnotatedString(podcastLink(id)))
                    notice = Notice(Clock.System.now().toEpochMilliseconds(), pcopy.linkCopied)
                },
                shareEpisode = { id, seconds ->
                    clipboard.setText(AnnotatedString(episodeLink(id, seconds.toInt())))
                    notice = Notice(Clock.System.now().toEpochMilliseconds(), pcopy.linkCopied)
                },
            ),
        )
        // 打开「我的」时看收藏的播客有没有更新；开了提醒的有新的一集时告诉一声。
        val podcastUpdates = remember { RadikoAppGraph.podcastUpdates }
        LaunchedEffect(tab == MainTab.Mine) { if (tab == MainTab.Mine) podcastUpdates.checkAll() }
        val latestNames by rememberUpdatedState(episodeNames)
        LaunchedEffect(pcopy) {
            podcastUpdates.found.collect { new ->
                val label = pcopy.newEpisode(latestNames.of(new.episode, plain = true).text)
                PlatformReminderScheduler.notifyEpisode(new.podcast.title, label, new.podcast.id, new.episode.id)
                undo = UndoOffer(Clock.System.now().toEpochMilliseconds(), label, more = saved.goSee to { latestOpenSheet(Sheet.Podcast(new.podcast.ref), false) }, restore = null)
            }
        }
        // 点了「有新的一集」的通知进来的。
        val podcastToOpen by RadikoAppGraph.podcastToOpen.collectAsState()
        LaunchedEffect(podcastToOpen) {
            val id = podcastToOpen ?: return@LaunchedEffect
            RadikoAppGraph.podcastToOpen.value = null
            latestOpenSheet(Sheet.Podcast(podcastLibrary.state.value.savedOf(id)?.ref ?: ChannelRef(id, "", "", null)), false)
        }
        fun actionsFor(inside: Boolean) = AppActions(
            podcasts = PodcastActions(
                openChannel = { latestOpenSheet(Sheet.Podcast(it), inside) },
                playLatest = { podcastDo.playLatest(it) },
                play = { episode, list, at -> podcastDo.play(episode, list, at) },
                resume = { podcastDo.resume(it) },
                toggleSaved = { podcastDo.toggleSaved(it) },
                setAlerts = { channel, on -> podcastDo.setAlerts(channel, on) },
                toggleLater = { podcastDo.toggleLater(it) },
                shareChannel = { podcastDo.shareChannel(it) },
                shareEpisode = { id, seconds -> podcastDo.shareEpisode(id, seconds) },
            ),
            say = { text -> notice = Notice(Clock.System.now().toEpochMilliseconds(), text) },
            openTranslateSettings = {
                sheets.dismiss()
                SettingsJump.toSubtitles = true
                openSettings()
            },
            openSong = { song, heard -> latestOpenSheet(Sheet.Song(song, heard), inside) },
            toggleSong = libraryRepository::toggleSong,
            openPerson = { name, imageUrl -> latestOpenSheet(Sheet.Person(name, imageUrl), inside) },
            openMenu = { rowMenu = it },
            share = { moment -> latestOpenSheet(Sheet.Share(moment), inside) },
            toggleLater = { latestToggleLater(it) },
            openProgram = { target -> latestOpenSheet(Sheet.Program(target), inside) },
            openReader = { text -> latestOpenSheet(Sheet.Read(text), inside) },
            openTopic = { topic, dayKey, areaId -> latestOpenSheet(Sheet.Topic(topic, dayKey, areaId), inside) },
        )
        val appActions = remember { actionsFor(inside = false) }
        val sheetActions = remember { actionsFor(inside = true) }
        // 用户点了翻译、没翻成：说明原因。
        val translateCopy = translateStrings()
        LaunchedEffect(translateCopy) { RadikoAppGraph.textTranslator.problems.collect { appActions.say(translateCopy.failed(it)) } }
        val discoverCopy = discoverStrings()
        LaunchedEffect(discoverCopy) { chainPlayer.events.collect { appActions.say(if (it == ChainEvent.Finished) discoverCopy.finished else discoverCopy.skipped) } }
        var headerFocused by remember { mutableStateOf(false) }
        val headerSearch = remember { arrayOf(Rect.Zero, Rect.Zero) }
        CompositionLocalProvider(LocalTour provides tour, LocalHomeCovered provides homeCovered, LocalAppActions provides appActions) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .then(if (touchMotion) Modifier.background(behindColor) else Modifier)
                .onGloballyPositioned { rootOffset = it.positionInWindow() }
                // 小纸条出来以后，按在它外面任何地方（包括真的去做那个动作）都收起；只看不拦，下面照样收到这一下。
                .pointerInput(tour) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.type == PointerEventType.Press) {
                                event.changes.firstOrNull()?.let {
                                    val at = it.position + rootOffset
                                    tour.onPress(at)
                                    // 桌面：按在搜索框和下面的最近搜索外面，就是离开搜索框。
                                    if (headerFocused && headerSearch.none { area -> area.contains(at) }) focusManager.clearFocus()
                                }
                            }
                        }
                    }
                },
        ) {
            // 横卡的栏数跟着宽度走（canvas「主页 · 横卡」）：≥1400 三栏，980–1399 两栏，手机一栏；驾驶模式卡片更大。
            val wide = maxWidth >= WideLayoutBreakpoint
            SideEffect { isWideLayout = wide }
            val columns = when {
                drivingModeEnabled -> GridCells.Adaptive(420.dp)
                maxWidth >= 1400.dp -> GridCells.Fixed(3)
                wide -> GridCells.Fixed(2)
                else -> GridCells.Fixed(1)
            }
            val sidePadding = if (wide) 32.dp else 16.dp
            var searchOpen by remember { mutableStateOf(false) }
            val showMobileSearch = !wide && !drivingModeEnabled && (searchOpen || stationState.searchQuery.isNotEmpty())
            val recede = touchMotion && !wide
            val welcomeCard = wide && !tourState.welcomeSeen
            val menuBlur by animateDpAsState(
                when {
                    welcomeCard -> 10.dp
                    stationMenu != null || (rowMenu != null && !nowPlayingState.isVisible) -> 8.dp
                    else -> 0.dp
                },
                tween(200, easing = RadikoMotion.Ease),
                label = "menu_blur",
            )
            // 主页那一层是不是用户正在看的（小纸条只挂在正在看的那一页上）。
            val homeInFront = !nowPlayingState.isVisible && sheets.pages.isEmpty() && stationMenu == null && reminderDraft == null && !mineEditing
            TourScope(active = homeInFront) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (menuBlur > 0.dp) Modifier.blur(menuBlur) else Modifier)
                    .then(
                        if (recede) {
                            Modifier.graphicsLayer {
                                val progress = behind.value * (1f - (sheetDrag.offset / 700.dp.toPx()).coerceIn(0f, 1f))
                                if (progress > 0f) {
                                    val factor = 1f - 0.08f * progress
                                    scaleX = factor
                                    scaleY = factor
                                    translationY = 6.dp.toPx() * progress
                                    transformOrigin = TransformOrigin(0.5f, 0f)
                                    shape = RoundedCornerShape(14.dp * progress)
                                    clip = true
                                }
                            }
                        } else {
                            Modifier
                        },
                    )
                    .then(if (touchMotion) Modifier.background(page) else Modifier),
            ) {
                val header: @Composable () -> Unit = {
                    HomeHeader(
                        wide = wide,
                        drivingMode = drivingModeEnabled,
                        currentAreaId = playerState.currentAreaId,
                        onAreaSelected = { areaId ->
                            playerViewModel.switchArea(areaId)
                            stationListViewModel.switchArea(areaId)
                        },
                        query = searchState.query,
                        onQueryChange = { query ->
                            tab = MainTab.Search
                            searchActions.onQueryChange(query)
                        },
                        onSubmit = { searchActions.onSubmit(searchState.query) },
                        onSearchFocus = { headerFocused = it },
                        onSearchPlaced = { headerSearch[0] = it },
                        nav = { HeaderNav(current = tab, onSelect = { selectTab(it) }) },
                        onOpenSettings = onOpenSettings,
                    )
                }
                // 桌面的顶栏一直在；手机上顶栏属于「电台」这一页，放进下面那一页里跟着一起淡入。
                if (showHeader && wide) header()

                playerState.error?.takeIf { it.isNotBlank() }?.let { error ->
                    Text(
                        text = error,
                        color = radikoPalette().accent,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = sidePadding, vertical = 6.dp),
                    )
                }

                Box(modifier = Modifier.weight(1f)) {
                    // 分区之间是平级的，不左右滑：旧的一页 0.08 秒淡掉（不和新的一页叠在一起半透明），
                    // 新的一页 0.22 秒淡入、从下面 8dp 浮上来。
                    val riseOffset = with(LocalDensity.current) { 8.dp.roundToPx() }
                    AnimatedContent(
                        targetState = tab,
                        transitionSpec = {
                            (fadeIn(tween(220, easing = RadikoMotion.Ease)) + slideInVertically(tween(260, easing = RadikoMotion.Ease)) { riseOffset })
                                .togetherWith(fadeOut(tween(80)))
                                .using(null)
                        },
                        label = "main_tab",
                    ) { shownTab ->
                    when (shownTab) {
                    MainTab.Table -> TimetableScreen(
                        state = tableState,
                        wide = wide,
                        now = clockNow,
                        areaPicker = {
                            AreaSelector(
                                currentAreaId = tableArea,
                                onAreaSelected = { areaId ->
                                    tableState.picked = null
                                    playerViewModel.switchArea(areaId)
                                    stationListViewModel.switchArea(areaId)
                                },
                            )
                        },
                        areaName = strings.areaLabel(tableArea).takeIf { playerState.currentAreaId == ALL_AREAS_ID },
                        stations = tableStations,
                        areaId = tableArea,
                        favorites = tableFavorites,
                        favoriteAreaIds = tableFavoriteAreas,
                        playing = gridPlaying,
                        reminders = library.reminders,
                        onStation = { playStation(it.id) },
                        actions = tableActions,
                        onNeighbors = { tableLine = it },
                    )
                    MainTab.Search -> SearchScreen(
                        state = searchState,
                        recentSearches = library.recentSearches,
                        scopeLabel = strings.areaLabel(ALL_AREAS_ID),
                        stationMatches = stationMatches,
                        wide = wide,
                        showField = !wide,
                        reminderIds = reminderIds,
                        favoriteProgramKeys = favoriteProgramKeys,
                        favoriteStationIds = favoriteStationIds,
                        actions = searchActions,
                        discover = discover,
                        discoverHome = {
                            DiscoverHome(
                                model = discover,
                                podcasts = finderState,
                                side = discoverSide,
                                onSide = {
                                    genrePick = null
                                    discoverSide = it
                                },
                                wide = wide,
                                scroll = discoverScroll,
                                podcastScroll = podcastScroll,
                                hint = if (tourState.welcomeSeen && !tourState.searchHintSeen) {
                                    {
                                        SearchHint(
                                            onTry = { query ->
                                                searchActions.onQueryChange(query)
                                                searchActions.onSubmit(query)
                                            },
                                            onClose = tourRepository::dismissSearchHint,
                                        )
                                    }
                                } else {
                                    null
                                },
                            )
                        },
                        modifier = if (wide) Modifier else Modifier.statusBarsPadding(),
                    )
                    MainTab.Mine -> MineScreen(
                        library = library,
                        podcasts = podcastState,
                        wide = wide,
                        playingStationId = playerState.currentStation?.id,
                        editing = mineEditing,
                        nowProgram = { stationId -> nowPrograms[stationId].programAt(clockNow) },
                        actions = mineActions,
                    )
                    MainTab.Radio -> Column(modifier = Modifier.fillMaxSize()) {
                    if (showHeader && !wide) header()
                    Box(modifier = Modifier.weight(1f)) {
                    if (stationSections.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = strings.noStationsFound,
                                color = radikoPalette().ink2,
                            )
                        }
                    } else {
                        LazyVerticalGrid(
                            modifier = Modifier
                                .fillMaxSize()
                                .edgeSwipeAction(
                                    enabled = !nowPlayingState.isVisible && playerState.currentStation != null,
                                    direction = EdgeSwipeDirection.Up,
                                    canTrigger = { stationGridState.isScrolledToBottom() },
                                    onTrigger = {
                                        playerState.currentStation?.let { station ->
                                            openPlayer(station.id)
                                        }
                                    },
                                ),
                            state = stationGridState,
                            columns = columns,
                            // 底部留出悬浮播放条的位置，滚到底不会被挡住。
                            contentPadding = PaddingValues(start = sidePadding, end = sidePadding, top = 8.dp, bottom = 128.dp),
                            horizontalArrangement = Arrangement.spacedBy(if (wide) 16.dp else 10.dp),
                            verticalArrangement = Arrangement.spacedBy(if (wide) 16.dp else 10.dp),
                        ) {
                            if (!drivingModeEnabled) item(key = "posters", span = { GridItemSpan(maxLineSpan) }, contentType = "posters") {
                                PosterShelf(shelf.list, shelf.seen, wide, posterRepository::markSeen, onOpen = { openPoster(it) })
                            }
                            stationSections.forEachIndexed { sectionIndex, section ->
                                strings.stationSectionTitle(section)?.let { title ->
                                    item(
                                        key = "header:${section.key}",
                                        span = { GridItemSpan(maxLineSpan) },
                                        contentType = "header",
                                    ) {
                                        StationSectionHeader(
                                            title = title,
                                            count = section.stations.size,
                                            modifier = Modifier.padding(top = if (sectionIndex > 0) 10.dp else 0.dp),
                                        )
                                    }
                                }
                                // 每个电台在所有分组里只出现一次，所以台号可以直接当 key。
                                items(section.stations, key = { it.id }, contentType = { "station" }) { station ->
                                    val program = nowPrograms[station.id].programAt(clockNow)
                                    val isActive = playerState.currentStation?.id == station.id
                                    val programState = when {
                                        program != null -> StationProgramState.READY
                                        station.id in settledStationIds -> StationProgramState.UNAVAILABLE
                                        else -> StationProgramState.LOADING
                                    }
                                    val areaLabel = if (section.showsCoverage) {
                                        strings.coverageLabel(StationCatalog.coverage(station))
                                    } else {
                                        null
                                    }
                                    StationCard(
                                        station = station,
                                        isActive = isActive,
                                        onClick = {
                                            haptic()
                                            playerViewModel.playStation(station.id)
                                        },
                                        program = program,
                                        isPlaying = playerState.isPlaying && !playerState.isLoading && isActive,
                                        programState = programState,
                                        progress = program?.progressAt(clockNow) ?: 0f,
                                        endLabel = program?.let { strings.untilTime(it.endAt) },
                                        emphasized = drivingModeEnabled,
                                        areaLabel = areaLabel,
                                        wide = wide,
                                        modifier = Modifier.staggeredEnter(enterIndex[station.id] ?: -1, enterStartedAt),
                                    )
                                }
                            }
                        }
                    }
                    }
                    }
                    }
                    }

                    // 节目表里点开了一档：卡片浮上来，播放条让到下面去。
                    val cardOpen = tab == MainTab.Table && !wide && tableState.picked != null
                    val barGone by animateFloatAsState(if (cardOpen) 1f else 0f, tween(320, easing = RadikoMotion.EaseSlide), label = "bar_gone")
                    val makeRoom = Modifier.graphicsLayer {
                        translationY = 84.dp.toPx() * barGone
                        alpha = 1f - barGone
                    }
                    // 刚按下还没查到节目时，播放条先用首页列表里这个台正在播的节目，不显示空的提示语。
                    val barProgram = playerState.currentProgram
                        ?: playerState.currentStation?.let { nowPrograms[it.id].programAt(clockNow) }
                    podcastEpisode?.let { episode ->
                        PodcastBar(
                            episode = episode,
                            title = podcastTitle.orEmpty(),
                            wide = wide,
                            drivingMode = drivingModeEnabled,
                            applyNavigationBarPadding = wide || drivingModeEnabled,
                            onOpen = ::openPodcastPage,
                            modifier = Modifier.align(Alignment.BottomCenter).then(makeRoom),
                        )
                    }
                    if (podcastEpisode == null) PlayerBar(
                        playerState = playerState,
                        onTogglePlayback = {
                            haptic()
                            playerViewModel.togglePlayback()
                        },
                        onClick = {
                            playerState.currentStation?.let { station ->
                                openPlayer(station.id)
                            }
                        },
                        onSwipeUp = {
                            playerState.currentStation?.let { station ->
                                openPlayer(station.id)
                            }
                        },
                        drivingModeEnabled = drivingModeEnabled,
                        liveProgress = barProgram?.progressAt(clockNow),
                        untilLabel = barProgram?.let { strings.untilTime(it.endAt) },
                        fallbackProgram = barProgram,
                        applyNavigationBarPadding = wide || drivingModeEnabled,
                        wide = wide,
                        heading = chain?.let { current ->
                            val topics = remember(current.topic) { listOf(current.topic) }
                            rememberTopicTexts(topics).topic(current.topic).title
                        },
                        headingCount = chain?.let { "${it.index + 1} / ${it.items.size}" },
                        onNext = chain?.takeIf { it.hasNext }?.let { current ->
                            {
                                haptic()
                                chainPlayer.jump(current.index + 1)
                            }
                        },
                        modifier = Modifier.align(Alignment.BottomCenter).then(makeRoom),
                    )
                    if (!wide) TimetableCard(
                        state = tableState,
                        visible = cardOpen,
                        now = clockNow,
                        stationOf = StationRegistry::getStation,
                        listening = { gridPlaying != null && gridPlaying.stationId == it && gridPlaying.startAt == null },
                        reminders = library.reminders,
                        line = tableLine,
                        actions = tableActions,
                    )
                }
                if (!wide && !drivingModeEnabled) {
                    RadikoTabBar(current = tab, onSelect = { selectTab(it) })
                }
            }
            }

            // 回听入口的操作（REPLAY_UI_ENABLED 关着时界面上一律置灰，传了也不会用）。
            val replayActions = remember(playerViewModel, nowPlayingViewModel) {
                ReplayActions(
                    seekTo = playerViewModel::seekTo,
                    skipBy = playerViewModel::seekBy,
                    playFrom = { program, at ->
                        val start = parseTokyoCompactTimestamp(program.startAt)
                        if (start != null) playerViewModel.playTimefree(program, at - start, autoPlay = true)
                    },
                    openProgram = { program ->
                        // 从节目表点了可回听的节目：回到播放页，整页变成回听，停在节目开头，不自动播放。
                        // 先切成回听、回到顶部，再让节目表滑走，露出来的就是已经换好的韓紅花舞台。
                        playerViewModel.playTimefree(program, autoPlay = false)
                        playerScrollToTop.intValue += 1
                        nowPlayingViewModel.hideSchedule()
                    },
                    backToLive = playerViewModel::returnToLive,
                )
            }

            StationMenu(
                target = stationMenu,
                nowProgram = stationMenu?.let { nowPrograms[it.station.id].programAt(clockNow) },
                favorite = stationMenu?.station?.id in favoriteStationIds,
                onDismiss = { stationMenu = null },
                onPlay = { station -> playStation(station.id) },
                onOpenProgram = { station, program ->
                    openDetail(DetailTarget(station.id, program.title, program.performer.orEmpty(), program.startAt, program.endAt, program.imageUrl))
                },
                onToggleFavorite = { station ->
                    if (station.id in favoriteStationIds) {
                        val index = libraryRepository.removeFavoriteStation(station.id)
                        if (index >= 0) offerUndo(strings.removedFavorite(station.name)) { libraryRepository.restoreFavoriteStation(station.id, index) }
                    } else {
                        libraryRepository.toggleFavoriteStation(station.id)
                    }
                },
            )

            TourScope(active = nowPlayingState.isVisible && podcastEpisode == null && !nowPlayingState.isScheduleVisible && sheets.pages.isEmpty() && reminderDraft == null) {
            NowPlayingSheet(
                isVisible = nowPlayingState.isVisible,
                playerState = playerState,
                nowPlayingState = nowPlayingState,
                onDismiss = { nowPlayingViewModel.hide() },
                onTogglePlayback = {
                    haptic()
                    playerViewModel.togglePlayback()
                },
                onOpenSchedule = { nowPlayingViewModel.showSchedule() },
                onSelectArea = { areaId ->
                    // 从详情页跳去某个地区浏览：清掉搜索词，让列表直接显示那个地区。
                    playerViewModel.switchArea(areaId)
                    stationListViewModel.updateSearchQuery("")
                    nowPlayingViewModel.hide()
                },
                replayActions = replayActions,
                onRequestProgramSongs = nowPlayingViewModel::loadProgramSongs,
                dragState = sheetDrag,
                scrollToTopRequest = playerScrollToTop.intValue,
                dipPending = tourState.welcomeSeen && !tourState.dipSeen,
                onDipShown = tourRepository::markDip,
                podcast = podcastEpisode,
            )
            }

            // 完整节目表叠在播放页上面，从右边滑进来；返回时回到播放页。
            AnimatedVisibility(
                visible = nowPlayingState.isVisible && nowPlayingState.isScheduleVisible,
                // 和播放页的「往左退」同一条曲线、同样 0.38 秒。
                enter = slideInHorizontally(tween(durationMillis = 380, easing = RadikoMotion.EaseSlide)) { it },
                exit = slideOutHorizontally(tween(durationMillis = 380, easing = RadikoMotion.EaseSlide)) { it },
            ) {
                ScheduleScreen(
                    station = playerState.currentStation,
                    subtitle = stationSubtitle(
                        station = playerState.currentStation,
                        browsingAreaId = playerState.currentAreaId,
                        playbackAreaId = playerState.playbackAreaId,
                    ),
                    programs = nowPlayingState.weeklyPrograms,
                    scheduleDays = nowPlayingState.scheduleDays,
                    selectedDayKey = nowPlayingState.selectedDayKey,
                    isLoading = nowPlayingState.isLoadingSchedule,
                    onSelectDay = nowPlayingViewModel::selectDay,
                    onBack = nowPlayingViewModel::hideSchedule,
                    replayActions = replayActions,
                    onOpenOnAir = {
                        // 点了正在播的那一档：回到直播播放页。回听中的话切回直播。
                        nowPlayingViewModel.hideSchedule()
                        if (playerState.mode is PlaybackMode.Timefree) playerViewModel.returnToLive()
                    },
                )
            }

            // 节目主页、人物、歌曲卡、分享、收藏的歌和稍后听的整张列表：从哪里都能打开，盖在播放页上面。
            CompositionLocalProvider(LocalAppActions provides sheetActions) {
                SheetStack(state = sheets, wide = wide, topInset = 72.dp) { sheet ->
                    when (sheet) {
                        is Sheet.Program -> ProgramHome(sheet.target, wide, library, programActions)
                        is Sheet.Person -> PersonPage(sheet.name, sheet.imageUrl, library, stationSections.flatMap { it.stations }.map { it.id }.toSet(), personActions)
                        is Sheet.Song -> SongCard(sheet.song, sheet.heard, wide, library, onShare = { shareSong(sheet.song, it) }, onPlay = ::playHeard)
                        is Sheet.Share -> SharePage(sheet.moment)
                        is Sheet.Read -> ReaderPage(sheet.text)
                        is Sheet.Topic -> TopicPage(
                            topic = sheet.topic,
                            dayKey = sheet.dayKey,
                            areaName = strings.areaLabel(sheet.areaId),
                            playable = remember(sheet.topic, clockNow) { chainPlayer.playable(sheet.topic) },
                            chain = chainNow?.takeIf { it.topicId == sheet.topic.id },
                            now = clockNow,
                            onToggle = { chainPlayer.play(sheet.topic, sheet.dayKey, sheet.areaId) },
                            onPlayFrom = { chainPlayer.play(sheet.topic, sheet.dayKey, sheet.areaId, it) },
                            onPlayPart = { replay(it.toProgram(), Instant.fromEpochMilliseconds(it.parts[0].start)) },
                        )
                        is Sheet.Special -> SpecialPage(sheet.poster, tableArea, clockNow) { program -> program.toProgramEntry()?.let { replay(it) } }
                        is Sheet.Discover -> DiscoverFull(sheet.page, discover)
                        is Sheet.Podcast -> PodcastHome(sheet.channel)
                        Sheet.Songs -> SongListPage(
                            library = library,
                            onOpen = { sheetActions.openSong(it.ref, null) },
                            onPlay = ::playHeard,
                            onCopyList = {
                                clipboard.setText(AnnotatedString(library.songs.joinToString("\n") { "${it.title} - ${it.artist}" }))
                                sheetActions.say(saved.copied)
                            },
                            onRemove = ::removeSong,
                        )
                        Sheet.Later -> LaterListPage(
                            library = library,
                            podcasts = podcastState,
                            onPlay = ::playLater,
                            onOpen = { entry ->
                                when (entry) {
                                    is LaterEntry.Radio -> sheetActions.openProgram(entry.item.run { DetailTarget(stationId, title, performer, startAt, endAt, imageUrl) })
                                    is LaterEntry.Podcast -> sheetActions.podcasts.openChannel(entry.episode.channel)
                                }
                            },
                            onRemove = ::removeLater,
                            onAutoNext = libraryRepository::setLaterAutoNext,
                        )
                    }
                }
            }
            RowMenu(rowMenu, onDismiss = { rowMenu = null })

            // 桌面：点进顶栏的搜索框、还没输入时，下面浮着最近搜索。
            AnimatedVisibility(
                visible = wide && headerFocused && searchState.query.isBlank() && library.recentSearches.isNotEmpty(),
                enter = fadeIn(tween(200)) + slideInVertically(tween(260, easing = RadikoMotion.Ease)) { -it / 8 },
                exit = fadeOut(tween(140)),
                modifier = Modifier.offset { IntOffset((headerSearch[0].left - rootOffset.x).roundToInt(), (headerSearch[0].bottom - rootOffset.y + 8.dp.toPx()).roundToInt()) },
            ) {
                val palette = radikoPalette()
                RecentSearches(
                    items = library.recentSearches,
                    wrap = true,
                    onSearch = { query ->
                        selectTab(MainTab.Search)
                        searchActions.onSubmit(query)
                    },
                    onRemove = searchActions.onRemoveRecent,
                    onClear = searchActions.onClearRecent,
                    modifier = Modifier
                        .onGloballyPositioned { headerSearch[1] = it.boundsInWindow() }
                        .width(with(LocalDensity.current) { headerSearch[0].width.toDp() })
                        .shadow(18.dp, RoundedCornerShape(14.dp), ambientColor = palette.shadow, spotColor = palette.shadow)
                        .background(palette.page, RoundedCornerShape(14.dp))
                        .border(1.dp, palette.lineStrong, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                )
            }

            // 听完了稍后听里的一档：播放页开着时在播放页里倒数，不然浮在播放条上面。
            AnimatedVisibility(
                visible = upNext != null && !nowPlayingState.isVisible,
                enter = fadeIn(tween(240)) + slideInVertically(RadikoMotion.rise()) { it / 3 },
                exit = fadeOut(tween(200)),
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (wide || drivingModeEnabled) 112.dp else 158.dp, start = 12.dp, end = 12.dp),
            ) {
                var shownNext by remember { mutableStateOf(upNext) }
                if (upNext != null) shownNext = upNext
                shownNext?.let { next ->
                    val palette = radikoPalette()
                    UpNextCard(
                        next = next,
                        library = library,
                        onPlay = { laterPlayer.play(next.entry) },
                        onStay = laterPlayer::stay,
                        onPutBack = next.putBack,
                        modifier = Modifier
                            .widthIn(max = 420.dp)
                            .shadow(18.dp, RoundedCornerShape(16.dp), ambientColor = palette.shadow, spotColor = palette.shadow)
                            .background(palette.page, RoundedCornerShape(16.dp))
                            .border(1.dp, palette.line, RoundedCornerShape(16.dp))
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    )
                }
            }

            BackLayer(reminderDraft != null) { reminderDraft = null }
            ReminderSheet(
                draft = reminderDraft,
                onDismiss = { reminderDraft = null },
                onSave = { reminder ->
                    libraryRepository.setReminder(reminder)
                    // 「每周都提醒」：同时加入收藏的节目。
                    if (reminder.weekly && !libraryRepository.isFavoriteProgram(reminder.stationId, reminder.title)) {
                        libraryRepository.toggleFavoriteProgram(
                            FavoriteProgram(reminder.stationId, reminder.title, reminder.performer, reminder.startAt, reminder.endAt),
                        )
                    }
                    reminderDraft = null
                },
                onRemove = { reminder ->
                    libraryRepository.removeReminder(reminder.id)
                    reminderDraft = null
                },
            )

            // 播放页、弹层开着时底下没有播放条和分区栏。
            val toastBottom = if (nowPlayingState.isVisible || sheets.pages.isNotEmpty()) 28.dp else if (wide || drivingModeEnabled) 112.dp else 164.dp
            UndoToast(
                offer = undo,
                bottom = toastBottom,
                onUndo = {
                    haptic()
                    undo?.restore?.invoke()
                    undo = null
                },
                onMore = { run ->
                    haptic()
                    undo = null
                    run()
                },
            )

            // 能撤销的那条还在时，排在它上面。
            NoticeToast(notice = notice, bottom = if (undo != null) toastBottom + 60.dp else toastBottom, onDone = { notice = null })

            playerState.pendingMobileDataStationId?.let { stationId ->
                val stationName = StationRegistry.getStation(stationId)?.name ?: stationId
                // 同意一次后这次启动里不再问；勾了「不再提示」就把设置里的确认关掉（设置里可以再打开）。
                var dontAskAgain by remember { mutableStateOf(false) }
                AlertDialog(
                    onDismissRequest = playerViewModel::dismissMobileDataPlaybackPrompt,
                    title = {
                        Text(
                            text = strings.mobileDataPromptTitle,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    text = {
                        Column {
                            Text(
                                text = strings.mobileDataPromptBody(stationName),
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                            )
                            Row(
                                modifier = Modifier
                                    .padding(top = 12.dp)
                                    .toggleable(value = dontAskAgain, role = Role.Checkbox, onValueChange = { dontAskAgain = it }),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = dontAskAgain,
                                    onCheckedChange = null,
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = radikoPalette().info,
                                        uncheckedColor = radikoPalette().ink.copy(alpha = 0.55f),
                                        checkmarkColor = radikoPalette().page,
                                    ),
                                )
                                Text(
                                    text = strings.dontAskAgain,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { playerViewModel.confirmMobileDataPlayback(dontAskAgain) }) {
                            Text(text = strings.continuePlayback, color = radikoPalette().accent)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = playerViewModel::dismissMobileDataPlaybackPrompt) {
                            Text(
                                text = strings.cancel,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                            )
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.surface,
                )
            }

            // 流量确认框优先；它关掉以后再提醒更新，两个弹窗不叠在一起。
            val update = pendingUpdate
            if (update != null && playerState.pendingMobileDataStationId == null) {
                UpdatePromptDialog(
                    update = update,
                    currentVersion = PlatformRuntimeInfo.versionName,
                    language = settingsState.language,
                    onDownload = appUpdateChecker::download,
                    onLater = appUpdateChecker::snooze,
                    onDismiss = appUpdateChecker::dismiss,
                    onOpenReleasePage = appUpdateChecker::openReleasePage,
                )
            }

            // 新版导览画在最上面：欢迎页，或者正在显示的那张小纸条。
            TourHost(wide = wide, touch = touchMotion)
        }
        }
    }
}

/**
 * 首页顶栏只有一行（canvas「顶栏 · 每个页面只有一行」）：标志按原大，细竖线后面是地区（文字按钮）；
 * 右边细边框搜索框（手机上是放大镜）和齿轮。桌面上这一行就是窗口顶栏：行尾是窗口按钮，整行可以拖动窗口。
 */
@Composable
private fun HomeHeader(
    wide: Boolean,
    drivingMode: Boolean,
    currentAreaId: String,
    onAreaSelected: (String) -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onSearchFocus: (Boolean) -> Unit,
    /** 搜索框在窗口里的位置：最近搜索浮在它下面。 */
    onSearchPlaced: (Rect) -> Unit,
    /** 桌面：地区后面的分区导航。 */
    nav: @Composable () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val strings = appStrings()
    val palette = radikoPalette()
    val chrome = LocalWindowChrome.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .windowDragArea(chrome)
            .statusBarsPadding()
            .height(if (wide) 72.dp else 60.dp)
            .padding(start = if (wide) 32.dp else 16.dp, end = if (chrome != null) 8.dp else if (wide) 22.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = painterResource(Res.drawable.logo1),
            contentDescription = "Radikall",
            contentScale = ContentScale.Fit,
            modifier = Modifier.height(if (wide) 40.dp else 32.dp),
        )
        Box(
            modifier = Modifier
                .padding(horizontal = if (wide) 20.dp else 14.dp)
                .width(1.dp)
                .height(if (wide) 22.dp else 18.dp)
                .background(palette.lineStrong),
        )
        AreaSelector(
            currentAreaId = currentAreaId,
            onAreaSelected = onAreaSelected,
            includeAllAreas = true,
        )
        if (wide) nav()
        Spacer(modifier = Modifier.weight(1f))
        if (wide && !drivingMode) {
            StationSearchField(
                query = query,
                onQueryChange = onQueryChange,
                placeholder = strings.searchProgramsPlaceholder,
                onSubmit = onSubmit,
                clearLabel = strings.clearAction,
                onFocusChange = onSearchFocus,
                modifier = Modifier
                    .width(340.dp)
                    .padding(end = 8.dp)
                    .onGloballyPositioned { onSearchPlaced(it.boundsInWindow()) },
            )
        }
        HeaderIconButton(
            icon = PlayerIcons.Settings,
            contentDescription = strings.settingsTitle,
            onClick = onOpenSettings,
        )
        WindowControls()
    }
}

/** 顶栏上的图标按钮：墨色细线，悬停 0.24 秒渐变成韓紅花，没有圆形灰底。 */
@Composable
internal fun HeaderIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    active: Boolean = false,
    tint: Color = radikoPalette().icon,
    iconSize: Dp = 20.dp,
    hoverTint: Color = radikoPalette().accent,
) {
    val palette = radikoPalette()
    val interactionSource = remember { MutableInteractionSource() }
    val color = animatedHoverTint(interactionSource, rest = if (active) palette.accent else tint, hover = hoverTint)
    Box(
        modifier = Modifier
            .size(40.dp)
            .hoverIfSupported(interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector = icon, contentDescription = contentDescription, tint = color, modifier = Modifier.size(iconSize))
    }
}

@Composable
private fun StationSectionHeader(
    title: String,
    count: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
        )
    }
}

private fun LazyGridState.isScrolledToBottom(): Boolean {
    val layoutInfo = layoutInfo
    val lastVisibleItem = layoutInfo.visibleItemsInfo.lastOrNull() ?: return false
    val isLastItemVisible = lastVisibleItem.index >= layoutInfo.totalItemsCount - 1
    val viewportBottom = layoutInfo.viewportEndOffset
    val itemBottom = lastVisibleItem.offset.y + lastVisibleItem.size.height
    return isLastItemVisible && itemBottom <= viewportBottom + 8
}


/** 取消收藏后底部一条「已取消收藏 … 撤销」（4 秒后自己消失）。 */
internal data class UndoOffer(
    val id: Long,
    val label: String,
    /** 按钮上写什么；null 是「撤销」。 */
    val button: String? = null,
    /** 再多一个去处：「去看」。 */
    val more: Pair<String, () -> Unit>? = null,
    /** 为 null 时没有「撤销」：只是告诉一声。 */
    val restore: (() -> Unit)?,
)

@Composable
private fun BoxScope.UndoToast(offer: UndoOffer?, bottom: Dp, onUndo: () -> Unit, onMore: (() -> Unit) -> Unit) {
    val palette = radikoPalette()
    val strings = appStrings()
    var shown by remember { mutableStateOf(offer) }
    if (offer != null) shown = offer
    AnimatedVisibility(
        visible = offer != null,
        enter = fadeIn(tween(200)) + slideInVertically(RadikoMotion.rise()) { it / 2 },
        exit = fadeOut(tween(180)),
        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = bottom, start = 16.dp, end = 16.dp),
    ) {
        val current = shown ?: return@AnimatedVisibility
        Row(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .height(48.dp)
                .shadow(18.dp, RoundedCornerShape(12.dp), ambientColor = palette.shadow, spotColor = palette.shadow)
                .background(palette.ink, RoundedCornerShape(12.dp))
                .padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(current.label, style = playerTextStyle(14), color = palette.page, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            current.more?.let { (label, run) ->
                Text(
                    label,
                    style = playerTextStyle(14, FontWeight.Bold),
                    color = palette.page,
                    modifier = Modifier.height(36.dp).wrapContentHeight(Alignment.CenterVertically).quietClick { onMore(run) }.padding(horizontal = 12.dp),
                )
            }
            if (current.restore != null) Text(
                current.button ?: strings.undoAction,
                style = playerTextStyle(14, FontWeight.Bold),
                color = palette.page,
                modifier = Modifier.height(36.dp).wrapContentHeight(Alignment.CenterVertically).quietClick(onClick = onUndo).padding(horizontal = 12.dp),
            )
        }
    }
}
