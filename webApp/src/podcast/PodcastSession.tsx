import { useEffect } from "react";
import { usePodcastMemory } from "./memory";
import { podcastPlayer, usePodcastPlayback } from "./player";

/** 锁屏、通知栏、耳机上的播客控件：封面、进度条、后退 15 秒、前进 30 秒、下一集。广播的那套（mediaSession.ts）这时不登记。 */
export function PodcastSession({ title, onStop }: { title: string; onStop: () => void }) {
  const { episode, playing, loading, position, duration } = usePodcastPlayback();
  const { speed } = usePodcastMemory();
  const supported = typeof navigator !== "undefined" && "mediaSession" in navigator;
  const artist = episode?.channelTitle ?? "";
  const artwork = episode?.imageUrl ?? null;

  useEffect(() => {
    if (!supported || typeof MediaMetadata === "undefined") return;
    navigator.mediaSession.metadata = new MediaMetadata({ title, artist, artwork: artwork == null ? [] : [{ src: artwork }] });
  }, [artist, artwork, supported, title]);

  useEffect(() => {
    if (supported) navigator.mediaSession.playbackState = playing || loading ? "playing" : "paused";
  }, [loading, playing, supported]);

  useEffect(() => {
    if (!supported) return;
    const session = navigator.mediaSession;
    const handlers: [MediaSessionAction, MediaSessionActionHandler][] = [
      ["play", () => { if (!podcastPlayer.state.playing) podcastPlayer.toggle(); }],
      ["pause", () => { if (podcastPlayer.state.playing || podcastPlayer.state.loading) podcastPlayer.toggle(); }],
      ["stop", onStop],
      ["seekbackward", (details) => podcastPlayer.skip(-(details.seekOffset ?? 15))],
      ["seekforward", (details) => podcastPlayer.skip(details.seekOffset ?? 30)],
      ["seekto", (details) => { if (details.seekTime != null) podcastPlayer.seek(details.seekTime); }],
    ];
    for (const [action, handler] of handlers) register(session, action, handler);
    return () => {
      for (const [action] of handlers) register(session, action, null);
      try {
        session.setPositionState?.();
      } catch {
        // 清不掉也无所谓，下一次会覆盖。
      }
    };
    // onStop 每次渲染都是新函数，做的事一样。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [supported]);

  // 没有下一集时不登记，锁屏上就没有那个键。
  const hasNext = podcastPlayer.neighbour(1) != null;
  useEffect(() => {
    if (!supported || !hasNext) return;
    register(navigator.mediaSession, "nexttrack", () => podcastPlayer.step(1));
    return () => register(navigator.mediaSession, "nexttrack", null);
  }, [hasNext, supported]);

  useEffect(() => {
    if (!supported || duration <= 0) return;
    try {
      navigator.mediaSession.setPositionState?.({ duration, position: Math.min(position, duration), playbackRate: speed });
    } catch {
      // 个别浏览器对数值很挑剔，报告不了就算了。
    }
  }, [duration, position, speed, supported]);

  return null;
}

/** 有的浏览器不支持某些动作，登记时会抛错。 */
function register(session: MediaSession, action: MediaSessionAction, handler: MediaSessionActionHandler | null): void {
  try {
    session.setActionHandler(action, handler);
  } catch {
    // 不支持这个动作。
  }
}
