/** 播客的分享链接：一个频道（?pod=），或者一集里的某一刻（?ep=&at=秒）。域名跟着现在的网站走。 */
import { isPodcastId } from "./api";

export type PodcastLink = { kind: "channel"; id: string } | { kind: "episode"; id: string; at: number };

export const channelLink = (id: string): string => `${window.location.origin}/?pod=${id}`;

export const episodeLink = (id: string, seconds: number): string => {
  const at = Math.floor(seconds);
  return `${window.location.origin}/?ep=${id}${at > 0 ? `&at=${at}` : ""}`;
};

/** 打开页面时的播客链接；读完就从地址栏里去掉。不是播客链接时为 null。 */
export function takePodcastLink(): PodcastLink | null {
  const params = new URLSearchParams(window.location.search);
  const channel = params.get("pod") ?? "";
  const episode = params.get("ep") ?? "";
  const link: PodcastLink | null = isPodcastId(episode)
    ? { kind: "episode", id: episode, at: Math.max(0, Math.floor(Number(params.get("at")) || 0)) }
    : isPodcastId(channel) ? { kind: "channel", id: channel } : null;
  if (link == null) return null;
  for (const key of ["pod", "ep", "at"]) params.delete(key);
  const rest = params.toString();
  window.history.replaceState(window.history.state, "", `${window.location.pathname}${rest === "" ? "" : `?${rest}`}${window.location.hash}`);
  return link;
}
