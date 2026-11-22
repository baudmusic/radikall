import { useEffect, useState } from "react";
import { api } from "../api/client";
import type { OnAirSong } from "../types";
import { songsWithin } from "./time";

/**
 * 某段已经播完的时间里播过的歌（GET /api/stations/:id/songs）。播完的时段不会再变，结果按区间缓存在内存里。
 * 还在加载、或者参数为空时返回 null；失败时返回空数组（日志里就不显示「N 首歌」）。
 */
const cache = new Map<string, Promise<OnAirSong[]>>();

export function useSongsBetween(stationId: string | null, from: string | null, to: string | null): OnAirSong[] | null {
  const key = stationId != null && from != null && to != null ? `${stationId}|${from}|${to}` : null;
  const [state, setState] = useState<{ key: string | null; songs: OnAirSong[] | null }>({ key: null, songs: null });

  useEffect(() => {
    if (key == null || stationId == null || from == null || to == null) {
      return;
    }
    let cancelled = false;
    let request = cache.get(key);
    if (request == null) {
      request = api
        .getSongs(stationId, from, to)
        .then((response) => songsWithin(response.songs, from, to))
        .catch(() => {
          cache.delete(key);
          return [];
        });
      cache.set(key, request);
    }
    void request.then((songs) => {
      if (!cancelled) {
        setState({ key, songs });
      }
    });
    return () => {
      cancelled = true;
    };
  }, [from, key, stationId, to]);

  return state.key === key ? state.songs : null;
}
