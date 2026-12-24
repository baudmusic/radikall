import { useEffect, useRef, type RefObject } from "react";

/** 拖过这么远，或者往下甩（像素 / 毫秒）就收起播放页；否则弹回原位。 */
const DISMISS_DISTANCE_PX = 150;
const DISMISS_VELOCITY = 0.5;
/** 手指往下动这么多才接管（比浏览器自己的滚动阈值小，才能抢在它前面）。 */
const START_SLOP_PX = 6;
/** 主页在后面「退回来」的进度按这段距离算满。 */
const PROGRESS_DISTANCE_PX = 700;
const SETTLE_MS = 600;

interface DragState {
  pointerId: number | null;
  startX: number;
  startY: number;
  armed: boolean;
  dragging: boolean;
  offset: number;
  samples: Array<[number, number]>;
}

/**
 * 播放页往下拖收起（canvas「手机端动效」第 5 条）：页面滚到最顶上时往下拉，页面跟着手指走，主页在后面慢慢回来；
 * 拖过 150px 或者往下甩一下就收起，否则用弹簧弹回。拖动期间直接改元素上的 CSS 变量，不经过 React 重渲染。
 * - 触摸用 touch 事件：只有这样才能在页面顶上 preventDefault，不让浏览器去滚动或回弹。
 * - 鼠标和触控笔用 pointer 事件。
 */
export function useSheetDrag(
  panelRef: RefObject<HTMLElement | null>,
  shellRef: RefObject<HTMLElement | null>,
  enabled: boolean,
  onDismiss: () => void,
): void {
  const dismissRef = useRef(onDismiss);
  dismissRef.current = onDismiss;

  useEffect(() => {
    const panel = panelRef.current;
    if (!enabled || panel == null) {
      return;
    }
    let drag: DragState | null = null;
    let settleTimer = 0;

    /** 退在后面的主页：进度写在它自己身上，不往下传（styles.css）。 */
    const home = () => shellRef.current?.querySelector<HTMLElement>(".home-layer");

    function setOffset(offset: number): void {
      panel!.style.setProperty("--sheet-drag-offset", `${offset}px`);
      home()?.style.setProperty("--sheet-p", String(1 - Math.min(1, offset / PROGRESS_DISTANCE_PX)));
    }

    function begin(target: EventTarget | null, x: number, y: number, pointerId: number | null): void {
      if (target instanceof Element && target.closest("[data-no-sheet-drag]") != null) {
        drag = null;
        return;
      }
      drag = { pointerId, startX: x, startY: y, armed: panel!.scrollTop <= 0, dragging: false, offset: 0, samples: [] };
    }

    /** 返回 true 表示这次移动归下拉手势，调用方要阻止浏览器滚动。 */
    function move(x: number, y: number): boolean {
      // 正在拖进度：不收起，也不让浏览器去滚页面。进度条分清了是横拖才算它的，竖着滑过进度条照样能收起。
      if (panel!.querySelector(".scrubber-hit.dragging") != null) {
        drag = null;
        return true;
      }
      const state = drag;
      if (state == null) {
        return false;
      }
      if (!state.dragging) {
        const dx = x - state.startX;
        const dy = y - state.startY;
        if (Math.abs(dx) < START_SLOP_PX && Math.abs(dy) < START_SLOP_PX) {
          return false;
        }
        if (!state.armed || dy <= 0 || Math.abs(dy) <= Math.abs(dx)) {
          // 往上滚、横着划、或者开始时页面不在顶上：交给浏览器。
          drag = null;
          return false;
        }
        state.dragging = true;
        state.startY = y;
        window.clearTimeout(settleTimer);
        panel!.removeAttribute("data-settling");
        panel!.setAttribute("data-dragging", "");
        shellRef.current?.setAttribute("data-sheet-drag", "");
      }
      state.offset = Math.max(0, y - state.startY);
      state.samples.push([performance.now(), state.offset]);
      if (state.samples.length > 5) {
        state.samples.shift();
      }
      setOffset(state.offset);
      return true;
    }

    function end(): void {
      const state = drag;
      drag = null;
      if (state == null || !state.dragging) {
        return;
      }
      const first = state.samples[0];
      const last = state.samples[state.samples.length - 1];
      const velocity = first != null && last != null && last[0] > first[0] ? (last[1] - first[1]) / (last[0] - first[0]) : 0;
      const shell = shellRef.current;
      panel!.removeAttribute("data-dragging");
      shell?.removeAttribute("data-sheet-drag");
      home()?.style.removeProperty("--sheet-p");
      if (state.offset > DISMISS_DISTANCE_PX || velocity > DISMISS_VELOCITY) {
        // 位移留着：收起的过渡从手指松开的位置接着往下走。
        dismissRef.current();
        return;
      }
      panel!.setAttribute("data-settling", "");
      shell?.setAttribute("data-sheet-settle", "");
      panel!.style.setProperty("--sheet-drag-offset", "0px");
      settleTimer = window.setTimeout(() => {
        panel!.removeAttribute("data-settling");
        shell?.removeAttribute("data-sheet-settle");
      }, SETTLE_MS);
    }

    function handleTouchStart(event: TouchEvent): void {
      if (event.touches.length !== 1) {
        drag = null;
        return;
      }
      const touch = event.touches[0];
      begin(event.target, touch.clientX, touch.clientY, null);
    }

    function handleTouchMove(event: TouchEvent): void {
      const touch = event.touches[0];
      if (touch != null && move(touch.clientX, touch.clientY) && event.cancelable) {
        event.preventDefault();
      }
    }

    function handlePointerDown(event: PointerEvent): void {
      if (event.pointerType === "touch" || event.button !== 0) {
        return;
      }
      begin(event.target, event.clientX, event.clientY, event.pointerId);
    }

    function handlePointerMove(event: PointerEvent): void {
      if (drag?.pointerId === event.pointerId) {
        move(event.clientX, event.clientY);
      }
    }

    function handlePointerEnd(event: PointerEvent): void {
      if (drag?.pointerId === event.pointerId) {
        end();
      }
    }

    panel.addEventListener("touchstart", handleTouchStart, { passive: true });
    panel.addEventListener("touchmove", handleTouchMove, { passive: false });
    panel.addEventListener("touchend", end);
    panel.addEventListener("touchcancel", end);
    panel.addEventListener("pointerdown", handlePointerDown);
    window.addEventListener("pointermove", handlePointerMove);
    window.addEventListener("pointerup", handlePointerEnd);
    window.addEventListener("pointercancel", handlePointerEnd);
    return () => {
      window.clearTimeout(settleTimer);
      panel.removeEventListener("touchstart", handleTouchStart);
      panel.removeEventListener("touchmove", handleTouchMove);
      panel.removeEventListener("touchend", end);
      panel.removeEventListener("touchcancel", end);
      panel.removeEventListener("pointerdown", handlePointerDown);
      window.removeEventListener("pointermove", handlePointerMove);
      window.removeEventListener("pointerup", handlePointerEnd);
      window.removeEventListener("pointercancel", handlePointerEnd);
      home()?.style.removeProperty("--sheet-p");
      shellRef.current?.removeAttribute("data-sheet-drag");
      shellRef.current?.removeAttribute("data-sheet-settle");
    };
  }, [enabled, panelRef, shellRef]);
}
