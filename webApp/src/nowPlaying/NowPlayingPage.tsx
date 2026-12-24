import { useCallback, useEffect, useMemo, useState, type ReactNode } from "react";
import { createPortal } from "react-dom";
import { broadcastDayKeyAt, groupByBroadcastDay, parseTokyoCompactTimestamp, isOnAirAt, programStatusAt, tokyoCompactTimestamp } from "../broadcastDay";
import type { Chapter } from "../chapters/radikoContent";
import { useChapters } from "../chapters/useChapters";
import type { Topic } from "../discover/topics";
import { useTopicTexts } from "../discover/useTopicText";
import { useClock, useElementHeight, useMediaQuery, usePresence } from "../hooks";
import { Reveal } from "../Reveal";
import { localizeText, t } from "../i18n";
import { library } from "../library";
import { heardIn, useMoments, type Moment } from "../moments";
import { SectionHead } from "../sections/MainTabs";
import { HeartButton } from "../songs/HeartButton";
import { Face } from "../people/Face";
import type { StationCatalog } from "../stationCatalog";
import { subtitleCopy } from "../subtitles/copy";
import type { SubtitleSource } from "../subtitles/SubtitleBoard";
import { SlideSwap } from "../SlideSwap";
import { SubtitlePage, SubtitlePanel, SubtitleWide, type SubtitleTopic } from "../subtitles/SubtitlePanel";
import { prefetchHome } from "../program/prefetch";
import { haptic } from "../touchMotion";
import { translateCopy } from "../translate/copy";
import type { TipId } from "../tour/useTour";
import type { BootstrapResponse, LanguageCode, NowPlayingResponse, OnAirSong, ProgramEntry, ReplayState, StationSummary } from "../types";
import { AboutProgram } from "./AboutProgram";
import { BroadcastLog } from "./BroadcastLog";
import { ChainBar, ChainHeading, chainMeta, ChainQueue, ChainStay, type PlayerChain } from "./ChainPlayer";
import { playerCopy } from "./copy";
import { ChevronIcon, PauseIcon, PlayIcon, StopIcon } from "./icons";
import { chapterTitle, chapterWho } from "./LogPart";
import { PlayerHero, PlayerTopBar, type FavoriteToggle } from "./PlayerHero";
import { programParagraphs, type ProgramText } from "./programText";
import { programLinks } from "./programLinks";
import { ProgressScrubber } from "./ProgressScrubber";
import { RecentSongStrip, SongArt } from "./RecentSongStrip";
import { RegionAreaButtons } from "./RegionAreaButtons";
import { AreaMapSummary, ServiceAreaMap } from "./ServiceAreaMap";
import { clockOf, dayLabel, fractionWithin, isOffAirTitle, minutesUntil, songStamp, songsWithin } from "./time";
import { TransportRow } from "./TransportRow";
import { useProgramDetail } from "./useProgramDetail";
import { useSongsBetween } from "./useSongsBetween";

const NO_TOPICS: readonly Topic[] = [];
const ALL_PREFECTURE_IDS = Array.from({ length: 47 }, (_, index) => `JP${index + 1}`);
/** 拖到离直播点这么近（占节目长度的比例）就当成「回到直播」。 */
const LIVE_EDGE = 0.005;
/** 桌面（两栏起）和三栏的宽度门槛，和 styles.css 一致。 */
const DESKTOP_LAYOUT = "(min-width: 980px)";
const THREE_COLUMN_LAYOUT = "(min-width: 1200px)";
/**
 * 正文区（顶栏以下，含上下内边距 20 + 16）至少这么高时改用方案 C：
 * 三栏在矮窗口里三栏差不多高，最合适；窗口高到舞台卡片下面空出一大截，就换成
 * 「左：卡片 + 简介，右：日志 + 地区」。和 Compose 的 TallLayoutMinHeight 一致。
 */
const TALL_LAYOUT_MIN_HEIGHT = 740 + 36;

export interface PlayerFavorites {
  station: FavoriteToggle;
}

export interface PlayerSubtitles {
  source: Omit<SubtitleSource, "songFor" | "songs" | "onSeek" | "program">;
  /** 手机上的整页字幕开着。放在 App 里，因为手机的返回键要先关它。 */
  pageOpen: boolean;
  setPageOpen: (open: boolean) => void;
}

/** 章节里歌的时刻和播出日志能差这么多：音乐开始前后这么久以内登记的歌，就当是这一首。 */
const SONG_BEFORE_MS = 120_000;
const SONG_AFTER_MS = 30_000;
const SUBTITLE_PAGE_MS = 280;
const PREFETCH_MS = 1_500;
/** 没有章节可以对照时，一首歌登记了这么久以内，才当作「这一刻在放的歌」。 */
const SONG_LENGTH_MS = 5 * 60_000;
/** 谈话章节的开头常常比歌真正放完早一点（量到过 23 秒）：这么久以内，响着的还是前面那首歌。再长就会把栏目的片头音乐也认成它。 */
const SONG_TAIL_MS = 30_000;

