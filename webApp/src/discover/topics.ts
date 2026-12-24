/**
 * 今日话题：radiko 每天早上把一个地区前一天的广播归成十来个话题，每个话题列出哪档节目在哪一段聊到它。
 *
 * 全部由浏览器直接向 radiko 要，不经过 Worker。一个地区一天一次：话题 1 个请求、当天的节目表 1 个（节目名、出演者、图都在里面）、
 * 章节每档 1 个（约 60 个，用来分清是在聊还是在念新闻，和那一段在说什么）。整理好的结果记在这台设备上，当天不再取。
 */
import { broadcastDayKeyAt, parseTokyoCompactTimestamp, tokyoCompactTimestamp } from "../broadcastDay";
import { CONTENT_BASE, getJson, kindOf, type RawChapter } from "../chapters/radikoContent";
import { showTitle } from "../people/people";

/** 绝对时刻（毫秒）。 */
export interface TopicPart {
  start: number;
  end: number;
}

/** 一档节目里聊到这个话题的地方。相隔不到一分半的并成一段。 */
export interface TopicTalk {
  /** 同一档在同一个话题里只出现一次。 */
  id: string;
  stationId: string;
  title: string;
  performer: string;
  imageUrl: string | null;
  startAt: string;
  endAt: string;
  timefreeAvailable: boolean;
  parts: TopicPart[];
  /** 那一段在说什么（日文，章节标题）；大半在聊别的时为 null。 */
  said: string | null;
}

export interface Topic {
  id: string;
  /** 日文。 */
  title: string;
  description: string;
  /** 真的在聊的，从早到晚。 */
  talks: TopicTalk[];
  /** 只是新闻里念到的。 */
  news: TopicTalk[];
}

export interface TopicDay {
  /** 实际是哪个地区的：没有话题的地区用邻近的大地区。 */
  areaId: string;
  /** 哪一天的广播（yyyyMMdd，早上 5 点到第二天 5 点）。 */
  dayKey: string;
  topics: Topic[];
}

interface RawTopic {
  id?: string;
  title?: string;
  description?: string;
  clips?: { id?: string; fromSec?: number; toSec?: number }[];
}

const STORAGE_KEY = "radikall.topics.v1";
/** 存最近看过的几个地区。 */
const MAX_AREAS = 3;
const CHECK_MS = 60 * 60_000;
const DAY_MS = 86_400_000;
const MERGE_MS = 90_000;
const SAME_MS = 4_000;
const PARALLEL = 6;
const TIMEOUT_MS = 15_000;
/** 聊到话题的部分占整个章节多少以上，章节标题才算在说它。 */
const MOSTLY = 1 / 3;
/** 章节有这么多取不到时，这次的结果只用不存，下次再取。 */
const MAX_MISSING = 0.2;

/** 没有话题时用哪个地区的：各地方里台最多的那个。 */
function neighbour(areaId: string): string {
  const n = Number(areaId.slice(2));
  if (n <= 1) return "JP1";
  if (n <= 7) return "JP4";
  if (n <= 20) return "JP13";
  if (n <= 24) return "JP23";
  if (n <= 30) return "JP27";
  if (n <= 39) return "JP34";
  return "JP40";
}

interface Saved {
  checkedAt: number;
  /** radiko 给第一个话题的编号，带着生成时间：没变就是同一批。 */
  stamp: string;
  day: TopicDay;
}

let saved: Map<string, Saved> | null = null;
const loading = new Map<string, Promise<TopicDay | null>>();

function store(): Map<string, Saved> {
  if (saved != null) return saved;
  saved = new Map();
  try {
    const raw = JSON.parse(window.localStorage.getItem(STORAGE_KEY) ?? "[]") as [string, Saved][];
    for (const [areaId, item] of raw) {
      if (typeof item?.stamp === "string" && Array.isArray(item.day?.topics)) saved.set(areaId, item);
    }
  } catch {
    // 读不出来就当没有，重新取。
  }
  return saved;
}

function remember(areaId: string, item: Saved): void {
  const all = store();
  all.delete(areaId);
  all.set(areaId, item);
  for (const key of [...all.keys()].slice(0, Math.max(0, all.size - MAX_AREAS))) all.delete(key);
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify([...all]));
  } catch {
    // 存不进去：这次打开期间照样能用。
  }
}

