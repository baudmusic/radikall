import { useEffect, useRef, useState } from "react";
import type { CSSProperties, KeyboardEvent, PointerEvent as ReactPointerEvent, ReactNode } from "react";
import { haptic } from "../touchMotion";

export interface ProgressScrubberProps {
  /** 播放位置（0–1）。 */
  position: number;
  /** 已经播出的部分（0–1）：直播时等于 position，回听时整档都已播出。不能拖到这之后。 */
  available: number;
  /** 歌曲开始的位置（0–1），画成进度条上方的小刻度。 */
  ticks: readonly number[];
  /** 章节的分界（0–1）：进度条在这些地方断开 2px，一段就是一章。 */
  breaks?: readonly number[];
  leftLabel: string;
  rightLabel: string;
  label: string;
  valueText: string;
  /**
   * 松手后跳到哪里。为 null 时进度条只显示、不能拖（回听没接好之前，或者没有节目时）。
   * 按住以后手指可以在整个屏幕上左右滑，只看横向位置。
   */
  onSeek: ((fraction: number) => void) | null;
  /** 拖动时气泡里显示的内容（时间、当时在放的歌、比直播晚多少）。 */
  describe?: (fraction: number) => ReactNode;
  /** 新版导览：一个半透明的「手指」按住圆点往回拖一段，气泡跟着出来（只是演示，不改变播放）。 */
  demo?: boolean;
  /** 是哪一档：换了一档时圆点滑到新的位置，不直接跳过去。 */
  program?: string;
}

const GLIDE_MS = 480;

/** 手指动了这么多像素才看得出方向；按住这么久没动，就当是要拖。 */
const SLOP_PX = 7;
const HOLD_MS = 140;

/** 演示往回拖多少（占节目长度的比例）。 */
const DEMO_DISTANCE = 0.2;

