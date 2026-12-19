import { useMemo, type ReactNode } from "react";
import { broadcastDayKeyAt, groupByBroadcastDay, parseTokyoCompactTimestamp, programStatusAt, tokyoCompactTimestamp } from "../broadcastDay";
import { useClock, useElementHeight, useMediaQuery } from "../hooks";
import { localizeText, t } from "../i18n";
import type { StationCatalog } from "../stationCatalog";
import type { TipId } from "../tour/useTour";
import type { BootstrapResponse, LanguageCode, NowPlayingResponse, OnAirSong, ProgramEntry, ReplayState, StationSummary } from "../types";
import { AboutProgram } from "./AboutProgram";
import { BroadcastLog } from "./BroadcastLog";
import { playerCopy } from "./copy";
import { PlayerHero, PlayerTopBar, type FavoriteToggle } from "./PlayerHero";
import { programDescriptionBlocks } from "./programText";
import { ProgressScrubber } from "./ProgressScrubber";
import { RecentSongStrip } from "./RecentSongStrip";
import { RegionAreaButtons } from "./RegionAreaButtons";
import { AreaMapSummary, ServiceAreaMap } from "./ServiceAreaMap";
import { clockOf, dayLabel, fractionWithin, isOffAirTitle, minutesUntil, songStamp, songsWithin } from "./time";
import { TransportRow } from "./TransportRow";
import { useProgramDetail } from "./useProgramDetail";
import { useSongsBetween } from "./useSongsBetween";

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
  isProgramSaved: (program: ProgramEntry) => boolean;
  programLabel: string;
  programSavedLabel: string;
  onToggleProgram: (program: ProgramEntry) => void;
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
  /** 字幕（beta，回听时）：放在舞台卡片下面。 */
  subtitlePanel?: ReactNode;
  /** 新版导览正在讲进度条：进度条上演示往回拖。 */
  tourDemo?: boolean;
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
  subtitlePanel = null,
  tourDemo = false,
  onTourDone,
}: NowPlayingPageProps) {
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
  const liveProgram = programs.find((program) => programStatusAt(program, nowMillis) === "on-air")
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
  const replayDetail = useProgramDetail(
    replay != null && !replayOnAir ? replay.program.stationId : null,
    replay != null && !replayOnAir ? replay.program.startAt : null,
  );
  const detailedProgram = nowPlaying?.currentProgram != null && program != null
    && nowPlaying.currentProgram.startAt === program.startAt
    ? nowPlaying.currentProgram
    : replayDetail.program ?? program;
  const descriptionBlocks = useMemo(() => programDescriptionBlocks(detailedProgram), [detailedProgram]);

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
    replayProgram != null && !replayOnAir && station != null ? station.id : null,
    replayProgram?.startAt ?? null,
    replayProgram?.endAt ?? null,
  );
  const programSongs = replayProgram == null || replayOnAir ? liveSongs : fetchedReplaySongs ?? [];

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

  const todayProgramCount = useMemo(() => {
    const todayKey = broadcastDayKeyAt(nowMillis);
    const today = groupByBroadcastDay(programs).find((day) => day.dayKey === todayKey);
    return today?.programs.filter((item) => !isOffAirTitle(item.title)).length ?? 0;
  }, [nowMillis, programs]);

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
  const minutesLeft = liveProgram == null ? null : minutesUntil(nowMillis, liveProgram.endAt);
  const meta = program == null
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
    const behind = replay == null || replayOnAir ? Math.max(0, Math.round((nowMillis - at) / 60_000)) : null;
    return (
      <>
        <strong className="tnum">{clockWithSeconds(tokyoCompactTimestamp(new Date(at)))}</strong>
        {song != null ? <span className="clip1">{song.title} · {song.artist}</span> : null}
        <span>
          {behind == null
            ? dayLabel(program?.startAt.slice(0, 8) ?? "", language)
            : behind === 0 ? copy.live : copy.behindLive(copy.duration(behind))}
        </span>
      </>
    );
  };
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

  // 同一套部件，按窗口摆成三栏或方案 C（见 TALL_LAYOUT_MIN_HEIGHT）。
  const hero = (
    <PlayerHero station={station} program={program} meta={meta}>
      {program != null ? (
        <ProgressScrubber
          position={position}
          available={available}
          ticks={ticks}
          leftLabel={leftLabel}
          rightLabel={clockOf(program.endAt)}
          label={copy.progressLabel}
          valueText={leftLabel}
          onSeek={handleSeek}
          describe={describe}
          demo={tourDemo}
        />
      ) : null}
      <TransportRow
        copy={copy}
        replay={replay != null}
        isPlaying={isPlaying}
        isLoading={isLoading}
        onToggle={onTogglePlay}
        onBack={canSeek ? () => skip(-15) : null}
        // 前进 30 秒只在回听时有意义（直播已经在最前面）。
        onForward={canSeek && replay != null ? () => skip(30) : null}
      />
      {stripSong != null ? (
        <RecentSongStrip
          song={stripSong}
          note={stripStamp == null ? null : replay != null ? copy.from(clockOf(stripStamp)) : copy.airedAt(clockOf(stripStamp))}
        />
      ) : null}
    </PlayerHero>
  );
  const programFavorite: FavoriteToggle | null = favorites != null && program != null
    ? {
        saved: favorites.isProgramSaved(program),
        label: favorites.programLabel,
        savedLabel: favorites.programSavedLabel,
        onToggle: () => favorites.onToggleProgram(program),
      }
    : null;
  const about = <AboutProgram copy={copy} blocks={descriptionBlocks} url={detailedProgram?.url ?? null} favorite={programFavorite} pending={replayDetail.loading} />;
  const log = (
    <>
      {program != null ? (
        <BroadcastLog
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
          onOpenSchedule={onOpenSchedule}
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

  return (
    <div className="player-page" data-mode={replay != null ? "replay" : "live"}>
      <PlayerTopBar
        copy={copy}
        station={station}
        subtitle={subtitle}
        onClose={onClose}
        onReturnToLive={replay != null ? onReturnToLive : null}
        favorite={favorites?.station ?? null}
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
            <div className="player-main">
              {subtitlePanel}
              {about}
              {log}
            </div>
            {areasAside}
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
