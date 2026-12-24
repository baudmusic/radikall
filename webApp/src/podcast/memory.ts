/**
 * 播客记在这台设备上的东西：每一集听到哪里、播放速度、听完接不接着放，收藏的播客，稍后听的单集。
 * 一集存着能单独显示的资料（标题、图、多长），「我的」里不用再去问 radiko。
 */
import { useSyncExternalStore } from "react";
import type { Episode } from "./api";

export interface HeardEpisode {
  id: string;
  channelId: string;
  title: string;
  channelTitle: string;
  imageUrl: string | null;
  /** 听到第几秒。 */
  at: number;
  duration: number;
  /** 听完过。 */
  done: boolean;
  /** 最后一次听的时刻。 */
  heardAt: number;
}

/** 收藏的播客。 */
export interface SavedPodcast {
  id: string;
  title: string;
  stationName: string;
  imageUrl: string | null;
  /** 最新的一集；还没查过为 null。 */
  latest: Episode | null;
  /** 上次查更新的时刻。 */
  checkedAt: number;
  /** 这个时刻以前发布的不算「更新」：收藏那一刻，或者用户划掉的那一集。 */
  newSince: number;
  /** 有新的一集时提醒。 */
  alerts: boolean;
}

export interface PodcastMemory {
  heard: Readonly<Record<string, HeardEpisode>>;
  speed: number;
  autoNext: boolean;
  /** 新收藏的在前。 */
  saved: readonly SavedPodcast[];
  /** 稍后听的单集，先加的在前。 */
  later: readonly Episode[];
}

export const SPEEDS = [1, 1.2, 1.5, 2, 0.8] as const;
const STORAGE_KEY = "radikall.podcasts.v1";
/** 最多记这么多集，超过时先忘掉最久没听的。 */
const MAX_HEARD = 300;
/** 离结尾这么近就算听完了；开头这么短不算听过。 */
const DONE_LEFT_SEC = 30;
const MIN_HEARD_SEC = 15;

/** 「继续收听」里的播客不会过期：这么久没碰过的就不列了。 */
const RESUME_MS = 30 * 86_400_000;

const EMPTY: PodcastMemory = { heard: {}, speed: 1, autoNext: true, saved: [], later: [] };

function load(): PodcastMemory {
  try {
    const saved = JSON.parse(window.localStorage.getItem(STORAGE_KEY) ?? "null") as Partial<PodcastMemory> | null;
    if (saved == null || typeof saved !== "object") return EMPTY;
    const heard: Record<string, HeardEpisode> = {};
    for (const [id, item] of Object.entries(saved.heard ?? {})) {
      if (item != null && item.id === id && typeof item.at === "number" && item.duration > 0) heard[id] = item;
    }
    return {
      heard,
      speed: SPEEDS.some((speed) => speed === saved.speed) ? saved.speed! : 1,
      autoNext: saved.autoNext !== false,
      saved: Array.isArray(saved.saved) ? saved.saved.filter((item) => typeof item?.id === "string") : [],
      later: Array.isArray(saved.later) ? saved.later.filter((item) => typeof item?.id === "string" && typeof item.audioUrl === "string") : [],
    };
  } catch {
    return EMPTY;
  }
}

let state = load();
const listeners = new Set<() => void>();

function update(next: Partial<PodcastMemory>): void {
  state = { ...state, ...next };
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(state));
  } catch {
    // 存不下时只在这次打开的页面里记着。
  }
  for (const listener of listeners) listener();
}

// 另一个标签页改了：跟着更新。
if (typeof window !== "undefined") {
  window.addEventListener("storage", (event) => {
    if (event.key !== STORAGE_KEY) return;
    state = load();
    for (const listener of listeners) listener();
  });
}

/** 介绍很长，存的时候不带；要看时再取。 */
const slim = (episode: Episode): Episode => ({ ...episode, description: null });

function insert<T>(list: readonly T[], item: T, index: number): T[] {
  const next = [...list];
  next.splice(Math.min(Math.max(index, 0), next.length), 0, item);
  return next;
}

const change = (id: string, next: Partial<SavedPodcast>) => update({ saved: state.saved.map((item) => (item.id === id ? { ...item, ...next } : item)) });

const subscribe = (listener: () => void) => {
  listeners.add(listener);
  return () => listeners.delete(listener);
};

