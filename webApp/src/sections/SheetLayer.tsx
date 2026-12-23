import { useEffect, useLayoutEffect, useRef, useState } from "react";
import type { CSSProperties, PointerEvent as ReactPointerEvent, ReactNode, RefObject } from "react";
import { ChevronRightIcon, XIcon } from "./icons";
import { SheetMoving } from "./sheetMotion";

const OPEN_MS = 440;
const CLOSE_MS = 360;
/** 停稳以后再等这么一小会儿，才放途中到的内容。 */
const SETTLE_MS = 40;

/**
 * 节目详情、人物、歌曲卡、分享共用的弹层：手机从下面推上来一张卡片（没有灰色遮罩，上面露出一截原来的页面，往下拉就关），
 * 桌面是右边一栏。里面能一层层点进去（节目 → 出演的人 → 另一档节目）：左上角「‹」和手机的返回键退一层，✕ 全部关掉。
 */
export function SheetLayer({
  depth,
  contentKey,
  wide,
  label,
  closeLabel,
  backLabel,
  onDismiss,
  onBack,
  children,
}: {
  /** 叠了几层；0 是关着。 */
  depth: number;
  /** 现在这一层是谁：变了就换内容、滚回顶上（退回去时回到原来滚到的地方）。 */
  contentKey: string;
  wide: boolean;
  label: string;
  closeLabel: string;
  backLabel: string;
  onDismiss: () => void;
  onBack: () => void;
  children: ReactNode;
}) {
  const open = depth > 0;
  const [mounted, setMounted] = useState(open);
  const [stage, setStage] = useState<"opening" | "open" | "closing">("opening");
  const [moving, setMoving] = useState(open);
  const sheetRef = useRef<HTMLElement | null>(null);
  const scrollRef = useRef<HTMLDivElement | null>(null);
  // 收起的动画里还要显示最后的内容。
  const last = useRef({ children, label, contentKey, depth });
  if (open) last.current = { children, label, contentKey, depth };
  const shown = last.current;

  useEffect(() => {
    if (open) {
      setMounted(true);
      setStage("opening");
      setMoving(true);
      let settle = 0;
      let frame = window.requestAnimationFrame(() => {
        frame = window.requestAnimationFrame(() => {
          setStage("open");
          settle = window.setTimeout(() => setMoving(false), OPEN_MS + SETTLE_MS);
        });
      });
      return () => {
        window.cancelAnimationFrame(frame);
        window.clearTimeout(settle);
      };
    }
    setStage("closing");
    const timer = window.setTimeout(() => setMounted(false), CLOSE_MS);
    return () => window.clearTimeout(timer);
  }, [open]);

  const scrolled = useRef(0);
  const saved = useRef<number[]>([]);
  const previous = useRef({ depth: 0, contentKey: "" });
  useLayoutEffect(() => {
    const scroller = scrollRef.current;
    const before = previous.current;
    previous.current = { depth, contentKey };
    if (scroller == null || before.contentKey === contentKey) return;
    if (depth < before.depth && depth > 0) {
      scroller.scrollTop = saved.current[depth] ?? 0;
    } else {
      saved.current[before.depth] = scrolled.current;
      scroller.scrollTop = 0;
    }
    scrolled.current = scroller.scrollTop;
  }, [contentKey, depth]);

  useEffect(() => {
    if (!open) return;
    const handleKey = (event: KeyboardEvent) => {
      if (event.key === "Escape") onDismiss();
    };
    window.addEventListener("keydown", handleKey);
    return () => window.removeEventListener("keydown", handleKey);
  }, [open, onDismiss]);

  const drag = useDragToDismiss(sheetRef, !wide, onDismiss);
  usePullToClose(scrollRef, sheetRef, !wide && mounted, onDismiss);

  if (!mounted && !open) return null;
  return (
    <div
      className={`detail-layer ${wide ? "wide" : ""}`}
      data-stage={stage}
      style={{ "--open-ms": `${OPEN_MS}ms`, "--close-ms": `${CLOSE_MS}ms` } as CSSProperties}
    >
      {wide ? null : <div className="detail-catcher" onClick={onDismiss} />}
      <section ref={sheetRef} className="detail-sheet" role="dialog" aria-modal={!wide} aria-label={shown.label}>
        <div className="detail-handle" {...drag}>
          {wide ? null : <span className="reminder-grab" aria-hidden="true" />}
          {shown.depth > 1 ? (
            <button type="button" className="detail-close detail-back" aria-label={backLabel} onClick={onBack}>
              <ChevronRightIcon size={16} />
            </button>
          ) : null}
          <button type="button" className="detail-close" aria-label={closeLabel} onClick={onDismiss}>
            <XIcon size={15} />
          </button>
        </div>
        <div
          ref={scrollRef}
          className={`detail-scroll ${shown.depth > 1 ? "stacked" : ""}`}
          onScroll={(event) => {
            scrolled.current = event.currentTarget.scrollTop;
          }}
        >
          <SheetMoving.Provider value={moving}>
            <div key={shown.contentKey} className="sheet-page">{shown.children}</div>
          </SheetMoving.Provider>
        </div>
      </section>
    </div>
  );
}

