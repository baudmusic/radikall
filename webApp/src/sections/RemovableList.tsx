import { useEffect, useRef, useState } from "react";
import type { ReactNode } from "react";

/**
 * 删掉一行时先 280ms 淡出、高度收起，下面的行平滑补上来，然后才真的删（canvas MotionRound5 第 8 条）；
 * 最后一条也删掉时，换成一句淡入的空状态。
 */
export function RemovableList<T>({
  items,
  idOf,
  render,
  empty,
  onRemove,
}: {
  items: readonly T[];
  idOf: (item: T) => string;
  render: (item: T, leave: () => void) => ReactNode;
  empty: ReactNode;
  onRemove: (item: T) => void;
}) {
  const [leaving, setLeaving] = useState<Set<string>>(() => new Set());
  const timers = useRef<number[]>([]);
  useEffect(() => () => timers.current.forEach((timer) => window.clearTimeout(timer)), []);
  const reduce = typeof window !== "undefined" && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  if (items.length === 0) return <>{empty}</>;
  return (
    <>
      {items.map((item) => {
        const id = idOf(item);
        const leave = () => {
          if (leaving.has(id)) return;
          if (reduce) {
            onRemove(item);
            return;
          }
          setLeaving((previous) => new Set(previous).add(id));
          timers.current.push(
            window.setTimeout(() => {
              onRemove(item);
              setLeaving((previous) => {
                const next = new Set(previous);
                next.delete(id);
                return next;
              });
            }, 280),
          );
        };
        return (
          <div key={id} className={`collapse-row ${leaving.has(id) ? "leaving" : ""}`}>
            <div>{render(item, leave)}</div>
          </div>
        );
      })}
    </>
  );
}
