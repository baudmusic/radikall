/*
 * radiko 只给了灰封面的歌（约三成），到 iTunes 的公开搜索接口找专辑封面。
 *
 * 浏览器直接请求，不经过 Worker：Worker 每天的请求次数有上限，iTunes 的限速（每分钟约 20 次）又是按 IP 算的，
 * 各查各的最宽裕。请求要省着用：
 * - 歌单里带着 iTunes 编号的（灰封面里约四分之一）攒在一起一次查完，不管有几首；
 * - 没有编号的一首搜一次，在屏幕上停住了才搜，排队时划走了就不搜；
 * - 结果记在本机，同一首歌在哪里出现都只查一次。
 */
import { useEffect, useState } from "react";
import type { RefObject } from "react";
import { hasJapanese, artistNames, bareName, comparable, pickSong } from "./matchSong";
import type { OnAirSong } from "../types";

const STORAGE_KEY = "radikall.covers.v1";
const MAX_STORED = 800;
const DAY_MS = 86_400_000;
const FOUND_TTL_MS = 180 * DAY_MS;
/** 新歌常常过几天才上架，没找到的隔一周再查。 */
const MISSING_TTL_MS = 7 * DAY_MS;

const API = "https://itunes.apple.com";
const TIMEOUT_MS = 12_000;
/** 一次最多查几个编号（12-23 实测 40 个一批不到一秒，79 个一批会超时）。 */
const MAX_BATCH = 40;
/** 停住这么久才算在看，快速划过的不查。 */
const SETTLE_MS = 350;
const MAX_SEARCHES = 2;
const WINDOW_MS = 60_000;
const MAX_PER_WINDOW = 16;
const RETRY_LATER_MS = 10 * 60_000;

type Song = Pick<OnAirSong, "title" | "artist" | "appleId">;

function keyOf(song: Song): string {
  return `${comparable(song.title)}|${comparable(song.artist)}`;
}

// ---- 查过的结果。url 为空字符串表示查过、确实没有。

interface Entry {
  url: string;
  at: number;
}

let entries: Map<string, Entry> | null = null;

function known(): Map<string, Entry> {
  if (entries != null) return entries;
  entries = new Map();
  try {
    const now = Date.now();
    for (const [key, url, at] of JSON.parse(window.localStorage.getItem(STORAGE_KEY) ?? "[]") as [string, string, number][]) {
      if (now - at < (url === "" ? MISSING_TTL_MS : FOUND_TTL_MS)) entries.set(key, { url, at });
    }
  } catch {
    // 存的东西坏了就当没有，重新查。
  }
  return entries;
}

let saveTimer = 0;
function save(): void {
  window.clearTimeout(saveTimer);
  saveTimer = window.setTimeout(() => {
    try {
      const rows = [...known()].slice(-MAX_STORED).map(([key, { url, at }]) => [key, url, at]);
      window.localStorage.setItem(STORAGE_KEY, JSON.stringify(rows));
    } catch {
      // 存满了也不影响这次显示。
    }
  }, 500);
}

const listeners = new Map<string, Set<() => void>>();

function settle(key: string, url: string): void {
  known().set(key, { url, at: Date.now() });
  save();
  listeners.get(key)?.forEach((listener) => listener());
}

// ---- 请求

/** 页面上所有还没查到封面、带编号的歌：查其中一首时顺便一起查。 */
const withId = new Map<string, Song>();
/** 正停在屏幕上、等着查的。 */
const wanted = new Map<string, Song>();
const inFlight = new Set<string>();
/** 搜失败过一次的，再排一次队；又失败就过一阵再说。 */
const failedOnce = new Set<string>();
const retryAfter = new Map<string, number>();
const sentAt: number[] = [];
let pausedUntil = 0;
let searches = 0;
let looking = false;
let lookUpFailures = 0;
let pumpTimer = 0;

function pumpIn(delay: number): void {
  window.clearTimeout(pumpTimer);
  pumpTimer = window.setTimeout(pump, delay);
}

