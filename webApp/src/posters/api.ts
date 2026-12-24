/**
 * radiko 首页的海报和它们背后的特集。海报的名单、顺序、图片都直接向 radiko 要（不经 Worker），它换了这里就跟着换。
 * 官方名单里混着推广：只留通向播客和特集的，其余的（别的网站、商城、加好友）去掉。
 */
import { tokyoCompactTimestamp } from "../broadcastDay";
import { CONTENT_BASE, getJson, seedRecord, type RawRecord } from "../chapters/radikoContent";
import { fetchChannel, fetchEpisode } from "../podcast/api";
import type { PopularProgram } from "../search/understand";

export type PosterLink = { kind: "special" | "channel" | "episode"; id: string };

export interface Poster {
  id: string;
  imageUrl: string;
  link: PosterLink;
  /** 官方给海报写的一句话。 */
  name: string;
  /** 侧脊上竖着写的短名字。 */
  spine: string;
}

interface RawBanner {
  id?: string;
  name?: string;
  url?: string;
  imageUrl?: string;
  displayOrder?: string;
}

const tidy = (text: string | undefined): string => (text ?? "").replace(/[\s\u3000]+/gu, " ").trim();

/** 官方的链接写成 App 用的 radiko://radiko.jp/…；认不出来的都当推广。 */
export function posterLink(url: string): PosterLink | null {
  const match = /^(?:radiko|https):\/\/radiko\.jp\/(specialties|podcast\/channels|podcast\/episodes)\/([\w-]+)\/?(?:[?#].*)?$/u.exec(url);
  if (match == null) return null;
  return { kind: match[1] === "specialties" ? "special" : match[1] === "podcast/channels" ? "channel" : "episode", id: match[2] };
}

/** 侧脊放不下整句话：去掉「もっと」「をラジオでも楽しもう」「特集」这些套话。 */
export function shortName(text: string): string {
  const name = tidy(text)
    .replace(/^もっと/u, "")
    .replace(/[!！。]+$/u, "")
    .replace(/を(?:ラジオでも)?(?:もっと)?楽しもう$/u, "")
    .replace(/をご紹介$/u, "")
    .replace(/(?:(?:関連)?番組)?特集(?:ページ)?$/u, "")
    .trim();
  return name === "" ? tidy(text) : name;
}

/** 海报自己的名字够短就用它（「年間ランキング2026」），不然用特集、播客的标题。 */
const BRIEF = 12;

async function spineOf(link: PosterLink, name: string): Promise<string> {
  if (link.kind === "channel") return (await fetchChannel(link.id))?.title || name;
  if (link.kind === "episode") return (await fetchEpisode(link.id))?.channelTitle || name;
  if ([...name].length <= BRIEF) return shortName(name);
  return shortName((await fetchSpecial(link.id))?.title || name);
}

/** [known]：上次的名单。同一张海报的名字问过一次就记着。 */
export async function fetchPosters(known: readonly Poster[]): Promise<Poster[]> {
  const body = await getJson<{ homeBanners?: RawBanner[] }>(`${CONTENT_BASE}/contents/home_banners`);
  // 没拿到和「现在一张也没有」是两回事：前一种架子保持原样。
  if (body?.homeBanners == null) throw new Error("没拿到首页海报");
  const banners = [...body.homeBanners].sort((a, b) => Number(a.displayOrder ?? 0) - Number(b.displayOrder ?? 0));
  const posters = await Promise.all(banners.map(async (banner): Promise<Poster | null> => {
    const link = posterLink(banner.url ?? "");
    if (link == null || !banner.id || !banner.imageUrl?.startsWith("https://")) return null;
    const name = tidy(banner.name);
    const before = known.find((poster) => poster.id === banner.id && poster.name === name);
    const spine = before?.spine ?? (await spineOf(link, name).catch(() => shortName(name)));
    return { id: banner.id, imageUrl: banner.imageUrl, link, name, spine };
  }));
  return posters.filter((poster): poster is Poster => poster != null);
}

// ───────────── 特集 ─────────────

export type SpecialItem =
  /** 一个节目：最近能回听的一期另外问（fetchShow）。 */
  | { kind: "show"; id: string; note: string }
  | { kind: "podcast"; id: string; note: string }
  /** 指定的某一次播出。 */
  | { kind: "airing"; id: string; note: string }
  | { kind: "person"; id: string; imageUrl: string | null };

export interface SpecialSection {
  id: string;
  title: string;
  description: string;
  items: SpecialItem[];
}

export interface Special {
  id: string;
  title: string;
  description: string;
  imageUrl: string | null;
  sections: SpecialSection[];
}

interface RawItem {
  type?: string;
  id?: string;
  recommendationText?: string;
  eventId?: string;
  actorKey?: string;
  imageUrl?: string;
}

interface RawSection {
  id?: string;
  title?: string;
  description?: string;
  radikontents?: { items?: RawItem[] };
  radikontentsLatest?: { items?: RawItem[] };
  event?: { items?: RawItem[] };
  personality?: { items?: RawItem[] };
}

interface RawSpecial {
  id?: string;
  title?: string;
  description?: string;
  headerImageUrl?: string;
  sections?: RawSection[];
}

function parseItems(section: RawSection): SpecialItem[] {
  const contents = [...(section.radikontents?.items ?? []), ...(section.radikontentsLatest?.items ?? [])].flatMap((item): SpecialItem[] => {
    if (!item.id) return [];
    const note = tidy(item.recommendationText);
    if (item.type === "R_SEASON") return [{ kind: "show", id: item.id, note }];
    return item.type === "PODCAST_CHANNEL" ? [{ kind: "podcast", id: item.id, note }] : [];
  });
  const airings = (section.event?.items ?? []).flatMap((item): SpecialItem[] => (item.eventId ? [{ kind: "airing", id: item.eventId, note: "" }] : []));
  const people = (section.personality?.items ?? []).flatMap((item): SpecialItem[] => (item.actorKey ? [{ kind: "person", id: item.actorKey, imageUrl: item.imageUrl || null }] : []));
  return [...airings, ...contents, ...people];
}

const specials = remembering(async (id: string): Promise<Special | null> => {
  const raw = (await getJson<{ specialty?: RawSpecial }>(`${CONTENT_BASE}/contents/specialties/${encodeURIComponent(id)}`))?.specialty;
  if (raw?.id == null) return null;
  return {
    id: raw.id,
    title: tidy(raw.title),
    description: tidy(raw.description),
    imageUrl: raw.headerImageUrl || null,
    sections: (raw.sections ?? [])
      .map((section, index) => ({ id: section.id ?? String(index), title: tidy(section.title), description: tidy(section.description), items: parseItems(section) }))
      .filter((section) => section.items.length > 0),
  };
}, 60 * 60_000);

export const fetchSpecial = specials.get;
export const peekSpecial = specials.peek;

/** 特集里的一个节目：最近的一期，和它的名字、图。一期都找不到时 program 为 null。 */
export interface Show {
  title: string;
  imageUrl: string | null;
  program: PopularProgram | null;
  timefreeAvailable: boolean;
}

interface RawAiring extends RawRecord {
  stationId?: string;
  title?: string;
  endAt?: string;
  imageUrl?: string;
  /** tsInNg 不是 0 的不能回听。 */
  blackout?: { tsInNg?: number };
}

function parseAiring(raw: RawAiring | undefined): Show | null {
  if (!raw?.stationId || !raw.title || !raw.startAt || !raw.endAt) return null;
  const startAt = tokyoCompactTimestamp(new Date(raw.startAt));
  seedRecord(raw.stationId, startAt, raw);
  const program: PopularProgram = {
    stationId: raw.stationId,
    title: tidy(raw.title),
    performer: tidy(raw.performer),
    startAt,
    endAt: tokyoCompactTimestamp(new Date(raw.endAt)),
    imageUrl: raw.imageUrl || null,
  };
  return { title: program.title, imageUrl: program.imageUrl, program, timefreeAvailable: (raw.blackout?.tsInNg ?? 0) === 0 };
}

/**
 * 一个节目最近能回听的一期（[areaId] 的台优先）。停播了一阵的、还没播过的没有：再问一次它登记过的播出，
 * 连播出也没有就只剩名字和图。
 */
const shows = remembering(async (key: string): Promise<Show | null> => {
  const [id, areaId] = key.split("|");
  const season = encodeURIComponent(id);
  const latest = parseAiring((await getJson<{ program?: RawAiring }>(`${CONTENT_BASE}/programs/r_seasons/${season}/latest/chapter_highlights?currentPrefecture=${encodeURIComponent(areaId)}&timefreeDays=7`))?.program);
  if (latest != null) return latest;
  const listed = await getJson<{ programs?: RawAiring[] }>(`${CONTENT_BASE}/programs/search_with_explicit_keys?rSeasonId=${season}`).catch(() => null);
  const other = parseAiring(listed?.programs?.[0]);
  if (other != null) return other;
  const raw = (await getJson<{ rSeason?: { rSeasonName?: string; backgroundImageUrl?: string } }>(`${CONTENT_BASE}/r_seasons/${season}`))?.rSeason;
  return raw == null ? null : { title: tidy(raw.rSeasonName), imageUrl: raw.backgroundImageUrl || null, program: null, timefreeAvailable: false };
}, 60 * 60_000);

export const fetchShow = (id: string, areaId: string): Promise<Show | null> => shows.get(`${id}|${areaId}`);
export const peekShow = (id: string, areaId: string): Show | null | undefined => shows.peek(`${id}|${areaId}`);

const airings = remembering(async (id: string): Promise<Show | null> => parseAiring((await getJson<{ program?: RawAiring }>(`${CONTENT_BASE}/programs/${encodeURIComponent(id)}`))?.program), 60 * 60_000);

export const fetchAiring = airings.get;
export const peekAiring = airings.peek;

/** 取到过的留 [keepMs]；正在取的合成一次；出错的不记。同时最多取 6 个：一个特集能有几十个节目。 */
function remembering<T>(load: (key: string) => Promise<T>, keepMs: number): { get: (key: string) => Promise<T>; peek: (key: string) => T | undefined } {
  const known = new Map<string, { at: number; value: T }>();
  const running = new Map<string, Promise<T>>();
  return {
    get: (key) => {
      const hit = known.get(key);
      if (hit != null && Date.now() - hit.at < keepMs) return Promise.resolve(hit.value);
      const pending = running.get(key);
      if (pending != null) return pending;
      const task = inTurn(() => load(key)).then((value) => {
        known.set(key, { at: Date.now(), value });
        return value;
      }).finally(() => running.delete(key));
      running.set(key, task);
      return task;
    },
    peek: (key) => known.get(key)?.value,
  };
}

const PARALLEL = 6;
let busy = 0;
const waiting: (() => void)[] = [];

async function inTurn<T>(run: () => Promise<T>): Promise<T> {
  if (busy >= PARALLEL) await new Promise<void>((resolve) => waiting.push(resolve));
  busy += 1;
  try {
    return await run();
  } finally {
    busy -= 1;
    waiting.shift()?.();
  }
}
