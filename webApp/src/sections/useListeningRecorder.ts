import { useEffect, useRef } from "react";
import { tokyoCompactTimestamp } from "../broadcastDay";
import { historyKey, library, type HistoryEntry } from "../library";
import type { PlaybackState, StationProgramSlot } from "../types";

const SAVE_EVERY_MS = 15_000;

/**
 * 把正在放的东西记进收听记录（「我的」→ 继续收听）。开始出声时记一条；放着的时候每 15 秒更新一次
 * （回听的位置、直播听了多久）；停下、关掉页面时再记一次最后的位置。和 Kotlin 的 ListeningRecorder 同一套规则。
 * [skip]：连着听一个话题时不记——每档只听一两分钟，十几档会把「继续收听」塞满。留在某一档以后照常记。
 */
export function useListeningRecorder(playback: PlaybackState, liveProgram: StationProgramSlot | null, skip = false): void {
  const session = useRef<{ key: string; startedAt: number; savedAt: number; entry: HistoryEntry } | null>(null);

  const station = playback.currentStation;
  const now = Date.now();
  let entry: HistoryEntry | null = null;
  if (station != null && playback.isPlaying && !skip) {
    const replay = playback.replay;
    entry = replay != null
      ? {
          stationId: station.id,
          title: replay.program.title,
          performer: replay.program.performer ?? "",
          imageUrl: replay.program.imageUrl,
          replay: true,
          programStartAt: replay.program.startAt,
          programEndAt: replay.program.endAt,
          positionAt: tokyoCompactTimestamp(new Date(replay.positionMillis)),
          listenedAtMillis: now,
          listenedMillis: 0,
        }
      : {
          stationId: station.id,
          title: liveProgram?.title ?? station.name,
          performer: liveProgram?.performer ?? "",
          imageUrl: liveProgram?.imageUrl ?? null,
          replay: false,
          programStartAt: liveProgram?.startAt ?? null,
          programEndAt: liveProgram?.endAt ?? null,
          positionAt: null,
          listenedAtMillis: now,
          listenedMillis: 0,
        };
  }
  const entryKey = entry == null ? null : historyKey(entry);
  const entryRef = useRef(entry);
  entryRef.current = entry;

  useEffect(() => {
    const at = Date.now();
    const current = session.current;
    const next = entryRef.current;
    const flush = (state: NonNullable<typeof current>) =>
      library.recordListen({ ...state.entry, listenedAtMillis: at, listenedMillis: at - state.startedAt });
    if (next == null || entryKey == null) {
      if (current) flush(current);
      session.current = null;
      return;
    }
    if (current == null || current.key !== entryKey) {
      if (current) flush(current);
      session.current = { key: entryKey, startedAt: at, savedAt: at, entry: next };
      library.recordListen(next);
      return;
    }
    current.entry = next;
    if (at - current.savedAt >= SAVE_EVERY_MS) {
      current.savedAt = at;
      library.recordListen({ ...next, listenedMillis: at - current.startedAt });
    }
  });

  // 关掉标签页、切到后台：记下最后的位置。
  useEffect(() => {
    const handle = () => {
      const current = session.current;
      if (current == null) return;
      const at = Date.now();
      library.recordListen({ ...current.entry, listenedAtMillis: at, listenedMillis: at - current.startedAt });
      current.savedAt = at;
    };
    window.addEventListener("pagehide", handle);
    return () => window.removeEventListener("pagehide", handle);
  }, []);
}
