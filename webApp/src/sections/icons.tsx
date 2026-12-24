import { useLayoutEffect, useRef, useState } from "react";

/* 分区导航、搜索、「我的」、开播提醒用的线性图标（和 canvas「第五轮」同一组），颜色跟随 currentColor。 */

const line = (width = 1.7) =>
  ({
    fill: "none",
    stroke: "currentColor",
    strokeWidth: width,
    strokeLinecap: "round",
    strokeLinejoin: "round",
  }) as const;

export function RadioIcon() {
  return (
    <svg width="24" height="24" viewBox="0 0 24 24" aria-hidden="true" {...line()}>
      <circle cx="12" cy="12" r="1.8" />
      <path d="M8.6 15.4a4.8 4.8 0 0 1 0-6.8M15.4 8.6a4.8 4.8 0 0 1 0 6.8M5.8 18.2a8.8 8.8 0 0 1 0-12.4M18.2 5.8a8.8 8.8 0 0 1 0 12.4" />
    </svg>
  );
}

/** 节目表：一行一个台，长短不一的几段。 */
export function TableTabIcon() {
  return (
    <svg width="24" height="24" viewBox="0 0 24 24" {...line(1.9)} aria-hidden="true">
      <path d="M4 6.5h7.5M15 6.500h5M4 12h3.500M11 12h9M4 17.500h9.500M17 17.500h3" />
    </svg>
  );
}

export function SearchTabIcon({ size = 24 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" {...line(1.8)}>
      <circle cx="11" cy="11" r="6.5" />
      <path d="M16 16l4.5 4.5" />
    </svg>
  );
}

export function PersonIcon() {
  return (
    <svg width="24" height="24" viewBox="0 0 24 24" aria-hidden="true" {...line()}>
      <circle cx="12" cy="8.2" r="3.6" />
      <path d="M5 20.2c1.3-3.7 4-5.6 7-5.6s5.7 1.9 7 5.6" />
    </svg>
  );
}

const BELL_BODY = "M6.5 16.5V11a5.5 5.5 0 0 1 11 0v5.5l1.5 2h-14z";
const BELL_CLAPPER = "M10 20.5a2.2 2.2 0 0 0 4 0";

/** 铃铛：描边和实心两张叠在一起，切换时交叉淡入（canvas MotionRound5 第 6 条）。 */
export function BellIcon({ on, size = 17 }: { on: boolean; size?: number }) {
  return (
    <span className="ico-swap" data-on={on ? "" : undefined} style={{ width: size, height: size }} aria-hidden="true">
      <svg className="ico-off" width={size} height={size} viewBox="0 0 24 24" {...line()}>
        <path d={BELL_BODY} />
        <path d={BELL_CLAPPER} />
      </svg>
      <svg className="ico-on" width={size} height={size} viewBox="0 0 24 24">
        <path d={BELL_BODY} fill="currentColor" />
        <path d={BELL_CLAPPER} {...line()} />
      </svg>
    </span>
  );
}

const STAR = "M12 3.8l2.5 5.2 5.6.7-4.1 3.9 1 5.6-5-2.7-5 2.7 1-5.6-4.1-3.9 5.6-.7z";

const HEART = "M12 20C7.4 16.5 4 13.3 4 9.5A4.3 4.3 0 0 1 8.3 5.100c1.5 0 2.9.8 3.7 2.1.8-1.3 2.2-2.1 3.7-2.100A4.3 4.3 0 0 1 20 9.500c0 3.8-3.4 7-8 10.500z";

/** 收藏歌的爱心，和星星一样：描边 ↔ 实心，点上的那一下弹一弹。电台、节目、人用星星，歌用爱心。 */
export function HeartIcon({ on, size = 20 }: { on: boolean; size?: number }) {
  return <PopIcon on={on} size={size} path={HEART} />;
}

/** 收藏星：描边 ↔ 实心，实心出现时弹一下（canvas MotionRound5 第 7 条）。 */
export function StarIcon({ on, size = 20 }: { on: boolean; size?: number }) {
  return <PopIcon on={on} size={size} path={STAR} />;
}

