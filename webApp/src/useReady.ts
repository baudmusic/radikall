import { useEffect, useRef, useState } from "react";

/**
 * 资料齐了才一次显示，不一块一块往外冒；从 [started] 起最多等 [limitMs]，到时有什么先显示什么。
 * 变成 true 以后不再变回去。
 */
export function useReady(done: boolean, limitMs: number, started = true): boolean {
  const [late, setLate] = useState(false);
  const ready = useRef(false);
  ready.current ||= started && (done || late);
  useEffect(() => {
    if (ready.current || !started) return;
    const timer = window.setTimeout(() => setLate(true), limitMs);
    return () => window.clearTimeout(timer);
  }, [limitMs, started]);
  return ready.current;
}
