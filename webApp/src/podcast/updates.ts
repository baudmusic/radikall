/** 收藏的播客有没有新的一集：一个播客问 radiko 一次，直接从浏览器问；几小时内不重复。 */
import { useEffect, useRef } from "react";
import { fetchLatestEpisode, type Episode } from "./api";
import { podcastMemory, usePodcastMemory, type SavedPodcast } from "./memory";

const CHECK_EVERY_MS = 3 * 60 * 60_000;
/** 没问到时，过这么久再试。 */
const RETRY_MS = 10 * 60_000;
const AT_ONCE = 4;
const LOOK_EVERY_MS = 30 * 60_000;

let running: Promise<void> | null = null;

/** 查到时间了的那些；返回开着提醒、又真的有新一集的。 */
async function check(wanted: (podcast: SavedPodcast) => boolean): Promise<{ podcast: SavedPodcast; episode: Episode }[]> {
  // 另一次还在查：等它查完，剩下没到时间的自然就不用再问。
  while (running != null) await running;
  const now = Date.now();
  const due = podcastMemory.state.saved.filter((podcast) => wanted(podcast) && now - podcast.checkedAt >= CHECK_EVERY_MS);
  if (due.length === 0) return [];
  const found: { podcast: SavedPodcast; episode: Episode }[] = [];
  const queue = [...due];
  const work = async () => {
    for (let podcast = queue.shift(); podcast != null; podcast = queue.shift()) {
      const episode = await fetchLatestEpisode(podcast.id).catch(() => undefined);
      if (episode == null) {
        podcastMemory.noteLatest(podcast.id, null, episode === null ? now : now - CHECK_EVERY_MS + RETRY_MS);
        continue;
      }
      podcastMemory.noteLatest(podcast.id, episode, now);
      const known = Math.max(podcast.newSince, podcast.latest?.publishedAt ?? 0);
      if (podcast.alerts && episode.publishedAt > known && podcastMemory.state.heard[episode.id] == null) found.push({ podcast, episode });
    }
  };
  running = Promise.all(Array.from({ length: Math.min(AT_ONCE, due.length) }, work)).then(() => undefined).finally(() => {
    running = null;
  });
  await running;
  return found;
}

/**
 * [mine]（打开了「我的」）时查所有收藏的；平时页面开着，只查开了提醒的那几个。
 * 有新的一集、又开着提醒的，告诉 [onNew]。
 */
export function usePodcastUpdates(mine: boolean, onNew: (podcast: SavedPodcast, episode: Episode) => void): void {
  const { saved } = usePodcastMemory();
  const notify = useRef(onNew);
  notify.current = onNew;
  const alerts = saved.some((podcast) => podcast.alerts);
  useEffect(() => {
    if (!mine && !alerts) return;
    const look = () => {
      if (document.hidden) return;
      void check((podcast) => mine || podcast.alerts).then((found) => {
        for (const { podcast, episode } of found) notify.current(podcast, episode);
      });
    };
    look();
    const timer = window.setInterval(look, LOOK_EVERY_MS);
    document.addEventListener("visibilitychange", look);
    return () => {
      window.clearInterval(timer);
      document.removeEventListener("visibilitychange", look);
    };
  }, [mine, alerts]);
}
