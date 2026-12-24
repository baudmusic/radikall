import { useCallback, useEffect, useMemo, useState } from "react";
import { fetchAreaDay, peekAreaDay, type AreaDay } from "../radiko/areaDay";

export interface AreaDays {
  /** 已经到手的地区合在一起。 */
  day: AreaDay;
  /** 还有地区没到。 */
  loading: boolean;
  /** 有地区没拿到。 */
  failed: boolean;
  retry: () => void;
}

const NOTHING: AreaDay = new Map();

/** 几个地区同一天的节目表。看过的马上就有；哪个地区先到先画哪个。 */
export function useAreaDays(areaIds: readonly string[], dayKey: string): AreaDays {
  const wanted = areaIds.join("|");
  const [attempt, setAttempt] = useState(0);
  const [arrived, setArrived] = useState<{ key: string; days: ReadonlyMap<string, AreaDay>; failed: boolean }>({ key: "", days: new Map(), failed: false });
  const key = `${wanted}@${dayKey}`;

  useEffect(() => {
    let cancelled = false;
    const load = () => {
      for (const areaId of wanted.split("|").filter((id) => id !== "")) {
        fetchAreaDay(areaId, dayKey).then(
          (day) => {
            if (cancelled) return;
            setArrived((previous) => {
              const same = previous.key === key;
              if (same && previous.days.get(areaId) === day) return previous;
              return { key, days: new Map([...(same ? previous.days : []), [areaId, day]]), failed: same && previous.failed };
            });
          },
          () => {
            if (cancelled) return;
            setArrived((previous) => ({ key, days: previous.key === key ? previous.days : new Map(), failed: true }));
          },
        );
      }
    };
    setArrived((previous) => (previous.key === key ? { ...previous, failed: false } : previous));
    load();
    // 放在后台很久再回来：过了时效的重新取一份（areaDay.ts 里判断），没过的不发请求。
    const handleVisible = () => {
      if (document.visibilityState === "visible") load();
    };
    document.addEventListener("visibilitychange", handleVisible);
    return () => {
      cancelled = true;
      document.removeEventListener("visibilitychange", handleVisible);
    };
  }, [wanted, dayKey, key, attempt]);

  const retry = useCallback(() => setAttempt((value) => value + 1), []);
  return useMemo(() => {
    const ids = wanted.split("|").filter((id) => id !== "");
    const days = ids.map((id) => (arrived.key === key ? arrived.days.get(id) : undefined) ?? peekAreaDay(id, dayKey));
    const ready = days.filter((day): day is AreaDay => day != null);
    const failed = arrived.key === key && arrived.failed && ready.length < ids.length;
    return {
      day: ready.length === 0 ? NOTHING : ready.length === 1 ? ready[0] : new Map(ready.flatMap((day) => [...day])),
      loading: !failed && ready.length < ids.length,
      failed,
      retry,
    };
  }, [arrived, dayKey, key, retry, wanted]);
}
