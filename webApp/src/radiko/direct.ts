/**
 * 先直接问 radiko，连不上才经 Worker。Worker 每天的请求次数有上限（正式站和测试站共用），能不走就不走。
 *
 * 直连失败、或者等了一会儿还没回来，就同时让 Worker 去取，谁先到用谁，不让人干等。
 * Worker 取得到、直连却不行的（有的网络连不上 radiko），记下来，一小时内直接走 Worker。
 */
const STORAGE_KEY = "radikall.direct.blockedUntil";
const BLOCKED_MS = 60 * 60_000;
/** 等这么久还没回来，就让 Worker 也去取。 */
const HEDGE_MS = 3_000;
const TIMEOUT_MS = 10_000;
const LEAVING_MS = 150;

function blocked(): Record<string, number> {
  try {
    const saved = JSON.parse(window.localStorage.getItem(STORAGE_KEY) ?? "{}") as Record<string, number>;
    return saved != null && typeof saved === "object" ? saved : {};
  } catch {
    return {};
  }
}

let blockedUntil = blocked();

/** 改过系统时间之类的怪值不认。 */
function isBlocked(host: string): boolean {
  const until = Number(blockedUntil[host] ?? 0);
  return until > Date.now() && until <= Date.now() + BLOCKED_MS;
}

function markBlocked(host: string): void {
  blockedUntil = { ...blockedUntil, [host]: Date.now() + BLOCKED_MS };
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(blockedUntil));
  } catch {
    // 存不下就只在这次打开的页面里记着。
  }
}

export function directFirst<T>(host: string, direct: (signal: AbortSignal) => Promise<T>, viaWorker: () => Promise<T>): Promise<T> {
  if (isBlocked(host)) return viaWorker();
  return new Promise<T>((resolve, reject) => {
    let directFailed = false;
    let worker: "idle" | "asking" | "ok" | "failed" = "idle";
    let workerError: unknown;
    // 两边都不行多半是断网：不怪直连。
    const settle = () => {
      if (directFailed && worker === "ok") markBlocked(host);
      if (directFailed && worker === "failed") reject(workerError);
    };
    const askWorker = () => {
      if (worker !== "idle") return;
      worker = "asking";
      viaWorker().then(
        (value) => {
          worker = "ok";
          resolve(value);
          settle();
        },
        (error: unknown) => {
          worker = "failed";
          workerError = error;
          settle();
        },
      );
    };
    const controller = new AbortController();
    const hedge = window.setTimeout(askWorker, HEDGE_MS);
    const timeout = window.setTimeout(() => controller.abort(), TIMEOUT_MS);
    direct(controller.signal).then(
      (value) => {
        window.clearTimeout(hedge);
        window.clearTimeout(timeout);
        resolve(value);
      },
      () => {
        window.clearTimeout(hedge);
        window.clearTimeout(timeout);
        directFailed = true;
        // 刷新、关掉页面时，还没回来的也会报失败：等一小会儿再问，页面已经走了就不会白问一次。
        if (worker === "idle") window.setTimeout(askWorker, LEAVING_MS);
        else settle();
      },
    );
  });
}

export async function directFetch(url: string, signal: AbortSignal): Promise<Response> {
  const response = await fetch(url, { signal, credentials: "omit" });
  if (!response.ok) throw new Error(`${response.status} ${url}`);
  return response;
}
