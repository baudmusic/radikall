/**
 * radiko 官方的节目内容接口：AI 章节、逐字稿、人物照片。不用登录，允许跨域，浏览器直接请求（不占 Worker 的额度）。
 * 12-23 抽查：民放节目播完后几小时内基本都有，NHK 没有。接口没有公开承诺，哪天取不到就当没有章节，别的功能照旧。
 */
import { parseTokyoCompactTimestamp } from "../broadcastDay";
import { songStamp } from "../nowPlaying/time";
import type { OnAirSong } from "../types";

export const CONTENT_BASE = "https://api-next.annex-cf.radiko.jp/v1";
export const PEOPLE_BASE = "https://actor-and-article-next.annex-cf.radiko.jp/v1";
const TIMEOUT_MS = 10_000;

export type ChapterKind = "talk" | "guest" | "feature" | "news" | "traffic" | "music" | "other";

export interface Chapter {
  id: string;
  /** 绝对时刻（毫秒）：章节给的是离节目开头多少秒。 */
  start: number;
  end: number;
  kind: ChapterKind;
  /** 日文标题；嘉宾章节去掉了前面的「ゲスト : 名字 -」。 */
  title: string;
  /** 日文摘要，可能是空的。 */
  summary: string;
  /** 嘉宾章节里的名字。 */
  guest: string | null;
  guestImageUrl: string | null;
  song: { title: string; artist: string; imageUrl: string | null } | null;
  /** radiko 挑出来的看点。 */
  highlight: boolean;
}

/** 逐字稿的一小段。时刻也是绝对的（毫秒）。 */
export interface TranscriptChunk {
  start: number;
  end: number;
  text: string;
}

/** radiko 登记的一次播出。 */
export interface ProgramRecord {
  id: string;
  hasChapter: boolean;
  actorIds: string[];
  /** 这一期的介绍（HTML）。有的台都写在 description 里，有的分成两处，合起来才全。 */
  summary: string;
  description: string;
  performer: string;
  url: string | null;
  /** 哪档节目（同一档每一期都一样）。 */
  seasonId: string | null;
  /** 音乐节目：节目主页列最近放过的歌。 */
  music: boolean;
}

export async function getJson<T>(url: string, signal?: AbortSignal): Promise<T | null> {
  const controller = new AbortController();
  const timer = window.setTimeout(() => controller.abort(), TIMEOUT_MS);
  const abort = () => controller.abort();
  signal?.addEventListener("abort", abort);
  try {
    const response = await fetch(url, { signal: controller.signal, credentials: "omit" });
    // 没有章节 / 逐字稿的节目回 404，不是出错。
    return response.ok ? ((await response.json()) as T) : null;
  } finally {
    window.clearTimeout(timer);
    signal?.removeEventListener("abort", abort);
  }
}

export interface RawRecord {
  id?: string;
  startAt?: string;
  hasChapter?: boolean;
  actorIds?: string[];
  summary?: string;
  description?: string;
  performer?: string;
  url?: string;
  rSeasonId?: string;
  genre?: { program?: { name?: string } };
}

const recordOf = (program: RawRecord, id: string): ProgramRecord => ({
  id,
  hasChapter: program.hasChapter === true,
  actorIds: program.actorIds ?? [],
  summary: program.summary ?? "",
  description: program.description ?? "",
  performer: program.performer ?? "",
  url: program.url || null,
  seasonId: program.rSeasonId || null,
  music: program.genre?.program?.name === "音楽",
});

/** 取到过的留着；章节还没生成的只留一会儿，过后再问。 */
const records = new Map<string, { until: number; request: Promise<ProgramRecord | null>; value?: ProgramRecord | null }>();
const PENDING_MS = 5 * 60_000;

/** 某个台、某个时刻开始的那一次播出；没有登记、对不上时为 null，网络出错时抛出。 */
export function fetchRecord(stationId: string, startAt: string): Promise<ProgramRecord | null> {
  const key = `${stationId}@${startAt}`;
  const known = records.get(key);
  if (known != null && Date.now() < known.until) return known.request;
  const request = getJson<{ program?: RawRecord }>(`${CONTENT_BASE}/programs/stations/${encodeURIComponent(stationId)}/at/${startAt}`).then((body) => {
    const program = body?.program;
    // 按时刻查，给回来的可能是别的一档（节目表临时改过）：开始时间对不上就不用。
    if (program?.id == null || program.startAt == null || Date.parse(program.startAt) !== parseTokyoCompactTimestamp(startAt)) return null;
    return recordOf(program, program.id);
  });
  const entry: { until: number; request: typeof request; value?: ProgramRecord | null } = { until: Date.now() + PENDING_MS, request };
  records.set(key, entry);
  request.then(
    (record) => {
      entry.value = record;
      if (record?.hasChapter) entry.until = Infinity;
    },
    () => records.delete(key),
  );
  return request;
}

