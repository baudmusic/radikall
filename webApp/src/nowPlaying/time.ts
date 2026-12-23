import { parseTokyoCompactTimestamp, tokyoCompactTimestamp } from "../broadcastDay";
import type { LanguageCode, OnAirSong } from "../types";

/*
 * 播放页和节目表共用的时间写法。时刻一律是东京时间的 yyyyMMddHHmmss。
 * 播放页（含播出日志）按日历日期写，深夜是 00:00；节目表按播出日写成 24:00、25:00，用 broadcastDay.ts 的 broadcastClock。
 */

export function localeForLanguage(language: LanguageCode): string {
  switch (language) {
    case "zh-CN":
      return "zh-CN";
    case "zh-TW":
      return "zh-TW";
    case "ja":
      return "ja-JP";
    case "ko":
      return "ko-KR";
    default:
      return "en-US";
  }
}

/** 日历时刻 HH:mm。 */
export function clockOf(compact: string): string {
  return compact.length < 12 ? compact : `${compact.slice(8, 10)}:${compact.slice(10, 12)}`;
}

function dayDate(dayKey: string): Date {
  return new Date(Date.UTC(Number(dayKey.slice(0, 4)), Number(dayKey.slice(4, 6)) - 1, Number(dayKey.slice(6, 8))));
}

/** yyyyMMdd 的星期几（短写：周日 / 週日 / 日 / 일 / Sun）。 */
export function weekdayOf(dayKey: string, language: LanguageCode): string {
  let format = weekdayFormats.get(language);
  if (format == null) {
    format = new Intl.DateTimeFormat(localeForLanguage(language), { weekday: "short", timeZone: "UTC" });
    weekdayFormats.set(language, format);
  }
  return format.format(dayDate(dayKey));
}

/** 建一个要零点几毫秒，每次渲染会用到好几次。 */
const weekdayFormats = new Map<LanguageCode, Intl.DateTimeFormat>();

/** yyyyMMdd 的「几号」。 */
export function dayOfMonth(dayKey: string): number {
  return Number(dayKey.slice(6, 8));
}

/** 11/22 */
export function monthDay(dayKey: string): string {
  return `${Number(dayKey.slice(4, 6))}/${Number(dayKey.slice(6, 8))}`;
}

/** 11/22 周日 */
export function dayLabel(dayKey: string, language: LanguageCode): string {
  return `${monthDay(dayKey)} ${weekdayOf(dayKey, language)}`;
}

/** 两个时刻之间相差多少分钟（向上取整，至少 0）；格式不对时返回 null。 */
export function minutesUntil(fromMillis: number, compact: string): number | null {
  const target = parseTokyoCompactTimestamp(compact);
  return target == null ? null : Math.max(0, Math.ceil((target - fromMillis) / 60_000));
}

/** 歌的播出时刻（「2026-11-22T14:49:00+09:00」）换成东京时间的 yyyyMMddHHmmss。 */
export function songStamp(song: OnAirSong): string | null {
  const date = new Date(song.stampDate);
  return Number.isNaN(date.getTime()) ? null : tokyoCompactTimestamp(date);
}

/** 落在 [startAt, endAt) 里的歌，按播出时间从早到晚。接口只给开始时间，所以按开始时间归属。 */
export function songsWithin(songs: readonly OnAirSong[], startAt: string, endAt: string): OnAirSong[] {
  const seen = new Set<string>();
  const result: Array<{ song: OnAirSong; stamp: string }> = [];
  for (const song of songs) {
    const stamp = songStamp(song);
    if (stamp == null || stamp < startAt || stamp >= endAt) {
      continue;
    }
    const key = `${stamp}|${song.title}|${song.artist}`;
    if (seen.has(key)) {
      continue;
    }
    seen.add(key);
    result.push({ song, stamp });
  }
  return result.sort((a, b) => a.stamp.localeCompare(b.stamp)).map((item) => item.song);
}

/** 时刻在节目里的位置（0–1）。 */
export function fractionWithin(epochMillis: number, startAt: string, endAt: string): number {
  const start = parseTokyoCompactTimestamp(startAt);
  const end = parseTokyoCompactTimestamp(endAt);
  if (start == null || end == null || end <= start) {
    return 0;
  }
  return Math.min(1, Math.max(0, (epochMillis - start) / (end - start)));
}

/** 停播：radiko 节目表里用「放送休止」「休止中」「番組休止」这类标题占位。 */
export function isOffAirTitle(title: string): boolean {
  return /放送休止|休止中|番組休止|停波/u.test(title);
}
