import { isGreyCover } from "../../src/covers/greyCover";
import type {
  AreaNowPlayingResponse,
  NowPlayingResponse,
  OnAirSong,
  ProgramEntry,
  ScheduleResponse,
  SongsResponse,
} from "../../src/types";
import {
  broadcastDayKey,
  broadcastDayKeyAt,
  parseTokyoCompactTimestamp,
  tokyoIsoTimestamp,
} from "../../src/broadcastDay";
import { SHONAN_AREA, SHONAN_ID, shonanLatestSongs, shonanNowPrograms, shonanSongs, shonanWeeklyPrograms } from "./shonan";
import { narrowAlphanumerics, plainTextSummary } from "./text";

const programRegex = /<prog\b([^>]*)>([\s\S]*?)<\/prog>/gu;
const attributeRegex = /(\w+)="([^"]*)"/gu;
const stationBlockRegex = /<station id="([^"]+)">([\s\S]*?)<\/station>/gu;

/** 同一地区的 now 数据在这个 isolate 里复用多久。radiko 建议 300 秒，这里取短一些，节目切换时更新更及时。 */
const AREA_NOW_CACHE_MS = 60_000;

export interface AreaNowFeed {
  areaId: string;
  /** radiko 建议的刷新间隔（<ttl>，秒）。 */
  ttlSeconds: number;
  /** 每个电台按开始时间排好的「当前 + 下一档」节目，字段完整。 */
  programsByStation: Map<string, ProgramEntry[]>;
}

// workers.dev 上 Cache API 不保证可用，所以用 isolate 内存缓存：同一实例里并发和连续请求共用一次上游请求。
const areaNowCache = new Map<string, { expiresAt: number; feed: Promise<AreaNowFeed> }>();

/** radiko 按地区的 now 接口：一次拿到该地区所有电台的「当前 + 下一档」节目。特供版站点在神奈川县再加上湘南ビーチFM。 */
export async function getAreaNowFeed(areaId: string, special = false): Promise<AreaNowFeed> {
  if (!special || areaId !== SHONAN_AREA) {
    return getRadikoAreaNowFeed(areaId);
  }
  const [feed, programs] = await Promise.all([getRadikoAreaNowFeed(areaId), shonanNowPrograms().catch(() => null)]);
  return programs == null ? feed : { ...feed, programsByStation: new Map(feed.programsByStation).set(SHONAN_ID, programs) };
}

function getRadikoAreaNowFeed(areaId: string): Promise<AreaNowFeed> {
  const cached = areaNowCache.get(areaId);
  if (cached != null && cached.expiresAt > Date.now()) {
    return cached.feed;
  }
  const feed = fetchAreaNowFeed(areaId);
  areaNowCache.set(areaId, { expiresAt: Date.now() + AREA_NOW_CACHE_MS, feed });
  feed.catch(() => areaNowCache.delete(areaId));
  return feed;
}

/** 给首页卡片用的精简版：只留标题、主持人、封面和起止时间，不带大段简介。 */
export function buildAreaNowPlayingResponse(feed: AreaNowFeed): AreaNowPlayingResponse {
  const stations: AreaNowPlayingResponse["stations"] = {};
  for (const [stationId, programs] of feed.programsByStation) {
    stations[stationId] = programs.map((program) => ({
      title: program.title,
      performer: program.performer,
      imageUrl: program.imageUrl,
      startAt: program.startAt,
      endAt: program.endAt,
    }));
  }
  return { areaId: feed.areaId, ttlSeconds: feed.ttlSeconds, stations };
}

async function fetchAreaNowFeed(areaId: string): Promise<AreaNowFeed> {
  // cf.cacheTtl 让 Cloudflare 边缘也缓存这个上游请求（对非 Cloudflare 的源站有效），不同实例之间也能复用。
  const init: RequestInit & { cf?: { cacheTtl: number; cacheEverything: boolean } } = {
    cf: { cacheTtl: 60, cacheEverything: true },
  };
  const response = await fetch(`https://api.radiko.jp/program/v3/now/${encodeURIComponent(areaId)}.xml`, init);
  if (!response.ok) {
    throw new Error(`Failed to fetch now programs for ${areaId}: ${response.status}`);
  }
  return parseAreaNowFeed(areaId, await response.text());
}

