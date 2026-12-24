/**
 * 飙升榜：radiko 官方的「正在升」的 15 档，全国一份。只给名次，不给涨了多少。
 * 浏览器直接请求，一次就带齐每一档的资料，点开看点时每档再要一个请求。
 */
import { useEffect, useState } from "react";
import { tokyoCompactTimestamp } from "../broadcastDay";
import { CONTENT_BASE, getJson, seedRecord, type RawRecord } from "../chapters/radikoContent";
import type { PopularProgram } from "../search/understand";

interface RawTrend extends RawRecord {
  stationId?: string;
  title?: string;
  endAt?: string;
  imageUrl?: string;
}

const STORAGE_KEY = "radikall.trend.v1";
const FRESH_MS = 30 * 60_000;

let list: PopularProgram[] | null = null;
let fetchedAt = 0;
let running: Promise<PopularProgram[]> | null = null;

/** 上次取到的存在本机：下次打开先显示它，新的到了再换（一样就不动）。 */
function stored(): PopularProgram[] {
  if (list != null) return list;
  try {
    const parsed = JSON.parse(window.localStorage.getItem(STORAGE_KEY) ?? "[]") as PopularProgram[];
    list = Array.isArray(parsed) ? parsed : [];
  } catch {
    list = [];
  }
  return list;
}

function load(): Promise<PopularProgram[]> {
  if (Date.now() - fetchedAt < FRESH_MS) return Promise.resolve(stored());
  running ??= getJson<{ programs?: RawTrend[] }>(`${CONTENT_BASE}/programs/trend/list`)
    .then((body) => {
      const fresh: PopularProgram[] = [];
      for (const program of body?.programs ?? []) {
        if (!program.stationId || !program.title || !program.startAt || !program.endAt) continue;
        const startAt = tokyoCompactTimestamp(new Date(program.startAt));
        seedRecord(program.stationId, startAt, program);
        fresh.push({
          stationId: program.stationId,
          title: program.title.replace(/[\s\u3000]+/gu, " ").trim(),
          performer: (program.performer ?? "").replace(/[\s\u3000]+/gu, " ").trim(),
          startAt,
          endAt: tokyoCompactTimestamp(new Date(program.endAt)),
          imageUrl: program.imageUrl || null,
        });
      }
      if (fresh.length === 0) return stored();
      fetchedAt = Date.now();
      list = fresh;
      try {
        window.localStorage.setItem(STORAGE_KEY, JSON.stringify(fresh));
      } catch {
        // 存不进去也没关系。
      }
      return fresh;
    })
    .finally(() => {
      running = null;
    });
  return running;
}

/** [active] 变成 true（打开发现页）时看一次要不要更新。 */
export function useTrend(enabled: boolean, active: boolean): PopularProgram[] {
  const [shown, setShown] = useState(stored);
  useEffect(() => {
    if (!enabled) return;
    let cancelled = false;
    load().then((fresh) => {
      if (!cancelled) setShown((previous) => (JSON.stringify(previous) === JSON.stringify(fresh) ? previous : fresh));
    }, () => undefined);
    return () => {
      cancelled = true;
    };
  }, [enabled, active]);
  return shown;
}
