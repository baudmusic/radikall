import { useLayoutEffect, useRef, type RefObject } from "react";

/** 换了内容（日文 → 译文）以后高度变了：平滑地收过去，下面的东西不跳。[content] 变了才算换了内容。 */
export function useSmoothHeight<T extends HTMLElement>(content: string): RefObject<T> {
  const ref = useRef<T>(null);
  const before = useRef<{ content: string; height: number } | null>(null);
  useLayoutEffect(() => {
    const element = ref.current;
    if (element == null) return;
    const height = element.offsetHeight;
    const last = before.current;
    before.current = { content, height };
    if (last == null || last.content === content || Math.abs(last.height - height) < 1 || typeof element.animate !== "function") return;
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;
    element.animate(
      [{ height: `${last.height}px`, overflow: "hidden" }, { height: `${height}px`, overflow: "hidden" }],
      { duration: 280, easing: "cubic-bezier(0.32, 0.72, 0, 1)" },
    );
  });
  return ref;
}