export function parseAreaNowFeed(areaId: string, xml: string): AreaNowFeed {
  const ttlSeconds = Number.parseInt(xml.match(/<ttl>(\d+)<\/ttl>/u)?.[1] ?? "", 10);
  const programsByStation = new Map<string, ProgramEntry[]>();
  for (const [, stationId, body] of xml.matchAll(stationBlockRegex)) {
    programsByStation.set(
      stationId,
      parsePrograms(stationId, body).sort((left, right) => left.startAt.localeCompare(right.startAt)),
    );
  }
  return {
    areaId,
    ttlSeconds: Number.isFinite(ttlSeconds) && ttlSeconds > 0 ? ttlSeconds : 300,
    programsByStation,
  };
}

export async function buildNowPlayingResponse(stationId: string): Promise<NowPlayingResponse> {
  const weeklyPrograms = await fetchWeeklyPrograms(stationId);
  const currentProgram = findCurrentProgram(weeklyPrograms);
  const recentSongs = await fetchOnAirSongs(stationId, 50);

  return {
    stationId,
    currentProgram,
    currentSong: recentSongs[0] ?? null,
    currentProgramSongs: filterSongsForProgram(recentSongs, currentProgram),
    recentSongs,
  };
}

export async function buildScheduleResponse(stationId: string): Promise<ScheduleResponse> {
  // 周节目表本来就是往前 7 个播出日到之后几天（能回听的范围加上预告），不再过滤；「今天」按播出日（05:00 换日）算。
  const weeklyPrograms = (await fetchWeeklyPrograms(stationId)).map(compactScheduleProgram);
  const today = broadcastDayKeyAt(Date.now());
  const todayPrograms = weeklyPrograms.filter((program) => broadcastDayKey(program.startAt) === today);
  return {
    stationId,
    todayPrograms,
    weeklyPrograms,
  };
}

/**
 * 周节目表里某一档的完整信息（简介、info 都在）。节目表为了小只带一小段简介、不带 info；
 * 回听的那一档要在播放页上显示完整的「关于本节目」，单独取。没有这一档时为 null。
 */
export async function fetchProgramDetail(stationId: string, startAt: string): Promise<ProgramEntry | null> {
  return (await fetchWeeklyPrograms(stationId)).find((program) => program.startAt === startAt) ?? null;
}

/**
 * 周节目表里起止时间正好是 ft / to 的那一档（精简过，和节目表里的一样）。回听会话用它确认请求的是一档真实的节目。
 */
export async function findScheduledProgram(stationId: string, ft: string, to: string): Promise<ProgramEntry | null> {
  const program = (await fetchWeeklyPrograms(stationId)).find((item) => item.startAt === ft && item.endAt === to);
  return program == null ? null : compactScheduleProgram(program);
}

/** 某段时间里播过的歌（回听时用）。from / to 是东京时间 yyyyMMddHHmmss。 */
export async function buildSongsResponse(stationId: string, from: string, to: string): Promise<SongsResponse> {
  return { stationId, songs: await fetchSongsBetween(stationId, from, to) };
}

/**
 * 优先从认证地区的 now 数据里取（约 60KB，且和首页卡片共用缓存），
 * 取不到再退回该台的周节目表（约 700KB）。
 */
export async function findCurrentProgramForStation(stationId: string, areaId?: string): Promise<ProgramEntry | null> {
  if (stationId === SHONAN_ID) {
    return findCurrentProgram(await shonanNowPrograms());
  }
  if (areaId != null) {
    try {
      const programs = (await getAreaNowFeed(areaId)).programsByStation.get(stationId);
      const current = programs == null ? null : findCurrentProgram(programs);
      if (current != null) {
        return current;
      }
    } catch {
      // now 接口失败时退回周节目表。
    }
  }
  return findCurrentProgram(await fetchWeeklyPrograms(stationId));
}

