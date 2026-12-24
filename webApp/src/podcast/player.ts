/**
 * 播客的播放器。播客是一个普通的 MP3，和广播的 HLS 分开：自己一个 <audio>，换集也用同一个
 * （iPhone 只让用户点过的那个元素自己接着放下一集）。
 */
import { useSyncExternalStore } from "react";
import { fetchEpisode, type Episode } from "./api";
import { podcastMemory, SPEEDS } from "./memory";

export interface PodcastPlayback {
  episode: Episode | null;
  /** 播到第几秒；大约每秒更新一次，要更准的用 podcastPlayer.position()。 */
  position: number;
  duration: number;
  playing: boolean;
  /** 在等声音：刚点了播放、拖到没下载的地方。 */
  loading: boolean;
  error: "network" | "gone" | null;
  /** 同一个频道里前后的集，旧的在前面。 */
  queue: readonly Episode[];
}

const IDLE: PodcastPlayback = { episode: null, position: 0, duration: 0, playing: false, loading: false, error: null, queue: [] };
/** 每隔这么久记一次听到哪里。 */
const NOTE_EVERY_MS = 10_000;
/** 一秒里报告这么多次位置就够了。 */
const TICK_MS = 1_000;
const END_MARGIN_SEC = 1;

let state = IDLE;
const listeners = new Set<() => void>();
let element: HTMLAudioElement | null = null;
/** 想要在放：缓冲、换集的途中也是 true。 */
let wanted = false;
/** 资料到了以后要跳到的地方；元素还不能跳时先记着。 */
let pendingSeek: number | null = null;
let retried = false;
let notedAt = 0;
let tickedAt = 0;
/** 每次换集加一：等的时候又换了的，旧的那次不算。 */
let attempt = 0;
let titleOf: (episode: Episode) => string = (episode) => episode.rawTitle;
/** 一集放完了先问它：回答 true 是接下来放什么它来管（稍后听的下一档），不再自动接同一个播客的下一集。 */
let onFinished: (episode: Episode) => boolean = () => false;

function set(next: Partial<PodcastPlayback>): void {
  state = { ...state, ...next };
  for (const listener of listeners) listener();
}

function now(): number {
  if (state.episode == null) return 0;
  if (pendingSeek != null) return pendingSeek;
  return element == null || element.readyState === 0 ? state.position : element.currentTime;
}

function remember(ended = false): void {
  if (state.episode == null) return;
  notedAt = Date.now();
  podcastMemory.note(state.episode, titleOf(state.episode), now(), ended);
}

function audio(): HTMLAudioElement {
  if (element != null) return element;
  const created = document.createElement("audio");
  created.preload = "auto";
  created.setAttribute("data-podcast", "");
  created.style.display = "none";
  document.body.append(created);
  const live = () => state.episode != null;
  created.addEventListener("loadedmetadata", () => {
    if (!live()) return;
    if (Number.isFinite(created.duration) && created.duration > 0) set({ duration: created.duration });
    if (pendingSeek != null) {
      created.currentTime = Math.min(pendingSeek, Math.max(0, state.duration - END_MARGIN_SEC));
      pendingSeek = null;
    }
    created.playbackRate = podcastMemory.state.speed;
  });
  created.addEventListener("playing", () => {
    retried = false;
    set({ playing: true, loading: false, error: null, position: now() });
  });
  created.addEventListener("pause", () => {
    if (!live() || created.ended) return;
    // 系统（来电、别的应用）让它停的，也算暂停。换集时的停不算。
    if (created.hasAttribute("src") && created.readyState > 0) {
      wanted = false;
      set({ playing: false, loading: false, position: now() });
      remember();
    }
  });
  created.addEventListener("waiting", () => {
    if (wanted) set({ loading: true });
  });
  created.addEventListener("seeked", () => set({ position: now() }));
  created.addEventListener("timeupdate", () => {
    const time = Date.now();
    if (time - tickedAt >= TICK_MS && live() && !created.seeking) {
      tickedAt = time;
      set({ position: now() });
    }
    if (time - notedAt >= NOTE_EVERY_MS && !created.paused) remember();
  });
  created.addEventListener("ended", () => {
    if (!live()) return;
    remember(true);
    const next = neighbour(1);
    if (!onFinished(state.episode!) && podcastMemory.state.autoNext && next != null) {
      start(next, state.queue, 0);
      return;
    }
    wanted = false;
    set({ playing: false, loading: false, position: state.duration });
  });
  created.addEventListener("error", () => {
    if (live() && created.hasAttribute("src")) void recover();
  });
  window.addEventListener("pagehide", () => remember());
  document.addEventListener("visibilitychange", () => {
    if (document.hidden) remember();
  });
  element = created;
  return created;
}

/** 出错了：地址可能换过（重新传了文件），重新问一次再接着放；还不行才告诉用户。 */
async function recover(): Promise<void> {
  const { episode } = state;
  const mine = attempt;
  if (episode == null) return;
  const at = now();
  if (!retried && wanted) {
    retried = true;
    set({ loading: true });
    const fresh = await fetchEpisode(episode.id, true).catch(() => undefined);
    if (mine !== attempt) return;
    if (fresh === null) {
      wanted = false;
      set({ playing: false, loading: false, error: "gone", position: at });
      return;
    }
    await new Promise((resolve) => window.setTimeout(resolve, 800));
    if (mine !== attempt || !wanted) return;
    load(fresh ?? episode, at);
    return;
  }
  wanted = false;
  set({ playing: false, loading: false, error: "network", position: at });
}

