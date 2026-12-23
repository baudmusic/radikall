import { useEffect, useState } from "react";
import { slideDone } from "../slide";
import type { OnAirSong } from "../types";
import { songsBetween } from "./songsBetween";

const RETRY_MS = [4_000, 15_000, 60_000];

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
    // 失败了多半是断网：隔一会儿再试，不当作这一档没有歌。
    const load = async (): Promise<OnAirSong[]> => {
      for (const wait of [...RETRY_MS, null]) {
        try {
          return await songsBetween(stationId, from, to);
        } catch {
          if (wait == null || cancelled) break;
          await new Promise((resolve) => window.setTimeout(resolve, wait));
          if (cancelled) break;
        }
      }
      return [];
    };
    void load().then(async (songs) => {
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
