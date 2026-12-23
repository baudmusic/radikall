/*
 * radiko 的「播出日」：从东京时间 05:00 到次日 05:00。
 *
 * - 节目表按播出日分天，深夜的节目写成 24:00、25:00……（和 radiko、各电台官网的节目表一致）。
 * - 回听期限也按播出日整天算：今天和往前 7 个播出日都能听，更早的 radiko 返回 403
 *   （实测，见 docs/timefree-feasibility.md 第 3 节）。
 *
 * 时刻都用 radiko 的 yyyyMMddHHmmss（东京时间）。日本没有夏令时，按固定 +9 小时计算即可。
 * 这个文件网页和 Worker 都会用，不要引入 React 或浏览器专用的东西。
 * 原生端 shared/.../program/BroadcastDay.kt 是同一套规则。
 */

/** 播出日的换日时刻：东京时间 05:00。 */
export const BROADCAST_DAY_START_HOUR = 5;

/** 免费回听能听到往前几个播出日（不含今天）。 */
export const TIMEFREE_PAST_DAYS = 7;

const HOUR_MS = 60 * 60 * 1000;
const DAY_MS = 24 * HOUR_MS;
const TOKYO_OFFSET_MS = 9 * HOUR_MS;

/** 东京时间的 yyyyMMddHHmmss，和 radiko 的 ft / to 同格式。 */
export function tokyoCompactTimestamp(date: Date): string {
  return new Date(date.getTime() + TOKYO_OFFSET_MS).toISOString().replace(/\D/gu, "").slice(0, 14);
}

/** tokyoCompactTimestamp 的反向：返回毫秒时间戳，格式不对时返回 null。 */
export function parseTokyoCompactTimestamp(value: string): number | null {
  const known = parsed.get(value);
  if (known !== undefined) {
    return known;
  }
  const match = /^(\d{4})(\d{2})(\d{2})(\d{2})(\d{2})(\d{2})$/u.exec(value);
  let epoch: number | null = null;
  if (match != null) {
    const [, year, month, day, hour, minute, second] = match.map(Number);
    epoch = Date.UTC(year, month - 1, day, hour, minute, second) - TOKYO_OFFSET_MS;
  }
  if (parsed.size >= MAX_PARSED) {
    parsed.clear();
  }
  parsed.set(value, epoch);
  return epoch;
}

/** 解析过的时刻记着：播放页每秒渲染一次，每次都要在一周两百多档节目里找正在播的那一档。 */
const parsed = new Map<string, number | null>();
const MAX_PARSED = 4_000;

/** 带 +09:00 的 ISO 时间（2026-11-20T06:00:00+09:00），radiko 歌曲接口按时间段查询时用。 */
export function tokyoIsoTimestamp(epochMillis: number): string {
  return new Date(epochMillis + TOKYO_OFFSET_MS).toISOString().slice(0, 19) + "+09:00";
}

/** 某个时刻属于哪个播出日，返回 yyyyMMdd。 */
export function broadcastDayKeyAt(epochMillis: number): string {
  return tokyoCompactTimestamp(new Date(epochMillis - BROADCAST_DAY_START_HOUR * HOUR_MS)).slice(0, 8);
}

/** 节目时刻（yyyyMMddHHmmss）属于哪个播出日。格式不对时退回日历日期。 */
export function broadcastDayKey(compactTimestamp: string): string {
  const epoch = parseTokyoCompactTimestamp(compactTimestamp);
  return epoch == null ? compactTimestamp.slice(0, 8) : broadcastDayKeyAt(epoch);
}

/**
 * 时刻在某个播出日里的写法：当天 05:00–23:59 照常写；跨到次日的 00:00–05:00 写成 24:00–29:00。
 * dayKey 一般传节目开始时刻所属的播出日，这样结束时间也按同一天来写（03:00–05:00 那档写成 27:00–29:00）。
 */
