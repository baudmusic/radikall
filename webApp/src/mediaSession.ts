import { useEffect, useRef } from "react";
import { parseTokyoCompactTimestamp } from "./broadcastDay";
import type { PlaybackState, ProgramEntry, StationSummary } from "./types";

/** 不是一档节目、而是一串片段时的进度（毫秒）。 */
export interface MediaTimeline {
  /** 换了一串才变：同一串里换台时，系统控件不重新登记，不会闪一下。 */
  key: string;
  position: number;
  duration: number;
  onSeek: (offset: number) => void;
}

/**
 * 系统媒体控件（锁屏、通知栏、耳机线控、键盘媒体键）：Media Session API。
 *
 * - 标题写节目名，副标题写台名（回听时加「回听」），封面用节目图，没有就用台标。
 * - 播放 / 暂停走和播放键一样的逻辑。
 * - 回听时报告节目长度和位置，系统控件上就有可拖动的进度条；拖动、后退 15 秒、前进 30 秒都重建会话。
 *   直播没有进度可言，清掉位置、不提供拖动。
 *
 * 不支持 Media Session 的浏览器什么都不做。
 */
export function useMediaSession({
  playback,
  liveProgramTitle,
  liveProgramImage,
  replayLabel,
  onToggle,
  onStop,
  onSeek,
  onStep = null,
  timeline = null,
  enabled = true,
}: {
  playback: PlaybackState;
  /** 直播时显示的节目名（播放条上的那一个）。 */
  liveProgramTitle: string | null;
  /** 直播时这一档节目的图；没有时用电台的标志。 */
  liveProgramImage: string | null;
  replayLabel: string;
  onToggle: () => void;
  onStop: () => void;
  /** 回听时跳到节目里的某一刻（毫秒时间戳）。 */
  onSeek: (station: StationSummary, program: ProgramEntry, positionMillis: number) => void;
  /** 连着听时换到上一档（-1）、下一档（1）；平时为 null，锁屏上没有这两个键。 */
  onStep?: ((by: -1 | 1) => void) | null;
  /** 连着听时，系统的进度条是整个话题，快进快退能跨节目；平时为 null，按这一档节目算。 */
  timeline?: MediaTimeline | null;
  /** 在听播客时让给播客的那一套（podcast/PodcastSession.tsx）。 */
  enabled?: boolean;
}): void {
  const supported = enabled && typeof navigator !== "undefined" && "mediaSession" in navigator;
  // 处理函数每次渲染都换，系统那边只注册一次，从 ref 里取最新的。
  const latest = useRef({ playback, onToggle, onStop, onSeek, onStep, timeline });
  latest.current = { playback, onToggle, onStop, onSeek, onStep, timeline };

  const station = playback.currentStation;
  const replay = playback.replay;
  const title = replay?.program.title ?? liveProgramTitle ?? station?.name ?? "";
  const artist = station == null ? "" : replay != null ? `${station.name} · ${replayLabel}` : station.name;
  const artwork = replay?.program.imageUrl ?? liveProgramImage ?? station?.logoUrl ?? null;

  useEffect(() => {
    if (!supported || typeof MediaMetadata === "undefined") {
      return;
    }
    navigator.mediaSession.metadata = station == null
      ? null
      : new MediaMetadata({ title, artist, artwork: artwork == null ? [] : [{ src: artwork }] });
  }, [artist, artwork, station, supported, title]);

  useEffect(() => {
    if (!supported) {
      return;
    }
    // 正在换台、缓冲也算在放：系统控件不要先变成暂停再变回来。
    navigator.mediaSession.playbackState = playback.isPlaying || playback.isLoading ? "playing" : station != null ? "paused" : "none";
  }, [playback.isLoading, playback.isPlaying, station, supported]);

  // 播放 / 暂停 / 停止：只注册一次。
  useEffect(() => {
    if (!supported) {
      return;
    }
    const session = navigator.mediaSession;
    const toggleIfNeeded = (wantPlaying: boolean) => {
      if (latest.current.playback.isPlaying !== wantPlaying) {
        latest.current.onToggle();
      }
    };
    setHandler(session, "play", () => toggleIfNeeded(true));
    setHandler(session, "pause", () => toggleIfNeeded(false));
    setHandler(session, "stop", () => latest.current.onStop());
    return () => {
      setHandler(session, "play", null);
      setHandler(session, "pause", null);
      setHandler(session, "stop", null);
    };
  }, [supported]);

  const stepping = onStep != null;
  useEffect(() => {
    if (!supported || !stepping) {
      return;
    }
    const session = navigator.mediaSession;
    setHandler(session, "previoustrack", () => latest.current.onStep?.(-1));
    setHandler(session, "nexttrack", () => latest.current.onStep?.(1));
    return () => {
      setHandler(session, "previoustrack", null);
      setHandler(session, "nexttrack", null);
    };
  }, [stepping, supported]);

  // 回听时才有进度条和快进快退。
  const replayKey = replay == null ? null : timeline?.key ?? `${replay.program.stationId}|${replay.program.startAt}`;
  useEffect(() => {
    if (!supported || replayKey == null) {
      return;
    }
    const session = navigator.mediaSession;
    const seekBy = (seconds: number) => {
      const line = latest.current.timeline;
      if (line != null) line.onSeek(line.position + seconds * 1000);
      else seekTo((position) => position + seconds * 1000);
    };
    const seekTo = (target: (positionMillis: number, start: number, end: number) => number) => {
      const { playback: current, onSeek: seek } = latest.current;
      const program = current.replay?.program;
      const start = program == null ? null : parseTokyoCompactTimestamp(program.startAt);
      const end = program == null ? null : parseTokyoCompactTimestamp(program.endAt);
      if (current.currentStation == null || program == null || start == null || end == null || current.replay == null) {
        return;
      }
      const position = target(current.replay.positionMillis, start, end);
      seek(current.currentStation, program, Math.min(Math.max(position, start), end - 10_000));
    };
    setHandler(session, "seekto", (details) => {
      if (details.seekTime == null) return;
      const line = latest.current.timeline;
      if (line != null) line.onSeek(details.seekTime * 1000);
      else seekTo((_, start) => start + details.seekTime! * 1000);
    });
    setHandler(session, "seekbackward", (details) => seekBy(-(details.seekOffset ?? 15)));
    setHandler(session, "seekforward", (details) => seekBy(details.seekOffset ?? 30));
    return () => {
      setHandler(session, "seekto", null);
      setHandler(session, "seekbackward", null);
      setHandler(session, "seekforward", null);
      try {
        session.setPositionState?.();
      } catch {
        // 清不掉也无所谓，下一次 setPositionState 会覆盖。
      }
    };
  }, [replayKey, supported]);

  // 回听位置大约每秒更新一次（App 每秒读一次播放器），系统进度条跟着走。
  const startMillis = replay == null ? null : timeline != null ? 0 : parseTokyoCompactTimestamp(replay.program.startAt);
  const endMillis = replay == null ? null : timeline != null ? timeline.duration : parseTokyoCompactTimestamp(replay.program.endAt);
  const positionMillis = timeline?.position ?? replay?.positionMillis ?? null;
  useEffect(() => {
    if (!supported || startMillis == null || endMillis == null || positionMillis == null || endMillis <= startMillis) {
      return;
    }
    const duration = (endMillis - startMillis) / 1000;
    const position = Math.min(Math.max((positionMillis - startMillis) / 1000, 0), duration);
    try {
      navigator.mediaSession.setPositionState?.({ duration, position, playbackRate: 1 });
    } catch {
      // 个别浏览器对数值很挑剔，报告不了就算了。
    }
  }, [endMillis, positionMillis, startMillis, supported]);
}

/** 有的浏览器不支持某些动作（比如 seekto），注册时会抛错，忽略即可。 */
function setHandler(session: MediaSession, action: MediaSessionAction, handler: MediaSessionActionHandler | null): void {
  try {
    session.setActionHandler(action, handler);
  } catch {
    // 不支持这个动作。
  }
}