/** 飙升榜一次给了十几档的全部资料：先记下，点开时不用再一档档去问。 */
export function seedRecord(stationId: string, startAt: string, program: RawRecord): void {
  const key = `${stationId}@${startAt}`;
  if (program.id == null || (records.get(key)?.until ?? 0) > Date.now()) return;
  const value = recordOf(program, program.id);
  records.set(key, { until: value.hasChapter ? Infinity : Date.now() + PENDING_MS, request: Promise.resolve(value), value });
}

/** 已经取到的那一次播出；还没取、正在取时是 undefined。 */
export const peekRecord = (stationId: string, startAt: string): ProgramRecord | null | undefined => records.get(`${stationId}@${startAt}`)?.value;

/** 一档节目（不分哪一期）：radiko 网站上「放送回一覧」那一页的资料。 */
export interface Season {
  name: string;
  website: string | null;
  xAccount: string | null;
  summary: string;
}

const seasons = new Map<string, Promise<Season | null>>();
const knownSeasons = new Map<string, Season | null>();

export const peekSeason = (id: string): Season | null | undefined => knownSeasons.get(id);

export function fetchSeason(id: string): Promise<Season | null> {
  const known = seasons.get(id);
  if (known != null) return known;
  const request = getJson<{ rSeason?: { rSeasonName?: string; url?: string; twitterAccountId?: string; summary?: string } }>(`${CONTENT_BASE}/r_seasons/${encodeURIComponent(id)}`).then((body) => {
    const season = body?.rSeason;
    if (season == null) return null;
    const account = (season.twitterAccountId ?? "").trim().replace(/^@/u, "");
    return {
      name: (season.rSeasonName ?? "").replace(/[\s\u3000]+/gu, " ").trim(),
      website: /^https?:\/\//u.test(season.url ?? "") ? season.url! : null,
      xAccount: /^\w{1,15}$/u.test(account) ? account : null,
      summary: (season.summary ?? "").trim(),
    };
  });
  seasons.set(id, request);
  request.then((season) => knownSeasons.set(id, season), () => seasons.delete(id));
  return request;
}

export interface RawChapter {
  id?: string;
  /** 看点接口里叫这个名字。 */
  chapterId?: string;
  fromSec?: number;
  toSec?: number;
  chapterType?: string;
  title?: string;
  titleLong?: string;
  summaryLong?: string;
  isMusic?: boolean;
  musicTitle?: string;
  musicArtist?: string;
  musicImageUrl?: string;
  isHighlighted?: boolean;
}

export function kindOf(raw: RawChapter): ChapterKind {
  if (raw.isMusic) return "music";
  switch ((raw.chapterType ?? "").replace(/^(?:PROGRAM|PODCAST)_CHAPTER_TYPE_/u, "")) {
    case "MUSIC":
      return "music";
    case "GUEST":
      return "guest";
    case "FEATURE":
      return "feature";
    case "NEWS_WEATHER":
      return "news";
    case "TRAFFIC_INFORMATION":
      return "traffic";
    case "TALK":
      return "talk";
    default:
      return "other";
  }
}

/** 名字比较：去掉空白、统一全角半角。 */
export const nameKey = (value: string): string => value.normalize("NFKC").replace(/\s+/gu, "").toLowerCase();

export function parseChapters(raw: readonly RawChapter[], programStart: number, faces: ReadonlyMap<string, string>): Chapter[] {
  const chapters: Chapter[] = [];
  for (const item of raw) {
    if (item.fromSec == null || item.toSec == null || item.toSec <= item.fromSec) continue;
    const kind = kindOf(item);
    let title = (item.titleLong || item.title || "").trim();
    let guest: string | null = null;
    if (kind === "guest") {
      // 「ゲスト : 竹内まりや - 今年の仕事と手紙の話」
      const match = title.match(/^ゲスト\s*[:：]\s*(.+?)\s*[-－–—]\s*(.+)$/u);
      if (match != null) {
        guest = match[1];
        title = match[2];
      }
    }
    if (title === "" && kind !== "music") continue;
    chapters.push({
      id: item.id ?? item.chapterId ?? `${item.fromSec}`,
      start: programStart + item.fromSec * 1000,
      end: programStart + item.toSec * 1000,
      kind,
      title,
      summary: (item.summaryLong ?? "").trim(),
      guest,
      guestImageUrl: guest == null ? null : faces.get(nameKey(guest)) ?? null,
      song: kind === "music" && item.musicTitle ? { title: item.musicTitle, artist: item.musicArtist ?? "", imageUrl: item.musicImageUrl || null } : null,
      highlight: item.isHighlighted === true,
    });
  }
  return chapters.sort((a, b) => a.start - b.start);
}

interface RawActor {
  name?: string;
  images?: { url?: string; genre?: string; sizeType?: string }[];
}

/** 出演者的照片，嘉宾章节旁边用。取不到就不显示。 */
async function fetchFaces(actorIds: readonly string[], signal?: AbortSignal): Promise<Map<string, string>> {
  const faces = new Map<string, string>();
  await Promise.all(
    actorIds.slice(0, 12).map(async (id) => {
      const body = await getJson<{ actor?: RawActor }>(`${PEOPLE_BASE}/actors/${encodeURIComponent(id)}`, signal).catch(() => null);
      const actor = body?.actor;
      const images = actor?.images ?? [];
      const image = images.find((item) => item.sizeType === "s") ?? images.find((item) => item.sizeType === "m") ?? images[0];
      if (actor?.name && image?.url) faces.set(nameKey(actor.name), image.url);
    }),
  );
  return faces;
}

