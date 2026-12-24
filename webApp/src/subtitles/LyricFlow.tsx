import { useEffect, useLayoutEffect, useRef, useState } from "react";
import type { SubtitleCopy } from "./copy";
import type { Cue } from "./engine/subtitleEngine";

const MOVE_MS = 620;
/** 现在这一句前后各画这么多句；前面按 20 句一档地裁，不会每换一句就动一次。 */
const AROUND = 30;
const TRIM_STEP = 20;
/** 自己往上翻看以后，这么久没动就回到现在这一句。 */
const RESUME_MS = 8_000;
/** 跳到别的地方以后，界面最多这么久认出现在是哪一句。 */
const SEEK_SETTLE_MS = 260;

/** 和 --ease-slide 一样。 */
const MOVE_EASE = "cubic-bezier(0.32, 0.72, 0, 1)";

/** 滑动还剩多少像素没走完。 */
function leftToMove(track: HTMLElement, glide: Animation | null): number {
  return glide?.playState === "running" ? new DOMMatrixReadOnly(getComputedStyle(track).transform).m42 : 0;
}

/**
 * 像歌词一样往上走的字幕：现在这一句是墨色大字，前后的淡一点；换句时整体平滑上移。
 * scrollable 时可以自己翻，点一句就从那句听；翻走以后出现「回到现在」。
 *
 * 换句时滚动位置一步到位，看起来的移动是里面那一层（.lyric-track）的 transform 动画：由浏览器的合成线程来放，
 * 页面正忙着识别、翻译、重新渲染时也不掉帧，位置也不用一像素一像素地跳。那一层一直单独留着，放完不会重画、不闪。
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
  const trackRef = useRef<HTMLDivElement | null>(null);
  const [following, setFollowing] = useState(true);
  /** 上次对准的那一句和它当时的位置：前面裁掉几句时，靠它把滚动位置补回来。 */
  const anchorRef = useRef<{ id: number; top: number } | null>(null);
  const glideRef = useRef<Animation | null>(null);
  const from = Math.max(0, Math.floor(Math.max(0, currentIndex - AROUND) / TRIM_STEP) * TRIM_STEP);
  const shown = cues.slice(from, Math.max(0, currentIndex) + AROUND);
  const currentId = cues[currentIndex]?.id ?? null;

  useLayoutEffect(() => {
    const box = boxRef.current;
    const track = trackRef.current;
    if (box == null || track == null) return;
    const lineOf = (id: number) => box.querySelector<HTMLElement>(`[data-cue="${id}"]`);
    const anchor = anchorRef.current;
    const anchored = anchor == null ? null : lineOf(anchor.id);
    // 前面裁掉、或者插进来几句：先不动声色地补上差的高度。正在滑的照旧滑完。
    if (anchor != null && anchored != null && anchored.offsetTop !== anchor.top) box.scrollTop += anchored.offsetTop - anchor.top;
    const line = currentId == null ? null : lineOf(currentId);
    if (line == null) {
      anchorRef.current = null;
      return;
    }
    const jumped = anchored == null;
    anchorRef.current = { id: currentId!, top: line.offsetTop };
    if (!following) return;
    const before = box.scrollTop;
    box.scrollTop = Math.max(0, Math.round(line.offsetTop - box.clientHeight * offset));
    const moved = box.scrollTop - before;
    // 已经在那儿、或者正往那儿滑（译文陆续到，会反复走到这里）：不从头再滑一遍。
    if (Math.abs(moved) < 1) return;
    const distance = moved + leftToMove(track, glideRef.current);
    glideRef.current?.cancel();
    glideRef.current = null;
    if (jumped || typeof track.animate !== "function" || Math.abs(distance) > box.clientHeight * 1.5) return;
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;
    glideRef.current = track.animate(
      [{ transform: `translateY(${distance}px)` }, { transform: "translateY(0)" }],
      { duration: MOVE_MS, easing: MOVE_EASE },
    );
  }, [currentId, following, from, offset, shown.length, version, showJapanese]);

  // 自己翻的时候停下跟随，过一会没动再回去。
  const resumeRef = useRef(0);
  useEffect(() => {
    const box = boxRef.current;
    if (!scrollable || box == null) return;
    const hold = () => {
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
        <div ref={trackRef} className="lyric-track">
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
                  onSeek(cue);
                  // 等「现在这一句」换过去了再跟，不先往原来那句滑一下。
                  window.clearTimeout(resumeRef.current);
                  resumeRef.current = window.setTimeout(() => setFollowing(true), SEEK_SETTLE_MS);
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
      </div>
      {!following ? (
        <button type="button" className="lyric-resume appear" onClick={() => setFollowing(true)}>{copy.backToNow}</button>
      ) : null}
    </div>
  );
}
