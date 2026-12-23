import { useEffect, useLayoutEffect, useRef, useState } from "react";
import type { SubtitleCopy } from "./copy";
import type { Cue } from "./engine/subtitleEngine";

const MOVE_MS = 620;
/** 现在这一句前后各画这么多句；前面按 20 句一档地裁，不会每换一句就动一次。 */
const AROUND = 30;
const TRIM_STEP = 20;
/** 自己往上翻看以后，这么久没动就回到现在这一句。 */
const RESUME_MS = 8_000;

/** cubic-bezier(.32,.72,0,1)，和 --ease-slide 一样。 */
function easeSlide(x: number): number {
  let t = x;
  for (let i = 0; i < 6; i++) {
    const u = 1 - t;
    const value = 3 * u * u * t * 0.32 + t * t * t;
    const slope = 3 * u * u * 0.32 + 6 * u * t * (0 - 0.32) + 3 * t * t;
    if (Math.abs(slope) < 1e-4) break;
    t = Math.min(1, Math.max(0, t - (value - x) / slope));
  }
  const u = 1 - t;
  return 3 * u * u * t * 0.72 + 3 * u * t * t + t * t * t;
}

/**
 * 像歌词一样往上走的字幕：现在这一句是墨色大字，前后的淡一点；换句时整体平滑上移。
 * scrollable 时可以自己翻，点一句就从那句听；翻走以后出现「回到现在」。
 */
export function LyricFlow({
  copy,
  cues,
  currentIndex,
  version,
  mainText,
  showJapanese,
  scrollable,
  offset,
  clockOf,
  onSeek,
}: {
  copy: SubtitleCopy;
  cues: readonly Cue[];
  /** 现在这一句；-1 是还没到第一句。 */
  currentIndex: number;
  /** cues 是引擎里同一个数组，靠它知道内容变了。 */
  version: number;
  /** 大字显示什么：译文，或者（没有翻译时）日文。 */
  mainText: (cue: Cue, current: boolean) => { text: string; japanese: boolean };
  showJapanese: boolean;
  scrollable: boolean;
  /** 现在这一句的顶边离上边缘多远（占高度的比例）。 */
  offset: number;
  /** 桌面大字幕：每句左边写时间。 */
  clockOf?: (cue: Cue) => string;
  onSeek: ((cue: Cue) => void) | null;
}) {
  const boxRef = useRef<HTMLDivElement | null>(null);
  const [following, setFollowing] = useState(true);
  /** 上次对准的那一句和它当时的位置：前面裁掉几句时，靠它把滚动位置补回来。 */
  const anchorRef = useRef<{ id: number; top: number } | null>(null);
  const moveRef = useRef(0);
  const from = Math.max(0, Math.floor(Math.max(0, currentIndex - AROUND) / TRIM_STEP) * TRIM_STEP);
  const shown = cues.slice(from, Math.max(0, currentIndex) + AROUND);
  const currentId = cues[currentIndex]?.id ?? null;

  useLayoutEffect(() => {
    const box = boxRef.current;
    if (box == null) return;
    const lineOf = (id: number) => box.querySelector<HTMLElement>(`[data-cue="${id}"]`);
    const anchor = anchorRef.current;
    const anchored = anchor == null ? null : lineOf(anchor.id);
    // 前面裁掉、或者插进来几句：先不动声色地补上差的高度。
    if (anchor != null && anchored != null && anchored.offsetTop !== anchor.top) box.scrollTop += anchored.offsetTop - anchor.top;
    const line = currentId == null ? null : lineOf(currentId);
    if (line == null) {
      anchorRef.current = null;
      return;
    }
    const jumped = anchored == null;
    anchorRef.current = { id: currentId!, top: line.offsetTop };
    if (!following) return;
    window.cancelAnimationFrame(moveRef.current);
    const target = Math.max(0, line.offsetTop - box.clientHeight * offset);
    const start = box.scrollTop;
    const reduced = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    if (jumped || reduced || Math.abs(target - start) > box.clientHeight * 1.5) {
      box.scrollTop = target;
      return;
    }
    if (Math.abs(target - start) < 1) return;
    let began = 0;
    const move = (time: number) => {
      began ||= time;
      const p = Math.min(1, (time - began) / MOVE_MS);
      box.scrollTop = start + (target - start) * easeSlide(p);
      if (p < 1) moveRef.current = window.requestAnimationFrame(move);
    };
    moveRef.current = window.requestAnimationFrame(move);
  }, [currentId, following, from, offset, shown.length, version, showJapanese]);

  useEffect(() => () => window.cancelAnimationFrame(moveRef.current), []);

  // 自己翻的时候停下跟随，过一会没动再回去。
  const resumeRef = useRef(0);
  useEffect(() => {
    const box = boxRef.current;
    if (!scrollable || box == null) return;
    const hold = () => {
      window.cancelAnimationFrame(moveRef.current);
      setFollowing(false);
      window.clearTimeout(resumeRef.current);
      resumeRef.current = window.setTimeout(() => setFollowing(true), RESUME_MS);
    };
    box.addEventListener("wheel", hold, { passive: true });
    box.addEventListener("touchmove", hold, { passive: true });
    return () => {
      box.removeEventListener("wheel", hold);
      box.removeEventListener("touchmove", hold);
      window.clearTimeout(resumeRef.current);
    };
  }, [scrollable]);

  return (
    <div className="lyric" data-scrollable={scrollable || undefined}>
      <div ref={boxRef} className="lyric-box">
        <div className="lyric-pad" />
        {shown.map((cue) => {
          const current = cue.id === currentId;
          const main = mainText(cue, current);
          const body = (
            <>
              {clockOf != null ? <span className="lyric-time tnum">{clockOf(cue)}</span> : null}
              {showJapanese && !main.japanese ? <span className="lyric-ja" lang="ja">{cue.ja}</span> : null}
              {/* 译文比日文晚到一点：到了淡入，不突然冒出来。 */}
              <span key={main.japanese ? "ja" : cue.zh != null ? "zh" : "wait"} className="lyric-main appear" lang={main.japanese ? "ja" : "zh-CN"}>{main.text}</span>
            </>
          );
          return scrollable && onSeek != null ? (
            <button
              key={cue.id}
              type="button"
              className="lyric-line"
              data-cue={cue.id}
              data-current={current || undefined}
              onClick={() => {
                setFollowing(true);
                onSeek(cue);
              }}
            >
              {body}
            </button>
          ) : (
            <p key={cue.id} className="lyric-line" data-cue={cue.id} data-current={current || undefined}>{body}</p>
          );
        })}
        <div className="lyric-pad" />
      </div>
      {!following ? (
        <button type="button" className="lyric-resume appear" onClick={() => setFollowing(true)}>{copy.backToNow}</button>
      ) : null}
    </div>
  );
}
