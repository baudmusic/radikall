/* 播放页和节目表用的线性图标，24×24，颜色跟随 currentColor。 */

const stroke = {
  fill: "none",
  stroke: "currentColor",
  strokeWidth: 2,
  strokeLinecap: "round",
  strokeLinejoin: "round",
} as const;

export function ChevronIcon({ direction, size = 24 }: { direction: "down" | "up" | "left" | "right"; size?: number }) {
  const d = {
    down: "M6 9l6 6 6-6",
    up: "M6 15l6-6 6 6",
    left: "M15 6l-6 6 6 6",
    right: "M9 6l6 6-6 6",
  }[direction];
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" {...stroke}>
      <path d={d} />
    </svg>
  );
}

export function PlayIcon({ size = 24 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true">
      <path d="M8 5.2v13.6l11.2-6.8z" fill="currentColor" />
    </svg>
  );
}

export function StopIcon({ size = 20 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true">
      <rect x="5" y="5" width="14" height="14" rx="2.5" fill="currentColor" />
    </svg>
  );
}

export function SkipIcon({ direction, seconds }: { direction: "back" | "forward"; seconds: number }) {
  const back = direction === "back";
  return (
    <svg width="28" height="28" viewBox="0 0 24 24" aria-hidden="true" {...stroke} strokeWidth={1.6}>
      <path d={back ? "M4.5 12a7.5 7.5 0 1 0 2.2-5.3" : "M19.5 12a7.5 7.5 0 1 1-2.2-5.3"} />
      <path d={back ? "M4.5 3.5v3.7h3.7" : "M19.5 3.5v3.7h-3.7"} />
      <text
        x={back ? 12.5 : 11.5}
        y="15.2"
        textAnchor="middle"
        fontSize="6.5"
        fontWeight="600"
        fill="currentColor"
        stroke="none"
      >
        {seconds}
      </text>
    </svg>
  );
}

export function PauseIcon({ size = 22 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true">
      <rect x="6" y="5" width="4" height="14" rx="1.2" fill="currentColor" />
      <rect x="14" y="5" width="4" height="14" rx="1.2" fill="currentColor" />
    </svg>
  );
}

export function ExternalIcon({ size = 16 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" {...stroke}>
      <path d="M14 5h5v5M19 5l-8 8M18 14v4a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h4" />
    </svg>
  );
}

export function CloseIcon({ size = 16 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" {...stroke}>
      <path d="M6 6l12 12M18 6L6 18" />
    </svg>
  );
}

export function ImageIcon({ size = 18 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" {...stroke} strokeWidth={1.6}>
      <rect x="3" y="5" width="18" height="14" rx="2" />
      <circle cx="9" cy="10" r="1.6" />
      <path d="M21 16l-5-5-8 8" />
    </svg>
  );
}

/** 上一档 / 下一档：三角加一道竖线。 */
export function StepIcon({ direction, size = 24 }: { direction: "previous" | "next"; size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true">
      <g transform={direction === "previous" ? "matrix(-1 0 0 1 24 0)" : undefined} fill="currentColor">
        <path d="M5.5 5.5v13L15 12z" />
        <rect x="16.1" y="5.5" width="2.4" height="13" rx="1" />
      </g>
    </svg>
  );
}
