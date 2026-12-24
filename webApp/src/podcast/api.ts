/**
 * radiko 播客的接口（12-24 量过）：不用登录、允许跨域、浏览器直接问，不占 Worker 的额度。
 * 「一个频道有哪些集」只公开最新的 10 集，更早的用单集搜索翻出来（archive.ts）。
 * 取过的放在内存里；逐字稿不存盘。
 */
import { tokyoCompactTimestamp } from "../broadcastDay";
import { CONTENT_BASE, getJson, parseChapters, type Chapter, type RawChapter, type TranscriptChunk } from "../chapters/radikoContent";
import { foldText, toJapaneseHan } from "../search/understand";
import { episodeTitle, type EpisodeTitle } from "./titles";

const BASE = `${CONTENT_BASE}/podcasts`;

export interface Channel {
  id: string;
  title: string;
  /** 哪个台出的；不是电台出的是制作方的名字。 */
  stationName: string;
  /** 这个台的台号；不是电台出的是别的编号。 */
  stationId: string;
  /** 所属的节目（radiko 登记的编号），多半一个，没有时为空。 */
  seasonIds: readonly string[];
  imageUrl: string | null;
  /** 列表里用的小图。 */
  thumbUrl: string | null;
  /** 介绍（HTML），用 programParagraphs 整理。 */
  description: string;
  episodeCount: number;
  /** 最近一次更新（毫秒）；不知道时为 null。 */
  updatedAt: number | null;
}

export interface Episode {
  id: string;
  channelId: string;
  channelTitle: string;
  stationName: string;
  /** radiko 上的原标题。 */
  rawTitle: string;
  /** 整理过的标题、嘉宾，和标题里写的播出日。 */
  title: EpisodeTitle;
  /** 这一集自己的图；没有时用频道的。 */
  imageUrl: string | null;
  /** 列表里用的小图。 */
  thumbUrl: string | null;
  /** 介绍（HTML）；null 是列表里没有带（太长），要用时用 fetchEpisode 重新问。 */
  description: string | null;
  audioUrl: string;
  durationSec: number;
  /** 发布的时刻（毫秒）。 */
  publishedAt: number;
  /** 属于哪一天 yyyyMMdd（东京）：标题里写了播出日就用它，不然是发布的那天。 */
  day: string;
  hasTranscript: boolean;
  hasChapters: boolean;
}

interface RawChannel {
  id?: string;
  workspaceId?: string;
  rSeasonIds?: string[];
  title?: string;
  description?: string;
  author?: string;
  stationName?: string;
  imageUrl?: string;
  largeThumbnailImageUrl?: string;
  thumbnailImageUrl?: string;
  episodeCount?: string;
  lastStartAt?: string;
}

interface RawEpisode {
  id?: string;
  channelId?: string;
  title?: string;
  description?: string;
  imageUrl?: string;
  thumbnailImageUrl?: string;
  audio?: { url?: string; durationSec?: string };
  startAt?: string;
  hasTranscription?: boolean;
  hasChapter?: boolean;
  channelTitle?: string;
  channelStationName?: string;
  channelImageUrl?: string;
  channelLargeThumbnailImageUrl?: string;
}

const PODCAST_ID = /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/u;
export const isPodcastId = (value: string): boolean => PODCAST_ID.test(value);

function parseEpisode(raw: RawEpisode): Episode | null {
  const durationSec = Number(raw.audio?.durationSec);
  const publishedAt = Date.parse(raw.startAt ?? "");
  const audioUrl = raw.audio?.url ?? "";
  if (raw.id == null || raw.channelId == null || !audioUrl.startsWith("https://") || !(durationSec > 0) || Number.isNaN(publishedAt)) return null;
  const published = tokyoCompactTimestamp(new Date(publishedAt)).slice(0, 8);
  const channelTitle = raw.channelTitle ?? "";
  const title = episodeTitle(raw.title ?? "", channelTitle, published);
  const cover = raw.channelLargeThumbnailImageUrl || raw.channelImageUrl || null;
  return {
    id: raw.id,
    channelId: raw.channelId,
    channelTitle,
    stationName: raw.channelStationName ?? "",
    rawTitle: raw.title ?? "",
    title,
    imageUrl: raw.imageUrl || raw.channelImageUrl || cover,
    thumbUrl: raw.thumbnailImageUrl || raw.imageUrl || cover,
    description: raw.description ?? null,
    audioUrl,
    durationSec,
    publishedAt,
    day: title.day ?? published,
    hasTranscript: raw.hasTranscription === true,
    hasChapters: raw.hasChapter === true,
  };
}

