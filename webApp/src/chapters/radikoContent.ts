/**
 * radiko 官方的节目内容接口：AI 章节、逐字稿、人物照片。不用登录，允许跨域，浏览器直接请求（不占 Worker 的额度）。
 * 12-23 抽查：民放节目播完后几小时内基本都有，NHK 没有。接口没有公开承诺，哪天取不到就当没有章节，别的功能照旧。
 */
import { parseTokyoCompactTimestamp } from "../broadcastDay";
import { songStamp } from "../nowPlaying/time";
import type { OnAirSong } from "../types";

const CONTENT_BASE = "https://api-next.annex-cf.radiko.jp/v1";
const PEOPLE_BASE = "https://actor-and-article-next.annex-cf.radiko.jp/v1";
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
}

/** 逐字稿的一小段。时刻也是绝对的（毫秒）。 */
export interface TranscriptChunk {
  start: number;
  end: number;
  text: string;
}

interface ProgramInfo {
  id: string;
  hasChapter: boolean;
  actorIds: string[];
}

async function getJson<T>(url: string, signal?: AbortSignal): Promise<T | null> {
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

/** 取到过的节目编号留着；没取到的不留，下次再问。 */
const programs = new Map<string, ProgramInfo>();

async function findProgram(stationId: string, startAt: string, signal?: AbortSignal): Promise<ProgramInfo | null> {
  const key = `${stationId}@${startAt}`;
  const known = programs.get(key);
  if (known != null) return known;
  const body = await getJson<{ program?: { id?: string; startAt?: string; hasChapter?: boolean; actorIds?: string[] } }>(
    `${CONTENT_BASE}/programs/stations/${encodeURIComponent(stationId)}/at/${startAt}`,
    signal,
  );
  const program = body?.program;
  // 按时刻查，给回来的可能是别的一档（节目表临时改过）：开始时间对不上就不用。
  if (program?.id == null || program.startAt == null || Date.parse(program.startAt) !== parseTokyoCompactTimestamp(startAt)) return null;
  const info: ProgramInfo = { id: program.id, hasChapter: program.hasChapter === true, actorIds: program.actorIds ?? [] };
  // 刚播完、章节还没生成的不记，过一会再问。
  if (info.hasChapter) programs.set(key, info);
  return info;
}

interface RawChapter {
  id?: string;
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
}

function kindOf(raw: RawChapter): ChapterKind {
  if (raw.isMusic) return "music";
  switch ((raw.chapterType ?? "").replace("PROGRAM_CHAPTER_TYPE_", "")) {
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
      id: item.id ?? `${item.fromSec}`,
      start: programStart + item.fromSec * 1000,
      end: programStart + item.toSec * 1000,
      kind,
      title,
      summary: (item.summaryLong ?? "").trim(),
      guest,
      guestImageUrl: guest == null ? null : faces.get(nameKey(guest)) ?? null,
      song: kind === "music" && item.musicTitle ? { title: item.musicTitle, artist: item.musicArtist ?? "", imageUrl: item.musicImageUrl || null } : null,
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
  const program = await findProgram(stationId, startAt, signal);
  if (program == null || start == null || !program.hasChapter) return null;
  const body = await getJson<{ chapters?: RawChapter[] }>(`${CONTENT_BASE}/programs/${program.id}/chapters`, signal);
  const raw = body?.chapters ?? [];
  if (raw.length === 0) return null;
  const hasGuest = raw.some((item) => kindOf(item) === "guest");
  const chapters = parseChapters(raw, start, hasGuest ? await fetchFaces(program.actorIds, signal) : new Map());
  return chapters.length > 0 ? chapters : null;
}

/** 一档节目的官方逐字稿；没有时为 null。只放在内存里，不存盘。 */
export async function fetchTranscript(stationId: string, startAt: string, signal?: AbortSignal): Promise<TranscriptChunk[] | null> {
  const start = parseTokyoCompactTimestamp(startAt);
  const program = await findProgram(stationId, startAt, signal);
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
