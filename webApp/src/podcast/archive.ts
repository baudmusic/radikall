/**
 * 一个播客的全部单集。radiko 没有公开「往前翻」的接口，但单集搜索是公开的、能一页页翻：
 * 用播客的名字去搜，这个播客的每一集都在里面（2026-12-24 抽查 40 个，全的都能取全，最大的 3014 集 61 页）。
 * 搜出来的不按日期排，还夹着别的播客，所以要翻完了才能放进列表，翻的途中只说取到了多少。
 */
import { useEffect, useState } from "react";
import { addEpisodes, fetchChannel, fetchEpisodePage, fetchEpisodes, peekEpisodes, type Episode } from "./api";

export interface ArchiveOf {
  id: string;
  title: string;
  episodeCount: number;
}

interface Walk {
  /** 下一页从哪里接着；第一页是空的。 */
  cursor: string;
  found: Map<string, Episode>;
  pages: number;
  state: "idle" | "running" | "failed" | "done";
  /** 翻完了还差几集（刚下架的、搜不到的）。 */
  missing: number;
  /** 还有几处在等：都走了就停下，下次从停的地方接着翻。 */
  holders: number;
  running: Promise<void> | null;
}

const PAGE = 50;
/** 名字很普通的播客会夹很多别的，多翻一些；还不全就算了。 */
const maxPages = (total: number): number => Math.ceil(total / PAGE) * 2 + 6;
/** 这么多集以内（最多 4 页）才不问用户就去取。 */
export const AUTO_LIMIT = 200;

const walks = new Map<string, Walk>();
const listeners = new Set<() => void>();
const publish = () => {
  for (const listener of listeners) listener();
};

function walkOf(id: string): Walk {
  let walk = walks.get(id);
  if (walk == null) {
    walk = { cursor: "", found: new Map(), pages: 0, state: "idle", missing: 0, holders: 0, running: null };
    walks.set(id, walk);
  }
  return walk;
}

async function step(channel: ArchiveOf, walk: Walk): Promise<void> {
  while (walk.holders > 0) {
    const page = await fetchEpisodePage(channel.title, walk.cursor, PAGE);
    if (page == null) throw new Error("search failed");
    for (const episode of page.episodes) if (episode.channelId === channel.id) walk.found.set(episode.id, episode);
    walk.pages += 1;
    const complete = walk.found.size >= channel.episodeCount;
    if (complete || page.next == null || walk.pages >= maxPages(channel.episodeCount)) {
      const all = addEpisodes(channel.id, [...walk.found.values()]);
      walk.missing = Math.max(0, channel.episodeCount - all.length);
      walk.found.clear();
      walk.state = "done";
      return;
    }
    walk.cursor = page.next;
    publish();
  }
  walk.state = "idle";
}

/** 取全部的单集；已经在取、取完了的不重复。 */
export function loadArchive(channel: ArchiveOf): Promise<void> {
  const walk = walkOf(channel.id);
  if (walk.state === "done") return Promise.resolve();
  if (walk.running != null) return walk.running;
  walk.state = "running";
  walk.running = step(channel, walk).catch(() => {
    walk.state = "failed";
  }).finally(() => {
    walk.running = null;
    publish();
  });
  publish();
  return walk.running;
}

/** 接着放要用的前后几集：新的在最新 10 集里就有；老的，集数不多时把全部取来。 */
export async function queueFor(episode: Episode): Promise<readonly Episode[] | null> {
  const newest = await fetchEpisodes(episode.channelId);
  if (newest?.some((item) => item.id === episode.id)) return newest;
  const channel = await fetchChannel(episode.channelId);
  if (channel == null || channel.episodeCount > AUTO_LIMIT) return null;
  const walk = walkOf(channel.id);
  walk.holders += 1;
  await loadArchive(channel).finally(() => {
    walk.holders -= 1;
  });
  return peekEpisodes(channel.id) ?? null;
}

export interface Archive {
  state: Walk["state"];
  /** 翻的途中：取到了多少集。 */
  got: number;
  missing: number;
  load: () => void;
}

export function useArchive(channel: ArchiveOf): Archive {
  const [, redraw] = useState(0);
  useEffect(() => {
    const walk = walkOf(channel.id);
    walk.holders += 1;
    const listener = () => redraw((count) => count + 1);
    listeners.add(listener);
    return () => {
      walk.holders -= 1;
      listeners.delete(listener);
    };
  }, [channel.id]);
  const walk = walks.get(channel.id);
  return { state: walk?.state ?? "idle", got: walk?.found.size ?? 0, missing: walk?.missing ?? 0, load: () => void loadArchive(channel) };
}