/** 手上有的，而且是最新的一天（早上十点前，新的可能还没出，前一天的也算）；没有时为 null。 */
export function peekTopics(areaId: string, now = Date.now()): TopicDay | null {
  const day = store().get(areaId)?.day;
  if (day == null) return null;
  if (day.dayKey >= broadcastDayKeyAt(now - DAY_MS)) return day;
  const hour = Number(tokyoCompactTimestamp(new Date(now)).slice(8, 10));
  return hour < 10 && day.dayKey >= broadcastDayKeyAt(now - 2 * DAY_MS) ? day : null;
}

/** 以前打开过发现页：打开网页后可以先在后台取好当天的。 */
export const usedTopics = (): boolean => store().size > 0;

/** 一个地区最新的话题。一小时内看过的不再问；还是同一批时只花一个请求。取不到时用手上的，都没有就是 null。 */
export function loadTopics(areaId: string): Promise<TopicDay | null> {
  const known = store().get(areaId);
  if (known != null && Date.now() - known.checkedAt < CHECK_MS) return Promise.resolve(known.day);
  const running = loading.get(areaId);
  if (running != null) return running;
  const request = refresh(areaId, known).catch(() => known?.day ?? null).finally(() => loading.delete(areaId));
  loading.set(areaId, request);
  return request;
}

async function refresh(areaId: string, known: Saved | undefined): Promise<TopicDay | null> {
  let source = areaId;
  let raw = await fetchRaw(source);
  if (raw.length === 0 && neighbour(areaId) !== areaId) {
    source = neighbour(areaId);
    raw = await fetchRaw(source);
  }
  const stamp = raw[0]?.id ?? "";
  if (stamp === "") return known?.day ?? null;
  if (known?.stamp === stamp) {
    remember(areaId, { ...known, checkedAt: Date.now() });
    return known.day;
  }
  const dayKey = /^(\d{8})_/u.exec(stamp)?.[1] ?? broadcastDayKeyAt(Date.now() - DAY_MS);
  const ids = [...new Set(raw.flatMap((topic) => (topic.clips ?? []).map((clip) => clip.id ?? "")).filter((id) => id !== ""))];
  const [programs, chapters] = await Promise.all([fetchPrograms(dayKey, source, ids), fetchChapterLists(ids)]);
  const day: TopicDay = { areaId: source, dayKey, topics: raw.map((topic) => buildTopic(topic, programs, chapters.lists)).filter((topic) => topic.talks.length + topic.news.length > 0) };
  // 真正在聊的节目多的排前面，念新闻不算；一样多时聊得久的在前。
  const minutes = (topic: Topic) => topic.talks.reduce((sum, talk) => sum + talkMillis(talk), 0);
  day.topics.sort((a, b) => b.talks.length - a.talks.length || minutes(b) - minutes(a));
  if (day.topics.length === 0) return known?.day ?? null;
  if (chapters.missing <= ids.length * MAX_MISSING) remember(areaId, { checkedAt: Date.now(), stamp, day });
  return day;
}

async function fetchRaw(areaId: string): Promise<RawTopic[]> {
  const body = await getJson<{ topics?: RawTopic[] }>(`${CONTENT_BASE}/contents/areas/${encodeURIComponent(areaId)}/topics`);
  return (body?.topics ?? []).filter((topic) => (topic.title ?? "") !== "" && (topic.clips ?? []).length > 0);
}

export const talkMillis = (talk: TopicTalk): number => talk.parts.reduce((sum, part) => sum + part.end - part.start, 0);

/** 每档的章节；取不到的（网络、还没生成）不在里面。 */
async function fetchChapterLists(ids: readonly string[]): Promise<{ lists: Map<string, RawChapter[]>; missing: number }> {
  const lists = new Map<string, RawChapter[]>();
  let missing = 0;
  await inParallel(ids, async (id) => {
    try {
      const body = await getJson<{ chapters?: RawChapter[] }>(`${CONTENT_BASE}/programs/${encodeURIComponent(id)}/chapters`);
      lists.set(id, body?.chapters ?? []);
    } catch {
      missing += 1;
    }
  });
  return { lists, missing };
}

async function inParallel<T>(items: readonly T[], run: (item: T) => Promise<void>): Promise<void> {
  let next = 0;
  await Promise.all(Array.from({ length: Math.min(PARALLEL, items.length) }, async () => {
    while (next < items.length) await run(items[next++]);
  }));
}

type Program = Pick<TopicTalk, "stationId" | "title" | "performer" | "imageUrl" | "startAt" | "endAt" | "timefreeAvailable">;