function parseChannel(raw: RawChannel | undefined): Channel | null {
  if (raw?.id == null) return null;
  const updatedAt = Date.parse(raw.lastStartAt ?? "");
  return {
    id: raw.id,
    title: (raw.title ?? "").replace(/[\s\u3000]+/gu, " ").trim(),
    stationName: raw.stationName || raw.author || "",
    stationId: raw.workspaceId ?? "",
    seasonIds: raw.rSeasonIds ?? [],
    imageUrl: raw.largeThumbnailImageUrl || raw.imageUrl || null,
    thumbUrl: raw.thumbnailImageUrl || raw.largeThumbnailImageUrl || raw.imageUrl || null,
    description: raw.description ?? "",
    episodeCount: Number(raw.episodeCount) || 0,
    updatedAt: Number.isNaN(updatedAt) ? null : updatedAt,
  };
}

/** 记住取过的；没取到、出错的不记，下次再试。 */
function remembered<T>(load: (id: string) => Promise<T | null>): { get: (id: string) => Promise<T | null>; peek: (id: string) => T | undefined; put: (id: string, value: T) => void; forget: (id: string) => void } {
  const requests = new Map<string, Promise<T | null>>();
  const known = new Map<string, T>();
  return {
    get: (id) => {
      const value = known.get(id);
      if (value !== undefined) return Promise.resolve(value);
      const running = requests.get(id);
      if (running != null) return running;
      const request = load(id).then((loaded) => {
        if (loaded != null) known.set(id, loaded);
        return loaded;
      }).finally(() => requests.delete(id));
      requests.set(id, request);
      return request;
    },
    peek: (id) => known.get(id),
    put: (id, value) => known.set(id, value),
    forget: (id) => known.delete(id),
  };
}

const channels = remembered<Channel>(async (id) => parseChannel((await getJson<{ channel?: RawChannel }>(`${BASE}/channels/${encodeURIComponent(id)}`))?.channel));

/** 列表里带来的频道资料就是全的：记下来，点进去不用再问一次。 */
function parseChannels(raw: readonly RawChannel[] | undefined): Channel[] {
  const found = (raw ?? []).map(parseChannel).filter((it): it is Channel => it != null);
  for (const channel of found) channels.put(channel.id, channel);
  return found;
}

const episodes = remembered<Episode>(async (id) => {
  const raw = (await getJson<{ episode?: RawEpisode }>(`${BASE}/episodes/${encodeURIComponent(id)}`))?.episode;
  return raw == null ? null : parseEpisode(raw);
});

/** 「最新」接口一次最多给这么多。 */
const NEWEST = 10;
/** 过了这么久再打开，重新看一眼有没有新的。 */
const NEWEST_FRESH_MS = 10 * 60_000;

/** 每个频道手上有的单集，新的在前面：先是最新的 10 集，取过全部的（archive.ts）就是全部。 */
const shelves = new Map<string, readonly Episode[]>();
const askedAt = new Map<string, number>();
const asking = new Map<string, Promise<readonly Episode[] | null>>();

/** 并进手上的列表。返回并好的。 */
export function addEpisodes(channelId: string, found: readonly Episode[]): readonly Episode[] {
  const byId = new Map((shelves.get(channelId) ?? []).map((episode) => [episode.id, episode]));
  // 已经有、还带着介绍的，不拿没带介绍的盖掉。
  for (const episode of found) if (!byId.has(episode.id) || episode.description != null) byId.set(episode.id, episode);
  const merged = [...byId.values()].sort((a, b) => b.publishedAt - a.publishedAt);
  shelves.set(channelId, merged);
  for (const episode of found) if (episodes.peek(episode.id) == null) episodes.put(episode.id, episode);
  return merged;
}

export const peekEpisodes = (channelId: string): readonly Episode[] | undefined => shelves.get(channelId);

