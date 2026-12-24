import type { CSSProperties } from "react";
import type { Chapter } from "../chapters/radikoContent";

/** 满格是这么长的一集：一条线的长短就是这一集的长短。 */
const FULL_SEC = 90 * 60;

/**
 * 一集的长短和听到哪里：线越长这一集越长，红的是听过的，听完了的整条变灰。
 * 知道章节时（展开的那一集）在每一段之间断开。
 */
export function LengthLine({ duration, heard, chapters = null }: { duration: number; /** 听了几分之几。 */ heard: number; chapters?: readonly Chapter[] | null }) {
  const width = { width: `${Math.min(100, (duration / FULL_SEC) * 100).toFixed(1)}%` };
  if (chapters != null && chapters.length > 1) {
    const total = chapters[chapters.length - 1].end;
    return (
      <span className={`pod-line parts ${heard >= 1 ? "done" : ""}`.trim()} style={width} aria-hidden="true">
        {chapters.map((chapter) => (
          <span key={chapter.id} style={{ flexGrow: Math.max(1, Math.round((chapter.end - chapter.start) / 1000)) }}>
            <i style={{ transform: `scaleX(${Math.min(1, Math.max(0, (heard * total - chapter.start) / (chapter.end - chapter.start))).toFixed(3)})` }} />
          </span>
        ))}
      </span>
    );
  }
  return (
    <span className={`pod-line ${heard >= 1 ? "done" : ""}`.trim()} style={width} aria-hidden="true">
      {heard > 0 ? <i style={{ transform: `scaleX(${heard.toFixed(3)})` }} /> : null}
    </span>
  );
}

/** 播客的方图。 */
export function Cover({ url, size, className = "" }: { url: string | null; size: number; className?: string }) {
  return (
    <span className={`pod-cover ${className}`.trim()} style={{ "--pod-cover": `${size}px` } as CSSProperties}>
      {url != null ? <img src={url} alt="" loading="lazy" referrerPolicy="no-referrer" /> : null}
    </span>
  );
}
