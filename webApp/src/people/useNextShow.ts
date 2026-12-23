import { useEffect, useState } from "react";
import { programStatusAt, tokyoCompactTimestamp } from "../broadcastDay";
import { fetchShows } from "./people";

const NO_STATIONS = new Set<string>();

/** 这个人下一次出演的开始时刻（正在播的也算）；还没取到、没有时为 null。 */
export function useNextShow(name: string, now: number): string | null {
  const [starts, setStarts] = useState<Array<{ startAt: string; endAt: string }>>([]);
  useEffect(() => {
    let cancelled = false;
    fetchShows(name, NO_STATIONS).then(
      (shows) => {
        if (!cancelled) setStarts(shows.flatMap((show) => show.airings).sort((a, b) => a.startAt.localeCompare(b.startAt)));
      },
      () => undefined,
    );
    return () => {
      cancelled = true;
    };
  }, [name]);
  const next = starts.find((airing) => programStatusAt(airing, now) === "upcoming" || programStatusAt(airing, now) === "on-air");
  return next == null || next.startAt < tokyoCompactTimestamp(new Date(now - 86_400_000)) ? null : next.startAt;
}
