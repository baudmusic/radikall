import { startTransition, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import type { CSSProperties, PointerEvent as ReactPointerEvent, ReactNode, RefObject } from "react";
import type Hls from "hls.js";
import { api } from "./api/client";
import { DirectRouteError, markDirectRouteBlocked } from "./audioRoute";
import { languageLabels, localizeText, t } from "./i18n";
import { isGreyCover } from "./covers/greyCover";
import { useFocusInside, useClock, useMediaQuery } from "./hooks";
import {
  findSlotAt,
  NowOnAirStore,
  programProgress,
  tokyoCompactTimestamp,
  useNowOnAirPrograms,
} from "./nowOnAir";
import { broadcastClock, broadcastDayKey, parseTokyoCompactTimestamp, programStatusAt } from "./broadcastDay";
import { REPLAY_UI_ENABLED } from "./features";
import { APP_VERSION } from "./version";
import { chainPoint, chainStep, chainTimeline, playableTalks, plays, talkProgram, type Chain } from "./discover/chain";
import { discoverCopy } from "./discover/copy";
import { loadBootstrapData } from "./radiko/bootstrap";
import { fetchAreaNow } from "./radiko/areaNow";
import { nextSongCheck } from "./nowPlaying/songCheck";
import { hasEventToday, sectionsWithEvents, withEvents } from "./eventStation";
import { Discover, DiscoverAside, DiscoverFull, discoverPageTitle, RecentSearches, type DiscoverPage, type DiscoverProps, type DiscoverSide } from "./discover/Discover";
import type { ChartTab } from "./discover/ProgramChart";
import type { ChainNow } from "./discover/TopicList";
import { TopicPage } from "./discover/TopicPage";
import { usedTopics, type Topic, type TopicTalk } from "./discover/topics";
import { useTopicTexts } from "./discover/useTopicText";
import { useTopics } from "./discover/useTopics";
import { useTrend } from "./discover/trend";
import { LaterList } from "./later/LaterList";
import { UpNext } from "./later/UpNext";
import {
  favoriteKey, isHalfHeard, laterKey, laterResumeAt, library, nextStart, nextWeek, reminderId, songKey, useLibrary,
  type FavoriteProgram, type HeardAt, type HistoryEntry, type LaterItem, type Reminder,
} from "./library";
import { libraryCopy } from "./libraryCopy";
import { heardIn, MomentsContext, type Moment, type Moments, type ReaderText, type SongRef } from "./moments";
import { useMediaSession } from "./mediaSession";
import { fetchEpisode, fetchLatestEpisode, type Channel, type Episode } from "./podcast/api";
import { queueFor } from "./podcast/archive";
import { podcastCopy } from "./podcast/copy";
import { entryKey, isReady, laterEntries, type LaterEntry } from "./podcast/later";
import { halfHeard, podcastMemory, usePodcastMemory } from "./podcast/memory";
import { PodcastKeepContext, type PodcastKeep } from "./podcast/menus";
import { showEpisodeNotification, usePodcastNotificationClicks } from "./podcast/notify";
import { usePodcastUpdates } from "./podcast/updates";
import { episodeName, isUntitled } from "./podcast/format";
import { useEpisodeChapters, usePodcastSubtitles } from "./podcast/hooks";
import { channelLink, episodeLink, takePodcastLink } from "./podcast/link";
import { podcastPlayer, usePodcast } from "./podcast/player";
import { PodcastBar } from "./podcast/PodcastBar";
import { PodcastFinder } from "./podcast/PodcastFinder";
import { PodcastHome, type ChannelHint } from "./podcast/PodcastHome";
import { PodcastPage } from "./podcast/PodcastPage";
import { PodcastSession } from "./podcast/PodcastSession";
import type { PodcastActions } from "./podcast/Rows";
import { playerCopy } from "./nowPlaying/copy";
import type { PlayerChain } from "./nowPlaying/ChainPlayer";
import { ChevronIcon, ExternalIcon, StepIcon } from "./nowPlaying/icons";
import { NowPlayingPage } from "./nowPlaying/NowPlayingPage";
import { useSheetDrag } from "./nowPlaying/useSheetDrag";
import { SchedulePage } from "./schedule/SchedulePage";
import { PersonPage } from "./people/PersonPage";
import { useGuestAlerts } from "./people/useGuestAlerts";
import { savedCopy } from "./savedCopy";
import { hitToProgram, ProgramSearchField, SearchView, type SearchActions } from "./search/SearchView";
import { usePopular, useProgramSearch, type SearchFilter } from "./search/useProgramSearch";
import type { PopularProgram, SearchHit } from "./search/understand";
import { HeaderNav, TabBar, type MainTab } from "./sections/MainTabs";
import type { DayProgram } from "./radiko/areaDay";
import { Timetable } from "./timetable/Timetable";
import type { Poster } from "./posters/api";
import { PosterShelf } from "./posters/PosterShelf";
import { SpecialPage } from "./posters/SpecialPage";
import { usePosters } from "./posters/usePosters";
import type { GenrePick } from "./genre/GenreStage";
import { MineView, type MineActions } from "./sections/MineView";
import { ReminderSheet, type ReminderDraft } from "./sections/ReminderSheet";
import { ProgramHome, type ProgramHomeActions } from "./program/ProgramHome";
import { rememberWeek, type DetailTarget } from "./program/week";
import { SettingsRow } from "./sections/SettingsRow";
import { SheetLayer } from "./sections/SheetLayer";
import { rectOf, RowMenu, rowMenuTarget, StationMenu, type RowMenuTarget, type StationMenuTarget } from "./sections/StationMenu";
import { requestNotificationPermission, usePlayStationRequests, useReminderAlarms } from "./sections/useReminderAlarms";
import { useListeningRecorder } from "./sections/useListeningRecorder";
import { ExpiredLink } from "./share/ExpiredLink";
import { findSharedProgram } from "./share/findSharedProgram";
import { copyText, takeSharedLink, type SharedLink } from "./share/link";
import { ShareSheet } from "./share/ShareSheet";
import { SongCard } from "./songs/SongCard";
import { SongList } from "./songs/SongList";
import { StationCard } from "./StationCard";
import { installBackStack, useBackLayer, useBackLayers } from "./backStack";
import { installFades, openQuietly } from "./fades";
import { installImageRetry } from "./images";
import { slideDone, slideStarts } from "./slide";
import { haptic, installTouchPress, isTouchDevice } from "./touchMotion";
import { tourCopy } from "./tour/tourCopy";
import { SearchHint, TourTipLayer, WelcomeTour } from "./tour/TourViews";
import { useTour } from "./tour/useTour";
import { StationSection } from "./StationSection";
import { subtitleCopy, subtitleDisclaimer } from "./subtitles/copy";
import { updateSubtitleSettings, useSubtitleSettings } from "./subtitles/settings";
import { LIVE_DELAY_SEC, liveDelayParams } from "./subtitles/liveDelay";
import { DISPLAYS, LiveSubtitlePrompt } from "./subtitles/SubtitlePanel";
import { resolveProviders } from "./subtitles/providers";
import { AutoTranslateRow, SubtitleKeyRow, SubtitleMore, useYamnetCached } from "./subtitles/SubtitleSettings";
import { useSubtitleEngine } from "./subtitles/useSubtitleEngine";
import { translateCopy } from "./translate/copy";
import { Reader } from "./translate/Reader";
import { clearTexts, onTranslateProblem } from "./translate/store";
import { useTranslate } from "./translate/useTranslate";
import {
  ALL_AREAS_ID,
  areaLabel,
  catalogCopy,
  coverageLabel,
  createStationCatalog,
  formatUntil,
  normalizeForSearch,
  sectionTitle,
} from "./stationCatalog";
import {
  detectInstallGuideKind,
  installGuideCopy,
  INSTALL_GUIDE_DISMISSED_KEY,
  isStandaloneDisplayMode,
  type DeferredInstallPromptEvent,
  unsupportedPlaybackCopy,
} from "./installGuide";
import {
  attachStream,
  playDirectNative,
  cleanupAudio,
  isPlainStream,
  openSource,
  playAudioElement,
  jumpWithinBuffer,
  playbackDateMillis,
  skipToTarget,
  usesNativeHls,
  UnsupportedPlaybackError,
  type StreamSource,
} from "./player";
import {
  markMasterBlocked,
  openLive,
  openTimefree,
  routesOf,
  type LiveSession,
  type StreamParams,
  type StreamRoute,
  type StreamSession,
  type TimefreeSession,
} from "./radiko/stream";
import type {
  BootstrapResponse,
  LanguageCode,
  NowPlayingResponse,
  PlaybackState,
  ProgramEntry,
  ScheduleResponse,
  StationSummary,
  ThemeMode,
  WebSettings,
} from "./types";
import {
  applyTheme,
  createDefaultSettings,
  loadSettings,
  persistSettings,
  resolveStartupArea,
} from "./utils";

type OverlayView = "settings" | "now-playing" | null;
type OverlayStage = "opening" | "open" | "closing";
type SwipeGestureState = {
  pointerId: number;
  startX: number;
  startY: number;
  triggered: boolean;
  armedAtTop?: boolean;
};

const DEFAULT_PLAYBACK_STATE: PlaybackState = {
  currentStation: null,
  currentProgram: null,
  replay: null,
  isLoading: false,
  isPlaying: false,
  resolvedAreaId: "JP13",
  expiresAtEpochMillis: null,
  error: null,
};

/** 从朋友的分享链接打开的；读的时候就从地址栏里去掉，所以只在加载时读这一次。 */
const SHARED_LINK = takeSharedLink();
const PODCAST_LINK = takePodcastLink();

/** 弹层里的一张：节目详情、人物、歌曲卡、分享、过期的分享链接，桌面上还有收藏的歌、稍后听的整张列表。 */
type Sheet =
  | { kind: "program"; target: DetailTarget }
  | { kind: "read"; text: ReaderText }
  | { kind: "person"; name: string; imageUrl?: string | null }
  | { kind: "song"; song: SongRef; heard: HeardAt | null }
  | { kind: "share"; moment: Moment }
  | { kind: "expired"; program: ProgramEntry; at: string }
  | { kind: "topic"; topic: Topic; dayKey: string; areaId: string }
  | { kind: "discover"; page: DiscoverPage }
  | { kind: "podcast"; channelId: string; hint: ChannelHint | null }
  | { kind: "special"; poster: Poster }
  | { kind: "songs" }
  | { kind: "later" };

function sheetKey(sheet: Sheet): string {
  switch (sheet.kind) {
    case "program":
      return `program|${sheet.target.stationId}|${sheet.target.title}`;
    case "read":
      return `read|${sheet.text.kind}|${sheet.text.title}|${sheet.text.meta}`;
    case "person":
      return `person|${sheet.name}`;
    case "song":
      return `song|${songKey(sheet.song)}`;
    case "share":
      return `share|${sheet.moment.program.stationId}|${sheet.moment.at}`;
    case "expired":
      return `expired|${sheet.program.stationId}|${sheet.at}`;
    case "topic":
      return `topic|${sheet.topic.id}`;
    case "discover":
      return `discover|${sheet.page}`;
    case "podcast":
      return `podcast|${sheet.channelId}`;
    case "special":
      return `special|${sheet.poster.id}`;
    default:
      return sheet.kind;
  }
}

const NO_TOPICS: readonly Topic[] = [];
/** 离这一段的结尾这么近时，精确地定一个时间换台（平时一秒才看一次位置）。 */
const CHAIN_EXACT_MS = 1_600;
/** 换台时旧的声音这么快淡掉：一点就有反应，不等新的流接上。 */
const FADE_MS = 160;
/** 淡到这么轻就听不见了。不能真的静音：系统会当成没有东西在放，把状态条收掉。 */
const INAUDIBLE = 0.001;
/** 连着听时手上最多留几档的会话（前一档、这一档、后一档，加一点余量）。 */
const MAX_SESSIONS = 5;
const TOPICS_AHEAD_MS = 6_000;
/** 一连这么多档都放不了，就不再往下跳了。 */
const CHAIN_MAX_FAILURES = 2;

/** 播放页的资料每隔这么久看一次要不要取；真的取多少次见 loadDetails。 */
const DETAILS_LOOK_MS = 30_000;
const DETAILS_RETRY_MS = 55_000;
/** 点分享以后最多等节目表这么久。 */
const SHARE_WAIT_MS = 400;
/** 节目表一周才改几次。 */
const SCHEDULE_REFRESH_MS = 60 * 60_000;
const EMPTY_PROGRAMS: ProgramEntry[] = [];
/** 直播字幕要一档节目当背景；节目表还没到时只知道是哪个台。 */
const emptyProgram = (stationId: string): ProgramEntry => ({
  stationId, title: "", description: "", performer: null, startAt: "", endAt: "", info: null, imageUrl: null, url: null,
});
const OVERLAY_ANIMATION_MS = 400;
/** 播放页滑到位要这么久（手机 460ms，电脑 320ms，styles.css），多留一点。 */
const SLIDE_MS = window.matchMedia("(hover: none) and (max-width: 979px)").matches ? 480 : 340;
const SWIPE_TRIGGER_PX = 72;
const HOME_SWIPE_EDGE_ZONE_PX = 180;

export default function App() {
  const audioRef = useRef<HTMLAudioElement | null>(null);
  /**
   * 备用的 <audio>：换台、跳到没缓冲的地方时，新的流先接在它上面，出声了再和正在放的那个交接。
   * 中间一直有一个播放器在放，手机通知栏和锁屏上的状态条就不会消失一下。
   * 只给 hls.js 用；iPhone 用系统自带的 HLS，只认用户点过的那个元素，照旧在同一个上面换。
   */
  const spareAudioRef = useRef<HTMLAudioElement | null>(null);
  /** 正在交接：这时旧的那个还在（听不见地）放，它的事件、位置都不算数。 */
  const handingOverRef = useRef(false);
  /** 用户暂停着，播放器还留在那里：这时出的错不管，再按播放会重新接流。 */
  const restingRef = useRef(false);
  const fadeTimerRef = useRef(0);
  const hlsRef = useRef<Hls | null>(null);
  /** 正在试直连的那次播放请求。这时 <audio> 报错由 attachAndPlay 换路处理，不触发自动重连。 */
  const directProbeRef = useRef<number | null>(null);
  const currentStationRef = useRef<StationSummary | null>(null);
  const currentAreaRef = useRef("JP13");
  const playbackAreaRef = useRef<string | null>(null);
  const reconnectRef = useRef<() => void>(() => undefined);
  const reconnectingRef = useRef(false);
  const playbackAttemptRef = useRef(0);
  // 回听：当前这一档的会话（拖动时只换 seek，不重新认证）、最后播到的位置、ended 事件的处理。
  const replaySessionRef = useRef<TimefreeSession | null>(null);
  const replayPositionRef = useRef(0);
  const replayRef = useRef<PlaybackState["replay"]>(null);
  const replayEndedRef = useRef<() => void>(() => undefined);
  const finishLaterRef = useRef<(key: string) => void>(() => undefined);
  const nowPlayingPanelRef = useRef<HTMLElement | null>(null);
  const appShellRef = useRef<HTMLDivElement | null>(null);
  const homeSwipeRef = useRef<SwipeGestureState | null>(null);

  const [bootstrap, setBootstrap] = useState<BootstrapResponse | null>(null);
  const [settings, setSettings] = useState<WebSettings | null>(null);
  const { overlay, overlayStage, openOverlay, closeOverlay } = useAnimatedOverlay(OVERLAY_ANIMATION_MS);
  const [selectedAreaId, setSelectedAreaId] = useState("JP13");
  // 第五轮：分区（电台 / 搜索 / 我的）、节目搜索、开播提醒（canvas「第五轮」）。
  const [tab, setTab] = useState<MainTab>("radio");
  /** 节目表里点开的那一档，和「只看收藏的电台」。 */
  const [pickedProgram, setPickedProgram] = useState<DayProgram | null>(null);
  const [tableFavorites, setTableFavorites] = useState(false);
  const [programQuery, setProgramQuery] = useState("");
  const [searchFilter, setSearchFilter] = useState<SearchFilter>("all");
  const [reminderDraft, setReminderDraft] = useState<ReminderDraft | null>(null);
  // 第六轮：节目详情、长按电台的菜单、「我的」的编辑、取消收藏后的「撤销」。
  // 弹层：节目详情、人物、歌曲卡、分享……能一层层点进去，最后一个是现在看到的。
  const [sheets, setSheets] = useState<Sheet[]>([]);
  const [rowMenu, setRowMenu] = useState<RowMenuTarget | null>(null);
  /** 手机上「我的」里打开的整张列表（桌面在右侧抽屉里）。 */
  const [minePage, setMinePage] = useState<"songs" | "later" | null>(null);
  /** 手机上「发现」里打开的整张列表（桌面在右侧抽屉里），和榜单现在看哪一边。 */
  const [discoverPage, setDiscoverPage] = useState<DiscoverPage | null>(null);
  const [discoverSide, setDiscoverSide] = useState<DiscoverSide>("radio");
  /** 发现页「按类型找节目」打开着的那一类。 */
  const [genrePick, setGenrePick] = useState<GenrePick | null>(null);
  const [chartTab, setChartTab] = useState<ChartTab>("trend");
  /** 正在连着听的话题（discover/chain.ts）。 */
  const [chain, setChainState] = useState<Chain | null>(null);
  const chainRef = useRef<Chain | null>(null);
  const setChain = (next: Chain | null) => {
    chainRef.current = next;
    setChainState(next);
  };
  const chainFailuresRef = useRef(0);
  /** 位置连着几次不在这一段里。刚换台时可能读到一次旧的位置，两次才算用户真的去了别处。 */
  const chainAwayRef = useRef(0);
  /** 连着听时建好的会话：下一档的提前备好，退回上一档也不用重新认证。 */
  const chainSessionsRef = useRef(new Map<string, Promise<TimefreeSession | null>>());
  /** 听完了稍后听里的一档，接着要播的。 */
  const [upNext, setUpNext] = useState<{ entry: LaterEntry; putBack: () => void } | null>(null);
  /** 正在听的是稍后听里的一段（不是整档）：到这一段结尾就算听完。 */
  const activePartRef = useRef<LaterItem | null>(null);
  /** 从分享链接进来、还没开始放。 */
  const [sharedWaiting, setSharedWaiting] = useState(false);
  const [stationMenu, setStationMenu] = useState<StationMenuTarget | null>(null);
  const [mineEditing, setMineEditing] = useState(false);
  const [undo, setUndo] = useState<{ id: number; label: string; restore: (() => void) | null; action?: string; go?: { label: string; run: () => void } } | null>(null);
  const [reminderToast, setReminderToast] = useState<{ id: string; title: string; body: string; stationId: string } | null>(null);
  const [bootstrapError, setBootstrapError] = useState<string | null>(null);
  const [playback, setPlayback] = useState<PlaybackState>(DEFAULT_PLAYBACK_STATE);
  const [nowPlaying, setNowPlaying] = useState<NowPlayingResponse | null>(null);
  const [schedule, setSchedule] = useState<ScheduleResponse | null>(null);
  const [detailsLoading, setDetailsLoading] = useState(false);
  const [detailsError, setDetailsError] = useState<string | null>(null);
  /** 该更新的话，马上更新「正在播出」和节目表。 */
  const refreshDetailsRef = useRef<(() => void) | null>(null);
  const [scheduleOpen, setScheduleOpen] = useState(false);
  /** 设置是从播放页打开的（去填翻译的 key）：关掉以后回到播放页。 */
  const [settingsFromPlayer, setSettingsFromPlayer] = useState(false);
  /** 在听播客：底部播放条、播放页、锁屏都换成播客的；广播这时停着。 */
  const podcast = usePodcast((it) => it.episode);
  const podcastBusy = usePodcast((it) => it.playing || it.loading);
  /** 点了「放最新一集」、还在问是哪一集：又点了别的就加一，旧的回来也不放。 */
  const podcastAsk = useRef(0);
  const [cacheClearMessage, setCacheClearMessage] = useState<string | null>(null);
  const [installPromptEvent, setInstallPromptEvent] = useState<DeferredInstallPromptEvent | null>(null);
  const [installGuideDismissed, setInstallGuideDismissed] = useState(false);

  const language = settings?.language ?? "en";
  const lcopy = libraryCopy(language);
  const kcopy = savedCopy(language);
  const dcopy = discoverCopy(language);
  const libraryState = useLibrary();
  const extra = settingsCopy(language);
  const scopy = subtitleCopy(language);
  const settingsSections = [
    { id: "settings-language", title: extra.languageSectionTitle },
    { id: "settings-region", title: extra.regionSectionTitle },
    { id: "settings-appearance", title: extra.appearanceSectionTitle },
    { id: "settings-subtitles", title: subtitleCopy(language).sectionTitle },
    { id: "settings-general", title: extra.generalSectionTitle },
    { id: "settings-about", title: extra.aboutTitle },
  ];
  const detailStation = playback.currentStation ?? findStation(bootstrap, settings?.lastStationId ?? null);
  // 连着听时一两分钟就换一个台，节目表、正在播出都用不上：不取，省 Worker 的请求。
  const detailRequestStation = overlay === "now-playing" && chain == null && podcast == null ? detailStation : null;
  // 换了台以后，手上的还是上一个台的：不是这个台的一律不用，不然播放页先显示别的台的节目，等数据到了才整页换掉。
  const stationNowPlaying = nowPlaying?.stationId === detailStation?.id ? nowPlaying : null;
  const stationPrograms = schedule?.stationId === detailStation?.id ? schedule?.weeklyPrograms ?? EMPTY_PROGRAMS : EMPTY_PROGRAMS;
  const activeProgram = stationNowPlaying?.currentProgram
    ?? (playback.currentProgram?.stationId === detailStation?.id ? playback.currentProgram : null);
  const detailIsCurrent = detailStation != null && playback.currentStation?.id === detailStation.id;
  // 播放页地图上的「当前」：正在浏览的地区（电台覆盖时），否则是播放认证用的地区。
  const detailAreaId = detailStation == null
    ? null
    : detailStation.areaIds.includes(selectedAreaId)
      ? selectedAreaId
      : detailStation.areaIds.includes(playback.resolvedAreaId) ? playback.resolvedAreaId : null;
  const scheduleLayer = useAnimatedPresence(scheduleOpen, OVERLAY_ANIMATION_MS);
  // 电台目录随 bootstrap 一次下发，分组和搜索都在本地算，打字时不发请求。
  const stationCatalog = useMemo(() => (bootstrap == null ? null : createStationCatalog(bootstrap)), [bootstrap]);
  const allSections = useMemo(
    () => stationCatalog?.sections(selectedAreaId, "") ?? [],
    [selectedAreaId, stationCatalog],
  );
  // 换地区或改搜索词后回到列表顶部，不然从下面切到「全国」会停在长列表的半中间。
  const listResetReady = useRef(false);
  useEffect(() => {
    if (!listResetReady.current) {
      listResetReady.current = true;
      return;
    }
    window.scrollTo({ top: 0 });
  }, [selectedAreaId]);
  // 卡片上的当前节目：按地区批量取、有效期内复用（见 nowOnAir.ts），时钟每 30 秒走一格，整点自动切到下一档。
  const nowOnAirStore = useMemo(() => {
    if (stationCatalog == null) return null;
    // 特供版多出来的台不在 radiko 的数据里，它那个地区照旧经 Worker 取。
    const extraAreas = new Set((bootstrap?.stations ?? []).filter((station) => station.liveOnly).flatMap((station) => station.areaIds));
    return new NowOnAirStore(stationCatalog, (areaId) => (extraAreas.has(areaId) ? api.getAreaNowPlaying(areaId) : fetchAreaNow(areaId)));
  }, [bootstrap, stationCatalog]);
  const nowOnAir = useNowOnAirPrograms(nowOnAirStore);
  const clockNow = useClock(30_000);
  // 活动频道平时不列，有活动的那天才出现。
  const eventIds = (bootstrap?.stations ?? []).filter((station) => station.eventOnly && hasEventToday(nowOnAir.programs.get(station.id), clockNow.getTime())).map((station) => station.id).join("|");
  const stationSections = useMemo(() => sectionsWithEvents(allSections, (station) => eventIds.split("|").includes(station.id)), [allSections, eventIds]);
  const nowTimestamp = tokyoCompactTimestamp(clockNow);
  const preferredAreaIds = useMemo(
    () => [selectedAreaId, playback.resolvedAreaId].filter((areaId) => areaId !== ALL_AREAS_ID),
    [playback.resolvedAreaId, selectedAreaId],
  );
  const playingSlot = playback.currentStation == null
    ? null
    : findSlotAt(nowOnAir.programs.get(playback.currentStation.id), nowTimestamp);
  const fixedArea = bootstrap?.prefectures.find((item) => item.id === settings?.fixedAreaId) ?? null;
  const resolvedArea = bootstrap?.prefectures.find((item) => item.id === playback.resolvedAreaId) ?? null;
  // 播放条优先用节目缓存（随时钟切换），以前只在打开详情页时才会刷新。
  const playerProgramTitle = playback.currentStation != null
    ? playingSlot?.title ?? activeProgram?.title ?? t(language, "playerIdleSubtitle")
    : t(language, "playerIdleSubtitle");

  const installGuideKind = useMemo(
    () => detectInstallGuideKind(installPromptEvent != null),
    [installPromptEvent],
  );
  const installGuide = installGuideKind == null ? null : installGuideCopy(language, installGuideKind);
  const showInstallGuide = installGuide != null && !installGuideDismissed && !isStandaloneDisplayMode();

  useEffect(() => {
    let cancelled = false;

    async function loadBootstrap(): Promise<void> {
      try {
        setBootstrapError(null);
        const response = await loadBootstrapData();
        if (cancelled) {
          return;
        }

        const loadedSettings = loadSettings(response.defaultAreaId);
        const startupAreaId = resolveStartupArea(loadedSettings, response.defaultAreaId);
        setBootstrap(response);
        setSettings(loadedSettings);
        setSelectedAreaId(startupAreaId);
        setPlayback((previous) => ({
          ...previous,
          resolvedAreaId: loadedSettings.lastAreaId || startupAreaId,
        }));
      } catch (error) {
        if (!cancelled) {
          setBootstrapError(getErrorMessage(error));
        }
      }
    }

    void loadBootstrap();

    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(() => {
    try {
      setInstallGuideDismissed(window.localStorage.getItem(INSTALL_GUIDE_DISMISSED_KEY) === "1");
    } catch {
      setInstallGuideDismissed(false);
    }

    const handleBeforeInstallPrompt = (event: Event) => {
      event.preventDefault();
      setInstallPromptEvent(event as DeferredInstallPromptEvent);
    };
    const handleAppInstalled = () => {
      setInstallPromptEvent(null);
      dismissInstallGuide();
    };

    window.addEventListener("beforeinstallprompt", handleBeforeInstallPrompt as EventListener);
    window.addEventListener("appinstalled", handleAppInstalled);
    return () => {
      window.removeEventListener("beforeinstallprompt", handleBeforeInstallPrompt as EventListener);
      window.removeEventListener("appinstalled", handleAppInstalled);
    };
  }, []);

  useEffect(() => {
    currentStationRef.current = playback.currentStation;
  }, [playback.currentStation]);

  useEffect(() => {
    replayRef.current = playback.replay;
  }, [playback.replay]);

  // 回听时每秒读一次播放器的 PROGRAM-DATE-TIME，算出播到节目里的哪一刻。
  const replayPlaying = playback.replay != null && playback.isPlaying;
  useEffect(() => {
    if (!replayPlaying) {
      return;
    }
    const timerId = window.setInterval(() => {
      const audio = audioRef.current;
      const position = audio == null || handingOverRef.current ? null : playbackDateMillis(audio, hlsRef.current);
      if (position == null) {
        return;
      }
      replayPositionRef.current = position;
      // 每秒整页渲染一次，手机上要一二十毫秒：不急的更新，拆开插在动画帧之间做，放歌动画、拖播放页时不会一秒顿一下。
      startTransition(() => setPlayback((previous) =>
        previous.replay == null ? previous : { ...previous, replay: { ...previous.replay, positionMillis: position } },
      ));
    }, 1000);
    return () => window.clearInterval(timerId);
  }, [replayPlaying]);

  // 字幕（beta）：打开了、正在回听、转写和翻译都有可用的服务（硅基流动 key 或高级里的自定义）时才加载字幕引擎（见 subtitles/useSubtitleEngine.ts）。
  // 播放位置精确到帧：直接读播放器的 PROGRAM-DATE-TIME；还在缓冲时退回最后记下的位置。
  const subtitleSettings = useSubtitleSettings();
  const getPlaybackPosition = useCallback((): number | null => {
    const audio = audioRef.current;
    const position = audio == null || handingOverRef.current ? null : playbackDateMillis(audio, hlsRef.current);
    return position ?? (replayRef.current != null ? replayPositionRef.current : null);
  }, []);
  const subtitleProviders = useMemo(() => resolveProviders(subtitleSettings), [subtitleSettings]);
  const subtitlesReady = subtitleProviders.asr != null && subtitleProviders.mt != null;
  // 直播字幕：在播放页上点了才开，只管这一次打开的页面（费用一直在走，不能每次听直播都自动开）。
  // 开着时播放器落后最新的分片 30 秒（liveDelay.ts），所以开、关都要重新接流；换台、重连也按它来。
  const [liveSubtitles, setLiveSubtitles] = useState(false);
  const liveSubtitlesAllowed = subtitleSettings.enabled && subtitlesReady && playback.replay == null && !playback.currentStation?.liveOnly;
  const liveSubtitlesOn = liveSubtitles && liveSubtitlesAllowed;
  const liveSubtitlesRef = useRef(false);
  liveSubtitlesRef.current = liveSubtitles && subtitleSettings.enabled && subtitlesReady;
  /** 正在放的直播会话；重新接流的时候是 null，字幕引擎会等新的。 */
  const liveSessionRef = useRef<LiveSession | null>(null);
  /** 新的直播流已经出声。接流的那一两秒里 <audio> 还是旧的流，它的位置不能给字幕用。 */
  const liveAttachedRef = useRef(false);
  const getLivePosition = useCallback((): number | null => (liveAttachedRef.current ? getPlaybackPosition() : null), [getPlaybackPosition]);
  const liveProgramAt = (atMs: number): ProgramEntry | null => {
    const station = playback.currentStation;
    if (station == null) return null;
    const stamp = tokyoCompactTimestamp(new Date(atMs));
    const onAir = (item: { startAt: string; endAt: string }) => stamp >= item.startAt && stamp < item.endAt;
    const scheduled = schedule?.stationId === station.id ? schedule.weeklyPrograms.find(onAir) : undefined;
    const slot = scheduled ?? nowOnAir.programs.get(station.id)?.find(onAir);
    return slot == null ? null : { ...emptyProgram(station.id), ...slot };
  };
  const subtitleState = useSubtitleEngine({
    active: subtitleSettings.enabled && podcast == null && (playback.replay != null || liveSubtitlesOn),
    asr: subtitleProviders.asr,
    mt: subtitleProviders.mt,
    program: playback.replay?.program
      ?? (liveSubtitlesOn && playback.currentStation != null ? liveProgramAt(Date.now()) ?? emptyProgram(playback.currentStation.id) : null),
    live: liveSubtitlesOn
      ? {
          getSession: () => liveSessionRef.current,
          getProgram: liveProgramAt,
          holdBack: (ms) => {
            const audio = audioRef.current;
            if (audio != null) audio.currentTime = Math.max(0, audio.currentTime - ms / 1000);
          },
        }
      : null,
    stationName: playback.currentStation?.name ?? "",
    preferredAreaId: playback.resolvedAreaId,
    // 直播时收起播放页就看不到字幕了，先停着，回来再接着转写。
    isPlaying: playback.isPlaying && (playback.replay != null || overlay === "now-playing"),
    wantsChinese: subtitleSettings.display !== "ja",
    getPosition: liveSubtitlesOn ? getLivePosition : getPlaybackPosition,
    getPlayerSession: () => replaySessionRef.current,
  });
  const yamnetCached = useYamnetCached(overlay === "settings");
  /** 手机上把字幕放大成一整页。 */
  const [subtitlePage, setSubtitlePage] = useState(false);
  const subtitlePageOpen = subtitlePage && overlay === "now-playing" && subtitleSettings.enabled && (podcast != null || playback.replay != null || liveSubtitlesOn);
  const podcastSubtitles = usePodcastSubtitles({
    episode: podcast,
    enabled: subtitleSettings.enabled,
    visible: overlay === "now-playing",
    mt: subtitleProviders.mt,
    isPlaying: podcastBusy,
    wantsChinese: subtitleSettings.display !== "ja",
  });
  useEffect(() => {
    // 收起了播放页、关了字幕、回到直播：下次打开时从播放页开始，不直接停在整页字幕上。
    if (subtitlePage && !subtitlePageOpen) setSubtitlePage(false);
  }, [subtitlePage, subtitlePageOpen]);

  useEffect(() => {
    currentAreaRef.current = selectedAreaId;
  }, [selectedAreaId]);

  // 正在播的台不一定在当前列表里（比如切到了别的地区），单独保证它的节目数据，播放条才能跟着换节目。
  useEffect(() => {
    const station = playback.currentStation;
    if (station != null && nowOnAirStore != null) {
      void nowOnAirStore.ensureStations([station], [playback.resolvedAreaId]);
    }
  }, [clockNow, nowOnAirStore, playback.currentStation, playback.resolvedAreaId]);

  useEffect(() => {
    if (settings == null) {
      return;
    }
    persistSettings(settings);
    applyTheme(settings.themeMode);
  }, [settings]);

  // 「固定启动地区」只决定启动时停在哪；在设置里改这一项时立即切过去一次，之后仍可自由切换浏览地区。
  // （以前依赖里带着 selectedAreaId，固定模式下每次切走都会被立刻拉回来。）
  const fixedStartupAreaId = settings?.startupAreaMode === "fixed" ? settings.fixedAreaId : null;
  useEffect(() => {
    if (fixedStartupAreaId != null) {
      setSelectedAreaId(fixedStartupAreaId);
    }
  }, [fixedStartupAreaId]);

  useEffect(() => {
    if (cacheClearMessage == null) {
      return;
    }

    const timeoutId = window.setTimeout(() => setCacheClearMessage(null), 2400);
    return () => window.clearTimeout(timeoutId);
  }, [cacheClearMessage]);

  useEffect(() => {
    if (overlay == null) {
      return;
    }

    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      document.body.style.overflow = previousOverflow;
    };
  }, [overlay]);

  useEffect(() => {
    if (overlay !== "now-playing") {
      setScheduleOpen(false);
    }
  }, [overlay]);

  // 手机端触摸动效：按下延迟、滑动取消、快速轻点补一次回弹（touchMotion.ts）。
  useEffect(() => installTouchPress(), []);
  // 图片下载好再淡入，不突然冒出来。
  useEffect(() => installFades(), []);

  useEffect(() => installImageRetry(), []);

  // 播放页往下拖收起（手机和平板的触摸、桌面的鼠标都可以）。
  useSheetDrag(nowPlayingPanelRef, appShellRef, overlay === "now-playing" && overlayStage !== "closing", () => hideOverlay());

  // 新版导览（canvas「第七轮」）：欢迎页 + 第一次走到那里才出现的小纸条。这里只给「现在哪张可以出」。
  const tcopy = tourCopy(language);
  const playerOpen = overlay === "now-playing" && overlayStage === "open" && podcast == null && !scheduleOpen && sheets.length === 0;
  // 只有直播的台：回听入口照画，点了没反应，也不提示怎么回听。
  const replayUi = REPLAY_UI_ENABLED && !detailStation?.liveOnly;
  const tour = useTour(
    {
      scrub: playerOpen && replayUi,
      replay: playerOpen && detailIsCurrent && playback.replay != null,
      log: playerOpen && replayUi,
      mineHold: tab === "mine" && overlay == null && !mineEditing && sheets.length === 0 && stationMenu == null,
    },
    // 从朋友的链接进来的先听，导览留到下次。
    bootstrap != null && SHARED_LINK == null && PODCAST_LINK == null,
  );
  // 播放页第一次打开时（手机）整页轻轻下沉一下再弹回去：提示可以下拉收起，不写字。
  const [sheetDip, setSheetDip] = useState(false);
  const dipPending = tour.dipPending;
  const markDip = tour.markDip;
  useEffect(() => {
    if (!dipPending || overlay !== "now-playing" || overlayStage !== "open" || !isTouchDevice()) {
      return;
    }
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
      markDip();
      return;
    }
    // 等推上来的动画走完再沉（沉的时候不走 transform 过渡，早了会把推上来的动画吃掉）。
    const start = window.setTimeout(() => setSheetDip(true), 520);
    const end = window.setTimeout(() => {
      setSheetDip(false);
      markDip();
    }, 520 + 1000);
    return () => {
      window.clearTimeout(start);
      window.clearTimeout(end);
      setSheetDip(false);
    };
    // markDip 每次渲染都是新函数，不放进依赖（只看页面状态）。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [dipPending, overlay, overlayStage]);

  useEffect(() => {
    const elements = [audioRef.current, spareAudioRef.current].filter((it): it is HTMLAudioElement => it != null);
    // 只认正在用的那个；交接的时候旧的那个说什么都不算。
    const stale = (event: Event) => event.currentTarget !== audioRef.current || handingOverRef.current;

    const handlePlaying = (event: Event): void => {
      if (stale(event)) return;
      setPlayback((previous) => ({
        ...previous,
        isLoading: false,
        isPlaying: true,
        error: null,
      }));
    };
    const handlePause = (event: Event): void => {
      if (stale(event)) return;
      setPlayback((previous) => ({
        ...previous,
        isLoading: false,
        isPlaying: false,
      }));
    };
    const handleWaiting = (event: Event): void => {
      if (stale(event)) return;
      setPlayback((previous) =>
        previous.currentStation == null
          ? previous
          : {
              ...previous,
              isLoading: true,
            },
      );
    };
    const handleError = (event: Event): void => {
      if (stale(event) || directProbeRef.current != null) {
        return;
      }
      reconnectRef.current();
    };
    const handleEnded = (event: Event): void => {
      if (stale(event)) return;
      replayEndedRef.current();
    };

    const handlers = [["playing", handlePlaying], ["pause", handlePause], ["waiting", handleWaiting], ["error", handleError], ["ended", handleEnded]] as const;
    for (const audio of elements) for (const [name, handler] of handlers) audio.addEventListener(name, handler);
    return () => {
      for (const audio of elements) for (const [name, handler] of handlers) audio.removeEventListener(name, handler);
    };
  }, []);

  useEffect(() => {
    return () => releaseAudio();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    if (detailRequestStation == null) {
      setNowPlaying(null);
      setSchedule(null);
      setDetailsError(null);
      setDetailsLoading(false);
      return;
    }

    const stationId = detailRequestStation.id;
    let cancelled = false;
    let loading = false;
    /** 什么时候再问在放什么歌（见 songCheck.ts）；没取到时，过多久再试。 */
    let songCheckAt = 0;
    let retryAt = 0;
    let scheduleAt = 0;
    let programEndsAt = 0;
    const timerId = window.setInterval(() => {
      void loadDetails();
    }, DETAILS_LOOK_MS);

    /**
     * 每半分钟看一次要不要取，不是每次都取（Worker 每天的请求次数有上限；以前每个听众每小时固定 120 次）：
     * 「正在播出」只在看着直播时取，因为只有歌在变，多久一次看这个台放不放歌；锁屏、切到后台、回听旧节目时等这一档播完再取，锁屏上的标题照样会换。
     */
    async function loadDetails(): Promise<void> {
      const now = Date.now();
      const replayed = replayRef.current?.program.endAt;
      const watchingLive = !document.hidden && (replayed == null || (parseTokyoCompactTimestamp(replayed) ?? 0) > now);
      const wantsNowPlaying = now >= programEndsAt || (watchingLive && now >= songCheckAt);
      const wantsSchedule = now - scheduleAt >= SCHEDULE_REFRESH_MS;
      if (loading || now < retryAt || (!wantsNowPlaying && !wantsSchedule)) {
        return;
      }
      loading = true;
      try {
        setDetailsLoading(true);
        setDetailsError(null);
        const [nowPlayingResponse, scheduleResponse] = await Promise.all([
          wantsNowPlaying ? api.getNowPlaying(stationId) : null,
          wantsSchedule ? api.getSchedule(stationId) : null,
        ]);

        await slideDone();
        if (cancelled) {
          return;
        }

        if (scheduleResponse != null) {
          rememberWeek(stationId, scheduleResponse.weeklyPrograms);
          scheduleAt = now;
          setSchedule(scheduleResponse);
        }
        if (nowPlayingResponse == null) {
          return;
        }
        songCheckAt = nextSongCheck(nowPlayingResponse.recentSongs, Date.now());
        // 停播的时段没有节目，过几分钟再看。
        programEndsAt = parseTokyoCompactTimestamp(nowPlayingResponse.currentProgram?.endAt ?? "") ?? now + 5 * 60_000;
        setNowPlaying(nowPlayingResponse);
        if (currentStationRef.current?.id === stationId) {
          setPlayback((previous) => ({
            ...previous,
            currentProgram: nowPlayingResponse.currentProgram,
          }));
        }
      } catch (error) {
        retryAt = Date.now() + DETAILS_RETRY_MS;
        if (!cancelled) {
          setDetailsError(getErrorMessage(error));
        }
      } finally {
        loading = false;
        if (!cancelled) {
          setDetailsLoading(false);
        }
      }
    }

    const refresh = () => {
      retryAt = 0;
      void loadDetails();
    };
    refresh();
    refreshDetailsRef.current = refresh;
    document.addEventListener("visibilitychange", refresh);

    return () => {
      cancelled = true;
      window.clearInterval(timerId);
      document.removeEventListener("visibilitychange", refresh);
      refreshDetailsRef.current = null;
    };
  }, [detailRequestStation?.id]);

  // 回到直播：回听时没有更新「正在播出」，马上补一次。
  const replaying = playback.replay != null;
  useEffect(() => {
    if (!replaying) {
      refreshDetailsRef.current?.();
    }
  }, [replaying]);

  function showSettings(): void {
    setSettingsFromPlayer(overlay === "now-playing" && overlayStage !== "closing");
    startTransition(() => openOverlay("settings"));
  }

  /** 从「填好 key，看中文字幕」、没填 key 时点「译」过来：打开设置，滚到填 key 的那一行。 */
  function openSubtitleSettings(): void {
    showSettings();
    window.setTimeout(() => document.getElementById("settings-subtitle-key")?.scrollIntoView({ block: "center" }), 420);
  }

  function showNowPlaying(): void {
    if (detailStation == null && podcast == null) {
      return;
    }
    openPlayerPage();
  }

  /** 打开播放页（不检查当前台：从搜索、「我的」开始回听时，台是刚刚才设上的）。 */
  function openPlayerPage(): void {
    // 手机上播放页像卡片一样推上来，主页退到后面缩小一点：以当前屏幕的顶边为中心缩，顶边露出圆角。
    appShellRef.current?.style.setProperty("--behind-y", `${window.scrollY}px`);
    startTransition(() => openOverlay("now-playing"));
  }

  function hideOverlay(): void {
    if (overlay === "settings" && settingsFromPlayer) {
      setSettingsFromPlayer(false);
      openPlayerPage();
      return;
    }
    closeOverlay();
  }

  function handleHomePointerDown(event: ReactPointerEvent<HTMLElement>): void {
    if (overlay != null || playback.currentStation == null) {
      homeSwipeRef.current = null;
      return;
    }

    homeSwipeRef.current = {
      pointerId: event.pointerId,
      startX: event.clientX,
      startY: event.clientY,
      triggered: false,
    };
  }

  function handleHomePointerMove(event: ReactPointerEvent<HTMLElement>): void {
    const gesture = homeSwipeRef.current;
    if (
      gesture == null
      || gesture.pointerId !== event.pointerId
      || gesture.triggered
      || overlay != null
      || playback.currentStation == null
    ) {
      return;
    }

    const deltaX = event.clientX - gesture.startX;
    const deltaY = event.clientY - gesture.startY;
    if (!isSwipeVertical(deltaX, deltaY) || deltaY >= -SWIPE_TRIGGER_PX) {
      return;
    }
    if (!isNearViewportBottom(gesture.startY) || !isWindowScrolledToBottom()) {
      return;
    }

    gesture.triggered = true;
    showNowPlaying();
  }

  function handleHomePointerEnd(event: ReactPointerEvent<HTMLElement>): void {
    if (homeSwipeRef.current?.pointerId === event.pointerId) {
      homeSwipeRef.current = null;
    }
  }

  // 认证地区必须覆盖该电台才能放流：优先用正在浏览的地区，其次沿用上次播放成功的地区，
  // 都不覆盖时用电台自己的第一个收听地区。浏览地区本身不会因此改变。
  function pickPreferredAreaId(station: StationSummary): string {
    const candidates = [currentAreaRef.current, playbackAreaRef.current];
    return candidates.find((areaId): areaId is string => areaId != null && station.areaIds.includes(areaId))
      ?? station.areaIds[0]
      ?? currentAreaRef.current;
  }

  /** 停下来，两个播放器都清空。 */
  function releaseAudio(): void {
    window.clearInterval(fadeTimerRef.current);
    handingOverRef.current = false;
    restingRef.current = false;
    for (const element of [audioRef.current, spareAudioRef.current]) {
      if (element == null) continue;
      if (element === audioRef.current) hlsRef.current = cleanupAudio(element, hlsRef.current);
      else if (element.hasAttribute("src")) cleanupAudio(element, null);
      element.volume = 1;
    }
  }

  /**
   * 暂停：声音停下、不再下载，但播放器留着。清掉的话，手机的状态条会跟着消失，没法从那里接着放。
   * iPhone 用系统自带的 HLS，停不住它在后台继续要列表，照旧清掉。
   */
  function restAudio(): void {
    const current = audioRef.current;
    if (current == null || hlsRef.current == null || usesNativeHls(current)) {
      releaseAudio();
      return;
    }
    window.clearInterval(fadeTimerRef.current);
    handingOverRef.current = false;
    const spare = spareAudioRef.current;
    if (spare?.hasAttribute("src")) cleanupAudio(spare, null);
    restingRef.current = true;
    current.pause();
    hlsRef.current.stopLoad();
    current.volume = 1;
  }

  /** 旧的声音很快淡掉，但不停。 */
  function fadeAway(audio: HTMLAudioElement): void {
    window.clearInterval(fadeTimerRef.current);
    const from = audio.volume;
    const start = performance.now();
    fadeTimerRef.current = window.setInterval(() => {
      const left = 1 - (performance.now() - start) / FADE_MS;
      audio.volume = Math.max(INAUDIBLE, from * left);
      if (left <= 0) window.clearInterval(fadeTimerRef.current);
    }, 20);
  }

  /**
   * 把串流接上并开始播放。被更新的一次请求取代时返回 false，调用方什么都不用做。
   * 音频先由浏览器直接向 radiko 要，拿不到再经 Worker（radiko/stream.ts 里的三条路）。
   * 正在放着别的时，新的流接在备用的 <audio> 上，出声了再交接（见 spareAudioRef）。
   * [targetMillis]：回听要去的那一刻，交接之前先跳准。
   */
  async function attachAndPlay(
    requestId: number,
    session: StreamSession,
    params: StreamParams,
    fromWindowStart: boolean,
    liveDelaySec?: number,
    targetMillis?: number,
  ): Promise<boolean> {
    const current = audioRef.current;
    if (current == null) {
      return false;
    }
    const spare = spareAudioRef.current;
    // 暂停着的也交接：状态条从「暂停」直接变成「在放」。
    const relay = spare != null && hlsRef.current != null && !usesNativeHls(current);
    restingRef.current = false;
    const audio = relay ? spare : current;
    let attachedPlayer = relay ? null : hlsRef.current;
    /** 走不通、已经放弃的路。 */
    const failed: StreamRoute[] = [];
    handingOverRef.current = relay;
    if (relay && !current.paused) fadeAway(current);

    const routes: StreamRoute[] = isPlainStream(session) ? ["proxy"] : routesOf(session);
    for (const route of routes) {
      if (failed.includes(route)) continue;
      let source: StreamSource | null = null;
      try {
        source = await openSource(audio, session, params, route);
        if (requestId !== playbackAttemptRef.current) {
          source.release?.();
          return false;
        }
        if (source.direct) {
          directProbeRef.current = requestId;
        }
        attachedPlayer = await attachStream(audio, source, attachedPlayer, () => {
          reconnectRef.current();
        }, { fromWindowStart, liveDelaySec });

        if (requestId !== playbackAttemptRef.current) {
          // 等的时候换了台或停了：这个播放器没人管了，自己收掉，不然它会一直在后台下载。
          attachedPlayer?.destroy();
          return false;
        }

        await (source.direct && attachedPlayer == null ? playDirectNative(audio) : playAudioElement(audio));
        if (failed.includes("worker")) {
          markDirectRouteBlocked();
        } else if (failed.includes("radiko")) {
          markMasterBlocked();
        }
        break;
      } catch (error) {
        if (requestId !== playbackAttemptRef.current) {
          attachedPlayer?.destroy();
          return false;
        }
        const unreachable = error instanceof DirectRouteError;
        const refused = (error as { name?: string }).name === "NotAllowedError" || (error as { name?: string }).name === "AbortError";
        if (!refused && (route === "radiko" || (route === "worker" && unreachable))) {
          // 换一条路再接一次。不清 <audio>：清掉会触发 pause，界面上的「加载中」会闪没。
          console.warn(`音频直连失败（${route}），换一条路：`, (error as Error)?.message ?? error);
          failed.push(route);
          // 播放列表要到了、声音却拿不到，或者一直没回应：是连不上 radiko，由 Worker 代要播放列表也没用。
          // 系统原生 HLS 马上报错的例外：它拿到的是媒体列表，也许只是不认这种接法，下一条路给它完整的 master。
          if (unreachable && (error.timedOut || !usesNativeHls(audio))) failed.push("worker");
          continue;
        }
        cleanupAudio(audio, attachedPlayer);
        throw error;
      } finally {
        source?.release?.();
        if (directProbeRef.current === requestId) {
          directProbeRef.current = null;
        }
      }
    }

    if (requestId !== playbackAttemptRef.current) {
      // 刚出声就被换掉、停掉了。
      attachedPlayer?.destroy();
      return false;
    }
    if (targetMillis != null) {
      // radiko 的分片 5 秒一个，接上以后从要去的地方前面几秒开始：补上差的这一点。
      skipToTarget(audio, attachedPlayer, targetMillis);
    }
    if (relay) {
      const old = hlsRef.current;
      audioRef.current = audio;
      spareAudioRef.current = current;
      hlsRef.current = attachedPlayer;
      handingOverRef.current = false;
      window.clearInterval(fadeTimerRef.current);
      cleanupAudio(current, old);
      current.volume = 1;
    } else {
      hlsRef.current = attachedPlayer;
    }
    return true;
  }

  /** 播放失败：清掉播放器，显示错误。被新请求打断、浏览器自己中断的错误不算。 */
  function handlePlaybackFailure(station: StationSummary, error: unknown): void {
    if (isIgnorablePlaybackError(error)) {
      return;
    }
    // 连着听时有一档放不了：跳到下一档，不停在错误上。没网、浏览器不支持、不让自动出声时跳了也没用。
    const current = chainRef.current;
    if (
      current != null && navigator.onLine && !(error instanceof UnsupportedPlaybackError) && (error as { name?: string })?.name !== "NotAllowedError"
      && chainFailuresRef.current < CHAIN_MAX_FAILURES && current.index < current.items.length - 1
    ) {
      chainFailuresRef.current += 1;
      say(dcopy.skipped);
      playChainAt(current, current.index + 1);
      return;
    }
    releaseAudio();
    setPlayback((previous) => ({
      ...previous,
      currentStation: station,
      currentProgram: previous.replay == null ? null : previous.currentProgram,
      isLoading: false,
      isPlaying: false,
      error: error instanceof UnsupportedPlaybackError
        ? unsupportedPlaybackCopy(language)
        : getErrorMessage(error) || t(language, "playbackFailed"),
    }));
  }

  async function startPlayback(station: StationSummary): Promise<void> {
    const audio = audioRef.current;
    if (audio == null) {
      return;
    }

    const requestId = ++playbackAttemptRef.current;
    activePartRef.current = null;
    setChain(null);
    const preferredAreaId = pickPreferredAreaId(station);
    replaySessionRef.current = null;
    liveSessionRef.current = null;
    liveAttachedRef.current = false;

    setPlayback((previous) => ({
      ...previous,
      currentStation: station,
      currentProgram: previous.currentProgram,
      replay: null,
      isLoading: true,
      error: null,
    }));

    try {
      const session = await openLive(station, preferredAreaId);
      if (requestId !== playbackAttemptRef.current) {
        return;
      }
      liveSessionRef.current = session;
      const delayed = liveSubtitlesRef.current && !station.liveOnly;
      if (!(await attachAndPlay(requestId, session, delayed ? liveDelayParams(usesNativeHls(audio)) : {}, false, delayed ? LIVE_DELAY_SEC : undefined))) {
        return;
      }

      liveAttachedRef.current = true;
      playbackAreaRef.current = session.resolvedAreaId;
      setPlayback((previous) => ({
        currentStation: station,
        // 自己向 radiko 要流时没有节目信息（播放页、播放条各有来源）：手上的还在播就留着。
        currentProgram: session.currentProgram ?? stillOnAir(previous.currentProgram, station.id),
        replay: null,
        isLoading: false,
        isPlaying: true,
        resolvedAreaId: session.resolvedAreaId,
        expiresAtEpochMillis: session.expiresAtEpochMillis,
        error: null,
      }));
      // lastAreaId 只记用户选的浏览地区；播放跨区电台不应改掉下次启动时的地区。
      setSettings((previous) =>
        previous == null
          ? previous
          : {
              ...previous,
              lastStationId: station.id,
            },
      );
    } catch (error) {
      handlePlaybackFailure(station, error);
    }
  }

  /**
   * 回听某一档，从 positionMillis（那一刻的真实时间）开始。
   * autoPlay 为 false 时只切到回听状态、停在那里不出声（从节目表进来时，要用户自己按播放）。
   * 同一档已经有会话时，拖动只是让 master 换个 seek，不重新认证；会话快过期或者用旧会话失败时，再建一个新的。
   */
  async function startReplay(
    station: StationSummary,
    program: ProgramEntry,
    positionMillis: number,
    autoPlay: boolean,
  ): Promise<void> {
    const audio = audioRef.current;
    if (audio == null) {
      return;
    }

    const part = activePartRef.current;
    if (part != null && (part.stationId !== program.stationId || part.startAt !== program.startAt)) {
      activePartRef.current = null;
    }
    // 改放别的节目了：不再连着听。
    if (chainRef.current != null && !plays(chainRef.current.items[chainRef.current.index], program)) {
      setChain(null);
    }

    // 正在听这一档、要去的地方又已经缓冲好了：直接跳，马上就响，不用重新接流。
    const current = replayRef.current;
    if (
      autoPlay && playback.isPlaying && !playback.isLoading && !audio.paused
      && current != null && current.program.stationId === program.stationId && current.program.startAt === program.startAt
      && jumpWithinBuffer(audio, hlsRef.current, positionMillis)
    ) {
      replayPositionRef.current = positionMillis;
      setPlayback((previous) => ({ ...previous, replay: { program, positionMillis } }));
      return;
    }

    const requestId = ++playbackAttemptRef.current;
    replayPositionRef.current = positionMillis;
    const previousSession = replaySessionRef.current;
    if (previousSession == null || previousSession.stationId !== station.id || previousSession.program.startAt !== program.startAt) {
      replaySessionRef.current = null;
    }
    if (!autoPlay) {
      releaseAudio();
    }
    setPlayback((previous) => ({
      ...previous,
      currentStation: station,
      replay: { program, positionMillis },
      isLoading: autoPlay,
      isPlaying: false,
      error: null,
    }));
    if (!autoPlay) {
      return;
    }

    const seek = tokyoCompactTimestamp(new Date(positionMillis));
    const playFrom = (session: TimefreeSession) =>
      attachAndPlay(requestId, session, { seek }, true, undefined, positionMillis);
    const sessionKey = `${program.stationId}@${program.startAt}`;

    try {
      let session = replaySessionRef.current;
      let played = false;
      if (session != null && Date.now() < session.expiresAtEpochMillis - 60_000) {
        try {
          played = await playFrom(session);
        } catch (error) {
          if (isIgnorablePlaybackError(error) || requestId !== playbackAttemptRef.current) {
            return;
          }
          // 旧会话不能用了（token 过期、上游 401 等），下面换一个新会话再试一次。
          session = null;
        }
      } else {
        session = null;
      }

      const prepared = chainRef.current == null ? undefined : chainSessionsRef.current.get(sessionKey);
      if (session == null && prepared != null) {
        const ready = await prepared;
        if (requestId !== playbackAttemptRef.current) {
          return;
        }
        if (ready != null && Date.now() < ready.expiresAtEpochMillis - 60_000) {
          replaySessionRef.current = ready;
          try {
            played = await playFrom(ready);
            session = ready;
          } catch (error) {
            if (isIgnorablePlaybackError(error) || requestId !== playbackAttemptRef.current) {
              return;
            }
            chainSessionsRef.current.delete(sessionKey);
          }
        }
      }

      if (session == null) {
        session = await openTimefree(station, program, pickPreferredAreaId(station), seek);
        if (requestId !== playbackAttemptRef.current) {
          return;
        }
        replaySessionRef.current = session;
        if (chainRef.current != null) keepSession(sessionKey, Promise.resolve(session));
        played = await playFrom(session);
      }
      if (!played) {
        return;
      }
      const resolvedAreaId = session.resolvedAreaId;
      playbackAreaRef.current = resolvedAreaId;
      setPlayback((previous) => ({
        ...previous,
        currentStation: station,
        replay: { program, positionMillis: replayPositionRef.current },
        isLoading: false,
        isPlaying: true,
        resolvedAreaId,
        error: null,
      }));
    } catch (error) {
      handlePlaybackFailure(station, error);
    }
  }

  async function reconnectCurrentStation(): Promise<void> {
    const station = currentStationRef.current;
    if (station == null || reconnectingRef.current) {
      return;
    }

    reconnectingRef.current = true;
    setPlayback((previous) => ({
      ...previous,
      currentStation: station,
      isLoading: true,
      error: t(language, "reconnecting"),
    }));

    try {
      // 回听断线时从最后播到的位置重建，不跳回直播。
      const replay = replayRef.current;
      if (replay != null) {
        await startReplay(station, replay.program, replayPositionRef.current, true);
      } else {
        await startPlayback(station);
      }
    } finally {
      reconnectingRef.current = false;
    }
  }

  reconnectRef.current = () => {
    if (!restingRef.current) void reconnectCurrentStation();
  };

  // 回听播到节目结尾（播放列表出现 ENDLIST、audio 触发 ended）：停在结尾，不自动接下一档。
  replayEndedRef.current = () => {
    const replay = replayRef.current;
    if (replay == null) {
      return;
    }
    replayPositionRef.current = parseTokyoCompactTimestamp(replay.program.endAt) ?? replayPositionRef.current;
    // 这一段正好到节目结尾：接着放下一档。
    if (chainRef.current != null) {
      advanceChain();
      return;
    }
    stopPlayback();
    const part = activePartRef.current;
    activePartRef.current = null;
    finishLaterRef.current(part != null ? laterKey(part) : laterKey({ ...replay.program, part: null }));
  };

  // 稍后听里的一段：播到这一段的结尾就停。自己拖到后面去的，当成改听整档，不再管它。
  const replayPosition = playback.replay?.positionMillis ?? null;
  useEffect(() => {
    const part = activePartRef.current;
    const end = parseTokyoCompactTimestamp(part?.part?.to ?? "");
    if (part == null || end == null || replayPosition == null || !playback.isPlaying || replayPosition < end) return;
    activePartRef.current = null;
    if (replayPosition < end + 15_000) {
      stopPlayback();
      finishLaterRef.current(laterKey(part));
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [replayPosition, playback.isPlaying]);
  // 连着听：每秒看一次播到哪儿了。快到结尾时定好准确的时间换下一段；自己去了别处的，当成改听整档。
  useEffect(() => {
    const current = chainRef.current;
    if (current == null || replayPosition == null || !playback.isPlaying) return;
    if (!plays(current.items[current.index], playback.replay?.program)) return;
    chainFailuresRef.current = 0;
    const step = chainStep(current, replayPosition);
    if (step.kind === "away") {
      chainAwayRef.current += 1;
      if (chainAwayRef.current >= 2) setChain(null);
      return;
    }
    chainAwayRef.current = 0;
    if (step.kind === "part") {
      setChain({ ...current, part: step.part });
      return;
    }
    if (step.kind === "next") {
      advanceChain();
      return;
    }
    prepareNext(current);
    if (step.left > CHAIN_EXACT_MS) return;
    const timer = window.setTimeout(() => {
      if (chainRef.current === current) advanceChain();
    }, step.left);
    return () => window.clearTimeout(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [replayPosition, playback.isPlaying]);
  useEffect(() => {
    if (!playback.isLoading && !playback.isPlaying) return;
    setUpNext(null);
    setSharedWaiting(false);
  }, [playback.isLoading, playback.isPlaying]);

  /** 停止。回听时等于暂停：先记下播到哪里，继续播放时从这里重建会话。 */
  function stopPlayback(): void {
    const audio = audioRef.current;
    if (replayRef.current != null && audio != null && !audio.ended && !handingOverRef.current) {
      const position = playbackDateMillis(audio, hlsRef.current);
      if (position != null) {
        replayPositionRef.current = position;
      }
    }
    playbackAttemptRef.current += 1;
    reconnectingRef.current = false;
    restAudio();
    setPlayback((previous) => ({
      ...previous,
      replay: previous.replay == null ? null : { ...previous.replay, positionMillis: replayPositionRef.current },
      isLoading: false,
      isPlaying: false,
      error: null,
    }));
  }

  function updateSettings(updater: (previous: WebSettings) => WebSettings): void {
    setSettings((previous) => {
      if (previous == null) {
        return previous;
      }
      return updater(previous);
    });
  }

  function changeArea(nextAreaId: string): void {
    setSelectedAreaId(nextAreaId);
    updateSettings((previous) => ({
      ...previous,
      lastAreaId: nextAreaId,
    }));
  }

  // 从详情页的「可收听地区」跳去某个地区浏览：清掉搜索词，让列表直接显示那个地区。
  function browseAreaFromDetails(areaId: string): void {
    changeArea(areaId);
    setTab("radio");
    hideOverlay();
  }

  function togglePlayback(station: StationSummary): void {
    if (playback.currentStation?.id === station.id && playback.isPlaying) {
      stopPlayback();
      return;
    }
    // 回听暂停后继续：从记下的位置重建会话。
    if (playback.currentStation?.id === station.id && playback.replay != null) {
      void startReplay(station, playback.replay.program, replayPositionRef.current, true);
      return;
    }
    void startPlayback(station);
  }

  /** 开、关直播字幕。正在播就重新接流：开的时候退回去一点，关的时候回到平时的位置。 */
  function switchLiveSubtitles(on: boolean): void {
    setLiveSubtitles(on);
    liveSubtitlesRef.current = on;
    if (playback.currentStation != null && playback.replay == null && playback.isPlaying) {
      void startPlayback(playback.currentStation);
    }
  }

  function togglePlaybackFromBar(): void {
    if (playback.currentStation != null) {
      haptic();
      togglePlayback(playback.currentStation);
    }
  }

  /**
   * 离开回听、回到直播。play 为 true 时直接开始放直播；
   * 否则（比如回听暂停着，在节目表里点了正在播的那一档）只切回直播状态，不出声。
   */
  function returnToLive(station: StationSummary, play: boolean): void {
    if (play) {
      void startPlayback(station);
      return;
    }
    stopPlayback();
    replaySessionRef.current = null;
    setPlayback((previous) => ({ ...previous, replay: null }));
  }

  /** 从节目表点了可回听的节目：回到播放页，整页变成回听，停在节目开头，不自动播放。 */
  function enterReplayFromSchedule(station: StationSummary, program: ProgramEntry): void {
    const start = parseTokyoCompactTimestamp(program.startAt);
    if (start == null) {
      return;
    }
    setScheduleOpen(false);
    nowPlayingPanelRef.current?.scrollTo({ top: 0 });
    void startReplay(station, program, start, false);
  }

  function resumeLastStation(): void {
    const station = findStation(bootstrap, settings?.lastStationId ?? null);
    if (station == null) {
      return;
    }
    void startPlayback(station);
  }

  async function clearLocalCaches(): Promise<void> {
    try {
      if ("caches" in window) {
        const cacheNames = await window.caches.keys();
        await Promise.all(cacheNames.map((name) => window.caches.delete(name)));
      }
      clearTexts();
      setCacheClearMessage(extra.cacheCleared);
    } catch {
      setCacheClearMessage(extra.cacheClearFailed);
    }
  }

  function dismissInstallGuide(): void {
    setInstallGuideDismissed(true);
    try {
      window.localStorage.setItem(INSTALL_GUIDE_DISMISSED_KEY, "1");
    } catch {
      // Ignore localStorage write failures and keep the in-memory dismissal.
    }
  }

  async function promptInstall(): Promise<void> {
    if (installPromptEvent == null) {
      return;
    }

    await installPromptEvent.prompt();
    const choice = await installPromptEvent.userChoice;
    if (choice.outcome === "accepted") {
      dismissInstallGuide();
      setInstallPromptEvent(null);
    }
  }

  const chainTopics = useMemo(() => (chain == null ? NO_TOPICS : [chain.topic]), [chain]);
  const chainTexts = useTopicTexts(language, chainTopics);
  const chainTitle = chain == null ? null : chainTexts.topic(chain.topic).title;
  // 锁屏、通知栏、媒体键：回听时还有可拖动的进度条（见 mediaSession.ts）。
  useMediaSession({
    enabled: podcast == null,
    playback,
    liveProgramTitle: playback.currentStation != null ? playingSlot?.title ?? activeProgram?.title ?? null : null,
    liveProgramImage: playback.currentStation != null ? playingSlot?.imageUrl ?? activeProgram?.imageUrl ?? null : null,
    replayLabel: chainTitle ?? playerCopy(language).replay,
    onStep: chain == null ? null : (by) => jumpChain(chain.index + by),
    timeline: chain == null || playback.replay == null ? null : {
      key: `topic|${chain.topic.id}`,
      ...chainTimeline(chain, playback.replay.positionMillis),
      onSeek: seekChain,
    },
    onToggle: togglePlaybackFromBar,
    // 系统控件上的「停止」是不听了：连状态条一起收掉。
    onStop: () => {
      stopPlayback();
      releaseAudio();
    },
    onSeek: (station, program, positionMillis) => {
      void startReplay(station, program, positionMillis, true);
    },
  });

  // 桌面宽屏的首页：顶栏右边直接是细边框搜索框；手机上收在放大镜后面。驾驶模式不显示搜索。
  const wideLayout = useMediaQuery("(min-width: 980px)");
  const headerSearch = useFocusInside();
  const drivingMode = settings?.drivingModeEnabled ?? false;
  // 底部播放条：节目图、进度（直播按节目时段，回听按播到的位置）和结束时间。
  const barProgram = playback.replay?.program ?? playingSlot ?? activeProgram ?? null;
  const barProgress = playback.currentStation == null
    ? null
    : playback.replay != null
      ? replayProgress(playback.replay.program, playback.replay.positionMillis)
      : playingSlot != null ? programProgress(playingSlot, clockNow) : null;
  // 设置在桌面宽屏左边有固定目录，点了滚到那一节；面板本身就是滚动容器。
  const wideSettings = wideLayout;
  const settingsPanelRef = useRef<HTMLElement | null>(null);

  // ───── 第五轮：分区导航、节目搜索、我的、开播提醒、收听记录 ─────
  const stationsById = useMemo(
    () => new Map((bootstrap?.stations ?? []).map((station) => [station.id, station] as const)),
    [bootstrap],
  );
  // 节目一律在全国范围里搜（跨区的节目也能找到），正在浏览的地区里的台排在前面。
  // 人气排行没有「全国」，用浏览的地区，其次播放认证的地区，再不行就东京。
  const browsingAreaId = selectedAreaId === ALL_AREAS_ID ? "" : selectedAreaId;
  const popularAreaId = browsingAreaId || (playback.resolvedAreaId && playback.resolvedAreaId !== ALL_AREAS_ID ? playback.resolvedAreaId : "JP13");
  const preferredStations = useMemo(
    () => new Set((bootstrap?.stations ?? []).filter((station) => browsingAreaId !== "" && station.areaIds.includes(browsingAreaId)).map((station) => station.id)),
    [bootstrap, browsingAreaId],
  );
  const programSearch = useProgramSearch(programQuery, browsingAreaId, preferredStations);
  const discoverActive = bootstrap != null && tab === "search";
  const popular = usePopular(popularAreaId, discoverActive);
  const trend = useTrend(bootstrap != null, discoverActive);
  // 话题一天要取一次，几十个请求（都直接问 radiko）：打开发现页才取。以前打开过的，打开网页过几秒先在后台取好，点过去就是齐的。
  const [topicsAhead, setTopicsAhead] = useState(false);
  useEffect(() => {
    if (bootstrap == null || !usedTopics()) return;
    const timer = window.setTimeout(() => setTopicsAhead(true), TOPICS_AHEAD_MS);
    return () => window.clearTimeout(timer);
  }, [bootstrap]);
  const topics = useTopics(popularAreaId, discoverActive || topicsAhead);
  // 电台也能搜，和以前首页的电台搜索一样跨区：台名、台号、地区名（「大阪」列出大阪的台）。
  const stationMatches = useMemo(() => {
    if (stationCatalog == null || normalizeForSearch(programQuery) === "") {
      return [];
    }
    return withEvents(stationCatalog.sections(ALL_AREAS_ID, programQuery).flatMap((section) => section.stations), (station) => eventIds.split("|").includes(station.id));
  }, [eventIds, programQuery, stationCatalog]);
  const reminderIds = useMemo(() => new Set(libraryState.reminders.map(reminderId)), [libraryState.reminders]);
  const favoriteKeys = useMemo(() => new Set(libraryState.favoritePrograms.map(favoriteKey)), [libraryState.favoritePrograms]);
  const laterKeys = useMemo(() => new Set(libraryState.later.map(laterKey)), [libraryState.later]);
  const podcastState = usePodcastMemory();
  useGuestAlerts(libraryState.people, preferredStations);
  // 过了回听期的稍后听自动消失。
  useEffect(() => library.pruneLater(clockNow.getTime()), [clockNow, libraryState.later]);
  const favoriteStationIds = useMemo(() => new Set(libraryState.favoriteStations), [libraryState.favoriteStations]);
  // 「我的」的电台格子写着现在在播什么：收藏的台可能在别的地区，按台去取（nowOnAir 会挑最少的地区一次取完）。
  const favoriteStationList = useMemo(
    () => libraryState.favoriteStations.map((id) => stationsById.get(id)).filter((it): it is StationSummary => it != null),
    [libraryState.favoriteStations, stationsById],
  );
  useEffect(() => {
    if (tab === "mine" && favoriteStationList.length > 0) {
      void nowOnAirStore?.ensureStations(favoriteStationList, [selectedAreaId]);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tab, favoriteStationList, nowTimestamp.slice(0, 11)]);
  const nowSlotOf = (stationId: string) => findSlotAt(nowOnAir.programs.get(stationId), nowTimestamp) ?? null;
  /** 首页卡片上已经知道的那一档：刚换台、数据还没到时，播放页先用它（节目名、出演者、图、时间）。 */
  const slotProgram = (stationId: string | null): ProgramEntry | null => {
    const slot = stationId == null ? null : nowSlotOf(stationId);
    return slot == null || stationId == null ? null : {
      stationId, title: slot.title, description: "", performer: slot.performer, startAt: slot.startAt, endAt: slot.endAt, info: null, imageUrl: slot.imageUrl, url: null,
    };
  };
  const stationNameOf = (stationId: string) => stationsById.get(stationId)?.name ?? stationId;
  const reminderText = (reminder: Reminder) => ({
    title: lcopy.reminderNotificationTitle(reminder.title),
    body: lcopy.reminderNotificationBody(stationNameOf(reminder.stationId), broadcastClock(reminder.startAt, broadcastDayKey(reminder.startAt))),
  });

  useListeningRecorder(playback, playingSlot, chain != null);
  useReminderAlarms(libraryState.reminders, reminderText, (reminder) => {
    setReminderToast({ id: reminderId(reminder), ...reminderText(reminder), stationId: reminder.stationId });
  });
  usePlayStationRequests((stationId) => {
    const station = stationsById.get(stationId);
    if (station != null) {
      setReminderToast(null);
      void startPlayback(station);
    }
  }, bootstrap != null);

  useEffect(() => {
    if (undo == null) return;
    const timer = window.setTimeout(() => setUndo(null), 4_000);
    return () => window.clearTimeout(timer);
  }, [undo]);

  useEffect(() => {
    if (reminderToast == null) {
      return;
    }
    const timer = window.setTimeout(() => setReminderToast(null), 15_000);
    return () => window.clearTimeout(timer);
  }, [reminderToast]);

  const ignoreQueryUntilRef = useRef(0);

  // 返回键、侧滑返回：一次关最上面的一层，都关了才离开网页（backStack.ts）。先打开的写在前面。
  const detailOpen = sheets.length > 0;
  const overlayOpen = overlay != null && overlayStage !== "closing";
  useEffect(() => installBackStack(), []);
  useBackLayer(tab !== "radio", () => {
    openQuietly();
    setMineEditing(false);
    setTab("radio");
    window.scrollTo({ top: 0 });
  });
  useBackLayer(tab === "table" && pickedProgram != null, () => setPickedProgram(null));
  useBackLayer(minePage != null, () => {
    setMinePage(null);
    setMineEditing(false);
  });
  useBackLayer(discoverPage != null, () => setDiscoverPage(null));
  useBackLayer(genrePick != null, () => setGenrePick(null));
  useBackLayer(mineEditing, () => setMineEditing(false));
  // 从播放页去的设置：关掉设置回到播放页，所以播放页那一层还在。
  useBackLayer(overlayOpen && (overlay === "now-playing" || settingsFromPlayer), () => hideOverlay());
  useBackLayer(overlayOpen && overlay === "settings", () => hideOverlay());
  useBackLayer(scheduleOpen && overlay === "now-playing", () => setScheduleOpen(false));
  useBackLayer(subtitlePageOpen, () => setSubtitlePage(false));
  useBackLayers(sheets.length, () => setSheets((previous) => previous.slice(0, -1)));
  useBackLayer(stationMenu != null, () => setStationMenu(null));
  useBackLayer(rowMenu != null, () => setRowMenu(null));
  useBackLayer(reminderDraft != null, () => setReminderDraft(null));
  useBackLayer(tour.welcomeVisible && SHARED_LINK == null && PODCAST_LINK == null, () => tour.closeWelcome());

  /** 切分区：新的一页淡入，回到页面顶上；点当前这一格时平滑滚回顶上。 */
  function selectTab(next: MainTab): void {
    if (next === tab && minePage != null) {
      setMinePage(null);
      setMineEditing(false);
      window.scrollTo({ top: 0 });
      return;
    }
    if (next === tab && discoverPage != null) {
      setDiscoverPage(null);
      window.scrollTo({ top: 0 });
      return;
    }
    if (next === tab && genrePick != null) {
      setGenrePick(null);
      return;
    }
    // 看着搜索结果时再点「发现」：回到话题和榜单。
    if (next === tab && next === "search" && programQuery.trim() !== "") {
      dismissKeyboard();
      openQuietly();
      setProgramQuery("");
      window.scrollTo({ top: 0 });
      return;
    }
    if (next === tab) {
      setPickedProgram(null);
      window.scrollTo({ top: 0, behavior: "smooth" });
      return;
    }
    dismissKeyboard();
    openQuietly();
    setTab(next);
    setPickedProgram(null);
    setMineEditing(false);
    setMinePage(null);
    setDiscoverPage(null);
    setSheets([]);
    window.scrollTo({ top: 0 });
  }

  // ───── 今日话题、连着听、飙升榜（canvas「第三步」） ─────
  /** 从第几档开始放。调用前已经知道这一档能放。 */
  function playChainAt(from: Chain, index: number, openPage = false): void {
    const talk = from.items[index];
    const station = talk == null ? undefined : stationsById.get(talk.stationId);
    if (talk == null || station == null) return;
    setChain({ ...from, index, part: 0 });
    void startReplay(station, talkProgram(talk), talk.parts[0].start, true);
    if (openPage) openPlayerPage();
  }

  /** 这一段放完了：同一档还有一段就接那一段，没有就换下一档；都放完了就停。 */
  function advanceChain(): void {
    const current = chainRef.current;
    if (current == null) return;
    const talk = current.items[current.index];
    const station = stationsById.get(talk.stationId);
    if (current.part + 1 < talk.parts.length && station != null) {
      setChain({ ...current, part: current.part + 1 });
      void startReplay(station, talkProgram(talk), talk.parts[current.part + 1].start, true);
    } else if (current.index + 1 < current.items.length) {
      playChainAt(current, current.index + 1);
    } else {
      finishChain();
    }
  }

  function finishChain(): void {
    setChain(null);
    stopPlayback();
    say(dcopy.finished);
  }

  function jumpChain(index: number): void {
    const current = chainRef.current;
    if (current != null && index >= 0 && index < current.items.length && index !== current.index) playChainAt(current, index);
  }

  /** 去整个话题的第 [offset] 毫秒：可能还在这一档，也可能是前面、后面的某一档。过了最后一档的结尾就是听完了。 */
  function seekChain(offset: number): void {
    const current = chainRef.current;
    if (current == null) return;
    const point = chainPoint(current, offset);
    if (point == null) {
      finishChain();
      return;
    }
    const talk = current.items[point.index];
    const station = stationsById.get(talk.stationId);
    if (station == null) return;
    setChain({ ...current, index: point.index, part: point.part });
    void startReplay(station, talkProgram(talk), point.at, true);
  }

  /** 后退、前进几秒，能跨节目。连着点时从刚才要去的地方接着算。 */
  function skipChain(seconds: number): void {
    const current = chainRef.current;
    if (current == null || replayRef.current == null) return;
    seekChain(chainTimeline(current, getPlaybackPosition() ?? replayPositionRef.current).position + seconds * 1000);
  }

  function keepSession(key: string, session: Promise<TimefreeSession | null>): void {
    const sessions = chainSessionsRef.current;
    sessions.delete(key);
    sessions.set(key, session);
    for (const old of [...sessions.keys()].slice(0, Math.max(0, sessions.size - MAX_SESSIONS))) sessions.delete(old);
  }

  /** 这一档一开始放，就把下一档的会话建好：点「下一档」、放到结尾时都少等一次网络。 */
  function prepareNext(current: Chain): void {
    const talk = current.items[current.index + 1];
    const station = talk == null ? undefined : stationsById.get(talk.stationId);
    if (talk == null || station == null) return;
    const key = `${talk.stationId}@${talk.startAt}`;
    if (chainSessionsRef.current.has(key)) return;
    keepSession(key, openTimefree(station, talkProgram(talk), pickPreferredAreaId(station), tokyoCompactTimestamp(new Date(talk.parts[0].start))).catch(() => null));
  }

  const talksOf = (topic: Topic) => playableTalks(topic, clockNow.getTime(), (id) => stationsById.has(id));
  const chainNow: ChainNow | null = chain == null ? null : { topicId: chain.topic.id, talkId: chain.items[chain.index].id, playing: playback.isPlaying || playback.isLoading };

  /** 开始连着听；正在听的就是这个话题时，是暂停、接着放。 */
  function playTopic(topic: Topic, dayKey: string, from: TopicTalk | null, openPage: boolean): void {
    const current = chainRef.current;
    if (from == null && current?.topic.id === topic.id && playback.currentStation != null) {
      togglePlayback(playback.currentStation);
      return;
    }
    const items = talksOf(topic);
    const index = from == null ? 0 : items.findIndex((item) => item.id === from.id);
    if (index < 0 || items.length === 0) return;
    haptic();
    dismissKeyboard();
    chainFailuresRef.current = 0;
    playChainAt({ topic, dayKey, items, index, part: 0 }, index, openPage);
  }

  // ───── 首页的唱片架（canvas「Radikall 首页海报 构思」） ─────
  const posters = usePosters(bootstrap != null && tab === "radio");
  const openPoster = (poster: Poster) => {
    const { kind, id } = poster.link;
    if (kind === "special") {
      openSheet({ kind: "special", poster });
      return;
    }
    if (kind === "channel") {
      openPodcast(id, null);
      return;
    }
    // 单集的海报：打开它的播客，这一集就在最前面几集里。
    void fetchEpisode(id).catch(() => null).then((episode) => {
      if (episode == null) say(pocopy.loadFailed);
      else openPodcast(episode.channelId, { title: episode.channelTitle, stationName: episode.stationName, imageUrl: null });
    });
  };

  // ───── 全部电台的节目表（canvas「Radikall 节目表」） ─────
  /** 表里总要有一个具体的地区：浏览的是「全国」时，用播放认证的那个。 */
  const tableAreaId = selectedAreaId !== ALL_AREAS_ID ? selectedAreaId : playback.resolvedAreaId !== ALL_AREAS_ID && playback.resolvedAreaId !== "" ? playback.resolvedAreaId : "JP13";
  const tableStations = useMemo(
    () => withEvents((stationCatalog?.sections(tableAreaId, "") ?? []).flatMap((section) => section.stations), (station) => eventIds.split("|").includes(station.id)),
    [eventIds, stationCatalog, tableAreaId],
  );
  const tableAreaIds = useMemo(() => [tableAreaId], [tableAreaId]);
  const favoriteTableStations = useMemo(() => favoriteStationList.filter((station) => !station.liveOnly), [favoriteStationList]);
  const favoriteTableAreaIds = useMemo(
    () => (stationCatalog == null ? [] : stationCatalog.coveringAreas([...favoriteTableStations], [tableAreaId])),
    [favoriteTableStations, stationCatalog, tableAreaId],
  );
  const laterOf = (program: DayProgram): LaterItem => ({
    stationId: program.stationId, title: program.title, performer: program.performer ?? "", imageUrl: program.imageUrl, startAt: program.startAt, endAt: program.endAt, part: null,
  });

  const openTopic = (topic: Topic, dayKey: string, areaId: string, inside = false) => {
    dismissKeyboard();
    openSheet({ kind: "topic", topic, dayKey, areaId }, inside);
  };

  /** 从搜索、人气排行、收听记录开始回听：整页变成回听并打开播放页，从 positionMillis（默认节目开头）放起。 */
  function replayProgram(program: ProgramEntry, positionMillis?: number, openPage = true): void {
    const station = stationsById.get(program.stationId);
    const start = parseTokyoCompactTimestamp(program.startAt);
    if (station == null || start == null || !REPLAY_UI_ENABLED) {
      return;
    }
    haptic();
    dismissKeyboard();
    void startReplay(station, program, positionMillis ?? start, true);
    if (openPage) openPlayerPage();
  }

  function playStationNow(station: StationSummary): void {
    haptic();
    dismissKeyboard();
    void startPlayback(station);
  }

  /**
   * 从搜索里去别处（播放、回听、设提醒、换分区）：先让搜索框失去焦点，手机键盘收起来。
   * 收起时输入法会把还没确认的字（拼音、假名）丢掉或换成候选词再交上来：紧接着的这一下不当成用户改了搜索词。
   */
  function dismissKeyboard(): void {
    const active = document.activeElement;
    if (active instanceof HTMLElement && active.closest(".program-search")) {
      ignoreQueryUntilRef.current = Date.now() + 600;
      active.blur();
    }
  }

  function openReminder(
    program: { stationId: string; title: string; performer: string; startAt: string; endAt: string },
    defaultWeekly = false,
  ): void {
    requestNotificationPermission();
    dismissKeyboard();
    setReminderDraft({
      stationId: program.stationId,
      stationName: stationNameOf(program.stationId),
      title: program.title,
      performer: program.performer,
      startAt: program.startAt,
      endAt: program.endAt,
      existing: library.reminderFor(program.stationId, program.startAt),
      defaultWeekly,
    });
  }

  const toFavorite = (program: { stationId: string; title: string; performer: string | null; startAt: string; endAt: string; imageUrl: string | null }): FavoriteProgram => ({
    stationId: program.stationId,
    title: program.title,
    performer: program.performer ?? "",
    startAt: program.startAt,
    endAt: program.endAt,
    imageUrl: program.imageUrl,
  });

  const rememberQuery = () => {
    if (programQuery.trim()) {
      library.addRecentSearch(programQuery);
    }
  };

  const searchActions: SearchActions = {
    onOpenPerson: (person) => {
      rememberQuery();
      dismissKeyboard();
      openSheet({ kind: "person", name: person.name, imageUrl: person.imageUrl });
    },
    onQueryChange: (query) => {
      if (Date.now() < ignoreQueryUntilRef.current) {
        return;
      }
      setProgramQuery(query);
      if (query.trim() && tab !== "search") {
        setTab("search");
        window.scrollTo({ top: 0 });
      }
    },
    onSubmit: (query) => {
      const text = query.trim();
      if (!text) {
        return;
      }
      library.addRecentSearch(text);
      tour.dismissSearchHint();
      if (tab !== "search") {
        setTab("search");
      }
      programSearch.submitNow(text);
      setProgramQuery(text);
    },
    onSearchOriginal: programSearch.searchOriginalOnly,
    onFilter: setSearchFilter,
    onRemoveRecent: (query) => library.removeRecentSearch(query),
    onClearRecent: () => library.clearRecentSearches(),
    onPlayStation: (station) => {
      rememberQuery();
      playStationNow(station);
    },
    onPlayLive: (stationId) => {
      const station = stationsById.get(stationId);
      if (station != null) {
        rememberQuery();
        playStationNow(station);
      }
    },
    onReplay: (program) => {
      rememberQuery();
      replayProgram(program);
    },
    onRemind: (hit: SearchHit) => openReminder(hit),
    onToggleFavorite: (hit: SearchHit) => library.toggleFavoriteProgram(toFavorite(hitToProgram(hit))),
    onOpenDetail: (target) => {
      rememberQuery();
      openProgramDetail(target);
    },
    onStationMenu: (station, element) => openStationMenu(station, element, false),
  };

  const mineActions: MineActions = {
    onResume: (entry: HistoryEntry) => {
      const station = stationsById.get(entry.stationId);
      if (station == null) {
        return;
      }
      if (entry.replay && entry.programStartAt != null && entry.programEndAt != null) {
        const position = entry.positionAt == null ? null : parseTokyoCompactTimestamp(entry.positionAt);
        replayProgram(
          hitToProgram({
            stationId: entry.stationId,
            title: entry.title,
            performer: entry.performer,
            startAt: entry.programStartAt,
            endAt: entry.programEndAt,
            imageUrl: entry.imageUrl,
          }),
          position ?? undefined,
        );
      } else {
        playStationNow(station);
      }
    },
    onPlayStation: playStationNow,
    // 收藏的节目旁的铃铛：和搜索页一样打开提醒卡片。已经有这档的每周提醒时打开它（可以改、可以取消）；
    // 没有时停在下一次还来得及提醒的播出，「每周都提醒」默认开着。
    onBell: (program: FavoriteProgram) => {
      const existing = libraryState.reminders.find(
        (reminder) => reminder.weekly && reminder.stationId === program.stationId && reminder.title === program.title,
      );
      if (existing != null) {
        openReminder(existing);
        return;
      }
      const next = nextStart(program, Date.now());
      const start = parseTokyoCompactTimestamp(program.startAt);
      const end = parseTokyoCompactTimestamp(program.endAt);
      if (next == null || start == null || end == null) {
        return;
      }
      const upcoming = nextWeek(
        {
          stationId: program.stationId,
          title: program.title,
          startAt: tokyoCompactTimestamp(new Date(next)),
          endAt: tokyoCompactTimestamp(new Date(next + (end - start))),
          leadMinutes: 5,
          weekly: true,
          performer: program.performer,
        },
        Date.now(),
      );
      openReminder(upcoming, true);
    },
    onRemoveReminder: (id) => library.removeReminder(id),
    onAddStation: () => selectTab("radio"),
    onOpenDetail: openProgramDetail,
    onRemoveStation: (station) => {
      haptic();
      const index = library.removeFavoriteStation(station.id);
      if (index >= 0) offerUndo(lcopy.removedFavorite(station.name), () => library.restoreFavoriteStation(station.id, index));
    },
    onRemoveProgram: (program) => {
      haptic();
      const index = library.removeFavoriteProgram(program);
      if (index >= 0) offerUndo(lcopy.removedFavorite(program.title), () => library.restoreFavoriteProgram(program, index));
    },
    onStationMenu: (station, element, withArt) => openStationMenu(station, element, withArt),
    onToggleEdit: () => {
      haptic();
      setMineEditing((value) => !value);
    },
    onPlayLater: (entry) => playLaterEntry(entry),
    onOpenLater: (entry) => {
      if (entry.kind === "radio") openSheet({ kind: "program", target: { ...entry.item } });
      else openPodcast(entry.episode.channelId, { title: entry.episode.channelTitle, stationName: entry.episode.stationName, imageUrl: null });
    },
    onRemoveLater: (entry) => {
      haptic();
      if (entry.kind === "radio") {
        const index = library.removeLater(laterKey(entry.item));
        if (index >= 0) offerUndo(kcopy.removedFromLater, () => library.restoreLater(entry.item, index));
      } else {
        const index = podcastMemory.removeLater(entry.episode.id);
        if (index >= 0) offerUndo(kcopy.removedFromLater, () => podcastMemory.restoreLater(entry.episode, index));
      }
    },
    onAutoNext: (on) => library.setLaterAutoNext(on),
    onOpenSong: (song) => openSheet({ kind: "song", song: songRef(song), heard: null }),
    onPlayHeard: (heard) => {
      setSheets([]);
      replayFrom({ ...heard, title: heard.programTitle }, heard.at);
    },
    onCopySongs: () => {
      haptic();
      void copyText(libraryState.songs.map((song) => `${song.title} - ${song.artist}`).join("\n")).then((ok) => say(ok ? kcopy.copied : kcopy.copyFailed));
    },
    onRemoveSong: (song) => {
      haptic();
      const index = library.removeSong(song);
      if (index >= 0) offerUndo(lcopy.removedFavorite(song.title), () => library.restoreSong(song, index));
    },
    onRemoveHistory: (entry) => {
      haptic();
      const index = library.removeHistory(entry);
      if (index >= 0) offerUndo(pocopy.forgotten, () => library.restoreHistory(entry, index));
    },
    podcasts: {
      onResume: async (item) => {
        const asked = ++podcastAsk.current;
        const episode = await fetchEpisode(item.id).catch(() => undefined);
        if (asked !== podcastAsk.current) return;
        if (episode != null) playPodcast(episode, null);
        else say(episode === null ? pocopy.goneError : pocopy.loadFailed);
      },
      onForget: (item) => {
        haptic();
        const gone = podcastMemory.forget(item.id);
        if (gone != null) offerUndo(pocopy.forgotten, () => podcastMemory.restoreHeard(gone));
      },
      onPlay: (episode) => playPodcast(episode, null),
      onDismiss: (saved, episode) => {
        const before = saved.newSince;
        podcastMemory.setNewSince(saved.id, episode.publishedAt);
        offerUndo(pocopy.dismissed, () => podcastMemory.setNewSince(saved.id, before));
      },
      onOpenChannel: (channel) => openPodcast(channel.id, channel),
      onRemoveSaved: (saved) => {
        haptic();
        unsavePodcast(saved);
      },
    },
    onOpenPerson: (person) => openSheet({ kind: "person", name: person.name, imageUrl: person.imageUrl }),
    onRemovePerson: (person) => {
      haptic();
      const index = library.removePerson(person);
      if (index >= 0) offerUndo(lcopy.removedFavorite(person.name), () => library.restorePerson(person, index));
    },
    onOpenList: (list) => {
      haptic();
      if (wideLayout) {
        openSheet({ kind: list });
      } else {
        setMineEditing(false);
        setMinePage(list);
        window.scrollTo({ top: 0 });
      }
    },
  };

  /** 打开节目详情（手机：从下面推上来；桌面：右边一栏）。 */
  function openProgramDetail(target: DetailTarget): void {
    dismissKeyboard();
    setStationMenu(null);
    openSheet({ kind: "program", target: { ...target, performer: target.performer ?? "" } });
  }

  function openStationMenu(station: StationSummary, element: HTMLElement, withArt: boolean): void {
    dismissKeyboard();
    tour.done("mineHold");
    void nowOnAirStore?.ensureStations([station], [selectedAreaId]);
    setStationMenu({ station, rect: rectOf(element), withArt });
  }

  /** 取消收藏后底部一条「已取消收藏 … 撤销」，4 秒后自己消失。 */
  function offerUndo(label: string, restore: () => void, action?: string, go?: { label: string; run: () => void }): void {
    setUndo({ id: Date.now(), label, restore, action, go });
  }

  const detailActions: ProgramHomeActions = {
    onPlayLive: (stationId) => {
      const station = stationsById.get(stationId);
      if (station == null) return;
      setSheets([]);
      playStationNow(station);
    },
    onReplay: (program, positionMillis) => {
      setSheets([]);
      replayProgram(program, positionMillis);
    },
    onRemind: (program) => openReminder(program),
    onRemindEvery: (items, on) => {
      if (on) {
        requestNotificationPermission();
        for (const item of items) library.setReminder(item);
        say(lcopy.reminderWebNote);
      } else {
        for (const item of items) library.removeReminder(reminderId(item));
      }
    },
    onToggleFavorite: (program) => {
      haptic();
      library.toggleFavoriteProgram(toFavorite(program));
    },
    onToggleLater: (item) => toggleLater(item),
    podcasts: podcastActions(true),
  };

  // ───── 歌、人、分享、稍后听（canvas「第二步：歌、人、分享、稍后听」） ─────
  /** 打开一张弹层。[inside]：从弹层里点进去的，叠在上面，能退回来；从页面上点的，换掉原来那张。 */
  function openSheet(sheet: Sheet, inside = false): void {
    setStationMenu(null);
    setSheets((previous) => {
      if (previous.length > 0 && sheetKey(previous[previous.length - 1]) === sheetKey(sheet)) return previous;
      return inside ? [...previous, sheet] : [sheet];
    });
  }

  const dismissSheets = useCallback(() => setSheets([]), []);
  const backSheet = useCallback(() => setSheets((previous) => previous.slice(0, -1)), []);
  const dismissRowMenu = useCallback(() => setRowMenu(null), []);

  function say(label: string): void {
    setUndo({ id: Date.now(), label, restore: null });
  }

  // 用户点了翻译、没翻成时说明原因；自动翻的不打扰。
  useEffect(() => {
    onTranslateProblem((problem) => setUndo({ id: Date.now(), label: translateCopy(language).failed(problem), restore: null }));
    return () => onTranslateProblem(null);
  }, [language]);

  /** 从「听到过」的那一刻、稍后听的那一档开始放。 */
  function replayFrom(item: { stationId: string; title: string; performer?: string; startAt: string; endAt: string; imageUrl?: string | null }, at: string, openPage = true): void {
    const position = parseTokyoCompactTimestamp(at);
    if (position == null) return;
    replayProgram(hitToProgram({ ...item, performer: item.performer ?? "", imageUrl: item.imageUrl ?? null }), position, openPage);
  }

  function playLater(item: LaterItem, openPage = true): void {
    // 后面可能接着放播客：趁现在是用户点的，先让那个播放器能出声。
    if (podcastMemory.state.later.length > 0) podcastPlayer.prime();
    setUpNext(null);
    setSheets([]);
    // 听到一半的从那里接着放。
    replayFrom(item, item.part?.from ?? laterResumeAt(library.state, item, Date.now()) ?? item.startAt, openPage);
    activePartRef.current = item.part == null ? null : item;
  }

  /** 稍后听里的一档（一段）听完了：移走，能放回去；开着「接着播」就排上下一档。 */
  function finishLater(key: string): void {
    const item = library.state.later.find((it) => laterKey(it) === key);
    if (item == null) return;
    const index = library.removeLater(key);
    const putBack = () => library.restoreLater(item, index);
    if (!queueNextLater(putBack)) offerUndo(kcopy.finished, putBack, kcopy.putBack);
  }
  finishLaterRef.current = finishLater;

  /** 稍后听里听完了一项：开着「接着播」、后面还有能听的，就排上。广播和播客接在一起放。 */
  function queueNextLater(putBack: () => void): boolean {
    const now = Date.now();
    const next = laterEntries(library.state, podcastMemory.state, now).find((entry) => isReady(entry, now));
    if (!library.state.laterAutoNext || next == null) return false;
    setUpNext({ entry: next, putBack });
    return true;
  }

  // 一集播客放完了：在稍后听里的移走，接着放稍后听的下一档；不在里面的照旧接这个播客的下一集。
  podcastPlayer.setFinished((episode) => {
    const index = podcastMemory.removeLater(episode.id);
    if (index < 0) return false;
    const putBack = () => podcastMemory.restoreLater(episode, index);
    if (queueNextLater(putBack)) return true;
    offerUndo(kcopy.finished, putBack, kcopy.putBack);
    return false;
  });

  function playLaterEntry(entry: LaterEntry, openPage = true): void {
    if (entry.kind === "radio") {
      playLater(entry.item, openPage);
      return;
    }
    playPodcast(entry.episode, null, undefined, { openPage });
  }

  function toggleLater(item: LaterItem): void {
    haptic();
    const key = laterKey(item);
    const index = library.removeLater(key);
    if (index >= 0) {
      offerUndo(kcopy.removedFromLater, () => library.restoreLater(item, index));
    } else {
      library.toggleLater(item);
      offerUndo(kcopy.addedToLater, () => library.removeLater(key), undefined, { label: kcopy.goSee, run: openLaterList });
    }
  }

  /** 从提示条「去看」：手机上收起播放页和弹层，到「我的」里的稍后听；电脑上直接开那一栏。 */
  function openLaterList(): void {
    haptic();
    setUndo(null);
    if (wideLayout) {
      openSheet({ kind: "later" });
      return;
    }
    setSheets([]);
    if (overlay != null) closeOverlay();
    openQuietly();
    setTab("mine");
    setMineEditing(false);
    setMinePage("later");
    window.scrollTo({ top: 0 });
  }

  const songRef = (song: SongRef) => ({ title: song.title, artist: song.artist, imageUrl: isGreyCover(song.imageUrl) ? null : song.imageUrl, appleId: song.appleId ?? null });

  /**
   * 从歌曲卡分享：节目图、出演者要查节目表。最多等 0.4 秒，没到就先用记着的节目名和时间打开，到了再补上，不让人干等。
   * 等的时候已经退回去了，就不再冒出来。
   */
  async function shareSong(song: SongRef, heard: HeardAt): Promise<void> {
    const at = parseTokyoCompactTimestamp(heard.at);
    if (at == null) return;
    const sheetOf = (program: ProgramEntry): Sheet => ({ kind: "share", moment: { program, at, about: { kind: "song", song, start: at } } });
    const lookup = findSharedProgram({ stationId: heard.stationId, at: heard.at }).catch(() => null);
    const quick = await Promise.race([lookup, new Promise<null>((resolve) => window.setTimeout(() => resolve(null), SHARE_WAIT_MS))]);
    const first = sheetOf(quick ?? hitToProgram({ stationId: heard.stationId, title: heard.programTitle, performer: "", startAt: heard.startAt, endAt: heard.endAt, imageUrl: null }));
    setSheets((previous) => (previous[previous.length - 1]?.kind === "song" ? [...previous, first] : previous));
    const late = quick ?? (await lookup);
    if (quick == null && late != null) setSheets((previous) => previous.map((sheet) => (sheet === first ? sheetOf(late) : sheet)));
  }

  const momentsFor = (inside: boolean): Moments => ({
    copy: kcopy,
    openSong: (song, heard) => openSheet({ kind: "song", song: songRef(song), heard }, inside),
    toggleSong: (song, heard) => library.toggleSong(songRef(song), heard),
    openPerson: (person) => openSheet({ kind: "person", name: person.name, imageUrl: person.imageUrl }, inside),
    openMenu: (element, label, items) => setRowMenu(rowMenuTarget(element, label, items)),
    share: (moment) => {
      haptic();
      openSheet({ kind: "share", moment }, inside);
    },
    toggleLater,
    openProgram: ({ stationId, title, performer, startAt, endAt, imageUrl }) =>
      openSheet({ kind: "program", target: { stationId, title, performer: performer ?? "", startAt, endAt, imageUrl } }, inside),
    openReader: (text) => openSheet({ kind: "read", text }, inside),
    openTranslateSettings: () => {
      setSheets([]);
      openSubtitleSettings();
    },
    stationName: stationNameOf,
    areaOf: (stationId) => stationsById.get(stationId)?.areaIds[0],
    say,
  });

  /** 打开朋友分享的链接：能回听的停在那一刻等着点播放（浏览器不许网页自己出声）；还在播的是直播；过了期的写清是哪一期。 */
  async function openSharedLink(link: SharedLink): Promise<void> {
    const station = stationsById.get(link.stationId);
    const at = parseTokyoCompactTimestamp(link.at);
    const program = station == null || at == null ? null : await findSharedProgram(link).catch(() => null);
    if (station == null || at == null || program == null) {
      say(kcopy.linkBroken);
      return;
    }
    const now = Date.now();
    const status = programStatusAt(program, now);
    if (status === "not-replayable") {
      openSheet({ kind: "expired", program, at: link.at });
      return;
    }
    if (status === "upcoming" || (status === "on-air" && (program.timefreeAvailable === false || at >= now - 30_000))) {
      setPlayback((previous) => ({ ...previous, currentStation: station }));
    } else {
      setSharedWaiting(true);
      void startReplay(station, program, at, false);
    }
    openPlayerPage();
  }
  const sharedOpened = useRef(false);
  useEffect(() => {
    if (SHARED_LINK == null || bootstrap == null || sharedOpened.current) return;
    sharedOpened.current = true;
    void openSharedLink(SHARED_LINK);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [bootstrap]);

  // ───── 播客（canvas「Radikall 播客」） ─────
  const podcastTranslate = useTranslate(language);
  const pocopy = podcastCopy(language);
  // 没有标题的一集用看点当标题：取到了播放条、锁屏上的也要跟着换。
  useEpisodeChapters(podcast != null && isUntitled(podcast) ? podcast : null);
  const podcastName = podcast == null ? null : episodeName(pocopy, language, podcast, podcastTranslate, true);
  // 「听到哪里」记着的标题：和现在界面上写的一样。
  podcastPlayer.setTitles((episode) => episodeName(pocopy, language, episode, podcastTranslate, true).text);

  /** 放一集播客。广播先停掉、连状态条一起收掉：同时只有一个在响。[list] 为 null 时先放着，前后的集随后补上。 */
  function playPodcast(episode: Episode, list: readonly Episode[] | null, at?: number, options: { play?: boolean; openPage?: boolean } = {}): void {
    const { play = true, openPage = true } = options;
    if (playback.currentStation != null) {
      setChain(null);
      stopPlayback();
      releaseAudio();
      setPlayback((previous) => ({ ...DEFAULT_PLAYBACK_STATE, resolvedAreaId: previous.resolvedAreaId }));
    }
    setUpNext(null);
    setSharedWaiting(false);
    setSubtitlePage(false);
    podcastPlayer.play(episode, list ?? [episode], at, play);
    if (list == null) {
      void queueFor(episode).catch(() => null).then((found) => {
        if (found != null) podcastPlayer.setQueue(found);
      });
    }
    if (openPage) {
      setSheets([]);
      openPlayerPage();
    }
  }
  async function playLatestEpisode(channelId: string): Promise<void> {
    const asked = ++podcastAsk.current;
    const episode = await fetchLatestEpisode(channelId).catch(() => null);
    // 等的时候又点了别的：以后点的为准。
    if (asked !== podcastAsk.current) return;
    // 最新的一集后面没有别的了，不用再取列表。
    if (episode != null) playPodcast(episode, [episode]);
    else say(pocopy.loadFailed);
  }
  /** 榜单、搜索结果、节目主页里点播客。[inside]：在弹层里点的，播客主页叠在上面，能退回来。 */
  function podcastActions(inside: boolean): PodcastActions {
    return {
      onOpenChannel: (channel) => {
        dismissKeyboard();
        openPodcast(channel.id, channel, inside);
      },
      onPlayLatest: (channel) => playLatestEpisode(channel.id),
      onPlayEpisode: (episode, list, at) => {
        podcastAsk.current += 1;
        dismissKeyboard();
        playPodcast(episode, list, at);
      },
    };
  }
  // 去听广播了：播客收掉，记住听到哪里。
  const radioBusy = playback.isLoading || playback.isPlaying;
  useEffect(() => {
    if (!radioBusy) return;
    podcastAsk.current += 1;
    podcastPlayer.close();
  }, [radioBusy]);

  function openPodcast(channelId: string, hint: ChannelHint | null, inside = false): void {
    openSheet({ kind: "podcast", channelId, hint }, inside);
  }
  const copyPodcastLink = (link: string) => {
    haptic();
    void copyText(link).then((ok) => say(ok ? pocopy.linkCopied : pocopy.copyFailed));
  };

  /** 收藏、提醒、稍后听、分享播客：在榜单、播客主页、播放页里都是同一套。 */
  const podcastKeep: PodcastKeep = {
    toggleSaved: (channel) => {
      haptic();
      if (!unsavePodcast(channel)) podcastMemory.save(channel);
    },
    setAlerts: (channel, on) => {
      haptic();
      if (on) {
        requestNotificationPermission();
        podcastMemory.save(channel);
        say(pocopy.alertsNote);
      }
      podcastMemory.setAlerts(channel.id, on);
    },
    toggleLater: (episode) => {
      haptic();
      const index = podcastMemory.removeLater(episode.id);
      if (index >= 0) {
        offerUndo(kcopy.removedFromLater, () => podcastMemory.restoreLater(episode, index));
        return;
      }
      podcastPlayer.prime();
      podcastMemory.addLater(episode);
      offerUndo(kcopy.addedToLater, () => podcastMemory.removeLater(episode.id), undefined, { label: kcopy.goSee, run: openLaterList });
    },
    shareChannel: (id) => copyPodcastLink(channelLink(id)),
    shareEpisode: (id) => copyPodcastLink(episodeLink(id, 0)),
    openChannel: (channel) => openPodcast(channel.id, channel, sheets.length > 0),
    playLatest: (channel) => playLatestEpisode(channel.id),
    play: (episode, at) => playPodcast(episode, null, at),
  };
  /** 取消收藏，底部可以撤销；本来就没收藏时返回 false。 */
  function unsavePodcast(channel: { id: string; title: string }): boolean {
    const removed = podcastMemory.unsave(channel.id);
    if (removed == null) return false;
    offerUndo(lcopy.removedFavorite(channel.title), () => podcastMemory.restoreSaved(removed.item, removed.index));
    return true;
  }
  // 打开「我的」时看收藏的播客有没有更新；开了提醒的，平时也看。
  usePodcastUpdates(tab === "mine" && bootstrap != null, (saved, episode) => {
    const name = episodeName(pocopy, language, episode, podcastTranslate, true).text;
    showEpisodeNotification(saved.title, pocopy.newEpisode(name), saved.id, episode.id);
    setUndo({ id: Date.now(), label: pocopy.newEpisode(name), restore: null, go: { label: kcopy.goSee, run: () => { setUndo(null); openPodcast(saved.id, saved); } } });
  });

  usePodcastNotificationClicks((channelId) => openPodcast(channelId, podcastMemory.savedOf(channelId) ?? null));

  const podcastOpened = useRef(false);
  useEffect(() => {
    if (PODCAST_LINK == null || bootstrap == null || podcastOpened.current) return;
    podcastOpened.current = true;
    if (PODCAST_LINK.kind === "channel") {
      openPodcast(PODCAST_LINK.id, null);
      return;
    }
    const { id, at } = PODCAST_LINK;
    void fetchEpisode(id).catch(() => null).then((episode) => {
      if (episode == null) {
        say(pocopy.linkBroken);
        return;
      }
      // 浏览器不许网页自己出声：停在那一刻等着点播放。
      playPodcast(episode, null, at > 0 ? at : undefined, { play: false });
    });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [bootstrap]);

  const playerFavorites = detailStation == null
    ? null
    : {
        station: {
          saved: libraryState.favoriteStations.includes(detailStation.id),
          label: lcopy.favoriteStationAction,
          savedLabel: lcopy.unfavoriteStationAction,
          onToggle: () => {
            haptic();
            library.toggleFavoriteStation(detailStation.id);
          },
        },
      };

  /** 提醒卡片里点「完成」：卡片先收下去，接着铃铛变蓝（canvas MotionRound5 第 6 条）。每周的同时加入收藏的节目。 */
  function saveReminder(reminder: Reminder): void {
    haptic();
    setReminderDraft(null);
    window.setTimeout(() => {
      library.setReminder(reminder);
      if (reminder.weekly) {
        library.addFavoriteProgram(toFavorite({ ...reminder, imageUrl: null }));
      }
    }, 300);
  }

  if (bootstrapError && bootstrap == null) {
    return (
      <div className="boot-error">
        <h1>Radikall Web</h1>
        <p>{bootstrapError}</p>
      </div>
    );
  }

  const savedListOf = (list: "songs" | "later", editing: boolean) => (list === "songs" ? (
    <SongList
      language={language}
      copy={kcopy}
      lcopy={lcopy}
      songs={libraryState.songs}
      stationName={stationNameOf}
      now={clockNow.getTime()}
      editing={editing}
      onOpen={mineActions.onOpenSong}
      onPlay={mineActions.onPlayHeard}
      onCopyList={mineActions.onCopySongs}
      onRemove={mineActions.onRemoveSong}
    />
  ) : (
    <LaterList
      language={language}
      copy={kcopy}
      lcopy={lcopy}
      items={laterEntries(libraryState, podcastState, clockNow.getTime())}
      autoNext={libraryState.laterAutoNext}
      stationName={stationNameOf}
      now={clockNow.getTime()}
      editing={editing}
      onPlay={mineActions.onPlayLater}
      onOpen={mineActions.onOpenLater}
      onRemove={mineActions.onRemoveLater}
      onAutoNext={mineActions.onAutoNext}
    />
  ));

  const discoverProps: DiscoverProps = {
    language,
    copy: dcopy,
    lcopy,
    scopy: kcopy,
    topics,
    trend,
    popular,
    topicArea: areaLabel(bootstrap, topics.day?.areaId ?? popularAreaId, language),
    popularArea: areaLabel(bootstrap, popularAreaId, language),
    nationwide: areaLabel(bootstrap, ALL_AREAS_ID, language),
    stationName: stationNameOf,
    now: clockNow.getTime(),
    chain: chainNow,
    chartTab,
    onChartTab: setChartTab,
    canPlayTopic: (topic) => talksOf(topic).length > 0,
    onOpenTopic: (topic) => {
      if (topics.day != null) openTopic(topic, topics.day.dayKey, topics.day.areaId, wideLayout && sheets.length > 0);
    },
    onPlayTopic: (topic) => {
      if (topics.day != null) playTopic(topic, topics.day.dayKey, null, true);
    },
    onSeeAll: (page) => {
      haptic();
      if (wideLayout) {
        openSheet({ kind: "discover", page });
      } else {
        openQuietly();
        setDiscoverPage(page);
        window.scrollTo({ top: 0 });
      }
    },
    genreAreaId: popularAreaId,
    genre: genrePick,
    onGenre: setGenrePick,
    chart: {
      onReplay: (program: PopularProgram, atMillis) => {
        setSheets([]);
        replayProgram(hitToProgram(program), atMillis);
      },
      onOpenDetail: (target) => openSheet({ kind: "program", target: { ...target, performer: target.performer ?? "" } }, sheets.length > 0),
    },
  };
  const playerChain: PlayerChain | null = chain == null ? null : {
    copy: dcopy,
    chain,
    stationName: stationNameOf,
    onJump: jumpChain,
    onSkip: skipChain,
    onStay: () => setChain(null),
    onOpenTopic: () => openTopic(chain.topic, chain.dayKey, topics.day?.areaId ?? popularAreaId),
  };

  const recentSearches = libraryState.recentSearches.length === 0 ? null : (
    <RecentSearches
      lcopy={lcopy}
      items={libraryState.recentSearches}
      onSearch={(query) => {
        searchActions.onSubmit(query);
        dismissKeyboard();
      }}
      onRemove={searchActions.onRemoveRecent}
      onClear={searchActions.onClearRecent}
    />
  );
  const podcastHome = (channelId: string, hint: ChannelHint | null) => (
    <PodcastHome
      language={language}
      channelId={channelId}
      hint={hint}
      now={clockNow.getTime()}
      onPlay={(episode, list, at) => playPodcast(episode, list, at)}
      onShare={() => copyPodcastLink(channelLink(channelId))}
    />
  );

  const topSheet = sheets.length === 0 ? null : sheets[sheets.length - 1];
  const sheetLabel = (sheet: Sheet): string => {
    switch (sheet.kind) {
      case "person":
        return sheet.name;
      case "song":
        return sheet.song.title;
      case "share":
        return kcopy.share;
      case "expired":
        return sheet.program.title;
      case "read":
        return sheet.text.title;
      case "topic":
        return sheet.topic.title;
      case "discover":
        return discoverPageTitle(sheet.page, dcopy, lcopy);
      case "podcast":
        return pocopy.podcast;
      case "special":
        return sheet.poster.spine;
      case "songs":
        return kcopy.songsTitle;
      case "later":
        return kcopy.laterTitle;
      default:
        return translateCopy(language).programHome;
    }
  };
  const renderSheet = (sheet: Sheet) => {
    const now = clockNow.getTime();
    switch (sheet.kind) {
      case "program":
        return (
          <ProgramHome
            language={language}
            copy={lcopy}
            savedCopy={kcopy}
            target={sheet.target}
            stationName={stationNameOf(sheet.target.stationId)}
            favorite={favoriteKeys.has(favoriteKey(sheet.target))}
            laterKeys={laterKeys}
            reminderIds={reminderIds}
            reminders={libraryState.reminders}
            now={now}
            actions={detailActions}
          />
        );
      case "read":
        return <Reader language={language} text={sheet.text} />;
      case "topic":
        return (
          <TopicPage
            language={language}
            copy={dcopy}
            topic={sheet.topic}
            dayKey={sheet.dayKey}
            areaName={areaLabel(bootstrap, sheet.areaId, language)}
            stationName={stationNameOf}
            playable={talksOf(sheet.topic)}
            chain={chainNow?.topicId === sheet.topic.id ? chainNow : null}
            nowMillis={now}
            onToggle={() => playTopic(sheet.topic, sheet.dayKey, null, false)}
            onPlayFrom={(talk) => playTopic(sheet.topic, sheet.dayKey, talk, false)}
            onPlayPart={(talk) => {
              setSheets([]);
              replayProgram(talkProgram(talk), talk.parts[0].start);
            }}
          />
        );
      case "discover":
        return <DiscoverFull {...discoverProps} page={sheet.page} />;
      case "podcast":
        return podcastHome(sheet.channelId, sheet.hint);
      case "special":
        return (
          <SpecialPage
            language={language}
            lcopy={lcopy}
            poster={sheet.poster}
            areaId={tableAreaId}
            stationName={stationNameOf}
            now={now}
            actions={{
              onReplay: (program) => {
                setSheets([]);
                replayProgram(hitToProgram(program));
              },
              onOpenProgram: (target) => openSheet({ kind: "program", target }, true),
              onOpenPerson: (person) => openSheet({ kind: "person", name: person.name, imageUrl: person.imageUrl }, true),
              podcasts: podcastActions(true),
            }}
          />
        );
      case "person":
        return (
          <PersonPage
            language={language}
            copy={kcopy}
            lcopy={lcopy}
            name={sheet.name}
            imageUrl={sheet.imageUrl}
            stationName={stationNameOf}
            preferredStations={preferredStations}
            reminderIds={reminderIds}
            now={now}
            podcasts={podcastActions(true)}
            actions={{
              onToggleSaved: (person) => library.togglePerson(person),
              onGuestAlerts: (person, on) => {
                if (on) requestNotificationPermission();
                library.setGuestAlerts(person, on);
              },
              onReplay: (hit) => {
                setSheets([]);
                replayProgram(hitToProgram(hit));
              },
              onPlayLive: detailActions.onPlayLive,
              onRemind: (hit) => openReminder(hit),
              onOpenProgram: (hit) => openSheet({ kind: "program", target: hit }, true),
            }}
          />
        );
      case "song":
        return (
          <SongCard
            language={language}
            copy={kcopy}
            song={sheet.song}
            heard={sheet.heard}
            stationName={stationNameOf}
            now={now}
            onToggle={() => {
              haptic();
              library.toggleSong(songRef(sheet.song), sheet.heard);
            }}
            onCopy={() => {
              haptic();
              void copyText(`${sheet.song.title} ${sheet.song.artist}`.trim()).then((ok) => say(ok ? kcopy.copied : kcopy.copyFailed));
            }}
            onShare={(heard) => {
              haptic();
              void shareSong(sheet.song, heard);
            }}
            onPlay={mineActions.onPlayHeard}
            onOpenArtist={() => openSheet({ kind: "person", name: sheet.song.artist }, true)}
          />
        );
      case "share":
        return <ShareSheet language={language} copy={kcopy} moment={sheet.moment} stationName={stationNameOf(sheet.moment.program.stationId)} now={now} />;
      case "expired":
        return (
          <ExpiredLink
            language={language}
            copy={kcopy}
            lcopy={lcopy}
            program={sheet.program}
            at={sheet.at}
            stationName={stationNameOf(sheet.program.stationId)}
            reminderIds={reminderIds}
            now={now}
            onOpenSong={(song, at) => openSheet({ kind: "song", song: songRef(song), heard: heardIn(sheet.program, at) }, true)}
            onReplay={detailActions.onReplay}
            onRemind={(program) => openReminder({ ...program, performer: program.performer ?? "" })}
          />
        );
      default:
        return (
          <>
            <div className="saved-list-title">
              <h2 className="detail-title">{sheetLabel(sheet)}</h2>
              <button type="button" className={`text-button mine-edit ${mineEditing ? "done" : ""}`} onClick={mineActions.onToggleEdit}>
                {mineEditing ? lcopy.doneAction : lcopy.editAction}
              </button>
            </div>
            {savedListOf(sheet.kind, mineEditing)}
          </>
        );
    }
  };
  const upNextCard = upNext == null ? null : (
    <UpNext
      key={entryKey(upNext.entry)}
      language={language}
      copy={kcopy}
      lcopy={lcopy}
      entry={upNext.entry}
      remaining={laterEntries(libraryState, podcastState, clockNow.getTime()).length}
      stationName={stationNameOf}
      now={clockNow.getTime()}
      onPlay={() => playLaterEntry(upNext.entry, overlay === "now-playing")}
      onStay={() => setUpNext(null)}
      onPutBack={upNext.putBack}
    />
  );

  // 播放页打开时主页退到后面（只在手机的触摸布局里有样式）：opening 先按关着摆好，下一帧变成 open 开始过渡。
  const sheetState = overlay === "now-playing" ? (overlayStage === "open" ? "open" : "closed") : undefined;
  // 首页卡片按顺序编号，换地区时前 8 张依次淡入（只在触摸设备上有动画）。
  let enterIndex = 0;

  return (
    <MomentsContext.Provider value={momentsFor(false)}>
    <PodcastKeepContext.Provider value={podcastKeep}>
    <div
      ref={appShellRef}
      className={`app-shell ${settings?.drivingModeEnabled ? "driving" : ""} ${wideLayout ? "" : "has-tabs"}`}
      data-tab={tab}
      data-picked={tab === "table" && pickedProgram != null ? "" : undefined}
      data-sheet={sheetState}
      data-detail={wideLayout && detailOpen ? "open" : undefined}
    >
      <audio ref={audioRef} preload="metadata" />
      <audio ref={spareAudioRef} preload="metadata" />

      <div className="home-layer">

      {/*
        顶栏只有一行（canvas「顶栏 · 每个页面只有一行」）：标志、细竖线、地区；桌面接着是分区（电台 · 我的），右边是节目搜索框和设置。
        手机上只有「电台」有这一行；「我的」是大标题 + 设置，「搜索」页顶上直接是搜索框。
      */}
      {wideLayout || tab === "radio" ? (
        // 手机上顶栏属于「电台」这一页：和内容一起淡入（桌面的顶栏一直在，不动）。
        <header key={wideLayout ? "header-wide" : "header-radio"} className={`home-header ${wideLayout ? "" : "tab-view"}`}>
          <div className="home-bar">
            <img className="brand-logo" src="/logo3.png" alt="Radikall" />
            <span className="home-bar-sep" aria-hidden="true" />
            <AreaPicker
              bootstrap={bootstrap}
              currentLabel={areaLabel(bootstrap, selectedAreaId, language)}
              language={language}
              value={selectedAreaId}
              onSelect={changeArea}
              includeAllAreas
            />
            {wideLayout ? <HeaderNav tab={tab} copy={lcopy} onSelect={selectTab} /> : null}
            <div className="home-bar-spacer" />
            {wideLayout && !drivingMode ? (
              <form
                className="header-search"
                role="search"
                {...headerSearch.props}
                onSubmit={(event) => {
                  event.preventDefault();
                  searchActions.onSubmit(programQuery);
                }}
              >
                <ProgramSearchField copy={lcopy} value={programQuery} onChange={searchActions.onQueryChange} />
                {headerSearch.inside && programQuery.trim() === "" && recentSearches != null ? <div className="recent-float appear">{recentSearches}</div> : null}
              </form>
            ) : null}
            <button
              type="button"
              className="icon-button"
              onClick={showSettings}
              aria-label={t(language, "openSettings")}
            >
              <SettingsIcon />
            </button>
          </div>
        </header>
      ) : tab === "mine" ? (
        <header key="header-mine" className="home-header tab-view">
          <div className="home-bar mine-bar">
            {minePage != null ? (
              <button type="button" className="mine-back" aria-label={kcopy.back} onClick={() => selectTab("mine")}>
                <BackArrowIcon />
              </button>
            ) : null}
            <h1 className="mine-title">{minePage == null ? lcopy.tabMine : minePage === "songs" ? kcopy.songsTitle : kcopy.laterTitle}</h1>
            <div className="home-bar-spacer" />
            {(minePage === "songs" ? libraryState.songs.length : minePage === "later" ? libraryState.later.length + podcastState.later.length : libraryState.favoriteStations.length + libraryState.favoritePrograms.length + libraryState.songs.length + libraryState.people.length + libraryState.later.length + podcastState.saved.length + podcastState.later.length + halfHeard(podcastState, clockNow.getTime()).length + libraryState.history.filter((entry) => isHalfHeard(entry, clockNow.getTime())).length) > 0 || mineEditing ? (
              <button type="button" className={`text-button mine-edit ${mineEditing ? "done" : ""}`} onClick={mineActions.onToggleEdit}>
                {mineEditing ? lcopy.doneAction : lcopy.editAction}
              </button>
            ) : null}
            {minePage == null ? (
              <button
                type="button"
                className={`icon-button mine-gear ${mineEditing ? "hidden" : ""}`}
                onClick={showSettings}
                aria-label={t(language, "openSettings")}
                tabIndex={mineEditing ? -1 : undefined}
              >
                <SettingsIcon />
              </button>
            ) : null}
          </div>
        </header>
      ) : discoverPage != null ? (
        <header key="header-discover" className="home-header tab-view">
          <div className="home-bar mine-bar">
            <button type="button" className="mine-back" aria-label={kcopy.back} onClick={() => selectTab("search")}>
              <BackArrowIcon />
            </button>
            <h1 className="mine-title">{discoverPageTitle(discoverPage, dcopy, lcopy)}</h1>
          </div>
        </header>
      ) : null}

      {tab === "radio" && showInstallGuide && installGuide != null ? (
        <section className="install-guide-card" aria-label={installGuide.title}>
          <div className="install-guide-copy">
            <span className="install-guide-kicker">PWA</span>
            <h2>{installGuide.title}</h2>
            <p>{installGuide.body}</p>
            <ol className="install-guide-steps">
              {installGuide.steps.map((step) => (
                <li key={step}>{step}</li>
              ))}
            </ol>
          </div>
          <div className="install-guide-actions">
            {installGuide.actionLabel && installPromptEvent != null ? (
              <button type="button" className="install-guide-primary" onClick={() => void promptInstall()}>
                {installGuide.actionLabel}
              </button>
            ) : null}
            <button type="button" className="install-guide-secondary" onClick={dismissInstallGuide}>
              {installGuide.dismissLabel}
            </button>
          </div>
        </section>
      ) : null}

      {playback.error ? (
        <div className="status-banner" role="alert">
          <span>{playback.error}</span>
          <button type="button" onClick={() => setPlayback((previous) => ({ ...previous, error: null }))}>
            {t(language, "removeError")}
          </button>
        </div>
      ) : null}

      {tab === "radio" ? (
      <div key="radio" className="tab-view">
      {drivingMode || bootstrap == null ? null : (
        <PosterShelf key={wideLayout ? "wide" : "phone"} language={language} posters={posters} wide={wideLayout} onOpen={openPoster} />
      )}
      <main
        key={selectedAreaId}
        className="station-stage"
        onPointerDown={handleHomePointerDown}
        onPointerMove={handleHomePointerMove}
        onPointerUp={handleHomePointerEnd}
        onPointerCancel={handleHomePointerEnd}
      >
        {bootstrap != null && stationSections.length === 0 ? (
          <p className="helper-text">{t(language, "noStations")}</p>
        ) : null}

        {stationSections.map((section, sectionIndex) => (
          <StationSection
            key={section.key}
            eager={sectionIndex === 0}
            title={sectionTitle(bootstrap, section, language)}
            stations={section.stations}
            store={nowOnAirStore}
            preferredAreaIds={preferredAreaIds}
            refreshKey={clockNow.getTime()}
          >
            {section.stations.map((station) => {
              const slot = findSlotAt(nowOnAir.programs.get(station.id), nowTimestamp);
              return (
                <StationCard
                  key={station.id}
                  station={station}
                  active={playback.currentStation?.id === station.id}
                  playing={playback.currentStation?.id === station.id && playback.isPlaying}
                  program={slot}
                  programState={slot != null ? "ready" : nowOnAir.settled.has(station.id) ? "unavailable" : "loading"}
                  progress={slot == null ? 0 : programProgress(slot, clockNow)}
                  endLabel={slot == null ? null : formatUntil(language, slot.endAt)}
                  areaLabel={
                    section.kind === "other-areas" && stationCatalog != null
                      ? coverageLabel(bootstrap, stationCatalog.coverage(station), language)
                      : null
                  }
                  emphasized={drivingMode}
                  layout={wideLayout ? "wide" : "compact"}
                  enterIndex={enterIndex++}
                  onSelect={() => {
                    haptic();
                    void startPlayback(station);
                  }}
                />
              );
            })}
          </StationSection>
        ))}
      </main>
      </div>
      ) : tab === "table" ? (
        <div key="table" className="tab-view tt-page">
          {bootstrap == null ? null : (
            <Timetable
              key={wideLayout ? "wide" : "phone"}
              language={language}
              wide={wideLayout}
              now={clockNow.getTime()}
              areaPicker={(
                <AreaPicker
                  bootstrap={bootstrap}
                  currentLabel={areaLabel(bootstrap, tableAreaId, language)}
                  language={language}
                  value={tableAreaId}
                  onSelect={(areaId) => {
                    setPickedProgram(null);
                    changeArea(areaId);
                  }}
                />
              )}
              areaName={selectedAreaId === ALL_AREAS_ID ? areaLabel(bootstrap, tableAreaId, language) : null}
              stations={tableStations}
              areaIds={tableAreaIds}
              favorites={favoriteTableStations}
              favoriteAreaIds={favoriteTableAreaIds}
              onlyFavorites={tableFavorites}
              onOnlyFavorites={setTableFavorites}
              playing={podcast != null || playback.currentStation == null || !(playback.isPlaying || playback.isLoading) ? null : {
                stationId: playback.currentStation.id,
                startAt: playback.replay?.program.startAt ?? null,
                progress: playback.replay == null ? 0 : barProgress ?? 0,
              }}
              reminders={libraryState.reminders}
              picked={pickedProgram}
              onPick={setPickedProgram}
              onStation={(station) => {
                setPickedProgram(null);
                playStationNow(station);
              }}
              actions={{
                onLive: (station) => {
                  if (!wideLayout) setPickedProgram(null);
                  if (playback.currentStation?.id === station.id && playback.replay == null && playback.isPlaying) showNowPlaying();
                  else playStationNow(station);
                },
                onReplay: (program) => {
                  if (!wideLayout) setPickedProgram(null);
                  replayProgram(program, undefined, false);
                },
                onLater: (program) => toggleLater(laterOf(program)),
                isLater: (program) => laterKeys.has(laterKey(laterOf(program))),
                onRemind: (program) => openReminder({ ...program, performer: program.performer ?? "" }),
                onDetail: (program) => openProgramDetail({ ...program, performer: program.performer ?? "" }),
              }}
            />
          )}
        </div>
      ) : tab === "search" && discoverPage != null && !wideLayout ? (
        <div key={`search-${discoverPage}`} className="tab-view section-stage"><DiscoverFull {...discoverProps} page={discoverPage} /></div>
      ) : tab === "search" ? (
        <div key="search" className="tab-view section-stage">
          <SearchView
            language={language}
            copy={lcopy}
            query={programQuery}
            search={programSearch}
            filter={searchFilter}
            scopeLabel={areaLabel(bootstrap, ALL_AREAS_ID, language)}
            stationMatches={stationMatches}
            stationsById={stationsById}
            reminderIds={reminderIds}
            favoriteKeys={favoriteKeys}
            favoriteStationIds={favoriteStationIds}
            wide={wideLayout}
            showField={!wideLayout}
            actions={searchActions}
            now={clockNow.getTime()}
            podcasts={podcastActions(false)}
            recents={recentSearches}
            aside={<DiscoverAside {...discoverProps} />}
            discover={
              <Discover
                {...discoverProps}
                wide={wideLayout}
                side={discoverSide}
                onSide={setDiscoverSide}
                podcasts={() => (
                  <PodcastFinder
                    language={language}
                    now={clockNow.getTime()}
                    wide={wideLayout}
                    actions={podcastActions(false)}
                    renderChannel={(channel) => podcastHome(channel.id, channel)}
                  />
                )}
                hint={tour.searchHintVisible ? (
                  <SearchHint
                    copy={tcopy}
                    onTry={(query) => {
                      searchActions.onQueryChange(query);
                      searchActions.onSubmit(query);
                    }}
                    onClose={tour.dismissSearchHint}
                  />
                ) : null}
              />
            }
          />
        </div>
      ) : minePage != null && !wideLayout ? (
        <div key={`mine-${minePage}`} className="tab-view section-stage">{savedListOf(minePage, mineEditing)}</div>
      ) : (
        <div key="mine" className="tab-view section-stage">
          <MineView
            language={language}
            copy={lcopy}
            savedCopy={kcopy}
            library={libraryState}
            stationsById={stationsById}
            playingStationId={playback.isPlaying ? playback.currentStation?.id ?? null : null}
            wide={wideLayout}
            now={clockNow.getTime()}
            editing={mineEditing}
            nowSlot={nowSlotOf}
            actions={mineActions}
          />
        </div>
      )}
      </div>

      {/* 底部播放条：悬浮的圆角小卡（canvas「主页 · 横卡」），直播瑠璃、回听韓紅花；底边是进度。 */}
      <footer className="player-dock">
        {podcast != null && podcastName != null ? (
          <PodcastBar language={language} title={podcastName.text} japanese={podcastName.japanese} onOpen={showNowPlaying} />
        ) : (
        <div className={`player-bar ${playback.replay != null ? "replay" : ""}`} data-press="bar">
          <button
            type="button"
            className="player-bar-main"
            disabled={detailStation == null}
            onClick={showNowPlaying}
          >
            {/* 换台时整块换成新的内容，从下面滑进来（手机上）。 */}
            <span className="player-bar-swap" key={playback.currentStation?.id ?? "idle"}>
            {playback.currentStation != null && barProgram?.imageUrl ? (
              <img className="player-bar-art" src={barProgram.imageUrl} alt="" referrerPolicy="no-referrer" />
            ) : null}
            <span className="player-bar-copy">
              <span className="player-bar-title">
                {playback.currentStation != null ? <i aria-hidden="true" /> : null}
                {chain != null && chainTitle != null ? `${chainTitle} · ${chain.index + 1} / ${chain.items.length}` : playback.currentStation != null
                  ? `${playback.currentStation.name} · ${playback.replay != null ? playerCopy(language).replay : playerCopy(language).live}`
                  : t(language, "playerIdleTitle")}
              </span>
              <span className="player-bar-subtitle">
                {playback.replay != null ? playback.replay.program.title : playerProgramTitle}
              </span>
            </span>
            </span>
          </button>
          {playback.currentStation != null && playback.replay == null && playingSlot != null ? (
            <span className="player-bar-time tnum">{formatUntil(language, playingSlot.endAt)}</span>
          ) : null}
          {chain != null && chain.index < chain.items.length - 1 ? (
            <button type="button" className="player-bar-next" data-press="round" aria-label={dcopy.nextProgram} onClick={() => { haptic(); jumpChain(chain.index + 1); }}>
              <StepIcon direction="next" />
            </button>
          ) : null}
          <button
            type="button"
            className="player-bar-action"
            data-press="round"
            aria-label={playback.isLoading
              ? t(language, "loading")
              : playback.isPlaying
                ? playback.replay != null ? playerCopy(language).pause : t(language, "stop")
                : t(language, "play")}
            disabled={playback.currentStation == null || playback.isLoading}
            onClick={togglePlaybackFromBar}
          >
            {playback.isLoading ? (
              <span className="player-bar-spinner" aria-hidden="true" />
            ) : (
              // 播放和停止图标交叉缩放淡入（手机上）。
              <span className="glyph-swap" key={playback.isPlaying ? (playback.replay != null ? "pause" : "stop") : "play"}>
                {playback.isPlaying ? (playback.replay != null ? <PauseGlyph /> : <StopGlyph />) : <PlayGlyph />}
              </span>
            )}
          </button>
          {barProgress != null ? (
            <span className="player-bar-progress" aria-hidden="true">
              <i style={{ width: `${(Math.min(Math.max(barProgress, 0), 1) * 100).toFixed(1)}%` }} />
            </span>
          ) : null}
        </div>
        )}
      </footer>
      {podcast != null && podcastName != null ? <PodcastSession title={podcastName.text} onStop={() => podcastPlayer.close()} /> : null}

      {!wideLayout ? <TabBar tab={tab} copy={lcopy} onSelect={selectTab} /> : null}

      {reminderToast != null ? (
        <div className="reminder-toast" role="status" key={reminderToast.id}>
          <span className="reminder-toast-x">
            <strong className="clip1">{reminderToast.title}</strong>
            <span className="clip1">{reminderToast.body}</span>
          </span>
          <button
            type="button"
            className="reminder-toast-play"
            onClick={() => {
              const station = stationsById.get(reminderToast.stationId);
              setReminderToast(null);
              if (station != null) {
                playStationNow(station);
              }
            }}
          >
            {lcopy.playAction}
          </button>
          <button type="button" className="reminder-toast-close" aria-label={t(language, "close")} onClick={() => setReminderToast(null)}>
            ×
          </button>
        </div>
      ) : null}

      {overlay === "settings" ? (
        <div className="overlay-shell" data-overlay-view="settings" data-overlay-stage={overlayStage}>
          <div className="overlay-backdrop" onClick={() => hideOverlay()} />
          <section ref={settingsPanelRef} className="overlay-panel settings-panel">
            {/* 版式见 canvas「设置 · 桌面（左侧目录）」：桌面左边固定目录，右边每节一块面板，一行一项；手机只有顶栏和各节。 */}
            {!wideSettings ? (
              <header className="settings-topbar">
                <button type="button" className="settings-back" aria-label={t(language, "close")} onClick={() => hideOverlay()}>
                  <BackArrowIcon />
                </button>
                <h2 className="settings-title">{t(language, "settingsTitle")}</h2>
              </header>
            ) : null}
            <div className="settings-layout">
              {wideSettings ? (
                <SettingsNav
                  title={t(language, "settingsTitle")}
                  backLabel={t(language, "close")}
                  onBack={() => hideOverlay()}
                  sections={settingsSections}
                  scroller={settingsPanelRef}
                />
              ) : null}
              <div className="settings-shell">
                {cacheClearMessage ? <div className="settings-banner">{cacheClearMessage}</div> : null}

                <SettingsSectionCard id="settings-language" title={extra.languageSectionTitle} description={extra.languageSectionDescription}>
                  <SettingsRow title={extra.interfaceLanguage} stack>
                    <Segmented
                      label={extra.interfaceLanguage}
                      options={Object.entries(languageLabels).map(([value, label]) => ({
                        label,
                        selected: settings?.language === value,
                        onSelect: () => updateSettings((previous) => ({ ...previous, language: value as LanguageCode })),
                      }))}
                    />
                  </SettingsRow>
                </SettingsSectionCard>

                <SettingsSectionCard id="settings-region" title={extra.regionSectionTitle} description={extra.regionSectionDescription}>
                  <SettingsRow title={t(language, "startupArea")} stack>
                    <Segmented
                      label={t(language, "startupArea")}
                      options={[
                        {
                          label: t(language, "rememberLastArea"),
                          selected: settings?.startupAreaMode === "remember-last",
                          onSelect: () => updateSettings((previous) => ({ ...previous, startupAreaMode: "remember-last" })),
                        },
                        {
                          label: t(language, "fixedArea"),
                          selected: settings?.startupAreaMode === "fixed",
                          onSelect: () => updateSettings((previous) => ({ ...previous, startupAreaMode: "fixed" })),
                        },
                      ]}
                    />
                  </SettingsRow>
                  {settings?.startupAreaMode === "fixed" ? (
                    <SettingsRow title={t(language, "fixedArea")}>
                      <AreaPicker
                        bootstrap={bootstrap}
                        className="settings-area-picker"
                        currentLabel={fixedArea ? localizeText(fixedArea.names, language) : settings.fixedAreaId}
                        language={language}
                        value={settings.fixedAreaId}
                        onSelect={(nextAreaId) =>
                          updateSettings((previous) => ({
                            ...previous,
                            fixedAreaId: nextAreaId,
                          }))}
                      />
                    </SettingsRow>
                  ) : null}
                </SettingsSectionCard>

                <SettingsSectionCard id="settings-appearance" title={extra.appearanceSectionTitle} description={extra.appearanceSectionDescription}>
                  <SettingsRow title={t(language, "theme")} stack>
                    <ThemePicker
                      label={t(language, "theme")}
                      options={(["system", "light", "dark"] as ThemeMode[]).map((mode) => ({
                        mode,
                        label: t(language, mode),
                        selected: settings?.themeMode === mode,
                        onSelect: () => updateSettings((previous) => ({ ...previous, themeMode: mode })),
                      }))}
                    />
                  </SettingsRow>
                  <SettingsRow title={t(language, "drivingMode")}>
                    <SettingsSwitch
                      label={t(language, "drivingMode")}
                      checked={settings?.drivingModeEnabled ?? false}
                      onChange={(checked) =>
                        updateSettings((previous) => ({
                          ...previous,
                          drivingModeEnabled: checked,
                        }))}
                    />
                  </SettingsRow>
                </SettingsSectionCard>

                <SettingsSectionCard id="settings-subtitles" title={scopy.sectionTitle} description={scopy.sectionDescription}>
                  <SettingsRow title={scopy.switchTitle} subtitle={subtitlesReady ? scopy.switchSubtitle : scopy.needKey}>
                    <SettingsSwitch
                      label={scopy.switchTitle}
                      checked={subtitleSettings.enabled}
                      onChange={(checked) => {
                        updateSubtitleSettings({ enabled: checked });
                      }}
                    />
                  </SettingsRow>
                  <SettingsRow title={scopy.displayTitle} stack>
                    <Segmented
                      label={scopy.displayTitle}
                      options={DISPLAYS.map((display) => ({
                        label: scopy.displays[display],
                        selected: subtitleSettings.display === display,
                        onSelect: () => updateSubtitleSettings({ display }),
                      }))}
                    />
                  </SettingsRow>
                  <AutoTranslateRow language={language} />
                  <SubtitleKeyRow language={language} />
                  <SubtitleMore language={language} yamnetCached={yamnetCached} />
                </SettingsSectionCard>

                <SettingsSectionCard id="settings-general" title={extra.generalSectionTitle} description={extra.generalSectionDescription}>
                  <SettingsRow title={extra.clearCacheTitle}>
                    <button type="button" className="settings-button" onClick={() => void clearLocalCaches()}>
                      {extra.clearAction}
                    </button>
                  </SettingsRow>
                </SettingsSectionCard>

                {/* 关于：最上面是个人标志和版本号，下面每一块一行，链接跟在说明后面（和 App 的关于同样的文字）。 */}
                <SettingsSectionCard id="settings-about" title={extra.aboutTitle} description="">
                  <div className="settings-about-head">
                    <PersonalLogo />
                    <span className="settings-about-version">{extra.aboutBody}</span>
                    <button
                      type="button"
                      className="settings-tour-again"
                      onClick={() => {
                        tour.restart();
                        setSettingsFromPlayer(false);
                        closeOverlay();
                      }}
                    >
                      {tcopy.showTourAgain}
                    </button>
                  </div>
                  <SettingsAboutBlock title={extra.aboutOpenSourceLabel} body={extra.aboutOpenSourceBody} accent="red">
                    <SettingsAboutLink href={extra.aboutRepoUrl}>{extra.aboutRepoLabel}</SettingsAboutLink>
                    <SettingsAboutLink href={extra.aboutCheckUpdateUrl}>{extra.aboutCheckUpdate}</SettingsAboutLink>
                  </SettingsAboutBlock>
                  <SettingsAboutBlock title={extra.aboutSiteLabel} body={extra.aboutSiteBody}>
                    <SettingsAboutLink href={extra.aboutSiteUrl}>baudstudio.com</SettingsAboutLink>
                  </SettingsAboutBlock>
                  <SettingsAboutBlock title={extra.aboutCreditsLabel} body={extra.aboutCreditsBody}>
                    <SettingsAboutLink href={extra.aboutCreditsUrl}>jackyzy823/rajiko</SettingsAboutLink>
                  </SettingsAboutBlock>
                  <SettingsAboutBlock title={extra.aboutDisclaimerLabel} body={extra.aboutDisclaimerBody} accent="blue">
                    <p className="settings-about-note">{extra.aboutFontNotice}</p>
                  </SettingsAboutBlock>
                  <SettingsAboutBlock title={subtitleDisclaimer(language).title} body={subtitleDisclaimer(language).body} accent="blue">
                    <p className="settings-about-note">{subtitleDisclaimer(language).note}</p>
                  </SettingsAboutBlock>
                </SettingsSectionCard>
              </div>
            </div>
          </section>
        </div>
      ) : null}

      {overlay === "now-playing" ? (
        <div
          className="overlay-shell"
          data-overlay-view="now-playing"
          data-overlay-stage={overlayStage}
          data-schedule={scheduleLayer.isMounted ? scheduleLayer.stage : undefined}
        >
          <div className="overlay-backdrop" onClick={() => hideOverlay()} />
          <section
            ref={nowPlayingPanelRef}
            className="overlay-panel now-playing-panel"
            data-tour-dip={sheetDip ? "" : undefined}
          >
            {podcast != null ? (
              <PodcastPage
                language={language}
                episode={podcast}
                subtitles={podcastSubtitles}
                subtitlesOn={subtitleSettings.enabled}
                subtitlePageOpen={subtitlePageOpen}
                setSubtitlePageOpen={setSubtitlePage}
                onOpenSettings={openSubtitleSettings}
                onCloseSubtitles={() => updateSubtitleSettings({ enabled: false })}
                onOpenChannel={() => openPodcast(podcast.channelId, { title: podcast.channelTitle, stationName: podcast.stationName, imageUrl: podcast.imageUrl })}
                onShare={(seconds) => copyPodcastLink(episodeLink(podcast.id, seconds))}
                upNext={upNextCard}
                onClose={() => hideOverlay()}
              />
            ) : (
            <NowPlayingPage
              language={language}
              bootstrap={bootstrap}
              catalog={stationCatalog}
              station={detailStation}
              fallbackProgram={activeProgram ?? slotProgram(detailStation?.id ?? null)}
              nowPlaying={stationNowPlaying}
              schedulePrograms={stationPrograms}
              detailsLoading={detailsLoading}
              detailsError={detailsError}
              currentAreaId={detailAreaId}
              replay={detailIsCurrent ? playback.replay : null}
              isPlaying={detailIsCurrent && playback.isPlaying}
              isLoading={detailIsCurrent && playback.isLoading}
              onClose={() => hideOverlay()}
              onTogglePlay={() => {
                if (detailStation != null) {
                  haptic();
                  togglePlayback(detailStation);
                }
              }}
              onBrowseArea={browseAreaFromDetails}
              onOpenSchedule={() => setScheduleOpen(true)}
              onReplay={replayUi && detailStation != null
                ? (program, positionMillis, autoPlay) => {
                    void startReplay(detailStation, program, positionMillis, autoPlay);
                  }
                : null}
              onReturnToLive={() => {
                tour.done("replay");
                if (detailStation != null) {
                  returnToLive(detailStation, true);
                }
              }}
              favorites={playerFavorites}
              chain={detailIsCurrent ? playerChain : null}
              subtitles={detailIsCurrent && subtitleSettings.enabled && (playback.replay != null || liveSubtitlesOn)
                ? {
                    source: {
                      language,
                      state: subtitleState,
                      getPosition: playback.replay != null ? getPlaybackPosition : getLivePosition,
                      isPlaying: playback.isPlaying,
                      isLoading: playback.isLoading,
                      live: playback.replay == null,
                      // 直播时只关这一次的直播字幕，回听时关掉设置里的开关。
                      onClose: () => (playback.replay != null ? updateSubtitleSettings({ enabled: false }) : switchLiveSubtitles(false)),
                      onOpenSettings: openSubtitleSettings,
                    },
                    pageOpen: subtitlePageOpen,
                    setPageOpen: setSubtitlePage,
                  }
                : null}
              subtitlePrompt={detailIsCurrent && liveSubtitlesAllowed && !liveSubtitlesOn ? (
                <LiveSubtitlePrompt language={language} onOpen={() => switchLiveSubtitles(true)} />
              ) : null}
              tourDemo={tour.active?.id === "scrub"}
              shared={sharedWaiting}
              upNext={upNextCard}
              onTourDone={tour.done}
            />
            )}
          </section>

          {scheduleLayer.isMounted ? (
            <div className="overlay-panel schedule-panel" data-stage={scheduleLayer.stage}>
              <SchedulePage
                language={language}
                station={detailStation}
                areaLabel={detailAreaId != null ? areaLabel(bootstrap, detailAreaId, language) : null}
                programs={stationPrograms}
                loading={detailsLoading}
                onBack={() => setScheduleOpen(false)}
                onOpenLive={() => {
                  setScheduleOpen(false);
                  // 点了正在播的那一档：回到直播播放页，回听中的话切回直播（和原生端一样）。
                  if (detailStation != null && detailIsCurrent && playback.replay != null) {
                    returnToLive(detailStation, true);
                  }
                }}
                onReplay={replayUi && detailStation != null
                  ? (program) => enterReplayFromSchedule(detailStation, program)
                  : null}
              />
            </div>
          ) : null}
        </div>
      ) : null}

      {upNextCard != null && overlay !== "now-playing" ? <div className="up-next-float">{upNextCard}</div> : null}

      {tour.welcomeVisible && SHARED_LINK == null && PODCAST_LINK == null ? (
        <WelcomeTour copy={tcopy} wide={wideLayout} onClose={tour.closeWelcome} />
      ) : (
        <TourTipLayer tip={tour.active} copy={tcopy} touch={isTouchDevice()} onDismiss={tour.dismiss} />
      )}

      <SheetLayer
        depth={sheets.length}
        contentKey={topSheet == null ? "" : sheetKey(topSheet)}
        wide={wideLayout}
        label={topSheet == null ? "" : sheetLabel(topSheet)}
        closeLabel={lcopy.closeAction}
        backLabel={kcopy.back}
        onDismiss={dismissSheets}
        onBack={backSheet}
      >
        <MomentsContext.Provider value={momentsFor(true)}>{topSheet == null ? null : renderSheet(topSheet)}</MomentsContext.Provider>
      </SheetLayer>

      <RowMenu target={rowMenu} onDismiss={dismissRowMenu} />

      <StationMenu
        copy={lcopy}
        target={stationMenu}
        slot={stationMenu != null ? nowSlotOf(stationMenu.station.id) : null}
        favorite={stationMenu != null && favoriteStationIds.has(stationMenu.station.id)}
        onDismiss={() => setStationMenu(null)}
        onPlay={playStationNow}
        onOpenProgram={(station, slot) =>
          openProgramDetail({ stationId: station.id, title: slot.title, performer: slot.performer ?? "", startAt: slot.startAt, endAt: slot.endAt, imageUrl: slot.imageUrl })}
        onToggleFavorite={(station) => {
          if (favoriteStationIds.has(station.id)) {
            const index = library.removeFavoriteStation(station.id);
            if (index >= 0) offerUndo(lcopy.removedFavorite(station.name), () => library.restoreFavoriteStation(station.id, index));
          } else {
            library.toggleFavoriteStation(station.id);
          }
        }}
      />

      {undo != null ? (
        <div className="undo-toast" role="status" key={undo.id}>
          <span className="undo-toast-t clip1">{undo.label}</span>
          {undo.go != null ? <button type="button" className="undo-toast-u" onClick={undo.go.run}>{undo.go.label}</button> : null}
          {undo.restore != null ? (
            <button
              type="button"
              className="undo-toast-u"
              onClick={() => {
                haptic();
                undo.restore?.();
                setUndo(null);
              }}
            >
              {undo.action ?? lcopy.undoAction}
            </button>
          ) : null}
        </div>
      ) : null}

      <ReminderSheet
        language={language}
        copy={lcopy}
        draft={reminderDraft}
        onDismiss={() => setReminderDraft(null)}
        onSave={saveReminder}
        onRemove={(reminder) => {
          haptic();
          setReminderDraft(null);
          library.removeReminder(reminderId(reminder));
        }}
      />
    </div>
    </PodcastKeepContext.Provider>
    </MomentsContext.Provider>
  );
}

function useAnimatedOverlay(durationMs: number) {
  const [overlay, setOverlay] = useState<OverlayView>(null);
  const [overlayStage, setOverlayStage] = useState<OverlayStage>("open");
  const closeTimerRef = useRef<number | null>(null);

  useEffect(() => {
    return () => {
      if (closeTimerRef.current != null) {
        window.clearTimeout(closeTimerRef.current);
      }
    };
  }, []);

  function openOverlay(nextOverlay: Exclude<OverlayView, null>): void {
    if (closeTimerRef.current != null) {
      window.clearTimeout(closeTimerRef.current);
      closeTimerRef.current = null;
    }

    setOverlay(nextOverlay);
    setOverlayStage("opening");
  }

  // 新的一层画出来以后（在屏幕外面）才开始滑：页面忙的时候，按固定的帧数去等会还没画就「开始」，变成直接跳出来。
  useLayoutEffect(() => {
    if (overlay == null || overlayStage !== "opening") return;
    slideStarts(SLIDE_MS + 200);
    let frame = window.requestAnimationFrame(() => {
      frame = window.requestAnimationFrame(() => {
        slideStarts(SLIDE_MS);
        // 先直接改属性，让滑动马上开始；React 随后写上同样的值。等它把整页再渲染一遍才开始的话，手机上要多等一百多毫秒。
        document.querySelector(".overlay-shell")?.setAttribute("data-overlay-stage", "open");
        document.querySelector(".app-shell[data-sheet]")?.setAttribute("data-sheet", "open");
        startTransition(() => setOverlayStage("open"));
      });
    });
    return () => window.cancelAnimationFrame(frame);
  }, [overlay, overlayStage]);

  function closeOverlay(): void {
    if (overlay == null) {
      return;
    }

    // 和打开时一样先直接改属性：马上开始收，主页也不会先按「开着」往回缩一下。React 随后写上同样的值。
    document.querySelector(".overlay-shell")?.setAttribute("data-overlay-stage", "closing");
    document.querySelector(".app-shell[data-sheet]")?.setAttribute("data-sheet", "closed");
    setOverlayStage("closing");
    if (closeTimerRef.current != null) {
      window.clearTimeout(closeTimerRef.current);
    }
    closeTimerRef.current = window.setTimeout(() => {
      setOverlay(null);
      setOverlayStage("open");
      closeTimerRef.current = null;
    }, durationMs);
  }

  return {
    overlay,
    overlayStage,
    openOverlay,
    closeOverlay,
  };
}

function useAnimatedPresence(isOpen: boolean, durationMs: number) {
  const [isMounted, setIsMounted] = useState(isOpen);
  const [stage, setStage] = useState<OverlayStage>(isOpen ? "open" : "closing");
  const timerRef = useRef<number | null>(null);

  useEffect(() => {
    if (timerRef.current != null) {
      window.clearTimeout(timerRef.current);
      timerRef.current = null;
    }

    if (isOpen) {
      setIsMounted(true);
      setStage("opening");
      window.requestAnimationFrame(() => {
        window.requestAnimationFrame(() => setStage("open"));
      });
      return;
    }

    setStage("closing");
    timerRef.current = window.setTimeout(() => {
      setIsMounted(false);
      timerRef.current = null;
    }, durationMs);
  }, [durationMs, isOpen]);

  useEffect(() => {
    return () => {
      if (timerRef.current != null) {
        window.clearTimeout(timerRef.current);
      }
    };
  }, []);

  return { isMounted, stage };
}

/** 一节：标题、一句说明，下面一块面板（细边框，行与行之间一条细线）。 */
function SettingsSectionCard({
  id,
  title,
  description,
  children,
}: {
  id: string;
  title: string;
  description: string;
  children: ReactNode;
}) {
  return (
    <section id={id} className="settings-section">
      <h3>{title}</h3>
      {description ? <p>{description}</p> : null}
      <div className="settings-box">{children}</div>
    </section>
  );
}

/** 一行一项：左边标题和说明，右边控件。stack：手机上控件放到说明下面一行。 */
/** 分段按钮：细边框胶囊，各格等宽；选中的那一格是韓紅花细框，换选项时细框滑过去（iOS 分段控件的做法）。 */
function Segmented({
  label,
  options,
}: {
  label: string;
  options: Array<{ label: string; selected: boolean; onSelect: () => void }>;
}) {
  const selectedIndex = options.findIndex((option) => option.selected);
  return (
    <div className="segmented" role="radiogroup" aria-label={label}>
      {selectedIndex >= 0 ? (
        <span
          className="segmented-ind"
          aria-hidden="true"
          style={{
            width: `calc((100% - 6px) / ${options.length})`,
            transform: `translateX(${selectedIndex * 100}%)`,
          }}
        />
      ) : null}
      {options.map((option) => (
        <button
          key={option.label}
          type="button"
          role="radio"
          aria-checked={option.selected}
          onClick={() => {
            if (!option.selected) {
              haptic();
            }
            option.onSelect();
          }}
        >
          {option.label}
        </button>
      ))}
    </div>
  );
}

/** 主题：三张小预览图（里面是直播时的蓝色舞台），选中是韓紅花框。 */
function ThemePicker({
  label,
  options,
}: {
  label: string;
  options: Array<{ mode: ThemeMode; label: string; selected: boolean; onSelect: () => void }>;
}) {
  return (
    <div className="theme-picker" role="radiogroup" aria-label={label}>
      {options.map((option) => (
        <button
          key={option.mode}
          type="button"
          role="radio"
          className="theme-option"
          aria-checked={option.selected}
          onClick={option.onSelect}
        >
          <span className="theme-preview" aria-hidden="true">
            {option.mode !== "dark" ? <ThemeHalf tone="light" split={option.mode === "system"} /> : null}
            {option.mode !== "light" ? <ThemeHalf tone="dark" split={option.mode === "system"} /> : null}
          </span>
          {option.label}
        </button>
      ))}
    </div>
  );
}

function ThemeHalf({ tone, split }: { tone: "light" | "dark"; split: boolean }) {
  return (
    <span className={`theme-half ${tone} ${split ? `split-${tone}` : ""}`}>
      <i />
      <b />
      <b />
      <b />
      <b />
    </span>
  );
}

/** 开发者的个人标志：五个方块（和 App 里的 logo.png 同一个图形），颜色跟着正文走。 */
function PersonalLogo() {
  return (
    <svg className="personal-logo" viewBox="0 0 1080 260" role="img" aria-label="baudstudio">
      <g fill="currentColor">
        <rect x="0" y="0" width="260" height="260" />
        <rect x="302" y="0" width="66" height="260" />
        <rect x="410" y="0" width="65" height="260" />
        <rect x="517" y="0" width="260" height="260" />
        <rect x="820" y="0" width="260" height="260" />
      </g>
    </svg>
  );
}

function StopGlyph() {
  return (
    <svg viewBox="0 0 24 24" aria-hidden="true">
      <rect x="6" y="6" width="12" height="12" rx="2" fill="currentColor" />
    </svg>
  );
}

function PauseGlyph() {
  return (
    <svg viewBox="0 0 24 24" aria-hidden="true">
      <rect x="6.5" y="5.5" width="4" height="13" rx="1.2" fill="currentColor" />
      <rect x="13.5" y="5.5" width="4" height="13" rx="1.2" fill="currentColor" />
    </svg>
  );
}

function PlayGlyph() {
  return (
    <svg viewBox="0 0 24 24" aria-hidden="true">
      <path d="M8 5.5v13l11-6.5z" fill="currentColor" />
    </svg>
  );
}

/** 回听播到这一档的哪里（0–1）：位置是播到的那一刻的时间戳。 */
function replayProgress(program: ProgramEntry, positionMillis: number): number | null {
  const start = parseTokyoCompactTimestamp(program.startAt);
  const end = parseTokyoCompactTimestamp(program.endAt);
  if (start == null || end == null || end <= start) {
    return null;
  }
  return (positionMillis - start) / (end - start);
}

/** 开关：关是细边框空心 + 小圆点，开是瑠璃实心 + 白圆点；圆点滑过去，到位时轻轻回弹。 */
function SettingsSwitch({
  label,
  checked,
  onChange,
}: {
  label: string;
  checked: boolean;
  onChange: (checked: boolean) => void;
}) {
  return (
    <button type="button" role="switch" aria-checked={checked} aria-label={label} className="switch" onClick={() => {
      haptic();
      onChange(!checked);
    }}>
      <span />
    </button>
  );
}

/** 桌面左边的目录：返回 + 「设置」，下面每节一项；滚动时高亮当前那一节，点了滚过去。 */
function SettingsNav({
  title,
  backLabel,
  onBack,
  sections,
  scroller,
}: {
  title: string;
  backLabel: string;
  onBack: () => void;
  sections: Array<{ id: string; title: string }>;
  scroller: RefObject<HTMLElement | null>;
}) {
  const [current, setCurrent] = useState(sections[0]?.id ?? "");
  // 点了目录：一直高亮点的那一节（最后几节太短，滚不到顶上），直到用户自己再滚动。
  const pinned = useRef<string | null>(null);
  useEffect(() => {
    const panel = scroller.current;
    if (panel == null) {
      return;
    }
    const release = () => {
      pinned.current = null;
    };
    const update = () => {
      if (pinned.current != null) {
        setCurrent(pinned.current);
        return;
      }
      const top = panel.getBoundingClientRect().top;
      let active = sections[0]?.id ?? "";
      for (const section of sections) {
        const element = document.getElementById(section.id);
        if (element != null && element.getBoundingClientRect().top - top <= 64) {
          active = section.id;
        }
      }
      setCurrent(active);
    };
    update();
    panel.addEventListener("scroll", update, { passive: true });
    panel.addEventListener("wheel", release, { passive: true });
    panel.addEventListener("touchstart", release, { passive: true });
    panel.addEventListener("keydown", release);
    return () => {
      panel.removeEventListener("scroll", update);
      panel.removeEventListener("wheel", release);
      panel.removeEventListener("touchstart", release);
      panel.removeEventListener("keydown", release);
    };
  }, [scroller, sections]);
  // 选中的那一项左边一个红点，换选项时红点滑过去（每项 38px 高）。
  const currentIndex = Math.max(0, sections.findIndex((section) => section.id === current));
  return (
    <nav className="settings-nav" aria-label={title}>
      <div className="settings-nav-head">
        <button type="button" className="settings-back" aria-label={backLabel} onClick={onBack}>
          <BackArrowIcon />
        </button>
        <h2 className="settings-title">{title}</h2>
      </div>
      <div className="settings-nav-items">
        <span className="settings-nav-dot" aria-hidden="true" style={{ transform: `translateY(${currentIndex * 38}px)` }} />
        {sections.map((section) => (
          <button
            key={section.id}
            type="button"
            className={`settings-nav-item ${current === section.id ? "on" : ""}`}
            aria-current={current === section.id ? "true" : undefined}
            onClick={() => {
              pinned.current = section.id;
              setCurrent(section.id);
              document.getElementById(section.id)?.scrollIntoView({ behavior: "smooth", block: "start" });
            }}
          >
            {section.title}
          </button>
        ))}
      </div>
    </nav>
  );
}

function SettingsAboutBlock({
  title,
  body,
  accent,
  children,
}: {
  title: string;
  body: string;
  accent?: "blue" | "red";
  /** 跟在说明后面的链接。 */
  children?: ReactNode;
}) {
  return (
    <div className={`settings-about-block ${accent != null ? `accent-${accent}` : ""}`}>
      <strong>{title}</strong>
      <p>{body}</p>
      {children != null ? <div className="settings-about-links">{children}</div> : null}
    </div>
  );
}

function SettingsAboutLink({
  href,
  children,
}: {
  href: string;
  children: ReactNode;
}) {
  return (
    <a className="settings-about-link" href={href} target="_blank" rel="noreferrer">
      {children}
      <ExternalIcon />
    </a>
  );
}

function AreaPicker({
  bootstrap,
  className,
  currentLabel,
  language,
  value,
  onSelect,
  includeAllAreas = false,
}: {
  bootstrap: BootstrapResponse | null;
  className?: string;
  currentLabel: string;
  language: LanguageCode;
  value: string;
  onSelect: (areaId: string) => void;
  /** 在菜单顶部提供「全国」（ALL_AREAS_ID）。只用于浏览，设置里选固定地区时不提供。 */
  includeAllAreas?: boolean;
}) {
  const [open, setOpen] = useState(false);
  const pickerRef = useRef<HTMLDivElement | null>(null);
  const { isMounted: renderMenu, stage: menuStage } = useAnimatedPresence(open, 220);
  useBackLayer(open, () => setOpen(false));

  const groupedPrefectures = useMemo(() => {
    if (bootstrap == null) {
      return [];
    }

    return bootstrap.regions
      .map((region) => ({
        id: region.id,
        name: localizeText(region.names, language),
        items: bootstrap.prefectures.filter((prefecture) => prefecture.regionId === region.id),
      }))
      .filter((group) => group.items.length > 0);
  }, [bootstrap, language]);

  useEffect(() => {
    if (!open) {
      return;
    }

    function handlePointerDown(event: MouseEvent): void {
      if (pickerRef.current != null && !pickerRef.current.contains(event.target as Node)) {
        closeMenu();
      }
    }

    function handleKeyDown(event: KeyboardEvent): void {
      if (event.key === "Escape") {
        closeMenu();
      }
    }

    document.addEventListener("mousedown", handlePointerDown);
    document.addEventListener("keydown", handleKeyDown);
    return () => {
      document.removeEventListener("mousedown", handlePointerDown);
      document.removeEventListener("keydown", handleKeyDown);
    };
  }, [open]);

  function closeMenu(): void {
    setOpen(false);
  }

  return (
    <div
      ref={pickerRef}
      className={`area-picker ${open ? "open" : ""} ${className ?? ""}`.trim()}
      data-menu-stage={menuStage}
    >
      <button
        type="button"
        className="area-pill area-pill-button"
        aria-haspopup="listbox"
        aria-expanded={open}
        onClick={() => setOpen((previous) => !previous)}
      >
        <span>{currentLabel}</span>
        <span className="area-pill-chevron" aria-hidden="true">
          <ChevronDownIcon compact />
        </span>
      </button>

      {renderMenu ? (
        <div className="area-menu-panel" role="listbox" aria-label={t(language, "startupArea")}>
          {includeAllAreas ? (
            <section className="area-menu-section">
              <div className="area-menu-items">
                <button
                  type="button"
                  className={`area-menu-item ${value === ALL_AREAS_ID ? "selected" : ""}`}
                  onClick={() => {
                    onSelect(ALL_AREAS_ID);
                    closeMenu();
                  }}
                >
                  {catalogCopy(language).allAreas}
                </button>
              </div>
            </section>
          ) : null}
          {groupedPrefectures.map((group) => (
            <section key={group.id} className="area-menu-section">
              <strong className="area-menu-region">{group.name}</strong>
              <div className="area-menu-items">
                {group.items.map((prefecture) => {
                  const selected = prefecture.id === value;
                  return (
                    <button
                      key={prefecture.id}
                      type="button"
                      className={`area-menu-item ${selected ? "selected" : ""}`}
                      onClick={() => {
                        onSelect(prefecture.id);
                        closeMenu();
                      }}
                    >
                      {localizeText(prefecture.names, language)}
                    </button>
                  );
                })}
              </div>
            </section>
          ))}
        </div>
      ) : null}
    </div>
  );
}

/** 齿轮：墨色细线（和 App 里 PlayerIcons.Settings 同一个形状）。 */
function SettingsIcon() {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d={GEAR_PATH} />
      <circle cx="12" cy="12" r="3" />
    </svg>
  );
}

const GEAR_PATH =
  "M12.22 2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08a2 2 0 0 0-2.73.73l-.22.38a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51a2 2 0 0 1-1 1.74l-.15.09a2 2 0 0 0-.73 2.73l.22.38a2 2 0 0 0 2.73.73l.15-.08a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73V20a2 2 0 0 0 2 2h.44a2 2 0 0 0 2-2v-.18a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39a2 2 0 0 0-.73-2.73l-.15-.08a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08a2 2 0 0 1-2 0l-.43-.25a2 2 0 0 1-1-1.73V4a2 2 0 0 0-2-2z";

function BackArrowIcon() {
  return (
    <svg viewBox="0 0 24 24" aria-hidden="true">
      <path d="M15 5l-7 7 7 7" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  );
}

function ChevronDownIcon({ compact = false }: { compact?: boolean }) {
  return (
    <svg viewBox="0 0 24 24" aria-hidden="true" className={compact ? "compact-chevron" : undefined}>
      <path d="M5 8.5L12 15.5L19 8.5" fill="none" stroke="currentColor" strokeWidth={compact ? "2.1" : "2.8"} strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  );
}

function findStation(
  bootstrap: BootstrapResponse | null,
  stationId: string | null,
): StationSummary | null {
  if (bootstrap == null || stationId == null) {
    return null;
  }
  return bootstrap.stations.find((station) => station.id === stationId) ?? null;
}

/** 还没播完的那一档；已经播完的、别的台的不要。 */
function stillOnAir(program: ProgramEntry | null, stationId: string): ProgramEntry | null {
  return program != null && program.stationId === stationId && program.endAt > tokyoCompactTimestamp(new Date()) ? program : null;
}

function getErrorMessage(error: unknown): string {
  if (error instanceof Error && error.message.trim()) {
    return error.message;
  }
  return "Unexpected error";
}

function isIgnorablePlaybackError(error: unknown): boolean {
  if (!(error instanceof Error)) {
    return false;
  }
  const message = error.message.toLowerCase();
  return message.includes("interrupted by a new load request") || message.includes("aborterror");
}

function isNearViewportBottom(startY: number): boolean {
  return window.innerHeight - startY <= HOME_SWIPE_EDGE_ZONE_PX;
}

function isWindowScrolledToBottom(): boolean {
  const root = document.documentElement;
  return window.innerHeight + window.scrollY >= root.scrollHeight - 8;
}

function isSwipeVertical(deltaX: number, deltaY: number): boolean {
  return Math.abs(deltaY) > Math.abs(deltaX) * 1.1;
}

function settingsCopy(language: LanguageCode) {
  const table = {
    "zh-CN": {
      languageSectionTitle: "语言",
      languageSectionDescription: "",
      regionSectionTitle: "地域与解锁",
      regionSectionDescription: "",
      appearanceSectionTitle: "外观与交互",
      appearanceSectionDescription: "",
      generalSectionTitle: "系统常规",
      generalSectionDescription: "",
      clearCacheTitle: "清除缓存",
      interfaceLanguage: "界面语言",
      clearAction: "清除",
      cacheCleared: "Web 缓存已清除。",
      cacheClearFailed: "清除 Web 缓存失败。",
      aboutTitle: "关于 / 开源许可",
      aboutBody: `版本 ${APP_VERSION} · Web 预览版`,
      aboutOpenSourceLabel: "完全开源免费",
      aboutOpenSourceBody: "Radikall 完全开源且永久免费。任何以此应用收费的行为均为欺诈，请认准原仓库。",
      aboutRepoLabel: "原始仓库",
      aboutRepoUrl: "https://github.com/baudmusic/radikall",
      aboutSiteLabel: "关注开发者",
      aboutSiteBody: "如果你喜欢这个应用，欢迎访问 baudstudio.com 并关注我的社交账号。我的本职是一名 Acapella 博主，谢谢你的支持。",
      aboutSiteUrl: "https://baudstudio.com",
      aboutCheckUpdate: "检查更新",
      aboutCheckUpdateUrl: "https://github.com/baudmusic/radikall/releases/latest",
      aboutCreditsLabel: "致谢",
      aboutCreditsBody: "本项目得益于 jackyzy823/rajiko 项目的思路与逆向工程工作。",
      aboutCreditsUrl: "https://github.com/jackyzy823/rajiko",
      aboutFontNotice: "界面使用 Noto Sans JP 字体，并补入了 Noto Sans SC 的简体字；两者均遵循 SIL Open Font License 1.1（OFL）授权。",
      aboutDisclaimerLabel: "免责声明",
      aboutDisclaimerBody: "Radikall 是非官方第三方客户端，与 Radiko Co., Ltd. 及其广播合作伙伴无任何关联。本应用仅供个人学习与技术研究使用，不得用于商业目的。使用者须自行承担相关法律责任。",
    },
    "zh-TW": {
      languageSectionTitle: "語言",
      languageSectionDescription: "",
      regionSectionTitle: "地域與解鎖",
      regionSectionDescription: "",
      appearanceSectionTitle: "外觀與互動",
      appearanceSectionDescription: "",
      generalSectionTitle: "系統常規",
      generalSectionDescription: "",
      clearCacheTitle: "清除快取",
      interfaceLanguage: "介面語言",
      clearAction: "清除",
      cacheCleared: "Web 快取已清除。",
      cacheClearFailed: "清除 Web 快取失敗。",
      aboutTitle: "關於 / 開源授權",
      aboutBody: `版本 ${APP_VERSION} · Web 預覽版`,
      aboutOpenSourceLabel: "完全開源免費",
      aboutOpenSourceBody: "Radikall 完全開源且永久免費。任何以此應用收費的行為均為欺詐，請認準原倉庫。",
      aboutRepoLabel: "原始倉庫",
      aboutRepoUrl: "https://github.com/baudmusic/radikall",
      aboutSiteLabel: "關注開發者",
      aboutSiteBody: "如果你喜歡這個應用，歡迎訪問 baudstudio.com 並關注我的社交帳號。我的本職是一名 Acapella 博主，謝謝你的支持。",
      aboutSiteUrl: "https://baudstudio.com",
      aboutCheckUpdate: "檢查更新",
      aboutCheckUpdateUrl: "https://github.com/baudmusic/radikall/releases/latest",
      aboutCreditsLabel: "致謝",
      aboutCreditsBody: "本專案得益於 jackyzy823/rajiko 專案的思路與逆向工程工作。",
      aboutCreditsUrl: "https://github.com/jackyzy823/rajiko",
      aboutFontNotice: "介面使用 Noto Sans JP 字體，並補入了 Noto Sans SC 的簡體字；兩者均遵循 SIL Open Font License 1.1（OFL）授權。",
      aboutDisclaimerLabel: "免責聲明",
      aboutDisclaimerBody: "Radikall 是非官方第三方客戶端，與 Radiko Co., Ltd. 及其廣播合作夥伴無任何關聯。本應用僅供個人學習與技術研究使用，不得用於商業目的。使用者須自行承擔相關法律責任。",
    },
    en: {
      languageSectionTitle: "Language",
      languageSectionDescription: "",
      regionSectionTitle: "Region & Unlock",
      regionSectionDescription: "",
      appearanceSectionTitle: "Appearance & Interaction",
      appearanceSectionDescription: "",
      generalSectionTitle: "General",
      generalSectionDescription: "",
      clearCacheTitle: "Clear cache",
      interfaceLanguage: "Interface language",
      clearAction: "Clear",
      cacheCleared: "Web cache cleared.",
      cacheClearFailed: "Unable to clear Web cache.",
      aboutTitle: "About / Open-source notices",
      aboutBody: `Version ${APP_VERSION} · Web Preview`,
      aboutOpenSourceLabel: "Free and Open Source",
      aboutOpenSourceBody: "Radikall is completely free and open source. Any paid version of this app is fraudulent. Always download from the official repository.",
      aboutRepoLabel: "Source Repository",
      aboutRepoUrl: "https://github.com/baudmusic/radikall",
      aboutSiteLabel: "Follow the Developer",
      aboutSiteBody: "If you enjoy this app, please visit baudstudio.com and follow my social accounts. I'm primarily an Acapella content creator. Thank you for your support.",
      aboutSiteUrl: "https://baudstudio.com",
      aboutCheckUpdate: "Check for Updates",
      aboutCheckUpdateUrl: "https://github.com/baudmusic/radikall/releases/latest",
      aboutCreditsLabel: "Credits",
      aboutCreditsBody: "This project builds on the ideas and reverse-engineering work of jackyzy823/rajiko.",
      aboutCreditsUrl: "https://github.com/jackyzy823/rajiko",
      aboutFontNotice: "The interface uses the Noto Sans JP font, with Simplified Chinese characters added from Noto Sans SC. Both are licensed under the SIL Open Font License 1.1 (OFL).",
      aboutDisclaimerLabel: "Disclaimer",
      aboutDisclaimerBody: "Radikall is an unofficial third-party client, unaffiliated with Radiko Co., Ltd. or its broadcasting partners. For personal and educational use only. Commercial use is not permitted. Users assume all legal responsibility.",
    },
    ja: {
      languageSectionTitle: "言語",
      languageSectionDescription: "",
      regionSectionTitle: "地域と解放",
      regionSectionDescription: "",
      appearanceSectionTitle: "外観と操作",
      appearanceSectionDescription: "",
      generalSectionTitle: "一般",
      generalSectionDescription: "",
      clearCacheTitle: "キャッシュを削除",
      interfaceLanguage: "表示言語",
      clearAction: "削除",
      cacheCleared: "Web キャッシュを削除しました。",
      cacheClearFailed: "Web キャッシュを削除できませんでした。",
      aboutTitle: "情報 / オープンソース表記",
      aboutBody: `バージョン ${APP_VERSION}・Webプレビュー`,
      aboutOpenSourceLabel: "完全無料・オープンソース",
      aboutOpenSourceBody: "Radikall は完全無料かつオープンソースです。有料で販売されているものはすべて偽物です。必ず公式リポジトリからダウンロードしてください。",
      aboutRepoLabel: "元のリポジトリ",
      aboutRepoUrl: "https://github.com/baudmusic/radikall",
      aboutSiteLabel: "開発者をフォロー",
      aboutSiteBody: "このアプリが気に入ったら、baudstudio.com にアクセスして SNS をフォローしてください。本業はアカペラ系クリエイターです。応援ありがとうございます。",
      aboutSiteUrl: "https://baudstudio.com",
      aboutCheckUpdate: "アップデートを確認",
      aboutCheckUpdateUrl: "https://github.com/baudmusic/radikall/releases/latest",
      aboutCreditsLabel: "クレジット",
      aboutCreditsBody: "このプロジェクトは jackyzy823/rajiko の取り組みとリバースエンジニアリングの成果に基づいています。",
      aboutCreditsUrl: "https://github.com/jackyzy823/rajiko",
      aboutFontNotice: "UI には Noto Sans JP フォントを使用し、簡体字は Noto Sans SC から補っています。いずれも SIL Open Font License 1.1（OFL）に従います。",
      aboutDisclaimerLabel: "免責事項",
      aboutDisclaimerBody: "Radikall は非公式のサードパーティクライアントであり、Radiko Co., Ltd. およびその放送パートナーとは一切関係ありません。個人利用および技術研究目的のみ。商用利用は禁止です。利用者は一切の法的責任を負います。",
    },
    ko: {
      languageSectionTitle: "언어",
      languageSectionDescription: "",
      regionSectionTitle: "지역 및 해제",
      regionSectionDescription: "",
      appearanceSectionTitle: "외관 및 상호작용",
      appearanceSectionDescription: "",
      generalSectionTitle: "일반",
      generalSectionDescription: "",
      clearCacheTitle: "캐시 지우기",
      interfaceLanguage: "표시 언어",
      clearAction: "지우기",
      cacheCleared: "Web 캐시를 지웠습니다.",
      cacheClearFailed: "Web 캐시를 지울 수 없습니다.",
      aboutTitle: "정보 / 오픈소스 안내",
      aboutBody: `버전 ${APP_VERSION} · Web 프리뷰`,
      aboutOpenSourceLabel: "완전 무료 오픈소스",
      aboutOpenSourceBody: "Radikall은 완전히 무료이며 오픈소스입니다. 유료로 판매되는 버전은 모두 사기입니다. 반드시 공식 저장소에서 다운로드하세요.",
      aboutRepoLabel: "원본 저장소",
      aboutRepoUrl: "https://github.com/baudmusic/radikall",
      aboutSiteLabel: "개발자 팔로우",
      aboutSiteBody: "이 앱이 마음에 드셨다면 baudstudio.com을 방문하고 SNS를 팔로우해 주세요. 본업은 아카펠라 크리에이터입니다. 응원해 주셔서 감사합니다.",
      aboutSiteUrl: "https://baudstudio.com",
      aboutCheckUpdate: "업데이트 확인",
      aboutCheckUpdateUrl: "https://github.com/baudmusic/radikall/releases/latest",
      aboutCreditsLabel: "크레딧",
      aboutCreditsBody: "이 프로젝트는 jackyzy823/rajiko의 아이디어와 리버스 엔지니어링 작업을 기반으로 합니다.",
      aboutCreditsUrl: "https://github.com/jackyzy823/rajiko",
      aboutFontNotice: "인터페이스에는 Noto Sans JP 글꼴을 사용하며, 간체자는 Noto Sans SC에서 보충했습니다. 두 글꼴 모두 SIL Open Font License 1.1(OFL)을 따릅니다.",
      aboutDisclaimerLabel: "면책 조항",
      aboutDisclaimerBody: "Radikall은 비공식 서드파티 클라이언트이며 Radiko Co., Ltd. 및 방송 파트너와 무관합니다. 개인 학습 및 기술 연구 목적으로만 사용 가능합니다. 상업적 사용은 금지됩니다. 이용자는 모든 법적 책임을 집니다.",
    },
  } as const;

  return table[language];
}
