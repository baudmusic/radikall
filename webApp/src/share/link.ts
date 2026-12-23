import { tokyoCompactTimestamp } from "../broadcastDay";

export interface SharedLink {
  stationId: string;
  /** 东京时间 yyyyMMddHHmmss。 */
  at: string;
}

/** 「哪个台、哪一刻」：打开就从那里开始回听。域名跟着现在的网站走。 */
export function shareLink(stationId: string, atMillis: number): string {
  return `${window.location.origin}/?s=${encodeURIComponent(stationId)}&t=${tokyoCompactTimestamp(new Date(atMillis))}`;
}

/** radiko 官方的分享链接，在日本才打得开。 */
export function officialLink(stationId: string, atMillis: number): string {
  return `https://radiko.jp/share/?sid=${encodeURIComponent(stationId)}&t=${tokyoCompactTimestamp(new Date(atMillis))}`;
}

/** 打开页面时的分享链接；读完就从地址栏里去掉，刷新时不再跳回那一刻。不是分享链接时为 null。 */
export function takeSharedLink(): SharedLink | null {
  const params = new URLSearchParams(window.location.search);
  const stationId = params.get("s") ?? "";
  const at = params.get("t") ?? "";
  if (!/^[\w-]{1,20}$/u.test(stationId) || !/^20\d{12}$/u.test(at)) return null;
  params.delete("s");
  params.delete("t");
  const rest = params.toString();
  window.history.replaceState(window.history.state, "", `${window.location.pathname}${rest === "" ? "" : `?${rest}`}${window.location.hash}`);
  return { stationId, at };
}

export async function copyText(text: string): Promise<boolean> {
  try {
    await navigator.clipboard.writeText(text);
    return true;
  } catch {
    // 不是 https、或者浏览器不给权限时，用老办法。
    const field = document.createElement("textarea");
    field.value = text;
    field.style.cssText = "position:fixed;opacity:0";
    document.body.append(field);
    field.select();
    const done = document.execCommand("copy");
    field.remove();
    return done;
  }
}
