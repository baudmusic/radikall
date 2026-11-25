/**
 * 手机端（没有悬停的设备）的触摸动效，见 canvas「手机端动效 · 触摸优先」。
 *
 * - 按下：带 data-press 的元素，手指按住 80ms 后才加上 data-pressed（太早会在滑动列表时乱闪）；
 *   手指移动超过 10px 当作在滑动，取消按下；快速轻点也补上一次完整的按下和回弹。样式在 styles.css 里。
 * - 触感：Android 浏览器用 navigator.vibrate；iOS Safari 不支持，就不震。
 * 桌面（有悬停）完全不受影响。
 */

const PRESS_DELAY_MS = 80;
const PRESS_SLOP_PX = 10;
const QUICK_TAP_HOLD_MS = 120;

const touchQuery = typeof window === "undefined" ? null : window.matchMedia("(hover: none)");

/** 当前是没有悬停的触摸设备。 */
export function isTouchDevice(): boolean {
  return touchQuery?.matches ?? false;
}

/** 轻触感（按下按钮、选台、开关切换、拖过歌曲刻度）。桌面和不支持的浏览器什么都不做。 */
export function haptic(): void {
  if (!isTouchDevice() || typeof navigator.vibrate !== "function") {
    return;
  }
  try {
    navigator.vibrate(8);
  } catch {
    // 部分浏览器在没有用户手势时会抛错，忽略。
  }
}

interface PressState {
  element: HTMLElement;
  pointerId: number;
  startX: number;
  startY: number;
  pressed: boolean;
  timer: number;
}

/** 在整个页面上监听触摸按下；返回卸载函数。只装一次。 */
export function installTouchPress(): () => void {
  let current: PressState | null = null;

  function release(element: HTMLElement): void {
    element.removeAttribute("data-pressed");
  }

  function cancel(): void {
    if (current == null) {
      return;
    }
    window.clearTimeout(current.timer);
    release(current.element);
    current = null;
  }

  function handleDown(event: PointerEvent): void {
    if (event.pointerType === "mouse" || !isTouchDevice()) {
      return;
    }
    const target = event.target instanceof Element ? event.target.closest<HTMLElement>("[data-press]") : null;
    if (target == null || (target as HTMLButtonElement).disabled) {
      return;
    }
    cancel();
    const state: PressState = {
      element: target,
      pointerId: event.pointerId,
      startX: event.clientX,
      startY: event.clientY,
      pressed: false,
      timer: 0,
    };
    state.timer = window.setTimeout(() => {
      state.pressed = true;
      target.setAttribute("data-pressed", "");
    }, PRESS_DELAY_MS);
    current = state;
  }

  function handleMove(event: PointerEvent): void {
    if (current == null || event.pointerId !== current.pointerId) {
      return;
    }
    if (Math.hypot(event.clientX - current.startX, event.clientY - current.startY) > PRESS_SLOP_PX) {
      cancel();
    }
  }

  function handleUp(event: PointerEvent): void {
    if (current == null || event.pointerId !== current.pointerId) {
      return;
    }
    const state = current;
    current = null;
    window.clearTimeout(state.timer);
    if (state.pressed) {
      release(state.element);
      return;
    }
    // 快速轻点：补一次按下，稍后松开，让回弹照样出现。
    state.element.setAttribute("data-pressed", "");
    window.setTimeout(() => release(state.element), QUICK_TAP_HOLD_MS);
  }

  function handleCancel(event: PointerEvent): void {
    if (current != null && event.pointerId === current.pointerId) {
      cancel();
    }
  }

  document.addEventListener("pointerdown", handleDown, { passive: true });
  document.addEventListener("pointermove", handleMove, { passive: true });
  document.addEventListener("pointerup", handleUp, { passive: true });
  document.addEventListener("pointercancel", handleCancel, { passive: true });
  return () => {
    cancel();
    document.removeEventListener("pointerdown", handleDown);
    document.removeEventListener("pointermove", handleMove);
    document.removeEventListener("pointerup", handleUp);
    document.removeEventListener("pointercancel", handleCancel);
  };
}

/**
 * 图片下载好以后再淡入（styles.css 里的 img-fade 那一组）：给每张加载完成的图片打上 data-loaded。
 * load 事件不冒泡，所以在 document 上用捕获阶段监听；已经加载好的图片装的时候补上。返回卸载函数。
 */
export function installImageFade(): () => void {
  function mark(target: EventTarget | null): void {
    if (target instanceof HTMLImageElement) {
      target.setAttribute("data-loaded", "");
    }
  }
  function handleLoad(event: Event): void {
    mark(event.target);
  }
  for (const image of Array.from(document.images)) {
    if (image.complete && image.naturalWidth > 0) {
      mark(image);
    }
  }
  document.addEventListener("load", handleLoad, true);
  return () => document.removeEventListener("load", handleLoad, true);
}