function load(episode: Episode, at: number): void {
  const target = audio();
  pendingSeek = at > 0 ? at : null;
  target.src = episode.audioUrl;
  target.playbackRate = podcastMemory.state.speed;
  // 换了地址以后浏览器会把速度改回 defaultPlaybackRate。
  target.defaultPlaybackRate = podcastMemory.state.speed;
  if (!wanted) return;
  target.play().catch((error: Error) => {
    // 被下一次加载打断的不算；浏览器不让自己出声的，停着等用户点。
    if (error.name === "AbortError") return;
    if (error.name === "NotAllowedError") {
      wanted = false;
      set({ playing: false, loading: false });
    }
  });
}

function start(episode: Episode, queue: readonly Episode[], at: number, play = true): void {
  attempt += 1;
  retried = false;
  wanted = play;
  tickedAt = 0;
  notedAt = Date.now();
  set({ episode, queue, position: at, duration: episode.durationSec, playing: false, loading: play, error: null });
  load(episode, at);
}

function neighbour(by: -1 | 1): Episode | null {
  const index = state.queue.findIndex((item) => item.id === state.episode?.id);
  return index < 0 ? null : state.queue[index + by] ?? null;
}

export const podcastPlayer = {
  get state(): PodcastPlayback {
    return state;
  },
  position: now,
  /** 记下来的标题按界面语言整理过的写。 */
  setTitles(next: (episode: Episode) => string): void {
    titleOf = next;
  },
  setFinished(next: (episode: Episode) => boolean): void {
    onFinished = next;
  },
  /** 放这一集。[at] 不写时从上次听到的地方接着；同一集正放着就只是跳过去。 */
  play(episode: Episode, list: readonly Episode[], at?: number, play = true): void {
    const queue = [...new Map([...list, episode].map((item) => [item.id, item])).values()].sort((a, b) => a.publishedAt - b.publishedAt);
    if (state.episode?.id === episode.id && state.error == null) {
      set({ queue });
      if (at != null) this.seek(at);
      if (play && !wanted) this.toggle();
      return;
    }
    remember();
    start(episode, queue, at ?? podcastMemory.resumeAt(episode.id), play);
  },
  /**
   * 点了 ▶、还要先问是哪一集时，在点的当下调用：iPhone 只让用户点过的 <audio> 出声，
   * 等资料回来再放就算不上「点过」了。这里只是碰一下这个元素，没有声音。
   */
  prime(): void {
    const target = audio();
    if (!target.hasAttribute("src")) target.load();
  },
  /** 列表后来才到：补上前后的集。 */
  setQueue(list: readonly Episode[]): void {
    const { episode } = state;
    if (episode == null || !list.some((item) => item.id === episode.id)) return;
    set({ queue: [...list].sort((a, b) => a.publishedAt - b.publishedAt) });
  },
  toggle(): void {
    const { episode } = state;
    if (episode == null) return;
    const target = audio();
    if (wanted) {
      wanted = false;
      target.pause();
      set({ playing: false, loading: false, position: now() });
      return;
    }
    wanted = true;
    if (state.error != null || !target.hasAttribute("src")) {
      start(episode, state.queue, now());
      return;
    }
    // 放完了再点：从头。
    if (target.ended || now() >= state.duration - END_MARGIN_SEC) target.currentTime = 0;
    set({ loading: target.readyState < 3 });
    target.play().catch((error: Error) => {
      if (error.name !== "AbortError") {
        wanted = false;
        set({ playing: false, loading: false });
      }
    });
  },
  seek(seconds: number): void {
    if (state.episode == null) return;
    const to = Math.min(Math.max(seconds, 0), Math.max(0, state.duration - END_MARGIN_SEC));
    const target = audio();
    if (target.readyState === 0) pendingSeek = to;
    else target.currentTime = to;
    tickedAt = 0;
    set({ position: to });
  },
  skip(seconds: number): void {
    this.seek(now() + seconds);
  },
  neighbour,
  step(by: -1 | 1): void {
    const next = neighbour(by);
    if (next == null) return;
    remember();
    start(next, state.queue, podcastMemory.resumeAt(next.id));
  },
  nextSpeed(): void {
    const index = SPEEDS.findIndex((speed) => speed === podcastMemory.state.speed);
    const speed = SPEEDS[(index + 1) % SPEEDS.length];
    podcastMemory.setSpeed(speed);
    if (element != null) {
      element.playbackRate = speed;
      element.defaultPlaybackRate = speed;
    }
  },
  /** 去听广播了：收掉，记住听到哪里。 */
  close(): void {
    if (state.episode == null) return;
    remember();
    attempt += 1;
    wanted = false;
    pendingSeek = null;
    if (element != null) {
      element.pause();
      element.removeAttribute("src");
      element.load();
    }
    state = IDLE;
    for (const listener of listeners) listener();
  },
};

const subscribe = (listener: () => void) => {
  listeners.add(listener);
  return () => listeners.delete(listener);
};

/** 只取要用的那一项：位置每秒变一次，不相干的界面不用跟着重新渲染。 */
export function usePodcast<T extends string | number | boolean | Episode | readonly Episode[] | null>(select: (playback: PodcastPlayback) => T): T {
  const read = () => select(state);
  return useSyncExternalStore(subscribe, read, read);
}

export function usePodcastPlayback(): PodcastPlayback {
  return useSyncExternalStore(subscribe, () => state, () => state);
}
