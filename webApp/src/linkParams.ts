/** 打开页面这么久以内的更新，刷新后接着打开链接里的内容；再晚的多半已经在做别的了。 */
const KEEP_MS = 120_000;

/** 从地址栏里去掉的链接参数，按去掉的先后。 */
const taken: [string, string][] = [];

function setParams(params: URLSearchParams): void {
  const rest = params.toString();
  window.history.replaceState(window.history.state, "", `${window.location.pathname}${rest === "" ? "" : `?${rest}`}${window.location.hash}`);
}

/** 链接（分享、播客、点通知进来的）读完就从地址栏里去掉：自己刷新时不再跳回那里。 */
export function dropLinkParams(...keys: string[]): void {
  const params = new URLSearchParams(window.location.search);
  for (const key of keys) {
    const value = params.get(key);
    if (value != null) taken.push([key, value]);
    params.delete(key);
  }
  setParams(params);
}

/**
 * 网站更新过以后，第一次打开的还是旧版；后台装好新版，页面会自己刷新一次（vite-plugin-pwa 的 autoUpdate）。
 * 新版接管页面在刷新之前，趁这时把链接放回地址栏，刷新后才接着打开同样的内容。
 */
export function keepLinkThroughUpdate(): void {
  const worker = navigator.serviceWorker;
  // 第一次来的人没有旧版，接管以后不会刷新。
  if (worker?.controller == null) return;
  const openedAt = Date.now();
  worker.addEventListener("controllerchange", () => {
    if (taken.length === 0 || Date.now() - openedAt > KEEP_MS) return;
    const params = new URLSearchParams(window.location.search);
    for (const [key, value] of taken) params.set(key, value);
    setParams(params);
  });
}
