import type { PlayerCopy } from "./copy";
import { PlayIcon, SkipIcon, StopIcon } from "./icons";

/**
 * 后退 15 秒 / 播放 / 前进 30 秒。直播时前进 30 秒置灰；回听没接好之前后退 15 秒也置灰。
 * 直播的播放键是「停止」（方块），回听和暂停时是三角。
 */
export function TransportRow({
  copy,
  isPlaying,
  isLoading,
  onToggle,
  onBack,
  onForward,
}: {
  copy: PlayerCopy;
  isPlaying: boolean;
  isLoading: boolean;
  onToggle: () => void;
  onBack: (() => void) | null;
  onForward: (() => void) | null;
}) {
  return (
    <div className="transport">
      <button
        type="button"
        className="transport-skip"
        aria-label={copy.back15}
        disabled={onBack == null}
        onClick={() => onBack?.()}
      >
        <SkipIcon direction="back" seconds={15} />
      </button>
      <button
        type="button"
        className={`transport-play ${isLoading ? "loading" : ""}`}
        aria-label={isLoading ? copy.loading : isPlaying ? copy.stop : copy.play}
        aria-busy={isLoading}
        disabled={isLoading}
        onClick={onToggle}
      >
        {isLoading ? <span className="transport-spinner" aria-hidden="true" /> : isPlaying ? <StopIcon /> : <PlayIcon />}
      </button>
      <button
        type="button"
        className="transport-skip"
        aria-label={copy.forward30}
        disabled={onForward == null}
        onClick={() => onForward?.()}
      >
        <SkipIcon direction="forward" seconds={30} />
      </button>
    </div>
  );
}
