const LIVE_FALLBACK_URL = "https://si-f-radiko.smartstream.ne.jp/so/playlist.m3u8";
const TIMEFREE_FALLBACK_URL = "https://tf-f-rpaa-radiko.smartstream.ne.jp/tf/playlist.m3u8";

/** 电台的回听地址很少变，同一个 isolate 里只取一次（拖动时不必每次多花约 1 秒）。 */
const timefreePlaylistUrlCache = new Map<string, string>();

export async function buildLiveStreamUrl(stationId: string): Promise<string> {
  const baseUrl = await getPlaylistUrl(stationId, false, LIVE_FALLBACK_URL);
  const url = new URL(baseUrl);
  url.searchParams.set("station_id", stationId);
  url.searchParams.set("lsid", randomHex(32));
  url.searchParams.set("type", "b");
  url.searchParams.set("l", "15");
  return url.toString();
}

/**
 * 回听的 master 播放列表地址（docs/timefree-feasibility.md 第 2.2 节）。只有 master 需要带认证请求头。
 * 返回的是随真实时间往前滑的窗口，播放器当直播放；拖动就是换一个 seek 重新请求（见 withTimefreeSeek）。
 * l 用 15：窗口短，播放器从窗口开头（也就是 seek）开始放。原生端 StreamUrlResolver.buildTimefreeStreamUrl 是同一套参数。
 */
export async function buildTimefreeStreamUrl(stationId: string, ft: string, to: string, seek: string): Promise<string> {
  let baseUrl = timefreePlaylistUrlCache.get(stationId);
  if (baseUrl == null) {
    baseUrl = await getPlaylistUrl(stationId, true, TIMEFREE_FALLBACK_URL);
    timefreePlaylistUrlCache.set(stationId, baseUrl);
  }
  const url = new URL(baseUrl);
  url.searchParams.set("station_id", stationId);
  url.searchParams.set("start_at", ft);
  url.searchParams.set("ft", ft);
  url.searchParams.set("end_at", to);
  url.searchParams.set("to", to);
  url.searchParams.set("seek", seek);
  url.searchParams.set("l", "15");
  url.searchParams.set("lsid", randomHex(32));
  url.searchParams.set("type", "b");
  return url.toString();
}

/**
 * 同一档回听换一个起点：沿用原来的地址，只换 seek 和 lsid（radiko 按 lsid 区分会话）。
 * windowSeconds：播放列表一次给多长（默认沿用 15 秒）。字幕要提前拉分片，用 60–90 秒，一次就拿到整段。
 */
export function withTimefreeSeek(upstreamMasterUrl: string, seek: string, windowSeconds?: number): string {
  const url = new URL(upstreamMasterUrl);
  url.searchParams.set("seek", seek);
  url.searchParams.set("lsid", randomHex(32));
  if (windowSeconds != null) {
    url.searchParams.set("l", String(windowSeconds));
  }
  return url.toString();
}

/** 直播的窗口默认 15 秒；开直播字幕时要长一些（radiko 最多给 300 秒）。换 lsid：播放器和字幕各取各的，互不影响。 */
export function withLiveWindow(upstreamMasterUrl: string, windowSeconds: number): string {
  const url = new URL(upstreamMasterUrl);
  url.searchParams.set("l", String(windowSeconds));
  url.searchParams.set("lsid", randomHex(32));
  return url.toString();
}

async function getPlaylistUrl(stationId: string, timefree: boolean, fallbackUrl: string): Promise<string> {
  const response = await fetch(`https://radiko.jp/v3/station/stream/pc_html5/${encodeURIComponent(stationId)}.xml`);
  if (!response.ok) {
    return fallbackUrl;
  }

  const xml = await response.text();
  const pattern = new RegExp(
    `<url[^>]*areafree="0"[^>]*timefree="${timefree ? 1 : 0}"[^>]*>[\s\S]*?<playlist_create_url>(.*?)<\/playlist_create_url>`,
    "u",
  );
  return xml.match(pattern)?.[1]?.trim() || fallbackUrl;
}

function randomHex(length: number): string {
  const bytes = crypto.getRandomValues(new Uint8Array(Math.ceil(length / 2)));
  return Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0")).join("").slice(0, length);
}
