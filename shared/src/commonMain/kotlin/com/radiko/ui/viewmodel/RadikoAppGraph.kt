package com.radiko.ui.viewmodel

import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import com.radiko.SpecialEdition
import com.radiko.search.ProgramSearchRepository
import com.radiko.platform.PlatformReminderScheduler
import com.radiko.library.ListeningRecorder
import com.radiko.library.LibraryRepository
import com.radiko.auth.RadikoAuth
import com.radiko.auth.TokenManager
import com.radiko.platform.ConnectionType
import com.radiko.platform.PlatformConnectionInfo
import com.radiko.platform.PlatformEnvironment
import com.radiko.platform.PlatformRuntimeInfo
import com.radiko.program.NowOnAirRepository
import com.radiko.program.ProgramRepository
import com.radiko.settings.SettingsRepository
import com.radiko.stream.StreamUrlResolver
import com.radiko.subtitles.SubtitleController
import com.radiko.subtitles.SubtitleSettingsRepository
import com.radiko.subtitles.SubtitleUsageRepository
import com.radiko.subtitles.liveMaster
import com.radiko.subtitles.timefreeMaster
import com.radiko.update.AppUpdateChecker
import com.radiko.update.platformUpdateTarget

object RadikoAppGraph {
    private val httpClient by lazy { PlatformEnvironment.httpClient }
    private val auth by lazy { RadikoAuth(httpClient) }
    private val tokenManager by lazy { TokenManager(auth) }
    private val streamUrlResolver by lazy { StreamUrlResolver(httpClient) }
    private val programRepository by lazy { ProgramRepository(httpClient) }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository() }

    /** 节目详情用的一周节目表（带完整简介），5 分钟内复用。 */
    val weeklyProgramCache: com.radiko.program.WeeklyProgramCache by lazy {
        com.radiko.program.WeeklyProgramCache(fetch = programRepository::fetchWeeklyPrograms)
    }

    /** 歌单没有封面的台（特供版的湘南ビーチFM）按歌名和歌手找封面。 */
    val songCoverFinder: com.radiko.program.SongCoverFinder by lazy { com.radiko.program.SongCoverFinder(httpClient) }

    /** 各电台当前节目的缓存，首页卡片和播放器共用。 */
    val nowOnAirRepository: NowOnAirRepository by lazy {
        NowOnAirRepository(fetchArea = programRepository::fetchAreaNowPrograms)
    }

    private val radioPlayer by lazy { PlatformEnvironment.createPlayer() }

    val playerViewModel: PlayerViewModel by lazy {
        PlayerViewModel(
            tokenManager = tokenManager,
            streamUrlResolver = streamUrlResolver,
            programRepository = programRepository,
            nowOnAirRepository = nowOnAirRepository,
            radioPlayer = radioPlayer,
            settingsRepository = settingsRepository,
        )
    }

    val nowPlayingViewModel: NowPlayingViewModel by lazy {
        NowPlayingViewModel(programRepository = programRepository)
    }

    /** 启动时查 GitHub Releases 有没有新版安装包（Android / Windows）。 */
    val appUpdateChecker: AppUpdateChecker by lazy {
        val currentVersion = { PlatformRuntimeInfo.versionName }
        AppUpdateChecker(
            currentVersion = currentVersion,
            // 特供版不提示升级：GitHub 上的是正式版，装上也没有湘南ビーチFM。
            target = platformUpdateTarget.takeUnless { SpecialEdition.ENABLED },
            fetchReleases = AppUpdateChecker.githubFetcher(httpClient, currentVersion),
        )
    }

    fun createStationListViewModel(): StationListViewModel = StationListViewModel()

    /** 「我的」：收藏、收听记录、开播提醒、最近搜索（都存在本机）。提醒一变就重排系统闹钟 / 计时器。 */
    val libraryRepository: LibraryRepository by lazy {
        LibraryRepository().also { repository ->
            repository.onRemindersChanged = { reminders -> runCatching { PlatformReminderScheduler.sync(reminders) } }
        }
    }

    val programSearchRepository: ProgramSearchRepository by lazy { ProgramSearchRepository(httpClient) }

    val searchViewModel: SearchViewModel by lazy { SearchViewModel(programSearchRepository, libraryRepository) }
    /** 新版导览看过哪些（canvas「第七轮」）。 */
    val tourRepository: com.radiko.tour.TourRepository by lazy { com.radiko.tour.TourRepository() }
    val tourController: com.radiko.tour.TourController by lazy { com.radiko.tour.TourController(tourRepository) }

    /** radiko 官方的章节、看点、逐字稿。 */
    val contentRepository: com.radiko.content.RadikoContentRepository by lazy { com.radiko.content.RadikoContentRepository(httpClient) }

    /** 稍后听：从哪里接着放、听完了放下一档。 */
    val laterPlayer: com.radiko.later.LaterPlayer by lazy {
        com.radiko.later.LaterPlayer(
            library = libraryRepository,
            podcasts = podcastLibrary,
            playEpisode = { podcastPlayer.play(it) },
            playerState = playerViewModel.state,
            ended = chainPlayer.otherEnds,
            play = { program, offset -> playerViewModel.playTimefree(program, offset, autoPlay = true) },
            stop = playerViewModel::stop,
        )
    }

    /** 今日话题、飙升榜（发现页）。 */
    val topicsRepository: com.radiko.discover.TopicsRepository by lazy { com.radiko.discover.TopicsRepository(httpClient, contentRepository) }
    val trendRepository: com.radiko.discover.TrendRepository by lazy { com.radiko.discover.TrendRepository(contentRepository) }

    /** 一个地区一天的节目表（「节目表」和「按类型找节目」共用）、最近 7 天能回听的节目。 */
    val areaDays: com.radiko.program.AreaDayRepository by lazy { com.radiko.program.AreaDayRepository(httpClient) }
    val weekRepository: com.radiko.genre.WeekRepository by lazy { com.radiko.genre.WeekRepository(areaDays) }

    /** 首页唱片架上的海报和它们背后的特集。 */
    val posterRepository: com.radiko.posters.PosterRepository by lazy { com.radiko.posters.PosterRepository(contentRepository, podcastRepository) }

    /** 连着听一个话题。 */
    val chainPlayer: com.radiko.discover.ChainPlayer by lazy {
        // 桌面版不知道有没有网，一直是 UNKNOWN；手机上没网时才是。
        var seen = PlatformConnectionInfo.currentConnectionType() != ConnectionType.UNKNOWN
        com.radiko.discover.ChainPlayer(
            playerState = playerViewModel.state,
            ended = playerViewModel.timefreeEnded,
            failed = playerViewModel.timefreeFailed,
            requests = playerViewModel.queueRequests,
            play = { program, offset ->
                laterPlayer.release()
                playerViewModel.playTimefree(program, offset, autoPlay = true)
            },
            stop = playerViewModel::stop,
            toggle = playerViewModel::togglePlayback,
            prepare = playerViewModel::prepareTimefree,
            queue = playerViewModel::setQueue,
            online = {
                val online = PlatformConnectionInfo.currentConnectionType() != ConnectionType.UNKNOWN
                seen = seen || online
                online || !seen
            },
        )
    }

    /** 播客：资料、往期、记在本机的东西、播放。 */
    val podcastRepository: com.radiko.podcast.PodcastRepository by lazy { com.radiko.podcast.PodcastRepository(contentRepository) }
    val podcastArchive: com.radiko.podcast.PodcastArchive by lazy { com.radiko.podcast.PodcastArchive(podcastRepository) }
    val podcastLibrary: com.radiko.podcast.PodcastLibrary by lazy { com.radiko.podcast.PodcastLibrary() }
    val podcastPlayer: com.radiko.podcast.PodcastPlayer by lazy {
        com.radiko.podcast.PodcastPlayer(
            audio = radioPlayer.podcast,
            library = podcastLibrary,
            repository = podcastRepository,
            archive = podcastArchive,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
            permit = playerViewModel::requestPodcast,
            takeOver = playerViewModel::handOver,
        ).also { player -> player.onFinished = { laterPlayer.finishEpisode(it) } }
    }

    /** 出演的人和他们前后一周上的节目。 */
    val peopleRepository: com.radiko.people.PeopleRepository by lazy { com.radiko.people.PeopleRepository(contentRepository, programSearchRepository) }

    /** radiko 没给封面的歌到 iTunes 找；歌曲卡里「去听完整版」的去处。 */
    val songCovers: com.radiko.songs.SongCovers by lazy { com.radiko.songs.SongCovers(httpClient) }
    val songLinks: com.radiko.songs.SongLinks by lazy { com.radiko.songs.SongLinks(httpClient, songCovers) }

    /** 某段已经播完的时间里播过的歌。 */
    suspend fun songsBetween(stationId: String, from: kotlinx.datetime.Instant, to: kotlinx.datetime.Instant): List<com.radiko.station.OnAirSong> =
        programRepository.fetchSongs(stationId, from, to)

    /** 页面文字的翻译：排队、限速、记住译过的。字幕永远先走。 */
    val textTranslator: com.radiko.translate.TextTranslator by lazy {
        com.radiko.translate.TextTranslator(
            http = httpClient,
            usage = subtitleUsage,
            subtitlesNeedTurn = { withinMs -> subtitleController.needsTurn(withinMs) || podcastSubtitles.needsTurn(withinMs) },
            subtitlesRunning = { subtitleController.isRunning || podcastSubtitles.isRunning },
        )
    }

    val podcastPeople: com.radiko.podcast.PodcastPeople by lazy { com.radiko.podcast.PodcastPeople(contentRepository, podcastRepository, peopleRepository, programSearchRepository) }
    val podcastUpdates: com.radiko.podcast.PodcastUpdates by lazy { com.radiko.podcast.PodcastUpdates(podcastLibrary, podcastRepository) }

    /** 从通知点进来，要打开哪个播客；主页打开以后清掉。 */
    val podcastToOpen = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** 播客的字幕：官方逐字稿。 */
    val podcastSubtitles: com.radiko.podcast.PodcastSubtitles by lazy {
        com.radiko.podcast.PodcastSubtitles(
            player = podcastPlayer,
            repository = podcastRepository,
            settings = subtitleSettings,
            usage = subtitleUsage,
            api = com.radiko.subtitles.engine.SubtitleApi(httpClient),
            appVisible = subtitleController.visible,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
        )
    }

    /** 字幕（Beta）：设置、花了多少、引擎。 */
    val subtitleSettings: SubtitleSettingsRepository by lazy { SubtitleSettingsRepository() }
    val subtitleUsage: SubtitleUsageRepository by lazy { SubtitleUsageRepository() }
    val subtitleController: SubtitleController by lazy {
        val player = playerViewModel.state
        val areaId = { player.value.run { playbackAreaId ?: currentAreaId } }
        SubtitleController(
            playerState = player,
            livePosition = playerViewModel.livePosition,
            delayLive = playerViewModel::setLiveDelayed,
            settings = subtitleSettings,
            usage = subtitleUsage,
            http = httpClient,
            programs = programRepository,
            nowOnAir = nowOnAirRepository,
            master = { station ->
                timefreeMaster(
                    station = station,
                    tokens = tokenManager,
                    urls = streamUrlResolver,
                    program = { (player.value.mode as? PlaybackMode.Timefree)?.program },
                    preferredAreaId = areaId,
                )
            },
            liveMaster = { station -> liveMaster(station, tokenManager, streamUrlResolver, preferredAreaId = areaId) },
            content = contentRepository,
        )
    }

    private val backgroundScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    private var backgroundStarted = false

    /** App 打开时调一次：开始记收听记录，盯着要不要开字幕，把开播提醒排进系统。 */
    fun startBackgroundWork() {
        if (backgroundStarted) return
        backgroundStarted = true
        ListeningRecorder(libraryRepository, chaining = { chainPlayer.chain.value != null }).start(backgroundScope, playerViewModel.state)
        subtitleController.start()
        libraryRepository.pruneLater()
        CoroutineScope(SupervisorJob() + Dispatchers.Main).let {
            laterPlayer.start(it)
            chainPlayer.start(it)
            podcastPlayer.start()
            podcastSubtitles.start()
            // 自己又放了一集播客：稍后听不再倒数。
            it.launch { podcastPlayer.state.map { state -> state.busy }.distinctUntilChanged().collect { busy -> if (busy) laterPlayer.stay() } }
            // 去听广播了（自己点的、闹钟响了）：播客收掉，记住听到哪里。
            it.launch { playerViewModel.state.map { state -> state.isPlaying || state.isLoading }.distinctUntilChanged().collect { busy -> if (busy) podcastPlayer.close() } }
            playerViewModel.onSleep = podcastPlayer::pause
        }
        if (com.radiko.podcast.podcastsSupported) backgroundScope.launch { podcastUpdates.run() }
        backgroundScope.launch { com.radiko.library.GuestAlerts(libraryRepository, peopleRepository).run() }
        runCatching { PlatformReminderScheduler.sync(libraryRepository.state.value.reminders) }
    }
}
