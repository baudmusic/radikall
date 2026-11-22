import { broadcastClock, parseTokyoCompactTimestamp } from "../broadcastDay";
import { isOffAirTitle } from "../nowPlaying/time";
import type { ProgramEntry } from "../types";

/** 节目表里的一行：一档节目，或者合并起来的一段停播。 */
export type ScheduleItem =
  | { kind: "program"; program: ProgramEntry }
  | { kind: "off-air"; startAt: string; endAt: string };

/**
 * 一个播出日的节目整理成行：连续的「放送休止」和节目之间的空档合成一行「停播」。
 * 播出日开头、结尾的空档不画（radiko 的节目表本来就从 05:00 排到 29:00）。
 */
export function scheduleItems(programs: readonly ProgramEntry[]): ScheduleItem[] {
  const items: ScheduleItem[] = [];
  let previousEnd: string | null = null;
  for (const program of programs) {
    if (previousEnd != null && program.startAt > previousEnd) {
      pushOffAir(items, previousEnd, program.startAt);
    }
    if (isOffAirTitle(program.title)) {
      pushOffAir(items, program.startAt, program.endAt);
    } else {
      items.push({ kind: "program", program });
    }
    if (previousEnd == null || program.endAt > previousEnd) {
      previousEnd = program.endAt;
    }
  }
  return items;
}

function pushOffAir(items: ScheduleItem[], startAt: string, endAt: string): void {
  const last = items[items.length - 1];
  if (last?.kind === "off-air" && last.endAt >= startAt) {
    if (endAt > last.endAt) {
      last.endAt = endAt;
    }
    return;
  }
  items.push({ kind: "off-air", startAt, endAt });
}

export function itemStart(item: ScheduleItem): string {
  return item.kind === "program" ? item.program.startAt : item.startAt;
}

export function itemEnd(item: ScheduleItem): string {
  return item.kind === "program" ? item.program.endAt : item.endAt;
}

/** 在播出日里的小时数（05–28），用来分「早上 / 白天 / 晚上 / 深夜」。 */
export function broadcastHour(compact: string, dayKey: string): number {
  return Number(broadcastClock(compact, dayKey).slice(0, 2));
}

/** 播出日 05:00 的时间戳。 */
export function broadcastDayStartMillis(dayKey: string): number {
  return parseTokyoCompactTimestamp(`${dayKey}050000`) ?? 0;
}
