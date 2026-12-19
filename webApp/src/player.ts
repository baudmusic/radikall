import Hls from "hls.js";

export class UnsupportedPlaybackError extends Error {
  constructor() {
    super("UNSUPPORTED_HLS_PLAYBACK");
  }
}

export function supportsNativeHls(audio: HTMLAudioElement): boolean {
  return audio.canPlayType("application/vnd.apple.mpegurl") !== "";
}

/**
 * Apple 设备（iPhone / iPad / Mac 上的 Safari，以及 iOS 上的所有浏览器——它们都是 WebKit）优先用系统自带的 HLS。
 *
 * iOS 17.1 起 Safari 也有了 hls.js 依赖的 MediaSource，于是 hls.js 会被选中；但它在 iOS 上播 radiko 的
 * HE-AAC 时会丢掉高频（听感明显发闷），系统原生 HLS 没这个问题，锁屏和后台播放也更稳。
 * 其他浏览器（安卓、Windows 上的 Chrome / Edge / Firefox 等）照旧用 hls.js。
 */
export function prefersNativeHls(audio: HTMLAudioElement): boolean {
  return navigator.vendor.startsWith("Apple") && supportsNativeHls(audio);
}

export function buildPlaybackCandidates(
  audio: HTMLAudioElement,
  primaryUrl: string,
): string[] {
  const trimmedPrimary = primaryUrl.trim();
  if (trimmedPrimary.length === 0) {
    return [];
  }

  if (isLikelyHlsStream(trimmedPrimary) && !supportsNativeHls(audio) && !Hls.isSupported()) {
    throw new UnsupportedPlaybackError();
  }

  return [trimmedPrimary];
}

/**
 * 把 HLS 流接到 <audio> 上（直播和回听共用）。
 *
 * 回听的播放列表也是一个随真实时间往前滑的短窗口（l=15，约 3 段），播放器会当成直播；
 * fromWindowStart 为 true 时从窗口开头（也就是请求的 seek 时刻）开始放，而不是默认的离直播点几段。
 */
export async function attachStream(
  audio: HTMLAudioElement,
  streamUrl: string,
  currentHls: Hls | null,
  onFatalError: () => void,
  options: { fromWindowStart?: boolean } = {},
): Promise<Hls | null> {
  currentHls?.destroy();

  if (!isLikelyHlsStream(streamUrl)) {
    audio.src = streamUrl;
    audio.load();
    return null;
  }

  if (!prefersNativeHls(audio) && Hls.isSupported()) {
    return new Promise<Hls>((resolve, reject) => {
      const hls = new Hls({
        enableWorker: true,
        lowLatencyMode: false,
        ...(options.fromWindowStart ? { startPosition: 0 } : {}),
      });
      let settled = false;
      hls.on(Hls.Events.ERROR, (_, data) => {
        if (data.fatal) {
          if (!settled) {
            settled = true;
            hls.destroy();
            reject(new Error(describeHlsError(data)));
            return;
          }
          onFatalError();
        }
      });
      hls.on(Hls.Events.MANIFEST_PARSED, () => {
        settled = true;
        resolve(hls);
      });
      hls.loadSource(streamUrl);
      hls.attachMedia(audio);
    });
  }

  // 系统原生 HLS（Apple 设备优先走这里；其他浏览器只在不支持 hls.js 时才会到这）。
  // 播放出错时 <audio> 会触发 error 事件，App 那边监听着并自动重连。
  audio.src = streamUrl;
  audio.load();
  return null;
}

/**
 * 正在播的那一刻的真实时间（毫秒），来自播放列表里的 EXT-X-PROGRAM-DATE-TIME。回听时用它算节目里的位置。
 * hls.js 用 playingDate；Safari 原生 HLS 用 getStartDate() + currentTime。拿不到时返回 null。
 * 早于 2000 年的日期也当作拿不到：iPhone Safari 刚换源（回听拖动后会重建会话）时 getStartDate() 会先给 1970 年
 * （时间戳 0），算出来是「1970 年加几分钟」（12-19 iPhone 字幕诊断里看到的）。
 */
const MIN_PLAUSIBLE_DATE = Date.UTC(2000, 0, 1);

export function playbackDateMillis(audio: HTMLAudioElement, hls: Hls | null): number | null {
  if (hls != null) {
    const date = hls.playingDate;
    return date == null || Number.isNaN(date.getTime()) || date.getTime() < MIN_PLAUSIBLE_DATE ? null : date.getTime();
  }
  const start = (audio as HTMLAudioElement & { getStartDate?: () => Date }).getStartDate?.();
  if (start == null || Number.isNaN(start.getTime()) || start.getTime() < MIN_PLAUSIBLE_DATE || !Number.isFinite(audio.currentTime)) {
    return null;
  }
  return start.getTime() + audio.currentTime * 1000;
}

export function playAudioElement(audio: HTMLAudioElement): Promise<void> {
  return audio.play();
}

export function cleanupAudio(audio: HTMLAudioElement, currentHls: Hls | null): null {
  currentHls?.destroy();
  audio.pause();
  audio.removeAttribute("src");
  audio.load();
  return null;
}

function describeHlsError(data: {
  type?: string;
  details?: string;
  error?: { message?: string };
  response?: { code?: number; text?: string };
}): string {
  const parts = [
    data.type,
    data.details,
    data.error?.message,
    data.response?.code?.toString(),
    data.response?.text,
  ].filter((value): value is string => value != null && value.trim().length > 0);

  return parts.length > 0 ? parts.join(" | ") : "HLS playback failed";
}

function isLikelyHlsStream(streamUrl: string): boolean {
  const normalized = streamUrl.toLowerCase();
  return normalized.includes(".m3u8") || normalized.includes("mpegurl");
}
