import { tokyoCompactTimestamp, tokyoIsoTimestamp } from "../../src/broadcastDay";
import type { OnAirSong, ProgramEntry, StationSummary } from "../../src/types";
import { findSongCover } from "./songCover";
import { narrowAlphanumerics } from "../../src/radiko/text";

/*
 * 湘南ビーチFM（78.9MHz，逗子・葉山）。不是 radiko 的台，只有特供版站点（SPECIAL_EDITION=1）才有。
 * 节目表和歌单都来自电台官网，浏览器直接请求会被跨域挡住，所以由 Worker 取：
 * - 每日节目表 /ttdaily/ 是网页，只写开始时间；前一天的地址写在页面里（rel="prev"），一天一天往前翻。
 * - 歌单 archive 接口一次给一个小时，时间精确到秒，但刚播的歌要过几分钟才有。
 * - now_play.json 是正在播的这一首（官网自己也是半分钟取一次）和当前节目的图，用它补上歌单里还没有的。
 * 没有往期音频，所以全部节目都不能回听。原生端的 ShonanBeachFmSource.kt 是同一套规则，改的时候两边一起改。
 */

const SITE = "https://www.beachfm.co.jp";
export const SHONAN_ID = "SHONAN-BEACH-FM";
export const SHONAN_AREA = "JP14";
/** 官网图片经 Worker 转发的路径（官网会按客户端标识拒绝一部分请求）。 */
export const SHONAN_IMAGE_PATH = "/api/shonan/image/";
/** 歌曲封面：?t=歌名&a=歌手，查到就转到图片地址。 */
export const SHONAN_COVER_PATH = "/api/shonan/cover";
export const shonanLiveUrl = "https://shonanbeachfm.out.airtime.pro/shonanbeachfm_a";

export const shonanStation: StationSummary = {
  id: SHONAN_ID,
  name: "湘南ビーチFM",
  areaIds: [SHONAN_AREA],
  liveOnly: true,
  logoUrl: `${SHONAN_IMAGE_PATH}themes/welcart_basic-voll-beachfm/img/common/sp_logo.png`,
};

const PAST_DAYS = 7;
const MINUTE_MS = 60_000;
const HOUR_MS = 60 * MINUTE_MS;
const LATEST_DAY_TTL_MS = 5 * MINUTE_MS;
const CURRENT_HOUR_TTL_MS = 45_000;
const NOW_PLAYING_TTL_MS = 30_000;

interface ShonanDay {
  programs: ProgramEntry[];
  previousUrl: string | null;
  recentUrls: string[];
}

/** 最近一天和往前 7 天的节目。过去某一天取不到就到那天为止，最近一天取不到才算失败。 */
export async function shonanWeeklyPrograms(): Promise<ProgramEntry[]> {
  const latest = await latestDay();
  // 页面右边列着最近几天的地址，一起取；再往前的顺着「前一天」翻。
  await Promise.all(latest.recentUrls.map((url) => orNull(pastDay(url))));
  const days = [latest];
  while (days.length <= PAST_DAYS) {
    const url = days[days.length - 1].previousUrl;
    const day = url == null ? null : await orNull(pastDay(url));
    if (day == null) break;
    days.push(day);
  }
  const byStart = new Map<string, ProgramEntry>();
  for (const program of days.flatMap((day) => day.programs)) {
    if (!byStart.has(program.startAt)) byStart.set(program.startAt, program);
  }
  return withCover([...byStart.values()].sort((left, right) => left.startAt.localeCompare(right.startAt)));
}

/** 当前和下一档。凌晨官网可能已经换成新一天的节目表，这时再往前翻一天。 */
export async function shonanNowPrograms(): Promise<ProgramEntry[]> {
  const now = tokyoCompactTimestamp(new Date());
  const latest = await latestDay();
  let programs = latest.programs;
  if (latest.previousUrl != null && !programs.some((program) => now >= program.startAt && now < program.endAt)) {
    programs = [...((await orNull(pastDay(latest.previousUrl)))?.programs ?? []), ...programs];
  }
  return withCover(programs.filter((program) => program.endAt > now).slice(0, 2));
}

