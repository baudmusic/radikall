import Hls, { ErrorTypes } from "hls.js";
import { DirectRouteError } from "./audioRoute";
import { fetchMaster, mediaListOf, workerMaster, type StreamParams, type StreamRoute, type StreamSession } from "./radiko/stream";

/** 直连时等第一个分片（hls.js）/ 等出声（系统原生 HLS，含缓冲）最多这么久，过了就换 Worker。 */
const DIRECT_FIRST_SEGMENT_MS = 6_000;
const DIRECT_NATIVE_START_MS = 8_000;

/** 接到 <audio> 上的东西。 */
export interface StreamSource {
  url: string;
  hls: boolean;
  /** 媒体列表和分片由浏览器直接向 radiko 要，不经 Worker。 */
  direct: boolean;
  /** 接好以后收拾（临时地址）。 */
  release?: () => void;
}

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

/** attachStream 会不会用系统自带的 HLS（否则用 hls.js）。 */
export function usesNativeHls(audio: HTMLAudioElement): boolean {
  return prefersNativeHls(audio) || !Hls.isSupported();
}

/** 不经过 radiko 的流（特别版的那条 MP3）：没有通行证也没有播放列表，原样放。 */
export function isPlainStream(session: StreamSession): boolean {
  return session.passAreaId == null && !isLikelyHlsStream(session.streamUrl);
}

/** 这条路上，要给播放器什么地址。radiko 那条路上 master 已经在手里了：hls.js 给它一个临时地址，系统原生 HLS 直接给媒体列表。 */
export async function openSource(audio: HTMLAudioElement, session: StreamSession, params: StreamParams, route: StreamRoute): Promise<StreamSource> {
  if (isPlainStream(session)) return { url: session.streamUrl, hls: false, direct: false };
  if (!supportsNativeHls(audio) && !Hls.isSupported()) throw new UnsupportedPlaybackError();
  if (route !== "radiko") return { url: await workerMaster(session, params, route), hls: true, direct: route === "worker" };
  const master = await fetchMaster(session, params, route);
  if (usesNativeHls(audio)) return { url: mediaListOf(master), hls: true, direct: true };
  const url = URL.createObjectURL(new Blob([master], { type: "application/vnd.apple.mpegurl" }));
  return { url, hls: true, direct: true, release: () => URL.revokeObjectURL(url) };
}

/**
 * 把 HLS 流接到 <audio> 上（直播和回听共用）。
 *
 * 回听的播放列表也是一个随真实时间往前滑的短窗口（l=15，约 3 段），播放器会当成直播；
 * fromWindowStart 为 true 时从窗口开头（也就是请求的 seek 时刻）开始放，而不是默认的离直播点几段。
 * source.direct 为 true 时（见 audioRoute.ts）等第一个分片真的下载到才算接上：media 列表或分片拿不到、或者一直没动静，
 * 就抛 DirectRouteError，调用方换 Worker 再接一次。系统原生 HLS 这里看不到下载情况，由 playDirectNative 判断。
 * liveDelaySec：开直播字幕时落后最新的分片这么多秒播（见 subtitles/liveDelay.ts）。hls.js 卡顿后重新对齐也按它；
 * 系统原生 HLS 总从窗口开头播，靠窗口的长短控制（liveDelayParams）。
 */