/**
 * 从歌的中间开始听时，音乐真正的开头不知道在哪：从 [at] 往前找多久以内登记的歌，才算正在响的这首。
 * - 正在音乐章节里，或者它刚过去（点了紧挨着歌的那段谈话，歌还没放完）：找到那个章节的开头为止；
 * - 没有章节、或者谈话刚开头：一首歌的长度；
 * - 谈话已经说了一会儿：多半是垫乐，不往前认，免得把早就放完的歌当成现在的。
 */
function reachBack(chapters: readonly Chapter[] | null, at: number): number {
  const song = chapters?.filter((item) => item.kind === "music" && item.start <= at && at < item.end + SONG_TAIL_MS).pop();
  if (song != null) return at - song.start + SONG_BEFORE_MS;
  const talk = chapters?.find((item) => at >= item.start && at < item.end);
  return talk != null && at - talk.start > SONG_TAIL_MS ? SONG_BEFORE_MS : SONG_LENGTH_MS;
}

export interface NowPlayingPageProps {
  language: LanguageCode;
  bootstrap: BootstrapResponse | null;
  catalog: StationCatalog | null;
  station: StationSummary | null;
  /** 播放会话或 now-playing 给的当前节目，节目表还没到时先用它。 */
  fallbackProgram: ProgramEntry | null;
  nowPlaying: NowPlayingResponse | null;
  schedulePrograms: readonly ProgramEntry[];
  detailsLoading: boolean;
  detailsError: string | null;
  /** 地图上标成「当前」的地区：正在浏览的地区（电台覆盖时），否则是播放认证用的地区。 */
  currentAreaId: string | null;
  /** 正在回听的节目和位置；null 是直播。 */
  replay: ReplayState | null;
  isPlaying: boolean;
  isLoading: boolean;
  onClose: () => void;
  onTogglePlay: () => void;
  onBrowseArea: (areaId: string) => void;
  onOpenSchedule: () => void;
  /** 从某一档的某个时刻开始回听。为 null 时回听入口画出来但不能用。 */
  onReplay: ((program: ProgramEntry, positionMillis: number, autoPlay: boolean) => void) | null;
  onReturnToLive: () => void;
  /** ☆ 收藏这个台 / 这档节目（第五轮）。没传时不显示。 */
  favorites?: PlayerFavorites | null;
  /** 字幕（beta）：放在舞台卡片下面；手机上可以放大成一页，桌面上可以切到右栏。没打开时为 null。 */
  subtitles?: PlayerSubtitles | null;
  /** 直播时「打开直播字幕」的那一块。 */
  subtitlePrompt?: ReactNode;
  /** 新版导览正在讲进度条：进度条上演示往回拖。 */
  tourDemo?: boolean;
  /** 从朋友的分享链接进来、还没开始放：播放键换成「从 14:46 开始听」，下面写这一刻是什么。 */
  shared?: boolean;
  /** 听完了稍后听里的一档：下面接着放什么。 */
  upNext?: ReactNode;
  /** 正在连着听一个话题：顶栏写话题，进度条一段是一档，下面是后面还有哪几档。 */
  chain?: PlayerChain | null;
  /** 用户自己拖了进度条 / 点了歌旁的 ▶：导览里这一条不用再教。 */
  onTourDone?: (id: TipId) => void;
}

/**
 * 正在播放页。版式见 canvas「方案四 · 日志（第二版）」和「桌面宽屏 · 第三轮」：
 * 手机单列；980–1199px 两栏；≥1200px 窗口矮时三栏，窗口高时方案 C（左：卡片 + 简介，右：日志 + 地区）。
 * 颜色就是模式：直播是蓝色舞台；回听是韓紅花舞台，顶栏右边换成「● 回到直播」。
 */
