import { useCallback, useEffect, useMemo, useState } from "react";
import { broadcastDayKeyAt } from "../broadcastDay";
import type { PopularProgram } from "../search/understand";
import { buildShows, loadDay, weekDays, type Airing, type Show } from "./shows";

export interface Shows {
  /** 还没到手时为 null。 */
  shows: readonly Show[] | null;
  loading: boolean;
  failed: boolean;
  retry: () => void;
}

/** 八天的一起取，一般一秒左右；网慢的时候等到这么久，先列出已经到的。 */
const WAIT_MS = 3_000;

/** 一个地区这 7 天的节目。[wanted] 之前一个请求都不发：点了某一类才取。 */
export function useShows(areaId: string, wanted: boolean, popular: readonly PopularProgram[], now: number): Shows {
  const today = broadcastDayKeyAt(now);
  const key = `${areaId}@${today}`;
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState<{ key: string; days: readonly (readonly Airing[])[]; done: boolean; failed: boolean } | null>(null);

  useEffect(() => {
    if (!wanted) return;
    let cancelled = false;
    let timer = 0;
    const keys = weekDays(Date.now());
    const arrived = new Map<string, readonly Airing[]>();
    let left = keys.length;
    let late = false;
    const show = (done: boolean) => {
      if (cancelled) return;
      const days = keys.flatMap((day) => arrived.get(day) == null ? [] : [arrived.get(day)!]);
      setState((previous) => {
        // 又打开一次、东西没变：还用原来那份，名单不重新合并。
        const same = previous?.key === key && previous.days.length === days.length && previous.days.every((day, index) => day === days[index]);
        return { key, days: same ? previous.days : days, done, failed: done && days.length === 0 };
      });
    };
    setState((previous) => (previous?.key === key ? { ...previous, failed: false } : null));
    timer = window.setTimeout(() => {
      late = true;
      if (arrived.size > 0) show(false);
    }, WAIT_MS);
    for (const day of keys) {
      loadDay(areaId, day).then((airings) => arrived.set(day, airings), () => undefined).then(() => {
        left -= 1;
        if (left === 0) {
          window.clearTimeout(timer);
          show(true);
        } else if (late && arrived.size > 0) {
          show(false);
        }
      });
    }
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [areaId, attempt, key, wanted]);

  const ready = state?.key === key ? state : null;
  const days = ready?.days;
  // 今天的节目一档一档播完，按分钟重算没有意义：换了数据或者过了一天才重新合并。
  const shows = useMemo(() => (days == null || days.length === 0 ? null : buildShows(days, popular, Date.now())), [days, popular]);
  const retry = useCallback(() => setAttempt((value) => value + 1), []);
  return { shows, loading: wanted && (ready == null || !ready.done), failed: ready?.failed ?? false, retry };
}
