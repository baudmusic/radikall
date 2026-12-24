import { haptic } from "../touchMotion";
import type { PlayerCopy } from "./copy";
import { PauseIcon, PlayIcon, SkipIcon, StepIcon, StopIcon } from "./icons";

/**
 * 后退 15 秒 / 播放 / 前进 30 秒。直播时前进 30 秒置灰；回听入口关着时后退 15 秒也置灰。
 * 播放键：直播在播时是「停止」（方块），回听在播时是「暂停」（回听暂停会记住位置），没在播时是三角。
 */
export function TransportRow({
  copy,
  replay,
  isPlaying,
  isLoading,
  onToggle,
  onBack,
  onForward,
  steps = null,
}: {
  copy: PlayerCopy;
  replay: boolean;
  isPlaying: boolean;
  isLoading: boolean;
  onToggle: () => void;
  onBack: (() => void) | null;
  onForward: (() => void) | null;
  /** 连着听时最外边多两个键：上一档、下一档。 */
  steps?: { previousLabel: string; nextLabel: string; onPrevious: (() => void) | null; onNext: (() => void) | null } | null;
}) {
  const label = isLoading ? copy.loading : isPlaying ? (replay ? copy.pause : copy.stop) : copy.play;
  const step = (direction: "previous" | "next", text: string, run: (() => void) | null) => (
    <button
      type="button"
      className="transport-skip"
      data-press="round"
      aria-label={text}
      disabled={run == null}
      onClick={() => {
        haptic();
        run?.();
      }}
    >
      <StepIcon direction={direction} />
    </button>
  );
  return (
    <div className={`transport ${steps != null ? "chain" : ""}`.trim()}>
      {steps != null ? step("previous", steps.previousLabel, steps.onPrevious) : null}
      <button
        type="button"
        className="transport-skip"
        data-press="round"
        aria-label={copy.back15}
        disabled={onBack == null}
        onClick={() => {
          haptic();
          onBack?.();
        }}
      >
        <SkipIcon direction="back" seconds={15} />
      </button>
      <button
        type="button"
        className={`transport-play ${isLoading ? "loading" : ""}`}
        data-press="round"
        aria-label={label}
        aria-busy={isLoading}
        disabled={isLoading}
        onClick={onToggle}
      >
        {isLoading ? (
          <span className="transport-spinner" aria-hidden="true" />
        ) : (
          // 播放和停止 / 暂停图标交叉缩放淡入（手机上）。
          <span className="glyph-swap" key={isPlaying ? (replay ? "pause" : "stop") : "play"}>
            {isPlaying ? replay ? <PauseIcon /> : <StopIcon /> : <PlayIcon />}
          </span>
        )}
      </button>
      <button
        type="button"
        className="transport-skip"
        data-press="round"
        aria-label={copy.forward30}
        disabled={onForward == null}
        onClick={() => {
          haptic();
          onForward?.();
        }}
      >
        <SkipIcon direction="forward" seconds={30} />
      </button>
      {steps != null ? step("next", steps.nextLabel, steps.onNext) : null}
    </div>
  );
}
