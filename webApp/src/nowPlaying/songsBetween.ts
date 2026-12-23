import { api } from "../api/client";
import { parseTokyoCompactTimestamp } from "../broadcastDay";
import type { OnAirSong } from "../types";
import { songsWithin } from "./time";

/**
 * 某段时间里播过的歌（GET /api/stations/:id/songs）。Worker 每天的请求次数有上限，所以：
 * - 播完的时段不会再变，按区间记在内存里，播出日志、播放页、字幕共用；
 * - 日志一次要好几档节目，同一时刻要的合成一段去取（接口最多一次 24 小时，实测一整天的歌不会被截断）。
 */
const cache = new Map<string, Promise<OnAirSong[]>>();
const waiting = new Map<string, Wanted[]>();

const TOGETHER_MS = 30;
const MAX_SPAN_MS = 24 * 60 * 60_000;

interface Wanted {
  from: string;
  to: string;
  resolve: (songs: OnAirSong[]) => void;
  reject: (error: unknown) => void;
}

export function songsBetween(stationId: string, from: string, to: string): Promise<OnAirSong[]> {
  const key = `${stationId}|${from}|${to}`;
  const cached = cache.get(key);
  if (cached != null) return cached;
  const request = new Promise<OnAirSong[]>((resolve, reject) => {
    const queue = waiting.get(stationId);
    if (queue != null) {
      queue.push({ from, to, resolve, reject });
      return;
    }
    waiting.set(stationId, [{ from, to, resolve, reject }]);
    window.setTimeout(() => {
      const wanted = waiting.get(stationId) ?? [];
      waiting.delete(stationId);
      for (const group of together(wanted)) void fetchTogether(stationId, group);
    }, TOGETHER_MS);
  });
  // 还没播完的时段以后会多出歌来，不记。
  if ((parseTokyoCompactTimestamp(to) ?? Infinity) <= Date.now()) {
    cache.set(key, request);
    request.catch(() => cache.delete(key));
  }
  return request;
}

/** 按时间排好，每组从头到尾不超过 24 小时。 */
function together(wanted: Wanted[]): Wanted[][] {
  const groups: Wanted[][] = [];
  let groupStart = 0;
  for (const item of [...wanted].sort((a, b) => a.from.localeCompare(b.from))) {
    const end = parseTokyoCompactTimestamp(item.to) ?? Infinity;
    const group = groups[groups.length - 1];
    if (group != null && end - groupStart <= MAX_SPAN_MS) {
      group.push(item);
    } else {
      groups.push([item]);
      groupStart = parseTokyoCompactTimestamp(item.from) ?? -Infinity;
    }
  }
  return groups;
}

async function fetchTogether(stationId: string, group: Wanted[]): Promise<void> {
  try {
    const to = group.reduce((latest, item) => (item.to > latest ? item.to : latest), group[0].to);
    const { songs } = await api.getSongs(stationId, group[0].from, to);
    for (const item of group) item.resolve(songsWithin(songs, item.from, item.to));
  } catch (error) {
    for (const item of group) item.reject(error);
  }
}