async function fetchWeeklyPrograms(stationId: string): Promise<ProgramEntry[]> {
  if (stationId === SHONAN_ID) {
    return shonanWeeklyPrograms();
  }
  const response = await fetch(`https://api.radiko.jp/program/v3/weekly/${encodeURIComponent(stationId)}.xml`);
  if (!response.ok) {
    throw new Error(`Failed to fetch weekly programs for ${stationId}: ${response.status}`);
  }

  return parsePrograms(stationId, await response.text());
}

function parsePrograms(stationId: string, xml: string): ProgramEntry[] {
  return [...xml.matchAll(programRegex)].map((match) => {
    const attributes = Object.fromEntries(
      [...match[1].matchAll(attributeRegex)].map((attribute) => [attribute[1], attribute[2]]),
    );
    const payload = match[2];
    const performer = extractTag(payload, "pfm");

    return {
      stationId,
      title: narrowAlphanumerics(decodeXmlText(extractTag(payload, "title") ?? "")),
      description: extractTag(payload, "desc") ?? "",
      performer: performer == null ? null : narrowAlphanumerics(decodeXmlText(performer)),
      startAt: attributes.ft ?? "",
      endAt: attributes.to ?? "",
      info: extractTag(payload, "info"),
      imageUrl: extractTag(payload, "img"),
      url: extractTag(payload, "url"),
      // 0 = 可以回听；1、2 是 radiko 标记的「不能回听」（例如部分艺人出演的节目、NHK）。缺省按可以。
      timefreeAvailable: (extractTag(payload, "ts_in_ng") ?? "0") === "0",
    } satisfies ProgramEntry;
  }).filter((program) => program.startAt !== "" && program.endAt !== "");
}

/**
 * 节目标题、主持人、歌名、艺人名是纯文本，但 radiko 会转义 & 和 '（如 `&amp;`、`&apos;`），这里还原。
 * 简介和 info 本身是转义过的 HTML，交给前端的描述处理逻辑，不在这里动。
 */
function decodeXmlText(value: string): string {
  return value.replace(/&(#x[0-9a-f]+|#\d+|amp|lt|gt|quot|apos);/giu, (entity, body: string) => {
    const lower = body.toLowerCase();
    if (lower.startsWith("#x")) return String.fromCodePoint(Number.parseInt(lower.slice(2), 16));
    if (lower.startsWith("#")) return String.fromCodePoint(Number.parseInt(lower.slice(1), 10));
    return { amp: "&", lt: "<", gt: ">", quot: "\"", apos: "'" }[lower] ?? entity;
  });
}

async function fetchOnAirSongs(stationId: string, size: number): Promise<OnAirSong[]> {
  if (stationId === SHONAN_ID) {
    return shonanLatestSongs(size);
  }
  try {
    const url = new URL(`https://api.radiko.jp/music/api/v1/noas/${encodeURIComponent(stationId)}/latest`);
    url.searchParams.set("size", String(size));
    url.searchParams.set("_", String(Date.now()));

    const response = await fetch(url, {
      headers: {
        "Cache-Control": "no-cache, no-store, max-age=0",
        "Pragma": "no-cache",
      },
    });
    if (!response.ok) {
      return [];
    }
    return parseOnAirSongs((await response.json()) as NoasPayload);
  } catch {
    return [];
  }
}

/**
 * 同一个 noas 接口按时间段查询：几天前的节目也有（实测 14 天前的还在），只给每首歌的开始时间。
 * from / to 是东京时间 yyyyMMddHHmmss，接口要带 +09:00 的 ISO 时间。
 */
async function fetchSongsBetween(stationId: string, from: string, to: string): Promise<OnAirSong[]> {
  const fromMillis = parseTokyoCompactTimestamp(from);
  const toMillis = parseTokyoCompactTimestamp(to);
  if (fromMillis == null || toMillis == null) {
    return [];
  }
  if (stationId === SHONAN_ID) {
    return shonanSongs(fromMillis, toMillis);
  }
  try {
    const url = new URL(`https://api.radiko.jp/music/api/v1/noas/${encodeURIComponent(stationId)}`);
    url.searchParams.set("start_time_gte", tokyoIsoTimestamp(fromMillis));
    url.searchParams.set("end_time_lt", tokyoIsoTimestamp(toMillis));
    const response = await fetch(url);
    if (!response.ok) {
      return [];
    }
    return parseOnAirSongs((await response.json()) as NoasPayload);
  } catch {
    return [];
  }
}

