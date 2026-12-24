import { SkipIcon, PauseIcon, PlayIcon } from "../nowPlaying/icons";
import { haptic } from "../touchMotion";
import type { LanguageCode } from "../types";
import { podcastCopy } from "./copy";
import { elapsed } from "./format";
import { podcastPlayer, usePodcastPlayback } from "./player";

/** 底部播放条的播客版：墨色、方图、听到第几分钟，右边前进 30 秒和播放。 */
export function PodcastBar({ language, title, japanese, onOpen }: { language: LanguageCode; title: string; japanese: boolean; onOpen: () => void }) {
  const copy = podcastCopy(language);
  const { episode, position, duration, playing, loading } = usePodcastPlayback();
  if (episode == null) return null;
  return (
    <div className="player-bar podcast" data-press="bar">
      <button type="button" className="player-bar-main" onClick={onOpen}>
        <span className="player-bar-swap" key={episode.id}>
          {episode.thumbUrl != null ? <img className="player-bar-art pod-bar-art" src={episode.thumbUrl} alt="" referrerPolicy="no-referrer" /> : null}
          <span className="player-bar-copy">
            <span className="player-bar-title tnum">
              <i aria-hidden="true" />
              <span className="clip1" lang="ja">{episode.channelTitle}</span>
              <span className="pod-bar-time">{elapsed(position)}</span>
            </span>
            <span className="player-bar-subtitle" lang={japanese ? "ja" : undefined}>{title}</span>
          </span>
        </span>
      </button>
      <button type="button" className="player-bar-next" data-press="round" aria-label={copy.forward30} onClick={() => { haptic(); podcastPlayer.skip(30); }}>
        <SkipIcon direction="forward" seconds={30} />
      </button>
      <button
        type="button"
        className="player-bar-action"
        data-press="round"
        aria-label={loading ? copy.loading : playing ? copy.pause : copy.resume}
        onClick={() => { haptic(); podcastPlayer.toggle(); }}
      >
        {loading ? <span className="player-bar-spinner" aria-hidden="true" /> : (
          <span className="glyph-swap" key={playing ? "pause" : "play"}>{playing ? <PauseIcon size={24} /> : <PlayIcon size={26} />}</span>
        )}
      </button>
      <span className="player-bar-progress" aria-hidden="true">
        <i style={{ width: `${(duration > 0 ? Math.min(1, position / duration) * 100 : 0).toFixed(1)}%` }} />
      </span>
    </div>
  );
}