/** 官网只给正在播的这一档的图。 */
async function withCover(programs: ProgramEntry[]): Promise<ProgramEntry[]> {
  const now = tokyoCompactTimestamp(new Date());
  const imageUrl = (await nowPlaying())?.imageUrl ?? null;
  return programs.map((program) => (program.startAt <= now && now < program.endAt ? { ...program, imageUrl } : program));
}

/** 最近 6 个小时的歌，从新到旧。 */
export async function shonanLatestSongs(size: number): Promise<OnAirSong[]> {
  const now = Date.now();
  return (await shonanSongs(now - 5 * HOUR_MS, now + MINUTE_MS)).slice(0, size);
}

/** fromMillis（含）到 toMillis（不含）之间播过的歌，从新到旧。 */
export async function shonanSongs(fromMillis: number, toMillis: number): Promise<OnAirSong[]> {
  const end = Math.min(toMillis, Date.now() + MINUTE_MS);
  if (toMillis > Date.now()) await nowPlaying();
  const hours: number[] = [];
  for (let hour = Math.floor(fromMillis / HOUR_MS) * HOUR_MS; hour < end && hours.length < 24; hour += HOUR_MS) {
    hours.push(hour);
  }
  const start = tokyoIsoTimestamp(fromMillis);
  const stop = tokyoIsoTimestamp(toMillis);
  const listed = (await Promise.all(hours.map(songsInHour))).flat();
  const known = new Set(listed.map((song) => song.stampDate));
  return [...listed, ...[...heard.values()].filter((song) => !known.has(song.stampDate))]
    .filter((song) => song.stampDate >= start && song.stampDate < stop)
    .sort((left, right) => right.stampDate.localeCompare(left.stampDate));
}

/** 官网的图片。只转发 wp-content 下面的图片文件，不当成任意地址的代理。 */
export async function shonanImage(path: string): Promise<Response> {
  const name = path.slice(SHONAN_IMAGE_PATH.length);
  if (!/^(?:themes|uploads)\/[\w./-]+\.(?:png|jpe?g|gif|webp)$/iu.test(name) || name.includes("..")) {
    return new Response(null, { status: 404 });
  }
  const upstream = await request(`${SITE}/wp-content/${name}`, 86_400);
  const contentType = upstream.headers.get("content-type") ?? "";
  if (!contentType.startsWith("image/")) {
    return new Response(null, { status: 502 });
  }
  return new Response(upstream.body, { headers: { "Content-Type": contentType, "Cache-Control": "public, max-age=604800" } });
}

const covers = new Map<string, string | null>();

/** 歌曲封面。前端的 <img> 直接指到这里，滚到哪首才查哪首；浏览器把结果存一周。 */
export async function shonanCover(params: URLSearchParams): Promise<Response> {
  const title = params.get("t") ?? "";
  const artist = params.get("a") ?? "";
  if (title === "" || title.length > 200 || artist.length > 200) {
    return new Response(null, { status: 400 });
  }
  const key = `${title}\n${artist}`;
  if (!covers.has(key)) {
    let found = await attempt(findSongCover(title, artist));
    if (found === undefined) {
      // 多半是一下子查太多被限流，等一会儿再试一次。
      await new Promise((resolve) => setTimeout(resolve, 1_500));
      found = await attempt(findSongCover(title, artist));
    }
    if (found === undefined) return new Response(null, { status: 503, headers: { "Cache-Control": "no-store" } });
    covers.set(key, found);
  }
  const url = covers.get(key);
  return url == null
    ? new Response(null, { status: 404, headers: { "Cache-Control": "public, max-age=86400" } })
    : new Response(null, { status: 302, headers: { Location: url, "Cache-Control": "public, max-age=604800" } });
}

async function attempt<T>(promise: Promise<T>): Promise<T | undefined> {
  try {
    return await promise;
  } catch {
    return undefined;
  }
}

// ---- 取数据。官网是小站：过去的节目表和歌单取一次就在这个 isolate 里一直用，边缘缓存再挡一层。