function pump(): void {
  const now = Date.now();
  while (sentAt.length > 0 && now - sentAt[0] > WINDOW_MS) sentAt.shift();
  const ready = [...wanted].filter(([key]) => !inFlight.has(key));
  if (ready.length === 0) return;
  const wait = sentAt.length >= MAX_PER_WINDOW ? sentAt[0] + WINDOW_MS - now : pausedUntil - now;
  if (wait > 0) {
    pumpIn(wait + 50);
    return;
  }
  if (!looking && ready.some(([key]) => withId.has(key))) {
    void lookUp();
    pumpIn(0);
    return;
  }
  const next = ready.find(([key]) => !withId.has(key));
  if (next != null && searches < MAX_SEARCHES) {
    void search(...next);
    pumpIn(0);
  }
}

interface ItunesRow {
  trackId?: number;
  collectionId?: number;
  trackName?: string;
  artistName?: string;
  artworkUrl100?: string;
  trackViewUrl?: string;
  collectionViewUrl?: string;
}

/** 被限速时整体停一分钟。出错抛异常，不能当成「没有封面」记下来。 */
async function ask(path: string, params: Record<string, string>): Promise<ItunesRow[]> {
  sentAt.push(Date.now());
  const abort = new AbortController();
  const timer = window.setTimeout(() => abort.abort(), TIMEOUT_MS);
  try {
    const response = await fetch(`${API}/${path}?${new URLSearchParams(params)}`, {
      signal: abort.signal,
      credentials: "omit",
      referrerPolicy: "no-referrer",
    });
    if (response.status === 403 || response.status === 429) pausedUntil = Date.now() + WINDOW_MS;
    if (!response.ok) throw new Error(`iTunes: HTTP ${response.status}`);
    return ((await response.json()) as { results?: ItunesRow[] }).results ?? [];
  } finally {
    window.clearTimeout(timer);
  }
}

/** 界面上最大 72px，三倍屏也够。 */
function artwork(row: ItunesRow): string {
  return row.artworkUrl100?.replace(/\/\d+x\d+bb\./u, "/300x300bb.") ?? "";
}

/** 一批编号一次查完。编号是 radiko 给的，不再比对歌名。 */
async function lookUp(): Promise<void> {
  // 正在看的排前面，剩下的名额给页面上其他带编号的。
  const batch = [...new Map([...[...wanted].filter(([key]) => withId.has(key)), ...withId])].slice(0, MAX_BATCH);
  batch.forEach(([key]) => inFlight.add(key));
  looking = true;
  let nextIn = 0;
  try {
    const found = new Map<string, string>();
    for (const row of await ask("lookup", { country: "jp", id: batch.map(([, song]) => song.appleId).join(",") })) {
      for (const id of [row.trackId, row.collectionId]) {
        if (id != null && !found.has(String(id))) found.set(String(id), artwork(row));
      }
    }
    lookUpFailures = 0;
    for (const [key, song] of batch) {
      withId.delete(key);
      const url = found.get(song.appleId ?? "");
      if (url) {
        wanted.delete(key);
        settle(key, url);
      }
      // 编号已经下架的留在 wanted 里，改用歌名搜。
    }
  } catch {
    // 一次能顶好几十次搜索，值得再试一次；还不行才改用歌名搜，只搜正在看的那几首。
    lookUpFailures += 1;
    if (lookUpFailures < 2) {
      nextIn = 2_000;
    } else {
      lookUpFailures = 0;
      batch.forEach(([key]) => withId.delete(key));
    }
  } finally {
    looking = false;
    batch.forEach(([key]) => inFlight.delete(key));
    pumpIn(nextIn);
  }
}

async function search(key: string, song: Song): Promise<void> {
  inFlight.add(key);
  searches += 1;
  try {
    const found = await searchSong(song);
    wanted.delete(key);
    failedOnce.delete(key);
    settle(key, found == null ? "" : artwork(found));
  } catch {
    wanted.delete(key);
    if (failedOnce.delete(key) || !listeners.has(key)) {
      retryAfter.set(key, Date.now() + RETRY_LATER_MS);
    } else {
      failedOnce.add(key);
      wanted.set(key, song);
    }
  } finally {
    searches -= 1;
    inFlight.delete(key);
    pumpIn(0);
  }
}

