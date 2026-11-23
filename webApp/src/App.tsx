import { startTransition, useDeferredValue, useEffect, useMemo, useRef, useState } from "react";
import type { CSSProperties, PointerEvent as ReactPointerEvent, ReactNode, RefObject } from "react";
import type Hls from "hls.js";
import { api } from "./api/client";
import { languageLabels, localizeText, t } from "./i18n";
import { useClock, useMediaQuery } from "./hooks";
import {
  findSlotAt,
  NowOnAirStore,
  programProgress,
  tokyoCompactTimestamp,
  useNowOnAirPrograms,
} from "./nowOnAir";
import { parseTokyoCompactTimestamp } from "./broadcastDay";
import { REPLAY_UI_ENABLED } from "./features";
import { useMediaSession } from "./mediaSession";
import { playerCopy } from "./nowPlaying/copy";
import { ChevronIcon, ExternalIcon } from "./nowPlaying/icons";
import { NowPlayingPage } from "./nowPlaying/NowPlayingPage";
import { SchedulePage } from "./schedule/SchedulePage";
import { StationCard } from "./StationCard";
import { StationSection } from "./StationSection";
import {
  ALL_AREAS_ID,
  areaLabel,
  catalogCopy,
  coverageLabel,
  createStationCatalog,
  formatUntil,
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
  buildPlaybackCandidates,
  cleanupAudio,
  playAudioElement,
  playbackDateMillis,
  UnsupportedPlaybackError,
} from "./player";
import type {
  BootstrapResponse,
  LanguageCode,
  NowPlayingResponse,
  PlaybackState,
  ProgramEntry,
  TimefreeSessionResponse,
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

const DETAILS_REFRESH_MS = 60_000;
const EMPTY_PROGRAMS: ProgramEntry[] = [];
const OVERLAY_ANIMATION_MS = 280;
const SWIPE_TRIGGER_PX = 72;
const HOME_SWIPE_EDGE_ZONE_PX = 180;

export default function App() {
  const audioRef = useRef<HTMLAudioElement | null>(null);
  const hlsRef = useRef<Hls | null>(null);
  const currentStationRef = useRef<StationSummary | null>(null);
  const currentAreaRef = useRef("JP13");
  const playbackAreaRef = useRef<string | null>(null);
  const reconnectRef = useRef<() => void>(() => undefined);
  const reconnectingRef = useRef(false);
  const playbackAttemptRef = useRef(0);
  // 回听：当前这一档的会话（拖动时只换 seek，不重新认证）、最后播到的位置、ended 事件的处理。
  const replaySessionRef = useRef<TimefreeSessionResponse | null>(null);
  const replayPositionRef = useRef(0);
  const replayRef = useRef<PlaybackState["replay"]>(null);
  const replayEndedRef = useRef<() => void>(() => undefined);
  const nowPlayingPanelRef = useRef<HTMLElement | null>(null);
  const homeSwipeRef = useRef<SwipeGestureState | null>(null);
  const nowPlayingSwipeRef = useRef<SwipeGestureState | null>(null);

  const [bootstrap, setBootstrap] = useState<BootstrapResponse | null>(null);
  const [settings, setSettings] = useState<WebSettings | null>(null);
  const { overlay, overlayStage, openOverlay, closeOverlay } = useAnimatedOverlay(OVERLAY_ANIMATION_MS);
  const [selectedAreaId, setSelectedAreaId] = useState("JP13");
  const [searchInput, setSearchInput] = useState("");
  // 手机上搜索框收在放大镜后面，点了在顶栏下面展开；有搜索词时一直开着。
  const [searchOpen, setSearchOpen] = useState(false);
  const [bootstrapError, setBootstrapError] = useState<string | null>(null);
  const [playback, setPlayback] = useState<PlaybackState>(DEFAULT_PLAYBACK_STATE);
  const [nowPlaying, setNowPlaying] = useState<NowPlayingResponse | null>(null);
  const [schedule, setSchedule] = useState<ScheduleResponse | null>(null);
  const [detailsLoading, setDetailsLoading] = useState(false);
  const [detailsError, setDetailsError] = useState<string | null>(null);
  const [scheduleOpen, setScheduleOpen] = useState(false);
  const [cacheClearMessage, setCacheClearMessage] = useState<string | null>(null);
  const [installPromptEvent, setInstallPromptEvent] = useState<DeferredInstallPromptEvent | null>(null);
  const [installGuideDismissed, setInstallGuideDismissed] = useState(false);
  const [sheetDragOffset, setSheetDragOffset] = useState(0);

  const deferredSearch = useDeferredValue(searchInput);
  const language = settings?.language ?? "en";
  const extra = settingsCopy(language);
  const settingsSections = [
    { id: "settings-language", title: extra.languageSectionTitle },
    { id: "settings-region", title: extra.regionSectionTitle },
    { id: "settings-appearance", title: extra.appearanceSectionTitle },
    { id: "settings-general", title: extra.generalSectionTitle },
    { id: "settings-about", title: extra.aboutTitle },
  ];
  const detailStation = playback.currentStation ?? findStation(bootstrap, settings?.lastStationId ?? null);
  const detailRequestStation = overlay === "now-playing" ? detailStation : null;
  const activeProgram = nowPlaying?.currentProgram ?? playback.currentProgram;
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
  const stationSections = useMemo(
    () => stationCatalog?.sections(selectedAreaId, deferredSearch) ?? [],
    [deferredSearch, selectedAreaId, stationCatalog],
  );
  // 换地区或改搜索词后回到列表顶部，不然从下面切到「全国」会停在长列表的半中间。
  const listResetReady = useRef(false);
  useEffect(() => {
    if (!listResetReady.current) {
      listResetReady.current = true;
      return;
    }
    window.scrollTo({ top: 0 });
  }, [deferredSearch, selectedAreaId]);
  // 卡片上的当前节目：按地区批量取、有效期内复用（见 nowOnAir.ts），时钟每 30 秒走一格，整点自动切到下一档。
  const nowOnAirStore = useMemo(() => (stationCatalog == null ? null : new NowOnAirStore(stationCatalog)), [stationCatalog]);
  const nowOnAir = useNowOnAirPrograms(nowOnAirStore);
  const clockNow = useClock(30_000);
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
        const response = await api.getBootstrap();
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
      const position = audio == null ? null : playbackDateMillis(audio, hlsRef.current);
      if (position == null) {
        return;
      }
      replayPositionRef.current = position;
      setPlayback((previous) =>
        previous.replay == null ? previous : { ...previous, replay: { ...previous.replay, positionMillis: position } },
      );
    }, 1000);
    return () => window.clearInterval(timerId);
  }, [replayPlaying]);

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
      setSheetDragOffset(0);
      setScheduleOpen(false);
    }
  }, [overlay]);

  useEffect(() => {
    const audio = audioRef.current;
    if (audio == null) {
      return;
    }

    const handlePlaying = (): void => {
      setPlayback((previous) => ({
        ...previous,
        isLoading: false,
        isPlaying: true,
        error: null,
      }));
    };
    const handlePause = (): void => {
      setPlayback((previous) => ({
        ...previous,
        isLoading: false,
        isPlaying: false,
      }));
    };
    const handleWaiting = (): void => {
      setPlayback((previous) =>
        previous.currentStation == null
          ? previous
          : {
              ...previous,
              isLoading: true,
            },
      );
    };
    const handleError = (): void => {
      reconnectRef.current();
    };
    const handleEnded = (): void => {
      replayEndedRef.current();
    };

    audio.addEventListener("playing", handlePlaying);
    audio.addEventListener("pause", handlePause);
    audio.addEventListener("waiting", handleWaiting);
    audio.addEventListener("error", handleError);
    audio.addEventListener("ended", handleEnded);

    return () => {
      audio.removeEventListener("playing", handlePlaying);
      audio.removeEventListener("pause", handlePause);
      audio.removeEventListener("waiting", handleWaiting);
      audio.removeEventListener("error", handleError);
      audio.removeEventListener("ended", handleEnded);
    };
  }, []);

  useEffect(() => {
    return () => {
      if (audioRef.current != null) {
        hlsRef.current = cleanupAudio(audioRef.current, hlsRef.current);
      }
    };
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
    const timerId = window.setInterval(() => {
      void loadDetails();
    }, DETAILS_REFRESH_MS);

    async function loadDetails(): Promise<void> {
      try {
        setDetailsLoading(true);
        setDetailsError(null);
        const [nowPlayingResponse, scheduleResponse] = await Promise.all([
          api.getNowPlaying(stationId),
          api.getSchedule(stationId),
        ]);

        if (cancelled) {
          return;
        }

        setNowPlaying(nowPlayingResponse);
        setSchedule(scheduleResponse);
        if (currentStationRef.current?.id === stationId) {
          setPlayback((previous) => ({
            ...previous,
            currentProgram: nowPlayingResponse.currentProgram,
          }));
        }
      } catch (error) {
        if (!cancelled) {
          setDetailsError(getErrorMessage(error));
        }
      } finally {
        if (!cancelled) {
          setDetailsLoading(false);
        }
      }
    }

    void loadDetails();

    return () => {
      cancelled = true;
      window.clearInterval(timerId);
    };
  }, [detailRequestStation?.id]);

  function showSettings(): void {
    setSheetDragOffset(0);
    startTransition(() => openOverlay("settings"));
  }

  function showNowPlaying(): void {
    if (detailStation == null) {
      return;
    }
    setSheetDragOffset(0);
    startTransition(() => openOverlay("now-playing"));
  }

  function hideOverlay(preserveSheetOffset = false): void {
    if (!preserveSheetOffset) {
      setSheetDragOffset(0);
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

  function handleNowPlayingPointerDown(event: ReactPointerEvent<HTMLElement>): void {
    if (overlay !== "now-playing") {
      nowPlayingSwipeRef.current = null;
      return;
    }

    const panel = nowPlayingPanelRef.current;
    nowPlayingSwipeRef.current = {
      pointerId: event.pointerId,
      startX: event.clientX,
      startY: event.clientY,
      triggered: false,
      armedAtTop: (panel?.scrollTop ?? 0) <= 0,
    };
  }

  function handleNowPlayingPointerMove(event: ReactPointerEvent<HTMLElement>): void {
    const gesture = nowPlayingSwipeRef.current;
    const panel = nowPlayingPanelRef.current;
    if (gesture == null || panel == null || gesture.pointerId !== event.pointerId || overlay !== "now-playing") {
      return;
    }

    const deltaX = event.clientX - gesture.startX;
    const deltaY = event.clientY - gesture.startY;

    if (!gesture.armedAtTop) {
      gesture.armedAtTop = panel.scrollTop <= 0;
    }
    if (!gesture.armedAtTop || !isSwipeVertical(deltaX, deltaY) || deltaY <= 0) {
      return;
    }

    const nextOffset = Math.min(deltaY * 0.92, window.innerHeight * 0.72);
    setSheetDragOffset(nextOffset);
  }

  function handleNowPlayingPointerEnd(event: ReactPointerEvent<HTMLElement>): void {
    const gesture = nowPlayingSwipeRef.current;
    if (gesture == null || gesture.pointerId !== event.pointerId) {
      return;
    }

    nowPlayingSwipeRef.current = null;
    if (sheetDragOffset >= SWIPE_TRIGGER_PX) {
      hideOverlay(true);
      return;
    }
    setSheetDragOffset(0);
  }

  // 认证地区必须覆盖该电台才能放流：优先用正在浏览的地区，其次沿用上次播放成功的地区，
  // 都不覆盖时用电台自己的第一个收听地区。浏览地区本身不会因此改变。
  function pickPreferredAreaId(station: StationSummary): string {
    const candidates = [currentAreaRef.current, playbackAreaRef.current];
    return candidates.find((areaId): areaId is string => areaId != null && station.areaIds.includes(areaId))
      ?? station.areaIds[0]
      ?? currentAreaRef.current;
  }

  /** 把串流接到 <audio> 上并开始播放。被更新的一次请求取代时返回 false，调用方什么都不用做。 */
  async function attachAndPlay(
    audio: HTMLAudioElement,
    requestId: number,
    streamUrl: string,
    fromWindowStart: boolean,
  ): Promise<boolean> {
    let attachedPlayer = hlsRef.current;
    let playbackError: unknown = null;

    for (const candidateUrl of buildPlaybackCandidates(audio, streamUrl)) {
      try {
        attachedPlayer = await attachStream(audio, candidateUrl, attachedPlayer, () => {
          reconnectRef.current();
        }, { fromWindowStart });

        if (requestId !== playbackAttemptRef.current) {
          return false;
        }

        await playAudioElement(audio);
        playbackError = null;
        break;
      } catch (error) {
        playbackError = error;
        attachedPlayer = cleanupAudio(audio, attachedPlayer);
      }
    }

    if (playbackError != null) {
      throw playbackError;
    }
    hlsRef.current = attachedPlayer;
    return requestId === playbackAttemptRef.current;
  }

  /** 播放失败：清掉播放器，显示错误。被新请求打断、浏览器自己中断的错误不算。 */
  function handlePlaybackFailure(audio: HTMLAudioElement, station: StationSummary, error: unknown): void {
    if (isIgnorablePlaybackError(error)) {
      return;
    }
    hlsRef.current = cleanupAudio(audio, hlsRef.current);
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
    const preferredAreaId = pickPreferredAreaId(station);
    replaySessionRef.current = null;

    setPlayback((previous) => ({
      ...previous,
      currentStation: station,
      currentProgram: previous.currentProgram,
      replay: null,
      isLoading: true,
      error: null,
    }));

    try {
      const session = await api.createLiveSession({
        stationId: station.id,
        preferredAreaId,
      });
      if (requestId !== playbackAttemptRef.current) {
        return;
      }
      if (!(await attachAndPlay(audio, requestId, session.streamUrl, false))) {
        return;
      }

      playbackAreaRef.current = session.resolvedAreaId;
      setPlayback({
        currentStation: station,
        currentProgram: session.currentProgram,
        replay: null,
        isLoading: false,
        isPlaying: true,
        resolvedAreaId: session.resolvedAreaId,
        expiresAtEpochMillis: session.expiresAtEpochMillis,
        error: null,
      });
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
      handlePlaybackFailure(audio, station, error);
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

    const requestId = ++playbackAttemptRef.current;
    replayPositionRef.current = positionMillis;
    const previousSession = replaySessionRef.current;
    if (previousSession == null || previousSession.stationId !== station.id || previousSession.program.startAt !== program.startAt) {
      replaySessionRef.current = null;
    }
    if (!autoPlay) {
      hlsRef.current = cleanupAudio(audio, hlsRef.current);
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
    const playFrom = (session: TimefreeSessionResponse) =>
      attachAndPlay(audio, requestId, `${session.streamUrl}?seek=${seek}`, true);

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

      if (session == null) {
        session = await api.createTimefreeSession({
          stationId: station.id,
          preferredAreaId: pickPreferredAreaId(station),
          ft: program.startAt,
          to: program.endAt,
          seek,
        });
        if (requestId !== playbackAttemptRef.current) {
          return;
        }
        replaySessionRef.current = session;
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
      handlePlaybackFailure(audio, station, error);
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
    void reconnectCurrentStation();
  };

  // 回听播到节目结尾（播放列表出现 ENDLIST、audio 触发 ended）：停在结尾，不自动接下一档。
  replayEndedRef.current = () => {
    const replay = replayRef.current;
    if (replay == null) {
      return;
    }
    replayPositionRef.current = parseTokyoCompactTimestamp(replay.program.endAt) ?? replayPositionRef.current;
    stopPlayback();
  };

  /** 停止。回听时等于暂停：先记下播到哪里，继续播放时从这里重建会话。 */
  function stopPlayback(): void {
    const audio = audioRef.current;
    if (replayRef.current != null && audio != null && !audio.ended) {
      const position = playbackDateMillis(audio, hlsRef.current);
      if (position != null) {
        replayPositionRef.current = position;
      }
    }
    playbackAttemptRef.current += 1;
    reconnectingRef.current = false;
    if (audio != null) {
      hlsRef.current = cleanupAudio(audio, hlsRef.current);
    }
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
    setSearchInput("");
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

  function togglePlaybackFromBar(): void {
    if (playback.currentStation != null) {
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

  // 锁屏、通知栏、媒体键：回听时还有可拖动的进度条（见 mediaSession.ts）。
  useMediaSession({
    playback,
    liveProgramTitle: playback.currentStation != null ? playingSlot?.title ?? activeProgram?.title ?? null : null,
    replayLabel: playerCopy(language).replay,
    onToggle: togglePlaybackFromBar,
    onStop: stopPlayback,
    onSeek: (station, program, positionMillis) => {
      void startReplay(station, program, positionMillis, true);
    },
  });

  // 桌面宽屏的首页：顶栏右边直接是细边框搜索框；手机上收在放大镜后面。驾驶模式不显示搜索。
  const wideLayout = useMediaQuery("(min-width: 980px)");
  const drivingMode = settings?.drivingModeEnabled ?? false;
  const showMobileSearch = !wideLayout && !drivingMode && (searchOpen || searchInput !== "");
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

  if (bootstrapError && bootstrap == null) {
    return (
      <div className="boot-error">
        <h1>Radikall Web</h1>
        <p>{bootstrapError}</p>
      </div>
    );
  }

  return (
    <div className={`app-shell ${settings?.drivingModeEnabled ? "driving" : ""}`}>
      <audio ref={audioRef} preload="metadata" />

      {/* 顶栏只有一行（canvas「顶栏 · 每个页面只有一行」）：标志、细竖线、地区；右边搜索和设置。 */}
      <header className="home-header">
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
          <div className="home-bar-spacer" />
          {wideLayout && !drivingMode ? (
            <SearchField
              label={t(language, "searchPlaceholder")}
              value={searchInput}
              onChange={setSearchInput}
            />
          ) : null}
          {!wideLayout && !drivingMode ? (
            <button
              type="button"
              className="icon-button"
              aria-label={t(language, "searchPlaceholder")}
              aria-expanded={showMobileSearch}
              onClick={() => {
                if (showMobileSearch) {
                  setSearchInput("");
                  setSearchOpen(false);
                } else {
                  setSearchOpen(true);
                }
              }}
            >
              <SearchIcon />
            </button>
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

        {showMobileSearch ? (
          <SearchField
            className="strip"
            label={t(language, "searchPlaceholder")}
            value={searchInput}
            onChange={setSearchInput}
            autoFocus={searchInput === ""}
          />
        ) : null}
      </header>

      {showInstallGuide && installGuide != null ? (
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

      <main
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
                  onSelect={() => void startPlayback(station)}
                />
              );
            })}
          </StationSection>
        ))}
      </main>

      {/* 底部播放条：悬浮的圆角小卡（canvas「主页 · 横卡」），直播瑠璃、回听韓紅花；底边是进度。 */}
      <footer className="player-dock">
        <div className={`player-bar ${playback.replay != null ? "replay" : ""}`}>
          <button
            type="button"
            className="player-bar-main"
            disabled={detailStation == null}
            onClick={showNowPlaying}
          >
            {playback.currentStation != null && barProgram?.imageUrl ? (
              <img className="player-bar-art" src={barProgram.imageUrl} alt="" referrerPolicy="no-referrer" />
            ) : null}
            <span className="player-bar-copy">
              <span className="player-bar-title">
                {playback.currentStation != null ? <i aria-hidden="true" /> : null}
                {playback.currentStation != null
                  ? `${playback.currentStation.name} · ${playback.replay != null ? playerCopy(language).replay : playerCopy(language).live}`
                  : t(language, "playerIdleTitle")}
              </span>
              <span className="player-bar-subtitle">
                {playback.replay != null ? playback.replay.program.title : playerProgramTitle}
              </span>
            </span>
          </button>
          {playback.currentStation != null && playback.replay == null && playingSlot != null ? (
            <span className="player-bar-time tnum">{formatUntil(language, playingSlot.endAt)}</span>
          ) : null}
          <button
            type="button"
            className="player-bar-action"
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
            ) : playback.isPlaying ? (
              playback.replay != null ? <PauseGlyph /> : <StopGlyph />
            ) : (
              <PlayGlyph />
            )}
          </button>
          {barProgress != null ? (
            <span className="player-bar-progress" aria-hidden="true">
              <i style={{ width: `${(Math.min(Math.max(barProgress, 0), 1) * 100).toFixed(1)}%` }} />
            </span>
          ) : null}
        </div>
      </footer>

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
          data-sheet-dragging={sheetDragOffset > 0 ? "true" : "false"}
        >
          <div className="overlay-backdrop" onClick={() => hideOverlay()} />
          <section
            ref={nowPlayingPanelRef}
            className="overlay-panel now-playing-panel"
            style={{ "--sheet-drag-offset": `${sheetDragOffset}px` } as CSSProperties}
            onPointerDown={handleNowPlayingPointerDown}
            onPointerMove={handleNowPlayingPointerMove}
            onPointerUp={handleNowPlayingPointerEnd}
            onPointerCancel={handleNowPlayingPointerEnd}
          >
            <NowPlayingPage
              language={language}
              bootstrap={bootstrap}
              catalog={stationCatalog}
              station={detailStation}
              fallbackProgram={activeProgram ?? null}
              nowPlaying={nowPlaying}
              schedulePrograms={schedule?.weeklyPrograms ?? EMPTY_PROGRAMS}
              detailsLoading={detailsLoading}
              detailsError={detailsError}
              currentAreaId={detailAreaId}
              replay={detailIsCurrent ? playback.replay : null}
              isPlaying={detailIsCurrent && playback.isPlaying}
              isLoading={detailIsCurrent && playback.isLoading}
              onClose={() => hideOverlay()}
              onTogglePlay={() => {
                if (detailStation != null) {
                  togglePlayback(detailStation);
                }
              }}
              onBrowseArea={browseAreaFromDetails}
              onOpenSchedule={() => setScheduleOpen(true)}
              onReplay={REPLAY_UI_ENABLED && detailStation != null
                ? (program, positionMillis, autoPlay) => {
                    void startReplay(detailStation, program, positionMillis, autoPlay);
                  }
                : null}
              onReturnToLive={() => {
                if (detailStation != null) {
                  returnToLive(detailStation, true);
                }
              }}
            />
          </section>

          {scheduleLayer.isMounted ? (
            <div className="overlay-panel schedule-panel" data-stage={scheduleLayer.stage}>
              <SchedulePage
                language={language}
                station={detailStation}
                areaLabel={detailAreaId != null ? areaLabel(bootstrap, detailAreaId, language) : null}
                programs={schedule?.weeklyPrograms ?? EMPTY_PROGRAMS}
                loading={detailsLoading}
                onBack={() => setScheduleOpen(false)}
                onOpenLive={() => {
                  setScheduleOpen(false);
                  // 点了正在播的那一档：回到直播播放页，回听中的话切回直播（和原生端一样）。
                  if (detailStation != null && detailIsCurrent && playback.replay != null) {
                    returnToLive(detailStation, true);
                  }
                }}
                onReplay={REPLAY_UI_ENABLED && detailStation != null
                  ? (program) => enterReplayFromSchedule(detailStation, program)
                  : null}
              />
            </div>
          ) : null}
        </div>
      ) : null}
    </div>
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
    window.requestAnimationFrame(() => {
      window.requestAnimationFrame(() => setOverlayStage("open"));
    });
  }

  function closeOverlay(): void {
    if (overlay == null) {
      return;
    }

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
function SettingsRow({
  title,
  subtitle,
  stack = false,
  children,
}: {
  title: string;
  subtitle?: string;
  stack?: boolean;
  children: ReactNode;
}) {
  return (
    <div className={`settings-row ${stack ? "stack" : ""}`}>
      <div className="settings-row-copy">
        <strong>{title}</strong>
        {subtitle ? <span>{subtitle}</span> : null}
      </div>
      <div className="settings-row-control">{children}</div>
    </div>
  );
}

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
        <button key={option.label} type="button" role="radio" aria-checked={option.selected} onClick={option.onSelect}>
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

/** 细边框胶囊搜索框：桌面放在顶栏右边，手机点放大镜后在顶栏下面展开一整行。 */
function SearchField({
  label,
  value,
  onChange,
  className,
  autoFocus = false,
}: {
  label: string;
  value: string;
  onChange: (value: string) => void;
  className?: string;
  autoFocus?: boolean;
}) {
  return (
    <label className={`home-search ${className ?? ""}`.trim()}>
      <SearchIcon />
      <input
        type="search"
        aria-label={label}
        value={value}
        autoFocus={autoFocus}
        onChange={(event) => onChange(event.target.value)}
        placeholder={label}
      />
    </label>
  );
}

function SearchIcon() {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" aria-hidden="true">
      <circle cx="11" cy="11" r="6.5" />
      <path d="M16 16l4.5 4.5" />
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
    <button type="button" role="switch" aria-checked={checked} aria-label={label} className="switch" onClick={() => onChange(!checked)}>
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
      aboutBody: "版本 Web 预览版",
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
      aboutBody: "版本 Web 預覽版",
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
      aboutBody: "Version Web Preview",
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
      aboutBody: "バージョン Webプレビュー",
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
      aboutBody: "버전 Web 프리뷰",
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