export function NowPlayingPage({
  language,
  bootstrap,
  catalog,
  station,
  fallbackProgram,
  nowPlaying,
  schedulePrograms,
  detailsLoading,
  detailsError,
  currentAreaId,
  replay,
  isPlaying,
  isLoading,
  onClose,
  onTogglePlay,
  onBrowseArea,
  onOpenSchedule,
  onReplay,
  onReturnToLive,
  favorites = null,
  subtitles = null,
  subtitlePrompt = null,
  tourDemo = false,
  shared = false,
  upNext = null,
  chain = null,
  onTourDone,
}: NowPlayingPageProps) {
  const moments = useMoments();
  const copy = playerCopy(language);
  const nowMillis = useClock(replay != null ? 5_000 : 15_000).getTime();
  const desktop = useMediaQuery(DESKTOP_LAYOUT);
  const threeColumns = useMediaQuery(THREE_COLUMN_LAYOUT);
  const twoColumns = desktop && !threeColumns;
  // 正文区的高度只由窗口决定（页面是整屏高的竖排，正文区占满剩下的），换布局不会反过来改变它。
  const [layoutHeight, layoutRef] = useElementHeight<HTMLDivElement>();
  const tallLayout = threeColumns && layoutHeight >= TALL_LAYOUT_MIN_HEIGHT;
  const programs = useMemo(
    () => [...schedulePrograms].sort((a, b) => a.startAt.localeCompare(b.startAt)),
    [schedulePrograms],
  );
  // 整点换档以后，now-playing 最多要等一分钟才刷新；节目表里有就直接按时间找正在播的那一档。
  const liveProgram = programs.find((program) => isOnAirAt(program, nowMillis))
    ?? nowPlaying?.currentProgram
    ?? fallbackProgram;
  // 从搜索、「我的」进来的回听只带着节目名和时间：节目表里有同一档时用节目表的（有简介、网站）。
  const replayProgram = replay == null
    ? null
    : programs.find((entry) => entry.startAt === replay.program.startAt) ?? replay.program;
  const replayOnAir = replayProgram != null && programStatusAt(replayProgram, nowMillis) === "on-air";
  // 舞台上显示的那一档：回听时是回听的节目，否则是正在播的。
  const program = replayProgram ?? liveProgram;


  // 完整简介（HTML）只在 now-playing 里有；节目表里只有一小段纯文本。
  // 回听的那一档（不是正在播的）单独取完整信息：节目表里只有一小段简介、没有 info。
  // 连着听时一档只放一两分钟，整档的介绍、歌、章节都用不上，不去取；留在这一档以后再取。
  const chained = chain != null;
  const replayDetail = useProgramDetail(
    replay != null && !replayOnAir && !chained ? replay.program.stationId : null,
    replay != null && !replayOnAir && !chained ? replay.program.startAt : null,
  );
  const detailedProgram: ProgramText | null = nowPlaying?.currentProgram != null && program != null
    && nowPlaying.currentProgram.startAt === program.startAt
    ? nowPlaying.currentProgram
    : replayDetail.program ?? program;
  const descriptionLines = useMemo(() => programParagraphs(detailedProgram), [detailedProgram]);

  const liveSongs = useMemo(() => {
    if (liveProgram == null || nowPlaying == null) {
      return [];
    }
    const pool: OnAirSong[] = [
      ...(nowPlaying.currentSong != null ? [nowPlaying.currentSong] : []),
      ...nowPlaying.currentProgramSongs,
      ...nowPlaying.recentSongs,
    ];
    return songsWithin(pool, liveProgram.startAt, liveProgram.endAt);
  }, [liveProgram, nowPlaying]);
  // 回听已经播完的节目：按节目时段取歌；回听正在播的那一档时，歌和直播一样来自 now-playing。
  const fetchedReplaySongs = useSongsBetween(
    replayProgram != null && !replayOnAir && !chained && station != null ? station.id : null,
    replayProgram?.startAt ?? null,
    replayProgram?.endAt ?? null,
  );
  const programSongs = replayProgram == null || replayOnAir ? liveSongs : fetchedReplaySongs ?? [];

  // 回听已经播完的节目：官方章节（谈话、嘉宾、栏目），日志升级成时间轴，进度条按它分段。
  const content = useChapters(replayProgram != null && !replayOnAir && !chained ? replayProgram : null, language, replay?.positionMillis ?? null);
  const chapterAt = (epochMillis: number): Chapter | null =>
    content.chapters?.find((chapter) => epochMillis >= chapter.start && epochMillis < chapter.end) ?? null;

  const start = program == null ? null : parseTokyoCompactTimestamp(program.startAt);
  const end = program == null ? null : parseTokyoCompactTimestamp(program.endAt);
  const span = start != null && end != null && end > start ? end - start : null;
  const timeAt = (fraction: number) => (start ?? 0) + fraction * (span ?? 0);
  const playMillis = replay?.positionMillis ?? nowMillis;
  const songAt = (epochMillis: number): OnAirSong | null => {
    let found: OnAirSong | null = null;
    for (const song of programSongs) {
      const epoch = parseTokyoCompactTimestamp(songStamp(song) ?? "");
      if (epoch != null && epoch <= epochMillis) {
        found = song;
      }
    }
    return found;
  };
  // 舞台底部那首歌：直播时是最近播出的一首；回听时是回听位置正在放的那首。
  const stripSong = replay != null ? songAt(playMillis) : programSongs.length > 0 ? programSongs[programSongs.length - 1] : null;
  const stripStamp = stripSong == null ? null : songStamp(stripSong);

  // 又听到了收藏的歌：记下是哪一期（歌曲卡里「在广播里听到过」）。
  useEffect(() => {
    if (!isPlaying || stripSong == null || program == null) return;
    const heard = heardIn(program, stripStamp);
    if (heard != null) library.noteHeard(stripSong, heard);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isPlaying, stripStamp, stripSong?.title, program?.startAt]);

  // 节目主页要的资料，等播放页滑上来、安静下来以后先取好，点开就是齐的。
  useEffect(() => {
    if (program == null || chained) return;
    const timer = window.setTimeout(() => void prefetchHome(program), PREFETCH_MS);
    return () => window.clearTimeout(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [program?.stationId, program?.startAt, chained]);

  /** 某一刻在放的歌、在聊的事；说不准时为 null。 */
  const aboutAt = (at: number): Moment["about"] => {
    const chapter = chapterAt(at);
    if (chapter != null && chapter.kind !== "music") {
      return { kind: "part", title: chapterTitle(copy, chapter, content.texts.get(chapter.id)), who: chapterWho(copy, chapter), imageUrl: chapter.guestImageUrl, start: chapter.start };
    }
    const song = songAt(at);
    const songStart = song == null ? null : parseTokyoCompactTimestamp(songStamp(song) ?? "");
    return song != null && songStart != null && (chapter != null || at - songStart < SONG_LENGTH_MS) ? { kind: "song", song, start: songStart } : null;
  };

  const todayKey = broadcastDayKeyAt(nowMillis);
  const todayProgramCount = useMemo(() => {
    const today = groupByBroadcastDay(programs).find((day) => day.dayKey === todayKey);
    return today?.programs.filter((item) => !isOffAirTitle(item.title)).length ?? 0;
  }, [todayKey, programs]);

  const nationwide = station != null && catalog != null && catalog.isNationwide(station);
  const areaIds = useMemo(
    () => new Set(station == null ? [] : nationwide ? ALL_PREFECTURE_IDS : station.areaIds),
    [nationwide, station],
  );
  const orderedAreaIds = station == null ? [] : nationwide ? ALL_PREFECTURE_IDS : catalog?.sortedAreaIds(station) ?? station.areaIds;
  const areaName = (areaId: string) => {
    const prefecture = bootstrap?.prefectures.find((item) => item.id === areaId);
    return prefecture ? localizeText(prefecture.names, language) : areaId;
  };
  const subtitle = replay != null ? copy.replay : currentAreaId != null ? areaName(currentAreaId) : null;

  const nowStamp = tokyoCompactTimestamp(new Date(nowMillis));
  const position = program == null ? 0 : fractionWithin(playMillis, program.startAt, program.endAt);
  // 已经播出的部分：直播和回听正在播的那一档，到现在为止；回听已经播完的节目，整档都已播出。
  const available = program == null ? 0 : replay == null || replayOnAir ? fractionWithin(nowMillis, program.startAt, program.endAt) : 1;
  const ticks = program == null
    ? []
    : programSongs
        .map((song) => {
          const epoch = parseTokyoCompactTimestamp(songStamp(song) ?? "");
          return epoch == null ? null : fractionWithin(epoch, program.startAt, program.endAt);
        })
        .filter((value): value is number => value != null);
  const breaks = useMemo(
    () => (content.chapters == null || start == null || span == null
      ? undefined
      : content.chapters.map((chapter) => (chapter.start - start) / span).filter((at) => at > 0.004 && at < 0.996)),
    [content.chapters, span, start],
  );
  const minutesLeft = liveProgram == null ? null : minutesUntil(nowMillis, liveProgram.endAt);
  const meta = chain != null ? chainMeta(chain, language) : program == null
    ? detailsLoading ? t(language, "loadingDetails") : copy.live
    : replay != null
      ? [dayLabel(program.startAt.slice(0, 8), language), `${clockOf(program.startAt)} – ${clockOf(program.endAt)}`, copy.replay].join(" · ")
      : [
          copy.live,
          `${clockOf(program.startAt)} – ${clockOf(program.endAt)}`,
          minutesLeft != null ? copy.remaining(copy.duration(minutesLeft)) : null,
        ].filter(Boolean).join(" · ");
  const playStamp = tokyoCompactTimestamp(new Date(playMillis));
  const leftLabel = replay != null ? clockWithSeconds(playStamp) : `${clockOf(nowStamp)} · ${copy.live}`;

  // 回听入口（REPLAY_UI_ENABLED 打开时才有 onReplay）。
  const canSeek = onReplay != null && program != null && span != null;
  const handleSeek = canSeek
    ? (fraction: number) => {
        onTourDone?.("scrub");
        // 拖到最右边（直播点）就是回到直播；直播时松在原处什么都不做。
        if ((replay == null || replayOnAir) && fraction >= available - LIVE_EDGE) {
          if (replay != null) {
            onReturnToLive();
          }
          return;
        }
        onReplay(program, timeAt(fraction), true);
      }
    : null;
  const describe = (fraction: number) => {
    const at = timeAt(fraction);
    const song = songAt(at);
    const chapter = chapterAt(at);
    const part = chapter != null && chapter.kind !== "music" ? chapterTitle(copy, chapter, content.texts.get(chapter.id)) : null;
    const behind = replay == null || replayOnAir ? Math.max(0, Math.round((nowMillis - at) / 60_000)) : null;
    return (
      <>
        <strong className="tnum">{clockWithSeconds(tokyoCompactTimestamp(new Date(at)))}</strong>
        {part != null ? <span className="clip1">{part}</span> : song != null ? <span className="clip1">{song.title} · {song.artist}</span> : null}
        <span>
          {behind == null
            ? dayLabel(program?.startAt.slice(0, 8) ?? "", language)
            : behind === 0 ? copy.live : copy.behindLive(copy.duration(behind))}
        </span>
      </>
    );
  };
  // 字幕：这一段在聊什么（章节）、这段音乐是哪首歌（播出日志）、点一句跳过去。
  const wideScreen = desktop;
  // 窗口高时左边另有一小块字幕，右栏先放时间轴；窗口矮（笔记本）时没有地方放那一小块，字幕只在这里，所以先放字幕。
  const [pickedTab, setRightTab] = useState<"timeline" | "subtitles" | null>(null);
  const rightTab = pickedTab ?? (tallLayout ? "timeline" : "subtitles");
  // 连着听时右边是后面还有哪几档，字幕放在左边那一小块里。
  const showWide = wideScreen && subtitles != null && !chained && rightTab === "subtitles";
  const songStarts = useMemo(
    () => programSongs.flatMap((song) => {
      const at = parseTokyoCompactTimestamp(songStamp(song) ?? "");
      return at == null ? [] : [{ song, startAt: at }];
    }),
    [programSongs],
  );
  const songFor = useCallback<SubtitleSource["songFor"]>((music, position) => {
    let found: { song: OnAirSong; startAt: number } | null = null;
    const before = music.cutStart ? reachBack(content.chapters, music.start) : SONG_BEFORE_MS;
    for (const item of songStarts) {
      if (item.startAt >= music.start - before && item.startAt <= Math.min(music.end, position + SONG_AFTER_MS)) found = item;
    }
    return found;
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [songStarts, content.chapters]);
  const subtitleSource: SubtitleSource | null = subtitles == null ? null : {
    ...subtitles.source,
    program,
    songFor,
    songs: chained ? "none" : replay != null && !replayOnAir && fetchedReplaySongs == null || replay == null && nowPlaying == null ? "loading" : songStarts.length > 0 ? "some" : "none",
    onSeek: subtitles.source.live || onReplay == null || program == null || start == null || end == null
      ? null
      : (at) => onReplay(program, Math.min(Math.max(at, start), end - 10_000), true),
  };
  const said = useTopicTexts(language, NO_TOPICS, chain?.chain.topic ?? null).said;
  const chainTalk = chain?.chain.items[chain.chain.index] ?? null;
  const chainSaid = chainTalk?.said == null ? null : said(chainTalk.said).text;
  const topicChapter = replay != null ? chapterAt(playMillis) : null;
  const topic: SubtitleTopic | null = chainSaid != null ? { who: "", title: chainSaid, imageUrl: null } : topicChapter == null || topicChapter.kind === "music"
    ? null
    : { who: chapterWho(copy, topicChapter), title: chapterTitle(copy, topicChapter, content.texts.get(topicChapter.id)), imageUrl: topicChapter.guestImageUrl };
  const page = usePresence(subtitles != null && subtitles.pageOpen && !wideScreen, SUBTITLE_PAGE_MS);
  const skip = (seconds: number) => {
    if (onReplay == null || program == null || start == null || end == null) {
      return;
    }
    const target = playMillis + seconds * 1000;
    // 回听正在播的那一档时，前进到快追上直播就直接回到直播。
    if ((replay == null || replayOnAir) && target >= nowMillis - 30_000) {
      if (replay != null) {
        onReturnToLive();
      }
      return;
    }
    onReplay(program, Math.min(Math.max(target, start), end - 10_000), true);
  };

  if (station == null) {
    return (
      <div className="player-page" data-mode={replay != null ? "replay" : "live"}>
        <PlayerTopBar copy={copy} station={station} subtitle={subtitle} onClose={onClose} onReturnToLive={replay != null ? onReturnToLive : null} />
        <p className="player-helper">{t(language, "chooseStation")}</p>
      </div>
    );
  }

  const scrubber = chain != null ? <ChainBar player={chain} positionMillis={playMillis} /> : program != null ? (
    <ProgressScrubber
      position={position}
      available={available}
      ticks={ticks}
      breaks={breaks}
      leftLabel={leftLabel}
      rightLabel={clockOf(program.endAt)}
      label={copy.progressLabel}
      valueText={leftLabel}
      onSeek={handleSeek}
      describe={describe}
      demo={tourDemo}
      program={`${station.id}|${program.startAt}|${replay != null ? "replay" : "live"}`}
    />
  ) : null;

  const openHome = moments == null || program == null || isOffAirTitle(program.title) ? null : () => moments.openProgram(program);
  // 同一套部件，按窗口摆成三栏或方案 C（见 TALL_LAYOUT_MIN_HEIGHT）。
  const hero = (
    <PlayerHero station={station} program={program} meta={meta} onOpenProgram={openHome}>
      {scrubber}
      {shared && replay != null && !isPlaying && !isLoading && moments != null ? (
        <button type="button" className="shared-start tnum" data-press="pill" onClick={onTogglePlay}>
          <PlayIcon size={24} />
          {moments.copy.sharedStart(clockOf(playStamp))}
        </button>
      ) : (
      <TransportRow
        copy={copy}
        replay={replay != null}
        isPlaying={isPlaying}
        isLoading={isLoading}
        onToggle={onTogglePlay}
        onBack={canSeek ? () => (chain != null ? chain.onSkip(-15) : skip(-15)) : null}
        // 前进 30 秒只在回听时有意义（直播已经在最前面）。
        onForward={canSeek && replay != null ? () => (chain != null ? chain.onSkip(30) : skip(30)) : null}
        steps={chain == null ? null : {
          previousLabel: chain.copy.previousProgram,
          nextLabel: chain.copy.nextProgram,
          onPrevious: chain.chain.index > 0 ? () => chain.onJump(chain.chain.index - 1) : null,
          onNext: chain.chain.index < chain.chain.items.length - 1 ? () => chain.onJump(chain.chain.index + 1) : null,
        }}
      />
      )}
      {/* 字幕开着时、从分享链接进来时，歌名在下面那一块里，这里不写第二遍。 */}
      <Reveal show={stripSong != null && subtitles == null && !shared}>
        {stripSong == null ? null : (
          <RecentSongStrip
            song={stripSong}
            heard={program == null ? null : heardIn(program, stripStamp)}
            note={stripStamp == null ? null : replay != null ? copy.from(clockOf(stripStamp)) : copy.airedAt(clockOf(stripStamp))}
          />
        )}
      </Reveal>
    </PlayerHero>
  );
  /** 这个台的节目表、正在播出还没到（出错了就不再等）。 */
  const waiting = nowPlaying == null && detailsError == null;
  const about = chain != null ? <ChainStay player={chain} /> : (
    <AboutProgram
      copy={copy}
      language={language}
      title={program?.title ?? ""}
      text={{
        kind: "about",
        title: program?.title ?? "",
        meta: program == null ? "" : `${dayLabel(program.startAt.slice(0, 8), language)} ${clockOf(program.startAt)}–${clockOf(program.endAt)}`,
        lines: descriptionLines,
        links: programLinks(detailedProgram, { website: copy.website, contact: translateCopy(language).contact }),
      }}
      onOpenHome={openHome}
      pending={replayDetail.loading || (replay == null && waiting)}
    />
  );
  const sharedAbout = shared && replay != null ? aboutAt(playMillis) : null;
  const sharedSection = shared && replay != null && moments != null ? (
    <section className="shared-section">
      <SectionHead title={moments.copy.sharedTitle} />
      {sharedAbout?.kind === "song" ? (
        <div className="shared-song appear">
          <SongArt song={{ ...sharedAbout.song, stampDate: "" }} className="shared-song-art" />
          <span className="shared-song-x">
            <strong className="clip1">{sharedAbout.song.title}</strong>
            <span className="clip1">{sharedAbout.song.artist}</span>
          </span>
          <HeartButton song={sharedAbout.song} heard={program == null ? null : heardIn(program, tokyoCompactTimestamp(new Date(sharedAbout.start)))} />
        </div>
      ) : sharedAbout?.kind === "part" ? (
        <div className="shared-song appear">
          {sharedAbout.imageUrl != null ? <Face name={sharedAbout.who} imageUrl={sharedAbout.imageUrl} className="shared-song-art" /> : null}
          <span className="shared-song-x">
            <strong className="clamp2">{sharedAbout.title}</strong>
            <span className="clip1">{sharedAbout.who}</span>
          </span>
        </div>
      ) : null}
      <p>{moments.copy.sharedIntro}</p>
    </section>
  ) : null;
  // 字幕、直播时的「打开字幕」、接下来放什么：出现、收起、互相换时高度滑过去，下面的慢慢让开。
  const panelHere = subtitleSource != null && !showWide && (!wideScreen || tallLayout || chained);
  const subtitlePanel = (
    <SlideSwap id={upNext != null ? "next" : sharedSection != null ? "shared" : panelHere ? "panel" : subtitleSource == null && subtitlePrompt != null ? "prompt" : ""}>
      {upNext ?? sharedSection ?? (subtitleSource == null ? subtitlePrompt : panelHere ? (
        <SubtitlePanel source={subtitleSource} topic={topic} onExpand={wideScreen && chained ? null : () => (wideScreen ? setRightTab("subtitles") : subtitles?.setPageOpen(true))} />
      ) : null)}
    </SlideSwap>
  );
  const tabs = wideScreen && subtitles != null && !chained ? (
    <div className="log-tabs" role="tablist">
      {(["timeline", "subtitles"] as const).map((value) => (
        <button key={value} type="button" role="tab" aria-selected={rightTab === value} onClick={() => setRightTab(value)}>
          {value === "subtitles" ? copy.subtitlesTab : content.chapters != null ? copy.timelineTab : copy.logTitle}
        </button>
      ))}
    </div>
  ) : null;
  const log = chain != null ? <ChainQueue player={chain} /> : showWide && subtitleSource != null ? (
    <SubtitleWide
      source={subtitleSource}
      compact={!tallLayout}
      head={tabs}
      foot={
        <button type="button" className="log-schedule-link" onClick={onOpenSchedule}>
          <span>{copy.fullSchedule(todayProgramCount)}</span>
          <ChevronIcon direction="right" size={18} />
        </button>
      }
    />
  ) : (
    <>
      {program != null ? (
        <BroadcastLog
          key={station.id}
          copy={copy}
          language={language}
          stationId={station.id}
          programs={programs}
          anchor={program}
          replaying={replay != null}
          anchorSongs={programSongs}
          liveSongs={liveSongs}
          activeSongStamp={replay != null ? stripStamp : null}
          nowMillis={nowMillis}
          todayProgramCount={todayProgramCount}
          columns={tallLayout}
          onPlaySong={onReplay == null
            ? null
            : (songProgram, song) => {
                onTourDone?.("log");
                const epoch = parseTokyoCompactTimestamp(songStamp(song) ?? "");
                if (epoch != null) {
                  onReplay(songProgram, epoch, true);
                }
              }}
          onPlayProgram={onReplay == null
            ? null
            : (logProgram) => {
                onTourDone?.("log");
                const start = parseTokyoCompactTimestamp(logProgram.startAt);
                if (start != null) {
                  onReplay(logProgram, start, true);
                }
              }}
          onPlayAt={onReplay == null
            ? null
            : (logProgram, at) => {
                onTourDone?.("log");
                onReplay(logProgram, at, true);
              }}
          onOpenSchedule={onOpenSchedule}
          content={replay != null && !replayOnAir ? content : null}
          positionMillis={replay != null ? playMillis : null}
          loading={waiting}
          songsLoading={replay != null && !replayOnAir && fetchedReplaySongs == null}
          head={tabs}
        />
      ) : detailsLoading ? (
        <p className="player-helper">{t(language, "loadingDetails")}</p>
      ) : null}
      {detailsError ? <p className="player-helper">{detailsError}</p> : null}
    </>
  );
  const map = (showSummary: boolean) => (
    <ServiceAreaMap
      copy={copy}
      areaIds={areaIds}
      currentAreaId={currentAreaId}
      nationwide={nationwide}
      areaNames={orderedAreaIds.map(areaName)}
      showSummary={showSummary}
    />
  );
  const areaButtons = bootstrap != null ? (
    <RegionAreaButtons
      copy={copy}
      language={language}
      bootstrap={bootstrap}
      areaIds={areaIds}
      currentAreaId={currentAreaId}
      nationwide={nationwide}
      onSelect={onBrowseArea}
    />
  ) : null;
  const areasAside = bootstrap != null ? (
    <aside className="player-areas">
      <h2 className="section-title">{copy.areasTitle}</h2>
      {map(true)}
      {areaButtons}
      <p className="area-note">{copy.mapNote}</p>
    </aside>
  ) : null;

  // 手机上放大的字幕：盖满屏幕，舞台收成一条（节目图、播放键、进度条）。挂在 body 上，不跟着播放页滚。
  const subtitlePage = page.mounted && subtitleSource != null
    ? createPortal(
        <div className="player-page subtitle-layer" data-mode={replay != null ? "replay" : "live"} data-closing={page.closing || undefined}>
          <SubtitlePage
            source={subtitleSource}
            topic={topic}
            stage={
              <div className="subtitle-stage">
                <div className="subtitle-stage-row">
                  <button type="button" className="player-topbar-close" aria-label={subtitleCopy(language).collapse} onClick={() => subtitles?.setPageOpen(false)}>
                    <ChevronIcon direction="down" />
                  </button>
                  {program?.imageUrl ? <img src={program.imageUrl} alt="" referrerPolicy="no-referrer" /> : null}
                  <div className="subtitle-stage-copy">
                    <strong className="clip1">{program?.title ?? station.name}</strong>
                    <span className="clip1 tnum">
                      {[station.name, replay != null && program != null ? `${dayLabel(program.startAt.slice(0, 8), language)} ${copy.replay}` : copy.live].join(" · ")}
                    </span>
                  </div>
                  <button
                    type="button"
                    className={`transport-play ${isLoading ? "loading" : ""}`}
                    data-press="round"
                    aria-label={isLoading ? copy.loading : isPlaying ? (replay != null ? copy.pause : copy.stop) : copy.play}
                    aria-busy={isLoading}
                    disabled={isLoading}
                    onClick={() => {
                      haptic();
                      onTogglePlay();
                    }}
                  >
                    {isLoading ? <span className="transport-spinner" aria-hidden="true" /> : isPlaying ? replay != null ? <PauseIcon /> : <StopIcon /> : <PlayIcon />}
                  </button>
                </div>
                {scrubber}
              </div>
            }
          />
        </div>,
        document.body,
      )
    : null;

  return (
    <div className="player-page" data-mode={replay != null ? "replay" : "live"}>
      {subtitlePage}
      <PlayerTopBar
        copy={copy}
        station={station}
        subtitle={subtitle}
        onClose={onClose}
        onReturnToLive={replay != null ? onReturnToLive : null}
        heading={chain == null ? null : <ChainHeading language={language} player={chain} />}
        favorite={favorites?.station ?? null}
        share={moments == null || program == null || onReplay == null ? null : {
          label: moments.copy.shareMoment,
          onShare: () => {
            // 直播时分享的是此刻，回听时是播到的那一刻。
            const at = replay != null ? replay.positionMillis : Date.now();
            const spoken: Moment["about"] = chainTalk == null || !chained ? null : {
              kind: "part", title: chainSaid ?? program.title, who: chainTalk.performer || program.title, imageUrl: null, start: chainTalk.parts[0].start,
            };
            moments.share({ program, at, about: spoken ?? aboutAt(at) });
          },
        }}
      />

      <div ref={layoutRef} className={`player-layout ${tallLayout ? "tall" : ""}`}>
        {tallLayout ? (
          <>
            {/* 方案 C：左边卡片 + 简介（一起滚动），右边日志占满、地区横排在最底下。 */}
            <div className="player-left">
              {hero}
              {subtitlePanel}
              {about}
            </div>
            <div className="player-right">
              {log}
              {bootstrap != null ? (
                <section className="player-areas-row" aria-label={copy.areasTitle}>
                  {map(false)}
                  <div className="player-areas-info">
                    <h2 className="section-title">{copy.areasTitle}</h2>
                    <AreaMapSummary copy={copy} count={areaIds.size} nationwide={nationwide} />
                    {areaButtons}
                    <p className="area-note">{copy.mapNote}</p>
                  </div>
                </section>
              ) : null}
            </div>
          </>
        ) : twoColumns ? (
          <>
            {/*
              两栏（980–1199px）：卡片下面放不下地图，卡片和可收听地区合成左边一栏。
              卡片整张露在外面、下面露出「可收听地区」标题，地图和按钮往下滚就到（见 styles.css 的 .player-side）。
            */}
            <div className="player-side">
              {hero}
              {areasAside}
            </div>
            <div className="player-main">
              {subtitlePanel}
              {about}
              {log}
            </div>
          </>
        ) : (
          <>
            {hero}
            <div className={`player-main ${chained ? "chain" : ""}`.trim()}>
              {subtitlePanel}
              {about}
              {log}
            </div>
            {chained && !desktop ? null : areasAside}
          </>
        )}
      </div>
    </div>
  );
}

/** HH:mm:ss（回听时的位置精确到秒）。 */
function clockWithSeconds(compact: string): string {
  return compact.length < 14 ? clockOf(compact) : `${compact.slice(8, 10)}:${compact.slice(10, 12)}:${compact.slice(12, 14)}`;
}