/** 一档节目的章节；还没生成、或者这个台没有时为 null。网络出错时抛出。 */
export async function fetchChapters(stationId: string, startAt: string, signal?: AbortSignal): Promise<Chapter[] | null> {
  const start = parseTokyoCompactTimestamp(startAt);
  const program = await fetchRecord(stationId, startAt);
  if (program == null || start == null || !program.hasChapter) return null;
  const body = await getJson<{ chapters?: RawChapter[] }>(`${CONTENT_BASE}/programs/${program.id}/chapters`, signal);
  const raw = body?.chapters ?? [];
  if (raw.length === 0) return null;
  const hasGuest = raw.some((item) => kindOf(item) === "guest");
  const chapters = parseChapters(raw, start, hasGuest ? await fetchFaces(program.actorIds, signal) : new Map());
  return chapters.length > 0 ? chapters : null;
}

const highlights = new Map<string, Promise<Chapter[]>>();
const knownHighlights = new Map<string, Chapter[]>();

export const peekHighlights = (stationId: string, startAt: string): Chapter[] | undefined => knownHighlights.get(`${stationId}@${startAt}`);

/** 一期的看点：radiko 从章节里挑的三段。没有时为空。 */
export function fetchHighlights(stationId: string, startAt: string): Promise<Chapter[]> {
  const key = `${stationId}@${startAt}`;
  const known = highlights.get(key);
  if (known != null) return known;
  const request = (async () => {
    const start = parseTokyoCompactTimestamp(startAt);
    const program = await fetchRecord(stationId, startAt);
    if (program == null || start == null || !program.hasChapter) return [];
    const body = await getJson<{ highlights?: RawChapter[] }>(`${CONTENT_BASE}/programs/${program.id}/chapters/highlights`);
    return parseChapters(body?.highlights ?? [], start, new Map());
  })();
  highlights.set(key, request);
  // 没有的不记：可能只是还没生成。
  request.then(
    (found) => {
      if (found.length === 0) highlights.delete(key);
      else knownHighlights.set(key, found);
    },
    () => highlights.delete(key),
  );
  return request;
}

/** 一档节目的官方逐字稿；没有时为 null。只放在内存里，不存盘。 */
export async function fetchTranscript(stationId: string, startAt: string, signal?: AbortSignal): Promise<TranscriptChunk[] | null> {
  const start = parseTokyoCompactTimestamp(startAt);
  const program = await fetchRecord(stationId, startAt);
  if (program == null || start == null) return null;
  const body = await getJson<{ chunks?: { fromSeconds?: number; toSeconds?: number; text?: string }[] }>(
    `${CONTENT_BASE}/programs/${program.id}/transcription`,
    signal,
  );
  const chunks = (body?.chunks ?? [])
    .filter((chunk) => chunk.toSeconds != null && chunk.toSeconds > (chunk.fromSeconds ?? 0) && (chunk.text ?? "").trim() !== "")
    // 第一段从 0 秒开始时，接口可能不写 fromSeconds。
    .map((chunk) => ({ start: start + (chunk.fromSeconds ?? 0) * 1000, end: start + chunk.toSeconds! * 1000, text: chunk.text!.trim() }))
    .sort((a, b) => a.start - b.start);
  return chunks.length > 0 ? chunks : null;
}

/** 时间轴的一条：一首歌，或者一段谈话。 */
export type TimelineItem =
  | { kind: "song"; start: number; song: OnAirSong }
  | { kind: "part"; start: number; end: number; chapter: Chapter };

/**
 * 播出日志的歌和章节的谈话按时间排在一起。歌的时刻以播出日志为准：章节里的歌在有的台能差几十秒（12-23 对比过 126 首）。
 * 这个台没有播出日志时才用章节里的歌。
 */
export function buildTimeline(songs: readonly OnAirSong[], chapters: readonly Chapter[]): TimelineItem[] {
  const items: TimelineItem[] = [];
  for (const song of songs) {
    const at = parseTokyoCompactTimestamp(songStamp(song) ?? "");
    if (at != null) items.push({ kind: "song", start: at, song });
  }
  const useChapterSongs = items.length === 0;
  for (const chapter of chapters) {
    if (chapter.kind !== "music") {
      items.push({ kind: "part", start: chapter.start, end: chapter.end, chapter });
    } else if (useChapterSongs && chapter.song != null) {
      const { title, artist, imageUrl } = chapter.song;
      items.push({ kind: "song", start: chapter.start, song: { title, artist, imageUrl, stampDate: new Date(chapter.start).toISOString() } });
    }
  }
  return items.sort((a, b) => a.start - b.start || (a.kind === "part" ? -1 : 1));
}
