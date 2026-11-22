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

export async function attachLiveStream(
  audio: HTMLAudioElement,
  streamUrl: string,
  currentHls: Hls | null,
  onFatalError: () => void,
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