let latestDayCache: { at: number; day: ShonanDay } | null = null;
let nowPlayingAt = 0;
let nowPlayingCache: { song: OnAirSong | null; imageUrl: string | null } | null = null;
/** 从 now_play.json 看到过的歌，键是开始时间。歌单接口跟上以后按时间去重。 */
const heard = new Map<string, OnAirSong>();
const pastDays = new Map<string, ShonanDay>();
const hourCache = new Map<number, { at: number; complete: boolean; songs: OnAirSong[] }>();

async function latestDay(): Promise<ShonanDay> {
  if (latestDayCache != null && Date.now() - latestDayCache.at < LATEST_DAY_TTL_MS) return latestDayCache.day;
  const day = parseShonanDay(await fetchText(`${SITE}/ttdaily/`, 300));
  if (day == null) throw new Error("Shonan Beach FM timetable unavailable");
  latestDayCache = { at: Date.now(), day };
  return day;
}

async function pastDay(url: string): Promise<ShonanDay> {
  const cached = pastDays.get(url);
  if (cached != null) return cached;
  const day = parseShonanDay(await fetchText(url, 86_400));
  if (day == null) throw new Error("Shonan Beach FM timetable unavailable");
  pastDays.set(url, day);
  return day;
}

async function songsInHour(hour: number): Promise<OnAirSong[]> {
  const now = Date.now();
  const cached = hourCache.get(hour);
  const ttl = now < hour + HOUR_MS ? CURRENT_HOUR_TTL_MS : LATEST_DAY_TTL_MS;
  if (cached != null && (cached.complete || now - cached.at < ttl)) return cached.songs;
  const time = tokyoCompactTimestamp(new Date(hour));
  const query = new URLSearchParams({
    ay: time.slice(0, 4), am: String(Number(time.slice(4, 6))), ad: String(Number(time.slice(6, 8))), ah: String(Number(time.slice(8, 10))), ignore: "0",
  });
  const complete = now > hour + 90 * MINUTE_MS;
  // 一时取不到就先用手上的，别让已经列出来的歌消失。
  const text = await orNull(fetchText(`${SITE}/wp-json/beachfm/v1/archive/?${query}`, complete ? 86_400 : 30));
  const songs = text == null ? null : parseShonanSongs(text);
  if (songs == null) return cached?.songs ?? [];
  hourCache.set(hour, { at: now, complete, songs });
  return songs;
}

async function nowPlaying(): Promise<{ song: OnAirSong | null; imageUrl: string | null } | null> {
  if (Date.now() - nowPlayingAt < NOW_PLAYING_TTL_MS) return nowPlayingCache;
  const text = await orNull(fetchText(`${SITE}/wp-content/uploads/now_play.json`, 30));
  nowPlayingAt = Date.now();
  // 字段和歌单的一行一样，多一个 imagepath。取不到就先沿用上一次的。
  const song = text == null ? null : parseShonanSongs(`[${text}]`);
  if (text == null || song == null) return nowPlayingCache;
  const image = (JSON.parse(text) as { imagepath?: unknown }).imagepath;
  const prefix = `${SITE}/wp-content/`;
  nowPlayingCache = {
    song: song[0] ?? null,
    imageUrl: typeof image === "string" && image.startsWith(prefix) ? SHONAN_IMAGE_PATH + image.slice(prefix.length) : null,
  };
  if (nowPlayingCache.song != null) {
    heard.set(nowPlayingCache.song.stampDate, nowPlayingCache.song);
    if (heard.size > 60) heard.delete(heard.keys().next().value!);
  }
  return nowPlayingCache;
}

async function fetchText(url: string, cacheTtl: number): Promise<string> {
  return (await request(url, cacheTtl)).text();
}

async function request(url: string, cacheTtl: number): Promise<Response> {
  const init: RequestInit & { cf?: { cacheTtl: number; cacheEverything: boolean } } = {
    // 写明是电台应用，不冒充浏览器。
    headers: { "User-Agent": "radio-app/1.0" },
    signal: AbortSignal.timeout(10_000),
    cf: { cacheTtl, cacheEverything: true },
  };
  const response = await fetch(url, init);
  if (!response.ok) throw new Error(`Shonan Beach FM: HTTP ${response.status}`);
  return response;
}

