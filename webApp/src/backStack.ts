import { useEffect, useRef } from "react";

/**
 * 返回键、屏幕边缘侧滑返回：一次只关最上面的一层，都关完了再返回才离开网页。
 *
 * 每打开一层（分区、播放页、设置、节目表、弹层、菜单……）就登记一层，浏览历史里也压一条；用界面上的按钮关掉时，把多出来的那条退掉。
 * 历史记录里写着自己是第几层，按它和现在开着几层来对齐，不靠计数器：关一层同时开一层、连着点、刷新过页面，都不会错位。
 */
interface Layer {
  close: () => void;
}

const layers: Layer[] = [];
let scheduled = false;
/** 正在让浏览器退回去，等它的 popstate。 */
let traveling = 0;

const depthOf = (state: unknown): number => {
  const depth = (state as { radikallDepth?: unknown } | null)?.radikallDepth;
  return typeof depth === "number" ? depth : 0;
};

/** 让浏览历史和开着的层数对上。 */
function align(): void {
  scheduled = false;
  if (traveling !== 0) return;
  const at = depthOf(window.history.state);
  if (at < layers.length) {
    for (let depth = at + 1; depth <= layers.length; depth += 1) window.history.pushState({ radikallDepth: depth }, "");
  } else if (at > layers.length) {
    // 浏览器没有回应时也不能一直卡着。
    traveling = window.setTimeout(() => {
      traveling = 0;
    }, 1_000);
    window.history.go(layers.length - at);
  }
}

/** 同一次点击里关一层、开一层的，合起来只对一次。 */
function schedule(): void {
  if (scheduled) return;
  scheduled = true;
  window.setTimeout(align, 0);
}

function handlePop(event: PopStateEvent): void {
  if (traveling !== 0) {
    // 自己退的：层早就关了。
    window.clearTimeout(traveling);
    traveling = 0;
    schedule();
    return;
  }
  const target = depthOf(event.state);
  // iPhone 的侧滑返回自己有动画，页面就不要再放一遍收起的动画。
  if ((event as PopStateEvent & { hasUAVisualTransition?: boolean }).hasUAVisualTransition) {
    document.documentElement.setAttribute("data-swiped-back", "");
    window.setTimeout(() => document.documentElement.removeAttribute("data-swiped-back"), 500);
  }
  for (const layer of layers.slice(target).reverse()) layer.close();
  // 有哪一层没关掉（或者用户点了「前进」）：再对一次。
  window.setTimeout(schedule, 60);
}

export function installBackStack(): () => void {
  window.addEventListener("popstate", handlePop);
  // 刷新以后停在很深的一条上，而页面已经从头开始了：先退回来，不然要白按好几次返回。
  schedule();
  return () => window.removeEventListener("popstate", handlePop);
}

function add(layer: Layer): () => void {
  layers.push(layer);
  schedule();
  return () => {
    const index = layers.indexOf(layer);
    if (index >= 0) layers.splice(index, 1);
    schedule();
  };
}

/** [open] 时算一层：按返回就调用 [close]。 */
export function useBackLayer(open: boolean, close: () => void): void {
  const closeRef = useRef(close);
  closeRef.current = close;
  useEffect(() => (open ? add({ close: () => closeRef.current() }) : undefined), [open]);
}

/** 能一层层叠起来的（弹层）：开着 [count] 层，按返回关最上面的一层。 */
export function useBackLayers(count: number, closeTop: () => void): void {
  const closeRef = useRef(closeTop);
  closeRef.current = closeTop;
  const removers = useRef<Array<() => void>>([]);
  useEffect(() => {
    while (removers.current.length < count) removers.current.push(add({ close: () => closeRef.current() }));
    while (removers.current.length > count) removers.current.pop()?.();
  }, [count]);
  useEffect(() => () => {
    for (const remove of removers.current.splice(0)) remove();
  }, []);
}