function PopIcon({ on, size, path }: { on: boolean; size: number; path: string }) {
  // 只在「从没收藏到收藏」的那一下弹，打开页面时已经收藏的不动。
  const previous = useRef(on);
  const [pop, setPop] = useState(0);
  useLayoutEffect(() => {
    if (on && !previous.current) setPop((value) => value + 1);
    previous.current = on;
  }, [on]);
  return (
    <span
      key={pop}
      className="ico-swap star"
      data-on={on ? "" : undefined}
      data-pop={on && pop > 0 ? "" : undefined}
      style={{ width: size, height: size }}
      aria-hidden="true"
    >
      <svg className="ico-off" width={size} height={size} viewBox="0 0 24 24" {...line(1.6)}>
        <path d={path} />
      </svg>
      <svg className="ico-on" width={size} height={size} viewBox="0 0 24 24">
        <path d={path} fill="currentColor" stroke="currentColor" strokeWidth="1.6" strokeLinejoin="round" />
      </svg>
    </span>
  );
}

export function XIcon({ size = 14 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" {...line(1.8)}>
      <path d="M7 7l10 10M17 7L7 17" />
    </svg>
  );
}

export function CheckIcon({ size = 20 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" {...line(2)}>
      <path d="M5 12.5l4.5 4.5L19 7.5" />
    </svg>
  );
}

export function ClockIcon({ size = 14 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" {...line()}>
      <circle cx="12" cy="12" r="8" />
      <path d="M12 7.5V12l3 2" />
    </svg>
  );
}

export function SmallPlayIcon({ size = 14 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true">
      <path d="M8 5.5v13l11-6.5z" fill="currentColor" />
    </svg>
  );
}

export function ChevronRightIcon({ size = 16 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" {...line(1.8)}>
      <path d="M9 6l6 6-6 6" />
    </svg>
  );
}

export function ShareIcon({ size = 20 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" {...line(1.8)}>
      <path d="M12 14.5V4M8.2 7.600L12 3.800l3.8 3.800M7 11H5.600a1 1 0 0 0-1 1v7.400a1 1 0 0 0 1 1h12.800a1 1 0 0 0 1-1V12a1 1 0 0 0-1-1H17" />
    </svg>
  );
}

/** 稍后听：没加时右下角是 +，加上以后是 ✓。 */
export function LaterIcon({ on, size = 18 }: { on: boolean; size?: number }) {
  return (
    <span className="ico-swap" data-on={on ? "" : undefined} style={{ width: size, height: size }} aria-hidden="true">
      <svg className="ico-off" width={size} height={size} viewBox="0 0 24 24" {...line(1.9)}>
        <path d="M4 6.500h16M4 12h9M4 17.500h7M17.5 13v7M14 16.500h7" />
      </svg>
      <svg className="ico-on" width={size} height={size} viewBox="0 0 24 24" {...line(1.9)}>
        <path d="M4 6.500h16M4 12h9M4 17.500h7M14 17l2.6 2.600L21 14.6" />
      </svg>
    </span>
  );
}

export function CopyIcon({ size = 16 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" {...line(1.8)}>
      <rect x="8.5" y="8.5" width="11" height="11" rx="1.5" />
      <path d="M15.5 8.500V5.500a1 1 0 0 0-1-1h-9a1 1 0 0 0-1 1v9a1 1 0 0 0 1 1h3" />
    </svg>
  );
}

export function LinkIcon({ size = 17 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" {...line(1.9)}>
      <path d="M10 14a4 4 0 0 0 5.7 0l3-3A4 4 0 0 0 13 5.300l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3A4 4 0 0 0 11 18.700l1-1" />
    </svg>
  );
}

export function ImageIcon({ size = 17 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" {...line(1.8)}>
      <rect x="4" y="4.5" width="16" height="15" rx="1.5" />
      <path d="M4.5 16.500L9 12l3.5 3.500L15 13l4.5 4.5" />
    </svg>
  );
}
