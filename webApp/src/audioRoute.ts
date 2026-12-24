/**
 * 媒体列表和分片走哪条路：直连，或者经 Worker 代理。（master 播放列表怎么要，见 radiko/stream.ts。）
 *
 * 媒体列表和分片（*.smartstream.ne.jp）不用认证，跨域也放行（12-22 实测，直播和回听都是），浏览器可以自己去拿。
 * 以前每 5 秒经 Worker 走一次媒体列表和一次分片，每个听众每小时约 1440 次请求，免费版每天 10 万次只够约 69 个听众小时
 * （12-20 用光过一次，全站的接口都停了）。
 *
 * 由 Worker 代要的 master 带 direct=1 时，Worker 把里面的地址写成 radiko 自己的；不带就照旧写成 /proxy?target=…（旧版客户端、下面的退路）。
 * 有的网络连不上 smartstream.ne.jp：起播时直连拿不到音频、换成 Worker 又能放，就记下来，一小时内直接走 Worker。
 */
const BLOCKED_KEY = "radikall.audioRoute.blockedUntil";
const BLOCKED_MS = 60 * 60_000;

/** 直连拿不到音频（换 Worker 再试）。master 本身的失败（会话过期、没认证上）不算。timedOut：一直没动静，不是马上报错。 */
export class DirectRouteError extends Error {
  constructor(message: string, readonly timedOut = false) {
    super(message);
    this.name = "DirectRouteError";
  }
}

let blockedUntil = readBlockedUntil();

function readBlockedUntil(): number {
  try {
    const value = Number(window.localStorage.getItem(BLOCKED_KEY));
    // 改过系统时间之类的怪值不认。
    return Number.isFinite(value) && value <= Date.now() + BLOCKED_MS ? value : 0;
  } catch {
    return 0;
  }
}

/** 最近试过直连不通，这段时间直接走 Worker。 */
export function directRouteBlocked(): boolean {
  return Date.now() < blockedUntil;
}

export function markDirectRouteBlocked(): void {
  blockedUntil = Date.now() + BLOCKED_MS;
  try {
    window.localStorage.setItem(BLOCKED_KEY, String(blockedUntil));
  } catch {
    // 存不下就只在这次打开的页面里记着。
  }
}

/** 让 Worker 在 master 里写 radiko 自己的地址。 */
export function withDirectRoute(masterUrl: string): string {
  return `${masterUrl}${masterUrl.includes("?") ? "&" : "?"}direct=1`;
}
