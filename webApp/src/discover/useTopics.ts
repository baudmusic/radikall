import { useEffect, useState } from "react";
import { loadTopics, peekTopics, type TopicDay } from "./topics";

export interface Topics {
  day: TopicDay | null;
  /** 问过了：有就是有，没有就是真的没有。 */
  settled: boolean;
}

/** 一个地区的今日话题。[active]：打开着发现页才去取（第一次要几十个请求），手上有当天的就先用。 */
export function useTopics(areaId: string, active: boolean): Topics {
  const [state, setState] = useState<{ areaId: string } & Topics>(() => ({ areaId, day: peekTopics(areaId), settled: false }));
  useEffect(() => {
    if (!active) return;
    let cancelled = false;
    loadTopics(areaId).then((day) => {
      if (!cancelled) setState({ areaId, day: day ?? peekTopics(areaId), settled: true });
    });
    return () => {
      cancelled = true;
    };
  }, [active, areaId]);
  return state.areaId === areaId ? state : { day: peekTopics(areaId), settled: false };
}