async function orNull<T>(promise: Promise<T>): Promise<T | null> {
  try {
    return await promise;
  } catch {
    return null;
  }
}

// ---- 解析

const STAFF_IN_BRACKETS = /[（(][^（()）]*\u0001[^\u0002]*\u0002[^（()）]*[）)]?/gu;
const SPONSOR = /[（(]([^（()）]*(?:サポート|提供))[）)]/gu;
const TRAILING_BRACKETS = /[（(]([^（()）]+)[）)]\s*$/u;
const UNTIL = /^[–—\-~〜～]\s*(\d{2})(?![\d:])\s*/u;
const FROM = /^(\d{2})\s*[–—\-~〜～]\s*(?!\d)/u;

interface Slot {
  start: number;
  end: number | null;
  title: string;
  performer: string | null;
  notes: string[];
}

/** 页面里没有日期或节目表时返回 null（官网改版、返回了错误页）。 */
export function parseShonanDay(html: string): ShonanDay | null {
  const date = /class="blc-date">\s*(\d{4})\/(\d{1,2})\/(\d{1,2})/u.exec(html);
  const table = /class="blc-table">[\s\S]*?<table\b[^>]*>([\s\S]*?)<\/table>/u.exec(html)?.[1];
  if (date == null || table == null) return null;
  const midnight = Date.UTC(Number(date[1]), Number(date[2]) - 1, Number(date[3])) - 9 * HOUR_MS;
  const at = (minutes: number) => tokyoCompactTimestamp(new Date(midnight + minutes * MINUTE_MS));
  const slots = [...table.matchAll(/<tr\b[^>]*>([\s\S]*?)<\/tr>/gu)]
    .flatMap((row) => parseRow(row[1]))
    .sort((left, right) => left.start - right.start);
  if (slots.length === 0) return null;
  const programs = slots.map((slot, index): ProgramEntry => ({
    stationId: SHONAN_ID,
    title: slot.title,
    description: slot.notes.map((note) => note.replace(/&/gu, "&amp;").replace(/</gu, "&lt;").replace(/>/gu, "&gt;")).join("<br>"),
    performer: slot.performer,
    startAt: at(slot.start),
    // 只写了开始时间：到下一档为止；最后一档到第二天 6 点。
    endAt: at(slot.end ?? slots[index + 1]?.start ?? 30 * 60),
    info: null,
    imageUrl: null,
    url: "https://www.beachfm.co.jp/",
    timefreeAvailable: false,
  })).filter((program) => program.endAt > program.startAt);
  return {
    programs,
    previousUrl: /href="(https:\/\/www\.beachfm\.co\.jp\/ttdaily\/[^"]+)"\s+rel="prev"/u.exec(html)?.[1] ?? null,
    // 第一个就是当天。
    recentUrls: [...new Set([...html.matchAll(/<li><a href="(https:\/\/www\.beachfm\.co\.jp\/ttdaily\/[^"]+)">/gu)].map((match) => match[1]))].slice(1),
  };
}

/** 表格的一行：通常是一档节目；写成「–30 A / 30- B」时是前后半小时两档。没有时间的空行跳过。 */
function parseRow(row: string): Slot[] {
  const head = (/<th\b[^>]*>([\s\S]*?)<\/th>/u.exec(row)?.[1] ?? "").replace(/<[^>]+>/gu, "");
  const clock = /(\d{1,2}):(\d{2})/u.exec(head);
  const [first, ...rest] = cellLines(/<td\b[^>]*>([\s\S]*?)<\/td>/u.exec(row)?.[1] ?? "");
  if (clock == null || first == null) return [];
  const start = Number(clock[1]) * 60 + Number(clock[2]);
  const until = UNTIL.exec(first);
  if (until == null) return [toSlot(start, null, first, rest)];
  const hourStart = start - (start % 60);
  const split = rest.findIndex((line) => FROM.test(line));
  const firstHalf = toSlot(start, hourStart + Number(until[1]), first.slice(until[0].length), split < 0 ? rest : rest.slice(0, split));
  if (split < 0) return [firstHalf];
  const from = FROM.exec(rest[split])!;
  return [firstHalf, toSlot(hourStart + Number(from[1]), null, rest[split].slice(from[0].length), rest.slice(split + 1))];
}

