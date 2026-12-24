import { startTransition, useEffect, useState } from "react";
import type { FocusEvent, RefObject } from "react";

/**
 * 每隔 intervalMs 更新一次的当前时间，用来让卡片在整点切到下一档、推进进度线。
 * 这种更新不急：用 startTransition，浏览器能把渲染拆开插在动画帧之间，手指正拖着、动画正放着时不会顿。
 */
export function useClock(intervalMs: number): Date {
  const [now, setNow] = useState(() => new Date());
  useEffect(() => {
    const tick = () => startTransition(() => setNow(new Date()));
    const timerId = window.setInterval(tick, intervalMs);
    // 在后台时计时器会停：切回来马上对一次表，不等下一格。
    const handleVisible = () => {
      if (document.visibilityState === "visible") tick();
    };
    document.addEventListener("visibilitychange", handleVisible);
    return () => {
      window.clearInterval(timerId);
      document.removeEventListener("visibilitychange", handleVisible);
    };
  }, [intervalMs]);
  return now;
}

/** 元素当前的宽度（px），随大小变化更新；还没挂上时是 0。 */
export function useElementWidth<T extends Element>(): [number, (element: T | null) => void] {
  return useElementSize<T>("width");
}

/** 元素当前的高度（px），随大小变化更新；还没挂上时是 0。 */
export function useElementHeight<T extends Element>(): [number, (element: T | null) => void] {
  return useElementSize<T>("height");
}

function useElementSize<T extends Element>(dimension: "width" | "height"): [number, (element: T | null) => void] {
  const [size, setSize] = useState(0);
  const [element, setElement] = useState<T | null>(null);
  useEffect(() => {
    if (element == null) {
      return;
    }
    setSize(element.getBoundingClientRect()[dimension]);
    if (typeof ResizeObserver === "undefined") {
      return;
    }
    // 和上面第一次量的一样，按边框盒（含内边距）算，前后口径一致。
    const observer = new ResizeObserver((entries) => setSize(entries[0]?.target.getBoundingClientRect()[dimension] ?? 0));
    observer.observe(element);
    return () => observer.disconnect();
  }, [element, dimension]);
  return [size, setElement];
}

/** 开关一层界面：关的时候先留 durationMs 把退场动画放完再拿掉。 */
export function usePresence(open: boolean, durationMs: number): { mounted: boolean; closing: boolean } {
  const [mounted, setMounted] = useState(open);
  useEffect(() => {
    if (open) {
      setMounted(true);
      return;
    }
    const timer = window.setTimeout(() => setMounted(false), durationMs);
    return () => window.clearTimeout(timer);
  }, [open, durationMs]);
  return { mounted: open || mounted, closing: !open };
}

/** CSS 媒体查询当前是否成立，随窗口变化更新（播放页、节目表按 980px 切换手机 / 桌面布局）。 */
export function useMediaQuery(query: string): boolean {
  const [matches, setMatches] = useState(() => typeof window !== "undefined" && window.matchMedia(query).matches);
  useEffect(() => {
    const list = window.matchMedia(query);
    const update = () => setMatches(list.matches);
    update();
    list.addEventListener("change", update);
    return () => list.removeEventListener("change", update);
  }, [query]);
  return matches;
}

/**
 * 元素是否进入（或接近）视口。rootMargin 让它提前一段距离就算「接近」，滚动到时数据已经在路上了。
 * 不支持 IntersectionObserver 的环境一律当作可见。
 */
export function useNearViewport(ref: RefObject<Element | null>, rootMargin: string): boolean {
  const [near, setNear] = useState(false);
  useEffect(() => {
    const element = ref.current;
    if (element == null) {
      return;
    }
    if (typeof IntersectionObserver === "undefined") {
      setNear(true);
      return;
    }
    const observer = new IntersectionObserver(
      (entries) => setNear(entries.some((entry) => entry.isIntersecting)),
      { rootMargin },
    );
    observer.observe(element);
    return () => observer.disconnect();
  }, [ref, rootMargin]);
  return near;
}

/** 焦点在不在这一块里面（搜索框点开了没有）。焦点从里面一处移到另一处不算离开。 */
export function useFocusInside(): { inside: boolean; props: { onFocus: () => void; onBlur: (event: FocusEvent<HTMLElement>) => void } } {
  const [inside, setInside] = useState(false);
  return {
    inside,
    props: {
      onFocus: () => setInside(true),
      onBlur: (event) => {
        if (!event.currentTarget.contains(event.relatedTarget)) setInside(false);
      },
    },
  };
}
