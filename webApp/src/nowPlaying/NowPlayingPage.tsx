import { useMemo } from "react";
import { broadcastDayKeyAt, groupByBroadcastDay, parseTokyoCompactTimestamp, programStatusAt, tokyoCompactTimestamp } from "../broadcastDay";
import { useClock } from "../hooks";
import { localizeText, t } from "../i18n";
import type { StationCatalog } from "../stationCatalog";
import type { BootstrapResponse, LanguageCode, NowPlayingResponse, OnAirSong, ProgramEntry, StationSummary } from "../types";
import { AboutProgram } from "./AboutProgram";
import { BroadcastLog } from "./BroadcastLog";
import { playerCopy } from "./copy";
import { PlayerHero, PlayerTopBar } from "./PlayerHero";
import { programDescriptionBlocks } from "./programText";
import { ProgressScrubber } from "./ProgressScrubber";
import { RecentSongStrip } from "./RecentSongStrip";
import { RegionAreaButtons } from "./RegionAreaButtons";
import { ServiceAreaMap } from "./ServiceAreaMap";
import { clockOf, fractionWithin, isOffAirTitle, minutesUntil, songStamp, songsWithin } from "./time";
import { TransportRow } from "./TransportRow";

const ALL_PREFECTURE_IDS = Array.from({ length: 47 }, (_, index) => `JP${index + 1}`);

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
  isPlaying: boolean;
  isLoading: boolean;
  onClose: () => void;
  onTogglePlay: () => void;
  onBrowseArea: (areaId: string) => void;
  onOpenSchedule: () => void;
}

/** 正在播放页（直播状态）。版式见 canvas「方案四 · 日志（第二版）」：手机单列，桌面 ≥980px 三栏。 */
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
  isPlaying,
  isLoading,
  onClose,
  onTogglePlay,
  onBrowseArea,
  onOpenSchedule,
}: NowPlayingPageProps) {
  const copy = playerCopy(language);
  const nowMillis = useClock(15_000).getTime();
  const programs = useMemo(
    () => [...schedulePrograms].sort((a, b) => a.startAt.localeCompare(b.startAt)),
    [schedulePrograms],
  );
  // 整点换档以后，now-playing 最多要等一分钟才刷新；节目表里有就直接按时间找正在播的那一档。
  const liveProgram = programs.find((program) => programStatusAt(program, nowMillis) === "on-air")
    ?? nowPlaying?.currentProgram
    ?? fallbackProgram;
  // 完整简介（HTML）只在 now-playing 里有；节目表里只有一小段纯文本。
  const detailedProgram = nowPlaying?.currentProgram != null && liveProgram != null
    && nowPlaying.currentProgram.startAt === liveProgram.startAt
    ? nowPlaying.currentProgram
    : liveProgram;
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
  const latestSong = liveSongs.length > 0 ? liveSongs[liveSongs.length - 1] : null;

  const todayProgramCount = useMemo(() => {
    const todayKey = broadcastDayKeyAt(nowMillis);
    const today = groupByBroadcastDay(programs).find((day) => day.dayKey === todayKey);
    return today?.programs.filter((program) => !isOffAirTitle(program.title)).length ?? 0;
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
  const subtitle = currentAreaId != null ? areaName(currentAreaId) : null;

  const nowStamp = tokyoCompactTimestamp(new Date(nowMillis));
  const position = liveProgram == null ? 0 : fractionWithin(nowMillis, liveProgram.startAt, liveProgram.endAt);
  const ticks = liveProgram == null
    ? []
    : liveSongs
        .map((song) => {
          const stamp = songStamp(song);
          const epoch = stamp == null ? null : parseTokyoCompactTimestamp(stamp);
          return epoch == null ? null : fractionWithin(epoch, liveProgram.startAt, liveProgram.endAt);
        })
        .filter((value): value is number => value != null);
  const minutesLeft = liveProgram == null ? null : minutesUntil(nowMillis, liveProgram.endAt);
  const meta = liveProgram == null
    ? detailsLoading ? t(language, "loadingDetails") : copy.live
    : [
        copy.live,
        `${clockOf(liveProgram.startAt)} – ${clockOf(liveProgram.endAt)}`,
        minutesLeft != null ? copy.remaining(copy.duration(minutesLeft)) : null,
      ].filter(Boolean).join(" · ");

  return (
    <div className="player-page" data-mode="live">
      <PlayerTopBar copy={copy} station={station} subtitle={subtitle} onClose={onClose} onReturnToLive={null} />

      {station == null ? (
        <p className="player-helper">{t(language, "chooseStation")}</p>
      ) : (
        <div className="player-layout">
          <PlayerHero station={station} program={liveProgram} meta={meta}>
            {liveProgram != null ? (
              <ProgressScrubber
                position={position}
                available={position}
                ticks={ticks}
                leftLabel={`${clockOf(nowStamp)} · ${copy.live}`}
                rightLabel={clockOf(liveProgram.endAt)}
                label={copy.progressLabel}
                valueText={`${clockOf(nowStamp)} · ${copy.live}`}
                onSeek={null}
              />
            ) : null}
            <TransportRow
              copy={copy}
              isPlaying={isPlaying}
              isLoading={isLoading}
              onToggle={onTogglePlay}
              // 后退 15 秒会进入回听，前进 30 秒在直播时没有意义；第 4 步接上回听后再打开。
              onBack={null}
              onForward={null}
            />
            {latestSong != null ? <RecentSongStrip song={latestSong} copy={copy} /> : null}
          </PlayerHero>

          <div className="player-main">
            <AboutProgram copy={copy} blocks={descriptionBlocks} url={detailedProgram?.url ?? null} />
            {liveProgram != null ? (
              <BroadcastLog
                copy={copy}
                language={language}
                stationId={station.id}
                programs={programs}
                liveProgram={liveProgram}
                liveSongs={liveSongs}
                nowMillis={nowMillis}
                todayProgramCount={todayProgramCount}
                onPlaySong={null}
                onOpenSchedule={onOpenSchedule}
              />
            ) : detailsLoading ? (
              <p className="player-helper">{t(language, "loadingDetails")}</p>
            ) : null}
            {detailsError ? <p className="player-helper">{detailsError}</p> : null}
          </div>

          {bootstrap != null ? (
            <aside className="player-areas">
              <h2 className="section-title">{copy.areasTitle}</h2>
              <ServiceAreaMap
                copy={copy}
                areaIds={areaIds}
                currentAreaId={currentAreaId}
                nationwide={nationwide}
                areaNames={orderedAreaIds.map(areaName)}
              />
              <RegionAreaButtons
                copy={copy}
                language={language}
                bootstrap={bootstrap}
                areaIds={areaIds}
                currentAreaId={currentAreaId}
                nationwide={nationwide}
                onSelect={onBrowseArea}
              />
              <p className="area-note">{copy.mapNote}</p>
            </aside>
          ) : null}
        </div>
      )}
    </div>
  );
}