interface NoasPayload {
  data?: Array<{
    title?: string;
    artist_name?: string;
    artist?: { name?: string };
    displayed_start_time?: string;
    music?: {
      image?: {
        large?: string;
        medium?: string;
        small?: string;
      };
      shops?: { itunes?: string };
    };
  }>;
}

/** 购买链接里的编号：…/album/歌名/专辑号?i=单曲号。 */
function appleIdOf(link: string | undefined): string | null {
  return /[?&]i=(\d+)/u.exec(link ?? "")?.[1] ?? /\/(\d+)(?:\?|$)/u.exec(link ?? "")?.[1] ?? null;
}

/** noas 接口的结果，按播出时间从新到旧排好。 */
function parseOnAirSongs(payload: NoasPayload): OnAirSong[] {
  return (payload.data ?? [])
    .map((item) => {
      const title = item.title;
      const artist = item.artist_name ?? item.artist?.name;
      const stampDate = item.displayed_start_time;
      if (title == null || artist == null || stampDate == null) {
        return null;
      }

      const image = item.music?.image?.large ?? item.music?.image?.medium ?? item.music?.image?.small ?? null;
      const imageUrl = isGreyCover(image) ? null : image;
      return {
        // 歌名和艺人名同样会带 `&amp;` 和大量全角英数（「TOHJI， SKRILLEX &amp; MECHATOK」「Ｍｒｓ．ＧＲＥＥＮ　ＡＰＰＬＥ」）。
        title: narrowAlphanumerics(decodeXmlText(title)),
        artist: narrowAlphanumerics(decodeXmlText(artist)),
        imageUrl,
        stampDate,
        // 灰封面的歌由浏览器自己去 iTunes 找（covers/songCovers.ts）：有编号就能一次查一批。
        ...(imageUrl == null ? { appleId: appleIdOf(item.music?.shops?.itunes) } : {}),
      } satisfies OnAirSong;
    })
    .filter((song): song is OnAirSong => song != null)
    .sort((left, right) => toSongSortKey(right.stampDate).localeCompare(toSongSortKey(left.stampDate)));
}

function extractTag(payload: string, tag: string): string | null {
  const match = payload.match(new RegExp(`<${tag}>([\\s\\S]*?)<\\/${tag}>`, "u"));
  return match?.[1]?.trim() ?? null;
}

function filterSongsForProgram(songs: OnAirSong[], currentProgram: ProgramEntry | null): OnAirSong[] {
  if (currentProgram == null) {
    return songs;
  }

  return songs.filter((song) => {
    const compactStamp = song.stampDate.replace(/\D/gu, "").slice(0, 14);
    return compactStamp >= currentProgram.startAt && compactStamp < currentProgram.endAt;
  });
}

/** 节目表里每档节目带节目图、网站和一小段纯文本简介（完整简介在 now-playing 里）；info 太大，不带。 */
function compactScheduleProgram(program: ProgramEntry): ProgramEntry {
  return {
    ...program,
    description: plainTextSummary(program.description),
    info: null,
  };
}

function findCurrentProgram(programs: ProgramEntry[]): ProgramEntry | null {
  const now = currentTokyoTimestamp();
  return programs.find((program) => now >= program.startAt && now < program.endAt) ?? null;
}

function currentTokyoTimestamp(): string {
  const parts = formatTokyoParts();
  return `${parts.year}${parts.month}${parts.day}${parts.hour}${parts.minute}${parts.second}`;
}

function formatTokyoParts(date = new Date()): Record<string, string> {
  const formatter = new Intl.DateTimeFormat("en-GB", {
    timeZone: "Asia/Tokyo",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
    hourCycle: "h23",
  });
  return Object.fromEntries(
    formatter.formatToParts(date)
      .filter((part) => part.type !== "literal")
      .map((part) => [part.type, part.value]),
  );
}

function toSongSortKey(stampDate: string): string {
  return stampDate.replace(/\D/gu, "").slice(0, 14).padEnd(14, "0");
}