export const podcastMemory = {
  get state(): PodcastMemory {
    return state;
  },
  setSpeed: (speed: number) => update({ speed }),
  setAutoNext: (autoNext: boolean) => update({ autoNext }),
  /** 记下听到第几秒。刚点开没听几秒的不记，免得「没听完的」里全是点错的。 */
  note(episode: Episode, title: string, at: number, ended = false): void {
    const before = state.heard[episode.id];
    if (before == null && at < MIN_HEARD_SEC && !ended) return;
    const done = ended || at >= episode.durationSec - DONE_LEFT_SEC;
    const item: HeardEpisode = {
      id: episode.id,
      channelId: episode.channelId,
      title,
      channelTitle: episode.channelTitle,
      imageUrl: episode.thumbUrl,
      at: done ? 0 : Math.max(0, Math.round(at)),
      duration: episode.durationSec,
      done: done || (before?.done === true && at < MIN_HEARD_SEC),
      heardAt: Date.now(),
    };
    const entries = Object.values({ ...state.heard, [episode.id]: item }).sort((a, b) => b.heardAt - a.heardAt).slice(0, MAX_HEARD);
    update({ heard: Object.fromEntries(entries.map((entry) => [entry.id, entry])) });
  },
  /** 接着听的话从第几秒开始：没听过、听完了的从头。 */
  resumeAt: (id: string): number => state.heard[id]?.at ?? 0,

  // ───── 收藏 ─────
  savedOf: (id: string): SavedPodcast | undefined => state.saved.find((item) => item.id === id),
  /** 收藏（已经收藏过就什么都不做）。以前发布的不算更新，所以不用马上去查。 */
  save(channel: { id: string; title: string; stationName: string; imageUrl: string | null }): void {
    if (this.savedOf(channel.id) != null) return;
    const now = Date.now();
    const { id, title, stationName, imageUrl } = channel;
    update({ saved: [{ id, title, stationName, imageUrl, latest: null, checkedAt: now, newSince: now, alerts: false }, ...state.saved] });
  },
  /** 取消收藏，返回它和原来的位置（撤销时放回去）；没收藏时返回 null。 */
  unsave(id: string): { item: SavedPodcast; index: number } | null {
    const index = state.saved.findIndex((item) => item.id === id);
    if (index < 0) return null;
    const item = state.saved[index];
    update({ saved: state.saved.filter((it) => it.id !== id) });
    return { item, index };
  },
  restoreSaved(item: SavedPodcast, index: number): void {
    if (this.savedOf(item.id) == null) update({ saved: insert(state.saved, item, index) });
  },
  setAlerts: (id: string, alerts: boolean) => change(id, { alerts }),
  noteLatest: (id: string, latest: Episode | null, checkedAt: number) => change(id, latest == null ? { checkedAt } : { latest: slim(latest), checkedAt }),
  setNewSince: (id: string, newSince: number) => change(id, { newSince }),

  // ───── 稍后听 ─────
  addLater(episode: Episode): void {
    if (!state.later.some((item) => item.id === episode.id)) update({ later: [...state.later, slim(episode)] });
  },
  /** 返回移走的那一集原来的位置；本来就不在里面时返回 -1。 */
  removeLater(id: string): number {
    const index = state.later.findIndex((item) => item.id === id);
    if (index >= 0) update({ later: state.later.filter((item) => item.id !== id) });
    return index;
  },
  restoreLater(episode: Episode, index: number): void {
    if (!state.later.some((item) => item.id === episode.id)) update({ later: insert(state.later, slim(episode), index) });
  },

  /** 从「继续收听」里拿掉：忘掉听到哪里。返回原来的记录。 */
  forget(id: string): HeardEpisode | null {
    const item = state.heard[id];
    if (item == null) return null;
    const { [id]: gone, ...heard } = state.heard;
    update({ heard });
    return gone;
  },
  restoreHeard: (item: HeardEpisode) => update({ heard: { ...state.heard, [item.id]: item } }),
};

/** 收藏的播客里，有新的一集、还没听过的；刚发布的在前面。 */
export function newEpisodes(memory: PodcastMemory): { podcast: SavedPodcast; episode: Episode }[] {
  return memory.saved
    .flatMap((podcast) => (podcast.latest != null && podcast.latest.publishedAt > podcast.newSince && memory.heard[podcast.latest.id] == null ? [{ podcast, episode: podcast.latest }] : []))
    .sort((a, b) => b.episode.publishedAt - a.episode.publishedAt);
}

/** 听到一半的，刚听过的在前面。 */
export function halfHeard(memory: PodcastMemory, now: number): HeardEpisode[] {
  return Object.values(memory.heard).filter((item) => !item.done && item.at > 0 && now - item.heardAt < RESUME_MS).sort((a, b) => b.heardAt - a.heardAt);
}

export function usePodcastMemory(): PodcastMemory {
  return useSyncExternalStore(subscribe, () => state, () => state);
}

/** 列表里那条线：听到了几分之几。 */
export function heardFraction(item: HeardEpisode | undefined): number {
  if (item == null) return 0;
  return item.done && item.at === 0 ? 1 : Math.min(1, item.at / item.duration);
}
