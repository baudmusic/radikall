/**
 * 一个地区最近 7 天能回听的节目，按类型分好。用的是整天的节目表（radiko/areaDay.ts，直接问 radiko，不经 Worker），
 * 一天一份、一共八份（今天已经播完的 + 前 7 天）。前几天的不会再变，精简后存在设备上，第二天再打开只取新的一天。
 */
import { broadcastDayKey, broadcastDayKeyAt, isReplayableAt, parseTokyoCompactTimestamp, TIMEFREE_PAST_DAYS } from "../broadcastDay";
import { showTitle } from "../people/people";
import { fetchAreaDay, type AreaDay } from "../radiko/areaDay";
import { seriesKey, type PopularProgram } from "../search/understand";
import { hostOf, typeOf, type Axis } from "./genres";

const DAY_MS = 24 * 60 * 60_000;
/** 同一档节目拆成几段登记时，前一段的结束就是后一段的开始。 */
const JOINED_MS = 60_000;

export interface Airing extends PopularProgram {
  type: string;
  host: string | null;
  /** 去掉期数、时段以后的节目名，归成一档用。每天到手时算好。 */
  name: string;
  series: string;
}

export interface Show {
  key: string;
  title: string;
  /** 最近一期（拆成几段登记的，是第一段）。 */
  latest: PopularProgram;
  type: string;
  host: string | null;
  /** 能回听的有几天的（今天和前 7 天，每周一次的可能正好有两期）。 */
  days: number;
}

const CACHE = "radikall-week-v1";
const kept = new Map<string, readonly Airing[]>();
const running = new Map<string, Promise<readonly Airing[]>>();

/** 现在能回听的那几天，从今天往前数。 */
export const weekDays = (now: number): string[] => Array.from({ length: TIMEFREE_PAST_DAYS + 1 }, (_, index) => broadcastDayKeyAt(now - index * DAY_MS));

const addressOf = (areaId: string, dayKey: string) => `https://radikall.invalid/week/${areaId}/${dayKey}`;

/** 局域网地址（http）和一些隐私模式里没有这个存储，那就每次都取。 */
const openCache = async (): Promise<Cache | null> => ("caches" in window ? window.caches.open(CACHE).catch(() => null) : null);

export function loadDay(areaId: string, dayKey: string): Promise<readonly Airing[]> {
  const key = `${areaId}|${dayKey}`;
  const past = dayKey < broadcastDayKeyAt(Date.now());
  const known = past ? kept.get(key) : undefined;
  if (known != null) return Promise.resolve(known);
  const pending = running.get(key);
  if (pending != null) return pending;
  const task = (async () => {
    const cache = past ? await openCache() : null;
    const saved = await cache?.match(addressOf(areaId, dayKey)).then((response) => response?.json() as Promise<Airing[]> | undefined).catch(() => undefined);
    if (saved != null) {
      kept.set(key, saved);
      return saved;
    }
    const day = await fetchAreaDay(areaId, dayKey);
    const airings = airingsOf(day);
    if (past) {
      kept.set(key, airings);
      void cache?.put(addressOf(areaId, dayKey), new Response(JSON.stringify(airings), { headers: { "content-type": "application/json" } })).then(() => forgetOld(cache)).catch(() => undefined);
    }
    return airings;
  })().finally(() => running.delete(key));
  running.set(key, task);
  return task;
}

const sorted = new WeakMap<AreaDay, readonly Airing[]>();

/** 能回听的节目，标好类型。同一份节目表只整理一次，数据没变时后面都不用重算。 */
function airingsOf(day: AreaDay): readonly Airing[] {
  const known = sorted.get(day);
  if (known != null) return known;
  const airings = [...day.values()].flat().filter((program) => program.timefreeAvailable !== false && !program.offAir).map((program): Airing => {
    const name = plainTitle(program.title);
    return {
      stationId: program.stationId,
      title: program.title,
      performer: program.performer ?? "",
      startAt: program.startAt,
      endAt: program.endAt,
      imageUrl: program.imageUrl,
      type: typeOf(program.typeCode),
      host: hostOf(program.hostCode),
      name,
      series: seriesKey(name),
    };
  });
  sorted.set(day, airings);
  return airings;
}

/** 过了回听期的那几天删掉。 */
async function forgetOld(cache: Cache): Promise<void> {
  const oldest = weekDays(Date.now()).pop() ?? "";
  for (const request of await cache.keys()) {
    if ((request.url.split("/").pop() ?? "") < oldest) await cache.delete(request);
  }
}

/** 节目名后面跟着「11時~11時30分」的，去掉那一段。 */
const plainTitle = (title: string): string => showTitle(title).replace(/\s*\d+時(?:\d+分|半)?\s*[〜~～-]\s*(?:\d+時)?(?:\d+分|半)?$/u, "") || title;

/**
 * 同一个台同一个节目合成一档；同一时刻几个台联播的只留一个台（正在浏览的地区里排前面的那个）。
 * 大家在回听的排最前，其余按最近播出。
 */
export function buildShows(days: readonly (readonly Airing[])[], popular: readonly PopularProgram[], now: number): Show[] {
  const groups = new Map<string, Airing[]>();
  for (const airing of days.flat()) {
    if (!isReplayableAt(airing, now)) continue;
    const key = `${airing.stationId}|${airing.series}`;
    const group = groups.get(key);
    if (group == null) groups.set(key, [airing]);
    else group.push(airing);
  }
  const ranks = new Map<string, number>(popular.map((program, index) => [`${program.stationId}|${seriesKey(plainTitle(program.title))}`, index] as const));
  const rankOf = (key: string) => ranks.get(key) ?? Infinity;
  const shows: Show[] = [];
  const sameTime = new Map<string, number>();
  for (const [key, airings] of groups) {
    airings.sort((a, b) => b.startAt.localeCompare(a.startAt));
    let first = airings[0];
    for (const earlier of airings.slice(1)) {
      const gap = (parseTokyoCompactTimestamp(first.startAt) ?? 0) - (parseTokyoCompactTimestamp(earlier.endAt) ?? 0);
      if (Math.abs(gap) > JOINED_MS || broadcastDayKey(earlier.startAt) !== broadcastDayKey(first.startAt)) break;
      first = earlier;
    }
    const { type, host, name, series, ...latest } = first;
    const show: Show = {
      key,
      title: name,
      latest,
      // 有的只在某一天标了类型。
      type: type !== "other" ? type : airings.find((airing) => airing.type !== "other")?.type ?? type,
      host: host ?? airings.find((airing) => airing.host != null)?.host ?? null,
      days: new Set(airings.map((airing) => broadcastDayKey(airing.startAt))).size,
    };
    const twin = `${series}@${first.startAt}`;
    const at = sameTime.get(twin);
    if (at == null) {
      sameTime.set(twin, shows.length);
      shows.push(show);
    } else if (rankOf(key) < rankOf(shows[at].key)) {
      shows[at] = show;
    }
  }
  return shows.sort((a, b) => {
    const left = rankOf(a.key);
    const right = rankOf(b.key);
    return left !== right ? (left < right ? -1 : 1) : b.latest.startAt.localeCompare(a.latest.startAt);
  });
}

export const idOn = (show: Show, axis: Axis): string | null => (axis === "type" ? show.type : show.host);
export const otherAxis = (axis: Axis): Axis => (axis === "type" ? "host" : "type");