export function broadcastClock(compactTimestamp: string, dayKey = broadcastDayKey(compactTimestamp)): string {
  if (compactTimestamp.length < 12) {
    return compactTimestamp;
  }
  const hour = Number(compactTimestamp.slice(8, 10));
  const shown = compactTimestamp.slice(0, 8) > dayKey ? hour + 24 : hour;
  return `${String(shown).padStart(2, "0")}:${compactTimestamp.slice(10, 12)}`;
}

/** 这档节目的回听到什么时候为止：第 8 个播出日的 05:00（和 radiko 给的到期时间一致）。格式不对时为 null。 */
export function replayExpiresAt(startAt: string): number | null {
  const dayStart = parseTokyoCompactTimestamp(`${broadcastDayKey(startAt)}050000`);
  return dayStart == null ? null : dayStart + (TIMEFREE_PAST_DAYS + 1) * DAY_MS;
}

/** 现在还能回听的最早一个播出日（yyyyMMdd）。 */
export function oldestReplayableDay(nowMillis: number): string {
  return broadcastDayKeyAt(nowMillis - TIMEFREE_PAST_DAYS * DAY_MS);
}

/** 节目相对于「现在」的四种状态，节目表、播出日志、播放页都按它显示。 */
export type ProgramStatus = "replayable" | "not-replayable" | "on-air" | "upcoming";

interface TimedProgram {
  startAt: string;
  endAt: string;
  /** radiko 节目表里 ts_in_ng ≠ 0 时为 false；缺省当作可以回听。 */
  timefreeAvailable?: boolean;
}

/** 这档节目现在能不能回听：已经播完、所属播出日在回听期限内、radiko 没标记不能回听。 */
export function isReplayableAt(program: TimedProgram, nowMillis: number): boolean {
  const end = parseTokyoCompactTimestamp(program.endAt);
  if (end == null || end > nowMillis || program.timefreeAvailable === false) {
    return false;
  }
  return broadcastDayKey(program.startAt) >= oldestReplayableDay(nowMillis);
}

/** 离直播点太近（radiko 的音频还没出来）就不能追着听。 */
const CHASE_MARGIN_MS = 30_000;

/** 从节目里的 at（yyyyMMddHHmmss）那一刻开始听，行不行：播完了还在回听期里，或者正在播、那一刻已经过去了。 */
export function canListenFrom(program: TimedProgram, at: string, nowMillis: number): boolean {
  if (isReplayableAt(program, nowMillis)) return true;
  const moment = parseTokyoCompactTimestamp(at);
  return program.timefreeAvailable !== false && moment != null && moment < nowMillis - CHASE_MARGIN_MS && isOnAirAt(program, nowMillis);
}

export function programStatusAt(program: TimedProgram, nowMillis: number): ProgramStatus {
  const start = parseTokyoCompactTimestamp(program.startAt);
  const end = parseTokyoCompactTimestamp(program.endAt);
  if (start != null && nowMillis < start) return "upcoming";
  if (end != null && nowMillis < end) return "on-air";
  return isReplayableAt(program, nowMillis) ? "replayable" : "not-replayable";
}

/** 正在播的是不是这一档：在整份节目表里找时用它，不用每一档都算回听期限。 */
export function isOnAirAt(program: { startAt: string; endAt: string }, nowMillis: number): boolean {
  const start = parseTokyoCompactTimestamp(program.startAt);
  const end = parseTokyoCompactTimestamp(program.endAt);
  return start != null && end != null && start <= nowMillis && nowMillis < end;
}

/** 按播出日分组，日期从早到晚，每天的节目按开始时间排好。 */
export function groupByBroadcastDay<T extends TimedProgram>(programs: readonly T[]): Array<{ dayKey: string; programs: T[] }> {
  const byDay = new Map<string, T[]>();
  for (const program of programs) {
    const dayKey = broadcastDayKey(program.startAt);
    const list = byDay.get(dayKey) ?? [];
    list.push(program);
    byDay.set(dayKey, list);
  }
  return [...byDay.entries()]
    .sort(([left], [right]) => left.localeCompare(right))
    .map(([dayKey, list]) => ({ dayKey, programs: [...list].sort((a, b) => a.startAt.localeCompare(b.startAt)) }));
}