/** 最新的几集（取过全部的给全部），直接问 radiko；没有的为 null。 */
export function fetchEpisodes(channelId: string): Promise<readonly Episode[] | null> {
  const known = shelves.get(channelId);
  if (known != null && Date.now() - (askedAt.get(channelId) ?? 0) < NEWEST_FRESH_MS) return Promise.resolve(known);
  const running = asking.get(channelId);
  if (running != null) return running;
  const request = getJson<{ episodes?: RawEpisode[] }>(`${BASE}/channels/${encodeURIComponent(channelId)}/latest_episodes?limit=${NEWEST}`)
    .then((body) => {
      const found = (body?.episodes ?? []).map(parseEpisode).filter((it): it is Episode => it != null);
      if (found.length === 0) return known ?? null;
      askedAt.set(channelId, Date.now());
      return addEpisodes(channelId, found);
    })
    // 只是想看看有没有新的，没看成：先用手上的。
    .catch((error: Error) => {
      if (known != null) return known;
      throw error;
    })
    .finally(() => asking.delete(channelId));
  asking.set(channelId, request);
  return request;
}

interface EpisodeSearch {
  episodes?: RawEpisode[];
  lastScore?: number;
  lastLetterType?: number;
  lastTitle?: string;
  lastEpisodeId?: string;
}

/** 单集搜索的一页，夹着别的频道。[cursor] 是上一页给的，第一页是空的；[next] 为 null 时没有了。介绍很长、多半用不到，不留。 */
export async function fetchEpisodePage(keywords: string, cursor: string, limit: number): Promise<{ episodes: Episode[]; next: string | null } | null> {
  const body = await getJson<EpisodeSearch>(`${BASE}/episodes/search_with_keywords?keywords=${encodeURIComponent(keywords)}&uid=&limit=${limit}${cursor}`);
  if (body == null) return null;
  const raw = body.episodes ?? [];
  return {
    episodes: raw.map(parseEpisode).filter((it): it is Episode => it != null).map((episode) => ({ ...episode, description: null })),
    next: raw.length < limit || body.lastEpisodeId == null
      ? null
      : `&lastScore=${body.lastScore ?? 0}&lastLetterType=${body.lastLetterType ?? 0}&lastTitle=${encodeURIComponent(body.lastTitle ?? "")}&lastEpisodeId=${encodeURIComponent(body.lastEpisodeId)}`,
  };
}

const chapterLists = remembered<readonly Chapter[]>(async (episodeId) => {
  const raw = (await getJson<{ chapters?: RawChapter[] }>(`${BASE}/episodes/${encodeURIComponent(episodeId)}/chapters`))?.chapters ?? [];
  const chapters = parseChapters(raw, 0, new Map());
  return chapters.length > 0 ? chapters : null;
});

/** 搬走了、只留一条告示的频道。 */
const MOVED = /チャンネル移行/u;

/** 一档广播节目（radiko 的节目编号）的播客，刚更新的在前面。没有的是空的，也记着，不重复问。 */
const seasons = remembered<readonly Channel[]>(async (seasonId) => {
  const body = await getJson<{ channels?: RawChannel[] }>(`${BASE}/channels?rSeasonId=${encodeURIComponent(seasonId)}`);
  return body == null ? null : parseChannels(body.channels).filter((channel) => !MOVED.test(channel.title)).sort((a, b) => (b.updatedAt ?? 0) - (a.updatedAt ?? 0));
});
export const fetchSeasonChannels = seasons.get;
export const peekSeasonChannels = seasons.peek;

/** 最新的一集：只问这一集，不用整张列表。 */
export async function fetchLatestEpisode(channelId: string): Promise<Episode | null> {
  const raw = (await getJson<{ episodes?: RawEpisode[] }>(`${BASE}/channels/${encodeURIComponent(channelId)}/latest_episodes`))?.episodes ?? [];
  const found = raw.map(parseEpisode).filter((it): it is Episode => it != null).sort((a, b) => b.publishedAt - a.publishedAt);
  for (const episode of found) if (episodes.peek(episode.id) == null) episodes.put(episode.id, episode);
  return found[0] ?? null;
}

/** 列表里顺带来的看点（单集榜）：没点开之前先用着，不另外取章节。 */
const givenParts = new Map<string, readonly Chapter[]>();
export const peekEpisodeParts = (episodeId: string): readonly Chapter[] | undefined => chapterLists.peek(episodeId) ?? givenParts.get(episodeId);

