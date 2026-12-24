import { Component, useEffect, useRef, useState, type ReactNode, type RefObject } from "react";
import { canMove, SLIDE_EASE, SLIDE_MS } from "../SlideSwap";

/** 换掉之前，每一行（data-row 相同就是同一行）在哪里。 */
export interface RowPhoto {
  tops: ReadonlyMap<string, number>;
  height: number;
  /** 看得见的那几行：换掉以后没有了的，留着淡出。 */
  seen: readonly { key: string; top: number; node: HTMLElement }[];
}

/** 离得比这还远就不滑了，原地淡出、新的位置淡入：不然会从别的行上面横穿过去。 */
const FAR_PX = 240;

const rowsOf = (list: HTMLElement): HTMLElement[] => [...list.querySelectorAll<HTMLElement>("[data-row]")];

function photograph(list: HTMLElement): RowPhoto {
  const box = list.getBoundingClientRect();
  const tops = new Map<string, number>();
  const seen: { key: string; top: number; node: HTMLElement }[] = [];
  for (const node of rowsOf(list)) {
    const rect = node.getBoundingClientRect();
    if (rect.height === 0) continue;
    const key = node.dataset.row ?? "";
    tops.set(key, rect.top - box.top);
    if (rect.bottom > Math.max(0, box.top) && rect.top < Math.min(window.innerHeight, box.bottom)) seen.push({ key, top: rect.top - box.top, node });
  }
  return { tops, height: box.height, seen };
}

/**
 * 日志的那一列行。[signature]（有哪几行）要变时，先记下每一行在哪里（写进 [photo]），再让 React 改；
 * 改完、滚动位置也定了以后调用 [moveRows] 滑过去。
 */
export class RowList extends Component<{ signature: string; list: RefObject<HTMLDivElement>; photo: { current: RowPhoto | null }; className: string; children: ReactNode }> {
  getSnapshotBeforeUpdate(previous: { signature: string }): RowPhoto | null {
    const list = this.props.list.current;
    return previous.signature === this.props.signature || list == null || !canMove(list) ? null : photograph(list);
  }

  componentDidUpdate(_props: unknown, _state: unknown, photo: RowPhoto | null): void {
    if (photo != null) this.props.photo.current = photo;
  }

  render() {
    return <div ref={this.props.list} className={this.props.className}>{this.props.children}</div>;
  }
}

/** 留下来的行从原来的位置滑到新的位置，新来的淡入，走掉的原地淡出，整列的高度一起变。 */
export function moveRows(list: HTMLElement, photo: RowPhoto): void {
  const box = list.getBoundingClientRect();
  const timing = { duration: SLIDE_MS, easing: SLIDE_EASE };
  const visible = (top: number, height: number) => box.top + top + height > -40 && box.top + top < window.innerHeight + 40;
  const rows = rowsOf(list).map((node) => ({ node, key: node.dataset.row ?? "", rect: node.getBoundingClientRect() }));
  const here = new Set<string>();
  for (const { node, key, rect } of rows) {
    here.add(key);
    if (rect.height === 0) continue;
    const top = rect.top - box.top;
    const was = photo.tops.get(key);
    if (was != null && Math.abs(was - top) > FAR_PX) here.delete(key);
    if (was != null && Math.abs(was - top) <= FAR_PX) {
      if (Math.abs(was - top) >= 1 && (visible(was, rect.height) || visible(top, rect.height))) {
        node.animate([{ transform: `translateY(${was - top}px)` }, { transform: "none" }], timing);
      }
    } else if (visible(top, rect.height)) {
      node.dataset.entering = "";
      window.setTimeout(() => delete node.dataset.entering, SLIDE_MS);
    }
  }
  const gone = photo.seen.filter(({ key }) => !here.has(key));
  const parent = list.parentElement;
  if (gone.length > 0 && parent != null) {
    // 放在列表外面盖着：不进列表，不影响里面的位置和滚动。
    const ghosts = document.createElement("div");
    ghosts.className = "log-ghosts";
    ghosts.setAttribute("aria-hidden", "true");
    ghosts.style.top = `${list.offsetTop}px`;
    ghosts.style.height = `${photo.height}px`;
    for (const { node, top } of gone) {
      const ghost = document.createElement("div");
      ghost.style.top = `${top}px`;
      ghost.append(node.isConnected ? node.cloneNode(true) : node);
      ghosts.append(ghost);
    }
    parent.append(ghosts);
    window.setTimeout(() => ghosts.remove(), 200);
  }
  if (Math.abs(photo.height - box.height) >= 1) {
    const clip = /auto|scroll/u.test(getComputedStyle(list).overflowY) ? {} : { overflow: "hidden" };
    list.animate([{ height: `${photo.height}px`, ...clip }, { height: `${box.height}px`, ...clip }], timing);
  }
}

/** 换了一档（[key] 变了）时先留着旧的 [value]，等 [ready] 了再一次换过去；最多等 [limitMs]，到时有什么先换成什么。 */
export function useHeld<T>(key: string, ready: boolean, limitMs: number, value: T): T {
  const held = useRef({ key, value });
  const [late, setLate] = useState<string | null>(null);
  useEffect(() => {
    if (held.current.key === key) return;
    const timer = window.setTimeout(() => setLate(key), limitMs);
    return () => window.clearTimeout(timer);
  }, [key, limitMs]);
  if (held.current.key === key || ready || late === key) held.current = { key, value };
  return held.current.value;
}
