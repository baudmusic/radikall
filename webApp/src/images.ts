import { useCallback, useSyncExternalStore } from "react";

/**
 * 图片加载失败不等于没有图：切到后台、换网络时手机常把连接掐断，正好赶上换节目就会失败。
 * 失败的过一会儿再试，切回来、重新联网时马上再试；一直失败的（图真的没了）越试越少。
 */
const RETRY_MS = [4_000, 15_000, 60_000, 300_000, 1_800_000];
/** 刚失败的不立刻再试：切回来的那一下，网络常常还没接上。 */
const SETTLE_MS = 600;

const failures = new Map<string, { times: number; until: number }>();
/** 不归 useImage 管、但是坏了的图片元素：到时候原地再要一次。 */
const broken = new Set<HTMLImageElement>();
const listeners = new Set<() => void>();
let version = 0;
let timer = 0;

function changed(): void {
  version++;
  listeners.forEach((listener) => listener());
}

function schedule(): void {
  window.clearTimeout(timer);
  const now = Date.now();
  let next = Infinity;
  for (const { until } of failures.values()) if (until > now) next = Math.min(next, until);
  if (next !== Infinity) timer = window.setTimeout(retry, next - now + 20);
}

/** 到时候了的再试一次。 */
function retry(): void {
  const now = Date.now();
  for (const image of [...broken]) {
    if (!image.isConnected) {
      broken.delete(image);
      continue;
    }
    if ((failures.get(image.src)?.until ?? 0) > now) continue;
    broken.delete(image);
    // 写回同一个地址，浏览器就会重新去取。
    // eslint-disable-next-line no-self-assign
    image.src = image.src;
  }
  changed();
  schedule();
}

function fail(url: string): void {
  const now = Date.now();
  const last = failures.get(url);
  // 同一张图在几个地方都失败，只算一次。
  if (last != null && last.until > now) return;
  const times = (last?.times ?? 0) + 1;
  failures.set(url, { times, until: now + RETRY_MS[Math.min(times, RETRY_MS.length) - 1] });
  changed();
  schedule();
}

/** 切回来了、又有网了：失败过的马上再试。 */
function retrySoon(): void {
  if (failures.size === 0) return;
  const until = Date.now() + SETTLE_MS;
  for (const failure of failures.values()) failure.until = Math.min(failure.until, until);
  schedule();
}

/** 在整个页面上听图片的成败；返回卸载函数。只装一次。 */
export function installImageRetry(): () => void {
  const handleError = (event: Event) => {
    if (!(event.target instanceof HTMLImageElement) || event.target.src === "") return;
    broken.add(event.target);
    fail(event.target.src);
  };
  const handleLoad = (event: Event) => {
    if (event.target instanceof HTMLImageElement) failures.delete(event.target.src);
  };
  const handleVisible = () => {
    if (document.visibilityState === "visible") retrySoon();
  };
  document.addEventListener("error", handleError, true);
  document.addEventListener("load", handleLoad, true);
  document.addEventListener("visibilitychange", handleVisible);
  window.addEventListener("online", retrySoon);
  window.addEventListener("pageshow", retrySoon);
  return () => {
    document.removeEventListener("error", handleError, true);
    document.removeEventListener("load", handleLoad, true);
    document.removeEventListener("visibilitychange", handleVisible);
    window.removeEventListener("online", retrySoon);
    window.removeEventListener("pageshow", retrySoon);
  };
}

const subscribe = (listener: () => void): (() => void) => {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
};

/** 有替代内容（台标、名字、色块）的图片用它：失败时给 null，先显示替代的；到了再试的时候又给回地址。 */
export function useImage(url: string | null): { src: string | null; onError: () => void } {
  useSyncExternalStore(subscribe, () => version);
  const failure = url == null ? undefined : failures.get(url);
  const onError = useCallback(() => {
    if (url != null) fail(url);
  }, [url]);
  return { src: url != null && (failure == null || failure.until <= Date.now()) ? url : null, onError };
}

/** 已经试过好几次都不行。 */
export const givenUp = (url: string): boolean => (failures.get(url)?.times ?? 0) >= 3;