/** 频道榜先取这么多，点「全部」再取 100 个。 */
export const CHART_FIRST = 20;
export const CHART_ALL = 100;

const channelChart = remembered<readonly Channel[]>(async (limit) => {
  const found = parseChannels((await getJson<{ channels?: RawChannel[] }>(`${BASE}/channel_ranking?limit=${limit}`))?.channels);
  return found.length > 0 ? found : null;
});
export const fetchChannelChart = channelChart.get;
export const peekChannelChart = channelChart.peek;

interface RawRanked {
  episode?: RawEpisode;
  summary?: { chapters?: { startSec?: number; endSec?: number; summary?: string }[] };
}

/** 单集榜（20 集）：看点跟着一起来，展开时不用再取。 */
const episodeChart = remembered<readonly Episode[]>(async () => {
  const body = await getJson<{ episodesAndSummaries?: RawRanked[] }>(`${BASE}/episode_ranking_with_summary`);
  const found: Episode[] = [];
  for (const { episode: raw, summary } of body?.episodesAndSummaries ?? []) {
    const episode = raw == null ? null : parseEpisode(raw);
    if (episode == null) continue;
    found.push(episode);
    if (episodes.peek(episode.id) == null) episodes.put(episode.id, episode);
    givenParts.set(episode.id, parseChapters((summary?.chapters ?? []).map((part) => ({
      id: `${episode.id}-${part.startSec ?? 0}`,
      fromSec: part.startSec ?? 0,
      toSec: part.endSec,
      chapterType: /^ゲスト\s*[:：]/u.test(part.summary ?? "") ? "PODCAST_CHAPTER_TYPE_GUEST" : "PODCAST_CHAPTER_TYPE_TALK",
      titleLong: part.summary,
      isHighlighted: true,
    })), 0, new Map()));
  }
  return found.length > 0 ? found : null;
});
export const fetchEpisodeChart = episodeChart.get;
export const peekEpisodeChart = episodeChart.peek;

/** radiko 的 19 个分类；接口认的是这几个英文名。 */
export const CATEGORIES = [
  "Comedy", "Society & Culture", "Arts", "News", "Music", "Health & Fitness", "Leisure", "Business", "Education", "Fiction",
  "TV & Film", "Sports", "True Crime", "Kids & Family", "Religion & Spirituality", "History", "Technology", "Science", "Government",
] as const;
export type Category = (typeof CATEGORIES)[number];

const PAGE = 20;
export interface CategoryPage {
  channels: readonly Channel[];
  /** 接着往后取要给的 id；没有了为 null。 */
  next: string | null;
}
const usedPages = new Set<string>();
/** 一类里的一页，刚更新的在前面。键是「分类|上一页最后一个的 id」。 */
const categoryPages = remembered<CategoryPage>(async (key) => {
  usedPages.add(key);
  const [category, after] = key.split("|");
  const body = await getJson<{ channels?: RawChannel[] }>(`${BASE}/channels?mainCategory=${encodeURIComponent(category)}&limit=${PAGE}${after === "" ? "" : `&lastChannelId=${encodeURIComponent(after)}`}`);
  if (body == null) return null;
  const found = parseChannels(body.channels);
  return { channels: found.filter((channel) => !MOVED.test(channel.title)), next: found.length === PAGE ? found[found.length - 1].id : null };
});
export const fetchCategoryPage = categoryPages.get;
export const peekCategoryPage = categoryPages.peek;

/** 榜和分类半小时换一次；打开的时候才看，正看着时不动。 */
const CHART_FRESH_MS = 30 * 60_000;
let chartsAt = 0;
/** 换过了为 true：翻到第几页要从头来。 */
export function refreshCharts(): boolean {
  if (Date.now() - chartsAt < CHART_FRESH_MS) return false;
  chartsAt = Date.now();
  for (const key of [String(CHART_FIRST), String(CHART_ALL)]) channelChart.forget(key);
  episodeChart.forget("all");
  for (const key of usedPages) categoryPages.forget(key);
  usedPages.clear();
  return true;
}

export interface PodcastHits {
  channels: readonly Channel[];
  episodes: readonly Episode[];
}
const FOUND = 8;
/** 沢和澤、竜和龍、平假名和片假名都算一样，radiko 也是这么搜的。 */
const folded = (value: string): string => foldText(toJapaneseHan(value.normalize("NFKC")));