/**
 * 拖够了，关掉：先标成「正在关」，再放开手指拖出来的位移，收起就从松手的地方接着往下走。
 * 反过来的话，这一两帧里弹层还算开着，会先往上弹一下。
 */
function slideAway(sheet: HTMLElement | null, dismiss: () => void): void {
  if (sheet != null) {
    sheet.parentElement?.setAttribute("data-stage", "closing");
    sheet.style.transition = "";
    sheet.style.transform = "";
  }
  dismiss();
}

/**
 * 手机上内容已经滚到最顶上时，在内容任何地方往下拉：卡片跟着手指往下走，松手时和拖把手一样决定关掉还是弹回去。
 * 内容还没到顶时先正常往上滚，到顶以后同一下继续往下拉就开始拉卡片。往上推是正常滚动。
 */
function usePullToClose(
  scrollRef: RefObject<HTMLElement | null>,
  sheetRef: RefObject<HTMLElement | null>,
  enabled: boolean,
  onDismiss: () => void,
) {
  const dismissRef = useRef(onDismiss);
  dismissRef.current = onDismiss;
  useEffect(() => {
    const scroller = scrollRef.current;
    if (!enabled || scroller == null) return;
    let startY: number | null = null;
    let pulling = false;
    let last = { y: 0, t: 0 };
    let previous = { y: 0, t: 0 };
    const set = (dy: number, animate: boolean) => {
      const element = sheetRef.current;
      if (!element) return;
      element.style.transition = animate ? "" : "none";
      element.style.transform = dy > 0 ? `translateY(${dy}px)` : "";
    };
    const onStart = (event: TouchEvent) => {
      if (event.touches.length !== 1) {
        startY = null;
        return;
      }
      startY = event.touches[0].clientY;
      pulling = false;
      last = previous = { y: startY, t: performance.now() };
    };
    const onMove = (event: TouchEvent) => {
      if (startY == null) return;
      const y = event.touches[0].clientY;
      if (!pulling) {
        if (y < startY) {
          // 往上推：正常滚动，这一下不再管。
          startY = null;
          return;
        }
        if (scroller.scrollTop > 0 || y - startY < 6) return;
        pulling = true;
        startY = y;
      }
      event.preventDefault();
      previous = last;
      last = { y, t: performance.now() };
      set(Math.max(0, y - startY), false);
    };
    const onEnd = () => {
      const begin = startY;
      const wasPulling = pulling;
      startY = null;
      pulling = false;
      if (begin == null || !wasPulling) return;
      const dy = last.y - begin;
      const speed = (last.y - previous.y) / Math.max(1, last.t - previous.t);
      if (dy > 120 || (dy > 30 && speed > 0.6)) slideAway(sheetRef.current, dismissRef.current);
      else set(0, true);
    };
    scroller.addEventListener("touchstart", onStart, { passive: true });
    scroller.addEventListener("touchmove", onMove, { passive: false });
    scroller.addEventListener("touchend", onEnd);
    scroller.addEventListener("touchcancel", onEnd);
    return () => {
      scroller.removeEventListener("touchstart", onStart);
      scroller.removeEventListener("touchmove", onMove);
      scroller.removeEventListener("touchend", onEnd);
      scroller.removeEventListener("touchcancel", onEnd);
    };
  }, [enabled, scrollRef, sheetRef]);
}

/**
 * 手机上按住卡片顶上（把手、✕ 那一条）往下拖：卡片跟着手指走，拖过 120px 或往下甩就关掉，否则弹回去。
 * 只看竖直方向；直接改元素的 transform，不经过 React。
 */
function useDragToDismiss(ref: RefObject<HTMLElement | null>, enabled: boolean, onDismiss: () => void) {
  const start = useRef<{ y: number; t: number; id: number } | null>(null);
  const last = useRef<{ y: number; t: number }>({ y: 0, t: 0 });
  if (!enabled) return {};
  const set = (dy: number, animate: boolean) => {
    const element = ref.current;
    if (!element) return;
    element.style.transition = animate ? "" : "none";
    element.style.transform = dy > 0 ? `translateY(${dy}px)` : "";
  };
  return {
    onPointerDown: (event: ReactPointerEvent) => {
      if ((event.target as HTMLElement).closest("button")) return;
      start.current = { y: event.clientY, t: performance.now(), id: event.pointerId };
      last.current = { y: event.clientY, t: performance.now() };
      (event.currentTarget as HTMLElement).setPointerCapture(event.pointerId);
    },
    onPointerMove: (event: ReactPointerEvent) => {
      if (start.current == null || event.pointerId !== start.current.id) return;
      last.current = { y: event.clientY, t: performance.now() };
      set(Math.max(0, event.clientY - start.current.y), false);
    },
    onPointerUp: (event: ReactPointerEvent) => {
      const begin = start.current;
      start.current = null;
      if (begin == null) return;
      const dy = event.clientY - begin.y;
      const dt = Math.max(1, performance.now() - last.current.t);
      const fling = (event.clientY - last.current.y) / dt > 0.6;
      if (dy > 120 || (dy > 30 && fling)) {
        slideAway(ref.current, onDismiss);
      } else {
        set(0, true);
      }
    },
    onPointerCancel: () => {
      start.current = null;
      set(0, true);
    },
  };
}
