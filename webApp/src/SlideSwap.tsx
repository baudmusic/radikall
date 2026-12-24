import { useEffect, useLayoutEffect, useRef, useState, type ReactNode } from "react";

export const SLIDE_MS = 420;
export const SLIDE_EASE = "cubic-bezier(0.32, 0.72, 0, 1)";

export const canMove = (element: Element): boolean =>
  typeof element.animate === "function" && !window.matchMedia("(prefers-reduced-motion: reduce)").matches;

/** [id] 变了：把刚才的内容再留一会儿，好让它淡出。同一个 [id] 里内容变了直接更新。 */
export function useLeaving(id: string, children: ReactNode): { id: string; node: ReactNode } | null {
  const last = useRef<ReactNode>(children);
  const [now, setNow] = useState(id);
  const [leaving, setLeaving] = useState<{ id: string; node: ReactNode } | null>(null);
  if (now !== id) {
    setNow(id);
    setLeaving({ id: now, node: last.current });
  }
  // 画到屏幕上以后才算「刚才的内容」：渲染可能重跑一遍，在渲染里记会记成新的。
  useLayoutEffect(() => {
    last.current = children;
  });
  useEffect(() => {
    if (leaving == null) return;
    const timer = window.setTimeout(() => setLeaving(null), SLIDE_MS);
    return () => window.clearTimeout(timer);
  }, [leaving]);
  return leaving != null && leaving.id !== id ? leaving : null;
}

const scrollerOf = (element: Element): Element | null => {
  for (let at = element.parentElement; at != null; at = at.parentElement) {
    if (/auto|scroll/u.test(getComputedStyle(at).overflowY) && at.scrollHeight > at.clientHeight) return at;
  }
  return null;
};

/**
 * 一块东西出现、消失、换成另一块（[id] 变了；空字符串是什么也没有）：旧的淡出、新的淡入，下面的东西滑着让开，不跳。
 * [push] 决定下面的怎么让开：
 * - height：自己的高度慢慢变，后面整页跟着走。
 * - next：高度一次变好，只有紧挨着的下一块滑过去。下一块自己会按高度重新排版（字幕）时用，不用每帧排一次。
 */
export function SlideSwap({ id, push = "height", className = "", children }: { id: string; push?: "height" | "next"; className?: string; children: ReactNode }) {
  const leaving = useLeaving(id, children);
  const ref = useRef<HTMLDivElement>(null);
  const before = useRef<{ id: string; height: number } | null>(null);
  useLayoutEffect(() => {
    const element = ref.current;
    if (element == null) return;
    const height = element.offsetHeight;
    const last = before.current;
    before.current = { id, height };
    if (last == null || last.id === id || Math.abs(last.height - height) < 1) return;
    // Safari 不会自己稳住滚动位置：这一块已经滚到上面去了，就直接补上差的高度，眼前正在看的内容不动。
    if (push === "height" && !CSS.supports("overflow-anchor", "auto")) {
      const scroller = scrollerOf(element);
      if (scroller != null && element.getBoundingClientRect().top + last.height <= scroller.getBoundingClientRect().top) {
        scroller.scrollTop += height - last.height;
        return;
      }
    }
    if (!canMove(element)) return;
    const timing = { duration: SLIDE_MS, easing: SLIDE_EASE };
    if (push === "height") element.animate([{ height: `${last.height}px`, overflow: "hidden" }, { height: `${height}px`, overflow: "hidden" }], timing);
    else element.nextElementSibling?.animate([{ transform: `translateY(${last.height - height}px)` }, { transform: "none" }], timing);
  });
  return (
    <div ref={ref} className={`slide-swap ${className}`.trim()} data-swapping={leaving != null || undefined}>
      {leaving != null && leaving.id !== "" ? <div key={leaving.id} className="slide-swap-old" aria-hidden="true">{leaving.node}</div> : null}
      {id === "" ? null : <div key={id} className="slide-swap-new">{children}</div>}
    </div>
  );
}