/** 节目进度条：三种深浅（已播放实心、已播出半透明、未播出最淡），上方有歌曲刻度。 */
export function ProgressScrubber({
  position,
  available,
  ticks,
  breaks,
  leftLabel,
  rightLabel,
  label,
  valueText,
  onSeek,
  describe,
  demo = false,
  program = "",
}: ProgressScrubberProps) {
  const [settled, setSettled] = useState(program);
  useEffect(() => {
    if (settled === program) return;
    const timer = window.setTimeout(() => setSettled(program), GLIDE_MS);
    return () => window.clearTimeout(timer);
  }, [program, settled]);
  const trackRef = useRef<HTMLDivElement | null>(null);
  const [dragFraction, setDragFraction] = useState<number | null>(null);
  /** 手指按下了、还没分清是要拖进度，还是往下滑收起播放页（进度条正好在屏幕中间）。 */
  const pressRef = useRef<{ x: number; y: number; timer: number } | null>(null);
  const [pressing, setPressing] = useState(false);
  const shown = dragFraction ?? position;
  const demoTarget = clamp(position - DEMO_DISTANCE, Math.min(0.04, position), available);
  const showDemo = demo && onSeek != null && dragFraction == null && position - demoTarget > 0.03;

  function fractionAt(clientX: number): number {
    const rect = trackRef.current?.getBoundingClientRect();
    if (rect == null || rect.width === 0) {
      return position;
    }
    return clamp((clientX - rect.left) / rect.width, 0, available);
  }

  function endPress(): void {
    if (pressRef.current != null) window.clearTimeout(pressRef.current.timer);
    pressRef.current = null;
    setPressing(false);
  }
  useEffect(() => () => window.clearTimeout(pressRef.current?.timer), []);

  function handlePointerDown(event: ReactPointerEvent<HTMLDivElement>): void {
    if (onSeek == null) {
      return;
    }
    if (event.pointerType === "touch") {
      const { clientX, clientY } = event;
      setPressing(true);
      const timer = window.setTimeout(() => {
        endPress();
        setDragFraction(fractionAt(clientX));
      }, HOLD_MS);
      pressRef.current = { x: clientX, y: clientY, timer };
      return;
    }
    // 不让外层的「下拉收起播放页」手势接到这次按下。
    event.stopPropagation();
    // 抓住指针以后，手指滑出进度条（在整个屏幕上左右滑）也能继续收到移动和松手。
    try {
      event.currentTarget.setPointerCapture(event.pointerId);
    } catch {
      // 个别浏览器对合成或已结束的指针会抛错；拿不到也照样能拖，只是滑出元素后收不到事件。
    }
    setDragFraction(fractionAt(event.clientX));
  }

  function handlePointerMove(event: ReactPointerEvent<HTMLDivElement>): void {
    const press = pressRef.current;
    if (press != null) {
      const dx = Math.abs(event.clientX - press.x);
      const dy = Math.abs(event.clientY - press.y);
      if (dy > SLOP_PX && dy >= dx) {
        // 竖着动了：让给页面（往下滑收起、上下翻）。
        endPress();
      } else if (dx > SLOP_PX) {
        endPress();
        setDragFraction(fractionAt(event.clientX));
      }
      return;
    }
    if (dragFraction == null) {
      return;
    }
    event.stopPropagation();
    const next = fractionAt(event.clientX);
    // 手指拖过一首歌的开头：轻轻一震（只在触摸设备上）。
    if (event.pointerType !== "mouse" && ticks.some((tick) => (tick - dragFraction) * (tick - next) < 0)) {
      haptic();
    }
    setDragFraction(next);
  }

  function handlePointerUp(event: ReactPointerEvent<HTMLDivElement>): void {
    if (pressRef.current != null) {
      // 点一下：跳到点的地方。
      endPress();
      onSeek?.(fractionAt(event.clientX));
      return;
    }
    if (dragFraction == null) {
      return;
    }
    event.stopPropagation();
    const fraction = fractionAt(event.clientX);
    setDragFraction(null);
    onSeek?.(fraction);
  }

  function handleKeyDown(event: KeyboardEvent<HTMLDivElement>): void {
    if (onSeek == null) {
      return;
    }
    const step = event.key === "ArrowLeft" ? -0.02 : event.key === "ArrowRight" ? 0.02 : 0;
    if (step !== 0) {
      event.preventDefault();
      onSeek(clamp(position + step, 0, available));
    }
  }

  return (
    <div className="scrubber" data-gliding={settled !== program || undefined}>
      <div
        ref={trackRef}
        className={`scrubber-hit ${onSeek != null ? "draggable" : ""} ${dragFraction != null ? "dragging" : ""} ${pressing ? "pressing" : ""}`}
        role="slider"
        tabIndex={onSeek != null ? 0 : -1}
        aria-label={label}
        aria-valuemin={0}
        aria-valuemax={100}
        aria-valuenow={Math.round(shown * 100)}
        aria-valuetext={valueText}
        aria-disabled={onSeek == null}
        onPointerDown={handlePointerDown}
        onPointerMove={handlePointerMove}
        onPointerUp={handlePointerUp}
        onPointerCancel={() => {
          endPress();
          setDragFraction(null);
        }}
        onKeyDown={handleKeyDown}
      >
        <div className="scrubber-bar" style={breakMask(breaks)}>
          <div className="scrubber-track" />
          <div className="scrubber-avail" style={{ width: percent(available) }} />
          <div className="scrubber-fill" style={{ width: percent(shown) }} />
        </div>
        {ticks.map((tick, index) => (
          <div key={`${tick}-${index}`} className="scrubber-tick appear" style={{ left: percent(tick) }} />
        ))}
        <div className="scrubber-thumb" style={{ left: percent(shown) }} data-tour={onSeek != null ? "scrub" : undefined} />
        {showDemo ? (
          <div
            className="scrub-demo"
            aria-hidden="true"
            style={{ "--from": percent(position), "--to": percent(demoTarget) } as CSSProperties}
          >
            <span className="scrub-demo-move">
              {describe != null ? (
                <span className="scrubber-bubble scrub-demo-bubble" style={{ transform: `translateX(-${(demoTarget * 100).toFixed(1)}%)` }}>
                  {describe(demoTarget)}
                </span>
              ) : null}
              <span className="scrub-demo-thumb" />
              <span className="tour-finger on-stage scrub-demo-finger" />
            </span>
          </div>
        ) : null}
        {dragFraction != null && describe != null ? (
          // 气泡跟着手指走，但不超出进度条两端：越靠右越往左对齐。
          <div className="scrubber-bubble" style={{ left: percent(dragFraction), transform: `translateX(-${(dragFraction * 100).toFixed(1)}%)` }}>
            {describe(dragFraction)}
          </div>
        ) : null}
      </div>
      <div className="scrubber-labels tnum">
        <span>{leftLabel}</span>
        <span>{rightLabel}</span>
      </div>
    </div>
  );
}

/** 在每个分界处挖掉 2px：底、已播出、已播放三层一起断开。 */
function breakMask(breaks: readonly number[] | undefined): CSSProperties | undefined {
  if (breaks == null || breaks.length === 0) {
    return undefined;
  }
  const stops = breaks.flatMap((at) => {
    const p = percent(at);
    return [`#000 calc(${p} - 1px)`, `#0000 calc(${p} - 1px)`, `#0000 calc(${p} + 1px)`, `#000 calc(${p} + 1px)`];
  });
  const mask = `linear-gradient(90deg, ${stops.join(", ")})`;
  return { maskImage: mask, WebkitMaskImage: mask };
}

function percent(fraction: number): string {
  return `${(clamp(fraction, 0, 1) * 100).toFixed(2)}%`;
}

function clamp(value: number, min: number, max: number): number {
  return Math.min(Math.max(value, min), max);
}