/** 这些编号的节目：先从那一天整个地区的节目表里找，表里没有的才一档档问。 */
async function fetchPrograms(dayKey: string, areaId: string, ids: readonly string[]): Promise<Map<string, Program>> {
  const listed = parseSchedule(await fetchText(`https://radiko.jp/v3/program/date/${dayKey}/${areaId}.xml`).catch(() => ""), ids);
  await inParallel(ids.filter((id) => !listed.has(id)), async (id) => {
    const body = await getJson<{ program?: { stationId?: string; title?: string; performer?: string; imageUrl?: string; startAt?: string; endAt?: string } }>(
      `${CONTENT_BASE}/programs/${encodeURIComponent(id)}`,
    ).catch(() => null);
    const program = body?.program;
    if (!program?.stationId || !program.title || !program.startAt || !program.endAt) return;
    listed.set(id, {
      stationId: program.stationId,
      title: program.title,
      performer: tidy(program.performer ?? ""),
      imageUrl: program.imageUrl || null,
      startAt: tokyoCompactTimestamp(new Date(program.startAt)),
      endAt: tokyoCompactTimestamp(new Date(program.endAt)),
      timefreeAvailable: true,
    });
  });
  return listed;
}

async function fetchText(url: string): Promise<string> {
  const controller = new AbortController();
  const timer = window.setTimeout(() => controller.abort(), TIMEOUT_MS);
  try {
    const response = await fetch(url, { signal: controller.signal, credentials: "omit" });
    return response.ok ? await response.text() : "";
  } finally {
    window.clearTimeout(timer);
  }
}

/**
 * 整个地区一天的节目表有 800 多 KB，只取用得到的几十档，不整份解析。
 * 长节目分成几段播的，几段在表里是同一个编号，话题里写成「编号-第几段」。
 */
