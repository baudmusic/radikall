import { useEffect, useState } from "react";
import { slideDone } from "../slide";
import type { OnAirSong } from "../types";
import { songsBetween } from "./songsBetween";

/**
 * 某段已经播完的时间里播过的歌。还在加载、或者参数为空时返回 null；失败时返回空数组（日志里就不显示「N 首歌」）。
 */
export function useSongsBetween(stationId: string | null, from: string | null, to: string | null): OnAirSong[] | null {
  const key = stationId != null && from != null && to != null ? `${stationId}|${from}|${to}` : null;
  const [state, setState] = useState<{ key: string | null; songs: OnAirSong[] | null }>({ key: null, songs: null });

  useEffect(() => {
    if (key == null || stationId == null || from == null || to == null) {
      return;
    }
    let cancelled = false;
    void songsBetween(stationId, from, to)
      .catch(() => [])
      .then(async (songs: OnAirSong[]) => {
        await slideDone();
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