/** 歌曲页的地址：去掉统计参数；到美国区查的换回日本区（同一首歌各区编号一样）。 */
function songPage(row: ItunesRow | undefined): string | null {
  const url = row?.trackViewUrl ?? row?.collectionViewUrl;
  return url == null ? null : url.replace(/[?&]uo=\d+/u, "").replace("music.apple.com/us/", "music.apple.com/jp/");
}

/** Apple Music 上确切的这首歌（歌曲卡「去听完整版」）；没有时为 null，查不成时抛出。和找封面共用每分钟的次数。 */
export async function findOnAppleMusic(song: Song): Promise<string | null> {
  if (pausedUntil > Date.now()) throw new Error("iTunes: 限速中");
  if (song.appleId != null) {
    const rows = await ask("lookup", { country: "jp", id: song.appleId });
    const page = songPage(rows.find((row) => String(row.trackId) === String(song.appleId)) ?? rows[0]);
    if (page != null) return page;
  }
  return songPage(await searchSong(song));
}

/** 按歌名、歌手搜，歌名和歌手都对得上的那条。 */
async function searchSong(song: Song): Promise<ItunesRow | undefined> {
  const names = artistNames(song.artist);
  // 日本区把欧美歌手写成片假名，对不上；拉丁字母的歌手到美国区查。
  const japanese = hasJapanese(song.artist);
  const rows = await ask("search", {
    term: `${bareName(song.title)} ${names[1] ?? names[0] ?? ""}`.trim(),
    entity: "song",
    country: japanese ? "jp" : "us",
    lang: japanese ? "ja_jp" : "en_us",
    limit: "15",
  });
  return pickSong(song.title, song.artist, rows.map((row) => ({ title: row.trackName ?? "", artist: row.artistName ?? "", row })))?.row;
}

// ---- 给界面用

const visible = new Map<Element, (seen: boolean) => void>();
let observer: IntersectionObserver | null = null;

function watch(element: Element, onChange: (seen: boolean) => void): () => void {
  observer ??= new IntersectionObserver((changes) => {
    for (const change of changes) visible.get(change.target)?.(change.isIntersecting);
  });
  visible.set(element, onChange);
  observer.observe(element);
  return () => {
    visible.delete(element);
    observer?.unobserve(element);
  };
}

/**
 * 这首歌在 iTunes 上的封面；还没查到或者没有时为 null。[box] 看得见才会去查。
 * [song] 为 null 时什么也不做（封面不归这里管）。
 */
export function useSongCover(song: Song | null, box: RefObject<Element | null>): string | null {
  const key = song == null ? null : keyOf(song);
  const [, refresh] = useState(0);
  const title = song?.title ?? "";
  const artist = song?.artist ?? "";
  const appleId = song?.appleId ?? null;
  const settled = key == null || known().has(key);

  useEffect(() => {
    const element = box.current;
    if (key == null || settled || element == null) return;
    const target: Song = { title, artist, appleId };
    const listener = () => refresh((count) => count + 1);
    const group = listeners.get(key) ?? new Set();
    listeners.set(key, group.add(listener));
    if (appleId != null) withId.set(key, target);
    let timer = 0;
    const stopWatching = watch(element, (seen) => {
      window.clearTimeout(timer);
      if (!seen) {
        if (!inFlight.has(key)) wanted.delete(key);
        return;
      }
      timer = window.setTimeout(() => {
        if (known().has(key) || (retryAfter.get(key) ?? 0) > Date.now()) return;
        wanted.set(key, target);
        pumpIn(0);
      }, SETTLE_MS);
    });
    return () => {
      window.clearTimeout(timer);
      stopWatching();
      group.delete(listener);
      if (group.size === 0) {
        listeners.delete(key);
        withId.delete(key);
        if (!inFlight.has(key)) wanted.delete(key);
      }
    };
  }, [key, settled, title, artist, appleId, box]);

  return key == null ? null : known().get(key)?.url || null;
}

/** 已经查到的封面，不发请求；没有时为 null。 */
export function knownCover(song: Song): string | null {
  return known().get(keyOf(song))?.url || null;
}

/** 图片地址打不开了：这次先用色块，过一周再查。 */
export function forgetCover(song: Song): void {
  settle(keyOf(song), "");
}