export function parseSchedule(xml: string, ids: readonly string[]): Map<string, Program> {
  const wanted = new Map<string, { id: string; nth: number | null }[]>();
  for (const id of ids) {
    const match = /^(.+)-(\d+)$/u.exec(id);
    const base = match?.[1] ?? id;
    wanted.set(base, [...(wanted.get(base) ?? []), { id, nth: match == null ? null : Number(match[2]) }]);
  }
  const found = new Map<string, Program>();
  for (const block of xml.split(/<station id="/u).slice(1)) {
    const stationId = block.slice(0, block.indexOf("\""));
    const seen = new Map<string, number>();
    for (const item of block.split("<prog id=\"").slice(1)) {
      const base = item.slice(0, item.indexOf("\""));
      const targets = wanted.get(base);
      if (targets == null) continue;
      const nth = (seen.get(base) ?? 0) + 1;
      seen.set(base, nth);
      const target = targets.find((it) => (it.nth ?? 1) === nth);
      if (target == null || found.has(target.id)) continue;
      const startAt = /\bft="(\d{14})"/u.exec(item)?.[1];
      const endAt = /\bto="(\d{14})"/u.exec(item)?.[1];
      const title = tidy(tag(item, "title"));
      if (startAt == null || endAt == null || title === "") continue;
      found.set(target.id, {
        stationId, title, performer: tidy(tag(item, "pfm")), imageUrl: tag(item, "img") || null, startAt, endAt, timefreeAvailable: (tag(item, "ts_in_ng") || "0") === "0",
      });
    }
  }
  return found;
}

const ENTITIES: Record<string, string> = { amp: "&", lt: "<", gt: ">", quot: "\"", apos: "'" };

function tag(xml: string, name: string): string {
  const open = xml.indexOf(`<${name}>`);
  const close = open < 0 ? -1 : xml.indexOf(`</${name}>`, open);
  if (close < 0) return "";
  return xml.slice(open + name.length + 2, close).replace(/&(#x?[\da-f]+|\w+);/giu, (whole, code: string) => {
    if (code[0] !== "#") return ENTITIES[code.toLowerCase()] ?? whole;
    const value = /^#x/iu.test(code) ? Number.parseInt(code.slice(2), 16) : Number(code.slice(1));
    return Number.isFinite(value) && value > 0 && value < 0x110000 ? String.fromCodePoint(value) : whole;
  });
}

const tidy = (text: string): string => text.replace(/[\s\u3000]+/gu, " ").trim();

function buildTopic(raw: RawTopic, programs: ReadonlyMap<string, Program>, chapters: ReadonlyMap<string, RawChapter[]>): Topic {
  const title = tidy(raw.title ?? "");
  const words = keywords(title);
  const talks: TopicTalk[] = [];
  const news: TopicTalk[] = [];
  const byProgram = new Map<string, { from: number; to: number }[]>();
  for (const clip of raw.clips ?? []) {
    if (clip.id == null || clip.toSec == null || clip.toSec <= (clip.fromSec ?? 0)) continue;
    byProgram.set(clip.id, [...(byProgram.get(clip.id) ?? []), { from: clip.fromSec ?? 0, to: clip.toSec }]);
  }
  for (const [id, clips] of byProgram) {
    const program = programs.get(id);
    const start = program == null ? null : parseTokyoCompactTimestamp(program.startAt);
    if (program == null || start == null) continue;
    const groups: Record<"talk" | "news", TopicPart[]> = { talk: [], news: [] };
    let said: { title: string; millis: number } | null = null;
    for (const { from, to } of clips.sort((a, b) => a.from - b.from)) {
      const chapter = chapterFor(chapters.get(id) ?? [], from, to);
      const kind = chapter == null ? "talk" : kindOf(chapter) === "news" || kindOf(chapter) === "traffic" ? "news" : "talk";
      const parts = groups[kind];
      const last = parts[parts.length - 1];
      if (last != null && start + from * 1000 - last.end < MERGE_MS) last.end = Math.max(last.end, start + to * 1000);
      else parts.push({ start: start + from * 1000, end: start + to * 1000 });
      const heading = kind === "talk" && chapter != null ? headingOf(chapter) : "";
      if (chapter != null && heading !== "" && (said == null || to - from > said.millis)) {
        const share = (to - from) / Math.max(1, (chapter.toSec ?? 0) - (chapter.fromSec ?? 0));
        if (share >= MOSTLY || words.some((word) => heading.includes(word))) said = { title: heading, millis: to - from };
      }
    }
    for (const [kind, parts] of [["talk", groups.talk], ["news", groups.news]] as const) {
      if (parts.length > 0) (kind === "talk" ? talks : news).push({ id, ...program, parts, said: kind === "talk" ? said?.title ?? null : null });
    }
  }
  const early = (a: TopicTalk, b: TopicTalk) => a.parts[0].start - b.parts[0].start;
  return { id: raw.id ?? title, title, description: tidy(raw.description ?? ""), talks: withoutSimulcasts(talks.sort(early)), news: withoutSimulcasts(news.sort(early)) };
}

/** 一样长、最多差一个字：有的台会把字写错（佐久間宣行 / 佐久間宜行）。 */
const alike = (a: string, b: string): boolean => a.length === b.length && [...a].filter((char, index) => char !== [...b][index]).length <= (a.length > 5 ? 1 : 0);

/** 联播：几个台同一时刻放同一档，radiko 每个台各列一次。声音是同一段，只留第一个，不然连着听会放两遍。 */
function withoutSimulcasts(talks: readonly TopicTalk[]): TopicTalk[] {
  const kept: TopicTalk[] = [];
  for (const talk of talks) {
    const [{ start, end }] = talk.parts;
    const title = showTitle(talk.title);
    const same = kept.some((other) => other.parts.some((part) =>
      // 各台写的节目名可能不一样，但两段的头尾都只差几秒，就是同一段声音。
      (Math.abs(start - part.start) < SAME_MS && Math.abs(end - part.end) < SAME_MS)
      || (alike(showTitle(other.title), title) && Math.min(end, part.end) - Math.max(start, part.start) > (end - start) / 2)));
    if (!same) kept.push(talk);
  }
  return kept;
}

/** 和这一段重叠最多的章节。 */
function chapterFor(chapters: readonly RawChapter[], from: number, to: number): RawChapter | null {
  let best: RawChapter | null = null;
  let most = 0;
  for (const chapter of chapters) {
    const overlap = Math.min(to, chapter.toSec ?? 0) - Math.max(from, chapter.fromSec ?? 0);
    if (overlap > most) {
      most = overlap;
      best = chapter;
    }
  }
  return best;
}

/** 章节的短标题；嘉宾章节去掉「ゲスト : 名字 -」，歌的章节没有可说的。 */
function headingOf(chapter: RawChapter): string {
  if (kindOf(chapter) === "music") return "";
  const title = tidy(chapter.title || chapter.titleLong || "");
  return title.replace(/^ゲスト\s*[:：]\s*.+?\s*[-－–—]\s*(?=\S)/u, "");
}

/** 话题标题里能认出它的词：三个以上的片假名、两个以上的汉字、英文。 */
function keywords(title: string): string[] {
  return title.match(/[ァ-ヺー]{3,}|[一-鿿々]{2,}|[A-Za-z]{2,}/gu) ?? [];
}
