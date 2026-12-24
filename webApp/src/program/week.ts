import { useEffect, useState } from "react";
import { api } from "../api/client";
import { broadcastClock, broadcastDayKey, programStatusAt } from "../broadcastDay";
import type { LibraryCopy } from "../libraryCopy";
import { weekdayOf } from "../nowPlaying/time";
import { seriesKey } from "../search/understand";
import type { LanguageCode, ProgramEntry } from "../types";

/** 从哪一档打开的节目主页（搜索结果、排行、收藏的节目、提醒、播放页）。 */
export interface DetailTarget {
  stationId: string;
  title: string;
  performer: string;
  startAt: string;
  endAt: string;
  imageUrl: string | null;
}

/** 节目表一天里很少变，而且只能经 Worker 取（直接取要大八倍）：一小时内不再取。 */
const SCHEDULE_TTL_MS = 60 * 60_000;
const scheduleCache = new Map<string, { at: number; programs: ProgramEntry[] }>();

/** 一个台过去 7 天 + 之后几天的节目表（和播放页同一个接口）；一小时内重复打开不再取。 */
export async function stationWeek(stationId: string): Promise<ProgramEntry[]> {
  const hit = scheduleCache.get(stationId);
  if (hit != null && Date.now() - hit.at < SCHEDULE_TTL_MS) return hit.programs;
  const { weeklyPrograms } = await api.getSchedule(stationId);
  scheduleCache.set(stationId, { at: Date.now(), programs: weeklyPrograms });
  return weeklyPrograms;
}

/** 播放页已经取到的节目表，这里直接用，不再请求一次。 */
export function rememberWeek(stationId: string, programs: ProgramEntry[]): void {
  scheduleCache.set(stationId, { at: Date.now(), programs });
}

/** 已经在手上的节目表；没有、过期了是 null。 */
export function peekWeek(stationId: string): ProgramEntry[] | null {
  const hit = scheduleCache.get(stationId);
  return hit != null && Date.now() - hit.at < SCHEDULE_TTL_MS ? hit.programs : null;
}

/** 节目主页先列这么多期。 */
export const SHOWN_EPISODES = 7;

/** 一档节目在节目表里的每一次播出，分好哪些还没播、哪些播过了。 */
export function sortAirings(programs: readonly ProgramEntry[], title: string, now: number) {
  const key = seriesKey(title);
  const airings = programs.filter((program) => seriesKey(program.title) === key).sort((a, b) => b.startAt.localeCompare(a.startAt));
  const statusOf = (program: ProgramEntry) => programStatusAt(program, now);
  const onAir = airings.find((program) => statusOf(program) === "on-air") ?? null;
  const upcoming = airings.filter((program) => statusOf(program) === "upcoming").reverse();
  const past = airings.filter((program) => statusOf(program) === "replayable" || statusOf(program) === "not-replayable");
  const latest = past.find((program) => statusOf(program) === "replayable") ?? null;
  return {
    airings,
    onAir,
    upcoming,
    past,
    /** 最近能回听的一期。 */
    latest,
    /** 拿哪一次来说「每周几、几点」。 */
    ref: upcoming[0] ?? onAir ?? latest ?? past[0] ?? null,
    /** 「每一期」里列的。 */
    episodes: [...(onAir ? [onAir] : []), ...past],
  };
}

export function useStationWeek(stationId: string | null): { programs: ProgramEntry[] | null; failed: boolean } {
  const cached = stationId != null ? scheduleCache.get(stationId) : undefined;
  const fresh = cached != null && Date.now() - cached.at < SCHEDULE_TTL_MS ? cached.programs : null;
  const [state, setState] = useState<{ id: string | null; programs: ProgramEntry[] | null; failed: boolean }>({ id: stationId, programs: fresh, failed: false });
  useEffect(() => {
    if (stationId == null) return;
    const hit = scheduleCache.get(stationId);
    if (hit != null && Date.now() - hit.at < SCHEDULE_TTL_MS) {
      setState({ id: stationId, programs: hit.programs, failed: false });
      return;
    }
    setState({ id: stationId, programs: null, failed: false });
    let cancelled = false;
    stationWeek(stationId)
      .then((programs) => {
        if (!cancelled) setState({ id: stationId, programs, failed: false });
      })
      .catch(() => {
        if (!cancelled) setState({ id: stationId, programs: null, failed: true });
      });
    return () => {
      cancelled = true;
    };
  }, [stationId]);
  return state.id === stationId ? { programs: state.programs, failed: state.failed } : { programs: fresh, failed: false };
}

/** 「周一至周四 22:00–24:00」「每周日 14:00–14:55」：同一时刻开始的几次播出按星期写；不规律时为 null。 */
export function weeklySlot(
  copy: LibraryCopy,
  language: LanguageCode,
  airings: readonly { startAt: string }[],
  ref: { startAt: string; endAt: string },
): string | null {
  const refDay = broadcastDayKey(ref.startAt);
  const start = broadcastClock(ref.startAt, refDay);
  const end = broadcastClock(ref.endAt, refDay);
  const sameSlot = airings.filter((it) => broadcastClock(it.startAt) === start);
  const days = [...new Set(sameSlot.map((it) => broadcastDayKey(it.startAt)))];
  // 星期几（周一 = 0）。
  const weekdays = [...new Set(days.map((key) => (new Date(Date.UTC(+key.slice(0, 4), +key.slice(4, 6) - 1, +key.slice(6, 8))).getUTCDay() + 6) % 7))].sort((a, b) => a - b);
  if (weekdays.length === 0) return null;
  // 找一个这周的星期几对应的日期，拿来让 Intl 写星期的名字。
  const sample = (weekday: number) => {
    const base = new Date(Date.UTC(2026, 10, 23 + weekday)); // 2026-11-23 是周一
    return `${base.getUTCFullYear()}${String(base.getUTCMonth() + 1).padStart(2, "0")}${String(base.getUTCDate()).padStart(2, "0")}`;
  };
  const name = (weekday: number) => {
    const text = weekdayOf(sample(weekday), language);
    return language === "ja" || language === "ko" ? text.replace(/[曜요일]+$/u, "") : text;
  };
  const time = `${start}–${end}`;
  if (weekdays.length === 1) return copy.weeklyAt(name(weekdays[0]), time);
  const consecutive = weekdays.every((day, index) => index === 0 || day === weekdays[index - 1] + 1);
  const label = consecutive && weekdays.length >= 3
    ? copy.weekdayRange(name(weekdays[0]), name(weekdays[weekdays.length - 1]))
    : copy.weekdayList(weekdays.map(name));
  return `${label} ${time}`;
}