export async function attachStream(
  audio: HTMLAudioElement,
  source: StreamSource,
  currentHls: Hls | null,
  onFatalError: () => void,
  options: { fromWindowStart?: boolean; liveDelaySec?: number } = {},
): Promise<Hls | null> {
  currentHls?.destroy();

  if (!source.hls) {
    audio.src = source.url;
    audio.load();
    return null;
  }

  if (!usesNativeHls(audio)) {
    return new Promise<Hls>((resolve, reject) => {
      const hls = new Hls({
        enableWorker: true,
        lowLatencyMode: false,
        ...(options.fromWindowStart ? { startPosition: 0 } : {}),
        ...(options.liveDelaySec != null ? { liveSyncDuration: options.liveDelaySec } : {}),
      });
      let settled = false;
      let manifestParsed = false;
      let firstSegmentTimer: number | undefined;
      const failDirect = (reason: string, timedOut = false) => {
        settled = true;
        window.clearTimeout(firstSegmentTimer);
        hls.destroy();
        reject(new DirectRouteError(reason, timedOut));
      };
      hls.on(Hls.Events.ERROR, (_, data) => {
        // 直连的第一次网络错误就换路，不等 hls.js 自己重试（连不上的网络要三次 10 秒超时才算 fatal）。
        if (source.direct && manifestParsed && !settled && data.type === ErrorTypes.NETWORK_ERROR) {
          failDirect(describeHlsError(data));
          return;
        }
        if (data.fatal) {
          if (!settled) {
            settled = true;
            window.clearTimeout(firstSegmentTimer);
            hls.destroy();
            reject(new Error(describeHlsError(data)));
            return;
          }
          onFatalError();
        }
      });
      hls.on(Hls.Events.MANIFEST_PARSED, () => {
        manifestParsed = true;
        if (!source.direct) {
          settled = true;
          resolve(hls);
          return;
        }
        firstSegmentTimer = window.setTimeout(() => {
          if (!settled) failDirect("等不到第一个分片", true);
        }, DIRECT_FIRST_SEGMENT_MS);
      });
      hls.on(Hls.Events.FRAG_LOADED, () => {
        if (settled) return;
        settled = true;
        window.clearTimeout(firstSegmentTimer);
        resolve(hls);
      });
      hls.loadSource(source.url);
      hls.attachMedia(audio);
    });
  }

  // 系统原生 HLS（Apple 设备优先走这里；其他浏览器只在不支持 hls.js 时才会到这）。
  // 播放出错时 <audio> 会触发 error 事件，App 那边监听着并自动重连。
  audio.src = source.url;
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

/** 比要去的地方早不到这么多就不管了，听不出来。 */
const CLOSE_ENOUGH_MS = 300;
/** 接流以后最多往前补这么多：一个分片 5 秒，再多就是别的原因了。 */
const MAX_SKIP_MS = 8_000;

/** 目标时刻已经缓冲好了就直接跳过去，返回 true；没有就什么都不做。 */
export function jumpWithinBuffer(audio: HTMLAudioElement, hls: Hls | null, targetMillis: number): boolean {
  const position = playbackDateMillis(audio, hls);
  if (position == null) {
    return false;
  }
  const time = audio.currentTime + (targetMillis - position) / 1000;
  for (let i = 0; i < audio.buffered.length; i += 1) {
    // 结尾留一点，免得跳过去就断。
    if (time >= audio.buffered.start(i) + 0.1 && time <= audio.buffered.end(i) - 1.5) {
      audio.currentTime = time;
      return true;
    }
  }
  return false;
}

/** 刚接上流时，把「分片开头」到「真正要去的地方」差的几秒跳过去。 */
export function skipToTarget(audio: HTMLAudioElement, hls: Hls | null, targetMillis: number): void {
  const position = playbackDateMillis(audio, hls);
  const behind = position == null ? 0 : targetMillis - position;
  if (behind > CLOSE_ENOUGH_MS && behind < MAX_SKIP_MS) {
    audio.currentTime += behind / 1000;
  }
}

export function playAudioElement(audio: HTMLAudioElement): Promise<void> {
  return audio.play();
}

/**
 * 系统原生 HLS 直连起播：出错或者等太久都抛 DirectRouteError。浏览器不让自动播放（NotAllowedError）、
 * 被新的一次加载打断（AbortError）不是线路的问题，原样抛出。
 */
export async function playDirectNative(audio: HTMLAudioElement): Promise<void> {
  let timer: number | undefined;
  try {
    await Promise.race([
      audio.play(),
      new Promise<never>((_, reject) => {
        timer = window.setTimeout(() => reject(new DirectRouteError("等不到声音", true)), DIRECT_NATIVE_START_MS);
      }),
    ]);
  } catch (error) {
    const name = (error as { name?: string }).name;
    if (error instanceof DirectRouteError || name === "NotAllowedError" || name === "AbortError") throw error;
    throw new DirectRouteError(error instanceof Error ? error.message : String(error));
  } finally {
    window.clearTimeout(timer);
  }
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