/** 搜一个词：频道和单集各一个请求。radiko 会凑数，名字、介绍里都没有这个词的不要；名字里有的排在前面。 */
const searches = remembered<PodcastHits>(async (key) => {
  const words = key.split(/[\s\u3000]+/u).map(folded).filter((word) => word !== "");
  const query = `keywords=${encodeURIComponent(key)}&uid=&limit=20`;
  const [found, foundEpisodes] = await Promise.all([
    getJson<{ channels?: RawChannel[] }>(`${BASE}/channels/search_with_keywords?${query}`),
    getJson<{ episodes?: RawEpisode[] }>(`${BASE}/episodes/search_with_keywords?${query}`),
  ]);
  if (found == null && foundEpisodes == null) return null;
  const has = (text: string) => words.every((word) => folded(text).includes(word));
  const ranked = <T>(items: readonly T[], name: (item: T) => string, about: (item: T) => string): T[] => [
    ...items.filter((item) => has(name(item))),
    ...items.filter((item) => !has(name(item)) && has(`${name(item)} ${about(item)}`)),
  ].slice(0, FOUND);
  const hits = (foundEpisodes?.episodes ?? []).map(parseEpisode).filter((it): it is Episode => it != null);
  return {
    channels: ranked(parseChannels(found?.channels).filter((channel) => !MOVED.test(channel.title)), (channel) => `${channel.title} ${channel.stationName}`, (channel) => channel.description),
    episodes: ranked(hits, (episode) => episode.rawTitle, (episode) => episode.description ?? ""),
  };
});
/** 按人名搜，最多的一页（各 50 个），不筛：是主持、做客还是只提到，由 people.ts 看。 */
export async function searchNamed(name: string): Promise<{ channels: readonly Channel[]; episodes: readonly Episode[] }> {
  const query = `keywords=${encodeURIComponent(name)}&uid=&limit=50`;
  const [found, foundEpisodes] = await Promise.all([
    getJson<{ channels?: RawChannel[] }>(`${BASE}/channels/search_with_keywords?${query}`),
    getJson<{ episodes?: RawEpisode[] }>(`${BASE}/episodes/search_with_keywords?${query}`),
  ]);
  return {
    channels: parseChannels(found?.channels).filter((channel) => !MOVED.test(channel.title)),
    episodes: (foundEpisodes?.episodes ?? []).map(parseEpisode).filter((it): it is Episode => it != null && !MOVED.test(it.channelTitle)),
  };
}

export const searchPodcasts = searches.get;
export const peekPodcastSearch = searches.peek;

export const fetchChannel = channels.get;
export const peekChannel = channels.peek;
/** [fresh]：不用记着的，重新问一次（音频的地址换过时）；没有这一集了为 null。 */
export const fetchEpisode = async (id: string, fresh = false): Promise<Episode | null> => {
  if (!fresh) return episodes.get(id);
  const raw = (await getJson<{ episode?: RawEpisode }>(`${BASE}/episodes/${encodeURIComponent(id)}`))?.episode;
  const episode = raw == null ? null : parseEpisode(raw);
  if (episode != null) episodes.put(id, episode);
  return episode;
};
/** 章节的时刻是从这一集开头算的毫秒。 */
export const fetchEpisodeChapters = chapterLists.get;
export const peekEpisodeChapters = chapterLists.peek;

/** 官方逐字稿；没有时为 null。时刻也是从开头算的毫秒。 */
export async function fetchEpisodeTranscript(episodeId: string, signal?: AbortSignal): Promise<TranscriptChunk[] | null> {
  const body = await getJson<{ chunks?: { fromSeconds?: number; toSeconds?: number; text?: string }[] }>(`${BASE}/episodes/${encodeURIComponent(episodeId)}/transcription`, signal);
  const chunks = (body?.chunks ?? [])
    .filter((chunk) => chunk.toSeconds != null && chunk.toSeconds > (chunk.fromSeconds ?? 0) && (chunk.text ?? "").trim() !== "")
    .map((chunk) => ({ start: (chunk.fromSeconds ?? 0) * 1000, end: chunk.toSeconds! * 1000, text: chunk.text!.trim() }))
    .sort((a, b) => a.start - b.start);
  return chunks.length > 0 ? chunks : null;
}
