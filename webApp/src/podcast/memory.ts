/**
 * 播客记在这台设备上的东西：每一集听到哪里、播放速度、听完接不接着放。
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

export interface PodcastMemory {
  heard: Readonly<Record<string, HeardEpisode>>;
  speed: number;
  autoNext: boolean;
}

export const SPEEDS = [1, 1.2, 1.5, 2, 0.8] as const;
const STORAGE_KEY = "radikall.podcasts.v1";
/** 最多记这么多集，超过时先忘掉最久没听的。 */
const MAX_HEARD = 300;
/** 离结尾这么近就算听完了；开头这么短不算听过。 */
const DONE_LEFT_SEC = 30;
const MIN_HEARD_SEC = 15;

const EMPTY: PodcastMemory = { heard: {}, speed: 1, autoNext: true };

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
};

export function usePodcastMemory(): PodcastMemory {
  return useSyncExternalStore(subscribe, () => state, () => state);
}

/** 列表里那条线：听到了几分之几。 */
export function heardFraction(item: HeardEpisode | undefined): number {
  if (item == null) return 0;
  return item.done && item.at === 0 ? 1 : Math.min(1, item.at / item.duration);
}
