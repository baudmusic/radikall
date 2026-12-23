import { useEffect, useReducer } from "react";
import { api } from "../api/client";
import { artistNames, bareName, comparable } from "../covers/matchSong";
import { findOnAppleMusic } from "../covers/songCovers";
import type { OnAirSong, SongIds } from "../types";

type Song = Pick<OnAirSong, "title" | "artist" | "appleId">;

export interface SongLink {
  name: string;
  /** finding：正在找；song：直接打开这首歌；search：打开搜好的结果页；none：没找到。 */
  state: "finding" | "song" | "search" | "none";
  href: string | null;
}

const ANDROID = typeof navigator !== "undefined" && /Android/iu.test(navigator.userAgent);

/**
 * Android 上点名打开某个 App 的某一页；没装就打开后面那个网页。
 * 只给网页地址开不到那首歌的才用它（网易云）。YouTube 的不要用：12-24 在 Brave 里显示「无法访问」，
 * 多半是它会拦下跳去 YouTube 应用的链接，拦下以后把这串地址当网址打开；换成普通网址就没有这个问题。
 */
function inApp(target: string, app: string, web: string): string {
  if (!ANDROID) return web;
  const [scheme, rest] = [target.slice(0, target.indexOf(":")), target.slice(target.indexOf(":") + 1)];
  return `intent:${rest}#Intent;scheme=${scheme};package=${app};S.browser_fallback_url=${encodeURIComponent(web)};end`;
}

const WIDE = typeof window !== "undefined" && window.matchMedia("(hover: hover)").matches;

/** 装了 Apple Music 的手机会自己用 App 打开这个网址。 */
const appleSong = (url: string) => url;
const neteaseSong = (id: string) => inApp(`orpheus://song/${id}`, "com.netease.cloudmusic", WIDE ? `https://music.163.com/#/song?id=${id}` : `https://y.music.163.com/m/song?id=${id}`);
const qqSong = (id: string) => (WIDE ? `https://y.qq.com/n/ryqq/songDetail/${id}` : `https://i.y.qq.com/v8/playsong.html?songmid=${id}`);

// ---- 找到过的记在本机：打开同一首歌的卡片不再问第二次。

interface Found extends SongIds {
  apple?: string | null;
}

const SOURCES = ["apple", "netease", "qq"] as const;
const STORAGE_KEY = "radikall.songlinks.v2";
const MAX_STORED = 400;
const DAY_MS = 86_400_000;
const FOUND_TTL_MS = 60 * DAY_MS;
/** 有哪家没有这首歌时，过几天再问一次：新歌常常晚几天才上架。 */
const MISSING_TTL_MS = 3 * DAY_MS;

/** 没查成的（断网、限速），这么久以内再打开也不重问。 */
const ASK_AGAIN_MS = 10 * 60_000;
/** 找了这么久还没回音，先写没找到，回来了再换成直达。 */
const PATIENCE_MS = 7_000;

const keyOf = (song: Song): string => `${comparable(song.title)}|${comparable(song.artist)}`;

let known: Map<string, { found: Found; at: number }> | null = null;

function remembered(): Map<string, { found: Found; at: number }> {
  if (known != null) return known;
  known = new Map();
  try {
    const now = Date.now();
    for (const [key, found, at] of JSON.parse(window.localStorage.getItem(STORAGE_KEY) ?? "[]") as [string, Found, number][]) {
      const complete = SOURCES.every((name) => found[name] != null);
      if (now - at < (complete ? FOUND_TTL_MS : MISSING_TTL_MS)) known.set(key, { found, at });
    }
  } catch {
    // 存的东西坏了就当没有，重新找。
  }
  return known;
}

function remember(key: string, found: Found): void {
  remembered().delete(key);
  remembered().set(key, { found, at: Date.now() });
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify([...remembered()].slice(-MAX_STORED).map(([name, entry]) => [name, entry.found, entry.at])));
  } catch {
    // 存满了也不影响这次。
  }
}

// ---- 去问。查到一家记一家；正在问的、刚问过没成的不重复问，同一首歌打开多少次都一样。

const asking = new Set<string>();
const askedAt = new Map<string, number>();
const listeners = new Set<() => void>();

function askFor(key: string, part: string, needed: boolean, request: () => Promise<Found>): void {
  const id = `${part}|${key}`;
  if (!needed || asking.has(id) || Date.now() - (askedAt.get(id) ?? -Infinity) < ASK_AGAIN_MS) return;
  asking.add(id);
  askedAt.set(id, Date.now());
  request()
    .then((answer) => remember(key, { ...remembered().get(key)?.found, ...answer }), () => undefined)
    .finally(() => {
      asking.delete(id);
      listeners.forEach((listener) => listener());
    });
}

/** 只问还不知道的：Apple Music 一次（直接问 iTunes），网易云和 QQ 合起来一次（经 Worker）。 */
function ask(song: Song): void {
  const key = keyOf(song);
  const found = remembered().get(key)?.found;
  askFor(key, "apple", found?.apple === undefined, async () => ({ apple: await findOnAppleMusic(song) }));
  askFor(key, "ids", found?.netease === undefined || found.qq === undefined, () => api.getSongIds(song.title, song.artist));
}

/**
 * 这首歌在各家的去处。只有歌曲卡用它：打开一首歌的卡片才查，每首歌查一次（一次 iTunes、一次 Worker），之后用记下来的。
 * 只给真的能到这首歌的地址：各家的搜索地址里，手机上实测只有 Spotify 和 YouTube Music 的会带着歌名搜好，
 * 网易云、QQ、Apple Music 的只会开到首页或空的搜索框，查不到就写没找到。
 */
export function useSongLinks(song: Song): SongLink[] {
  const key = keyOf(song);
  const [, refresh] = useReducer((count: number) => count + 1, 0);
  const [impatient, giveUp] = useReducer((_: string, next: string) => next, "");
  useEffect(() => {
    listeners.add(refresh);
    ask(song);
    refresh();
    const timer = window.setTimeout(() => giveUp(key), PATIENCE_MS);
    return () => {
      listeners.delete(refresh);
      window.clearTimeout(timer);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key]);

  const found = remembered().get(key)?.found ?? {};
  /** 这一家还有没有可能回来。 */
  const pending = (part: string) => impatient !== key && (asking.has(`${part}|${key}`) || !askedAt.has(`${part}|${key}`));
  // 括号里的说明和合作的人去掉，各家都更容易搜到。
  const names = artistNames(song.artist);
  const query = encodeURIComponent(`${bareName(song.title)} ${names[1] ?? names[0] ?? ""}`.trim());
  const link = (name: string, part: string, id: string | null | undefined, direct: (id: string) => string): SongLink =>
    id != null ? { name, state: "song", href: direct(id) } : { name, state: id === undefined && pending(part) ? "finding" : "none", href: null };
  return [
    link("Apple Music", "apple", found.apple, appleSong),
    { name: "Spotify", state: "search", href: `https://open.spotify.com/search/results/${query}` },
    { name: "YouTube Music", state: "search", href: `https://music.youtube.com/search?q=${query}` },
    link("网易云音乐", "ids", found.netease, neteaseSong),
    link("QQ 音乐", "ids", found.qq, qqSong),
  ];
}