/** 单元格按换行拆成纯文字。主持人（链接到 stafflist）用控制字符标出来，留给 toSlot 认。 */
function cellLines(cell: string): string[] {
  return squeeze(cell)
    .replace(/<a\b[^>]*\/stafflist\/[^>]*>([\s\S]*?)<\/a>/gu, (_, name: string) => `\u0001${name.replace(/<[^>]+>/gu, "")}\u0002`)
    .replace(/<br\b[^>]*>|<\/(?:p|div|li|h\d)>/gu, "\n")
    .replace(/<[^>]+>/gu, "")
    .split("\n")
    .map((line) => squeeze(narrowAlphanumerics(decodeEntities(line))).replace(/^ | $/gu, ""))
    .filter((line) => /[^\u0001\u0002 ]/u.test(line));
}

/** 标题那一行里拆出主持人和赞助，例如「HOT ! Shonan (香川恵子)」「J.J.FRIDAY (たがみえみこ)（… サポート）」。 */
function toSlot(start: number, end: number | null, line: string, notes: string[]): Slot {
  const staff = [...line.matchAll(/\u0001([^\u0002]*)\u0002/gu)].map((match) => match[1].replace(/^[ ()（）]+|[ ()（）]+$/gu, "")).filter(Boolean);
  let title = line.replace(STAFF_IN_BRACKETS, " ");
  const sponsors = [...title.matchAll(SPONSOR)].map((match) => match[1].trim());
  title = title.replace(SPONSOR, " ");
  let performer = staff.join("、") || null;
  if (performer == null) {
    const trailing = TRAILING_BRACKETS.exec(title);
    if (trailing != null) {
      performer = trailing[1].trim();
      title = title.slice(0, trailing.index);
    }
  }
  const plain = (text: string) => squeeze(text.replace(/[\u0001\u0002]/gu, "")).trim();
  return { start, end, title: plain(title) || plain(line), performer, notes: [...sponsors, ...notes.map(plain)] };
}

function squeeze(text: string): string {
  return text.replace(/[ \t\r\n\u00a0\u3000]+/gu, " ");
}

function decodeEntities(value: string): string {
  return value.replace(/&(#x[0-9a-f]+|#\d+|amp|lt|gt|quot|apos|nbsp);/giu, (_, body: string) => {
    const lower = body.toLowerCase();
    if (lower.startsWith("#x")) return String.fromCodePoint(Number.parseInt(lower.slice(2), 16));
    if (lower.startsWith("#")) return String.fromCodePoint(Number.parseInt(lower.slice(1), 10));
    return { amp: "&", lt: "<", gt: ">", quot: "\"", apos: "'", nbsp: " " }[lower] ?? "";
  });
}

/** 歌单接口：[{"datetime":"2026-12-22 21:55:41","program":…,"title":…,"aartist":…}]，从新到旧。格式不对时返回 null。 */
export function parseShonanSongs(text: string): OnAirSong[] | null {
  let rows: unknown;
  try {
    rows = JSON.parse(text);
  } catch {
    return null;
  }
  if (!Array.isArray(rows)) return null;
  return (rows as Array<Record<string, unknown>>).flatMap((row) => {
    const field = (name: string) => (typeof row[name] === "string" ? (row[name] as string).trim() : "");
    const time = field("datetime");
    const title = field("title");
    if (time.length !== 19 || title === "") return [];
    const song = narrowAlphanumerics(decodeEntities(title));
    // 多位艺人之间官网写成 [+]。
    const artist = narrowAlphanumerics(decodeEntities(field("aartist")).replaceAll("[+]", "&"));
    return [{
      title: song,
      artist,
      // 官网没有封面。这个地址要等图片显示时才会去查。
      imageUrl: `${SHONAN_COVER_PATH}?${new URLSearchParams({ t: song, a: artist })}`,
      stampDate: `${time.replace(" ", "T")}+09:00`,
    }];
  });
}
