/**
 * 拉回听分片。先沿用播放器的回听会话，没有再自己建；只有 master 经 Worker，媒体列表和分片直接向 radiko 要
 * （和播放器一样，见 ../../audioRoute.ts；直连不通就在十分钟内改走 Worker 代理）：
 * master.m3u8?seek=…&l=… → 媒体播放列表（每段约 5 s，带 EXT-X-PROGRAM-DATE-TIME）→ 分片（ID3 + ADTS）。
 * radiko 会按 seek 重新切分片，所以每个窗口单独请求，不跨请求拼分片。
 */
import { api } from "../../api/client";
import { directRouteBlocked, withDirectRoute } from "../../audioRoute";
import { parseTokyoCompactTimestamp, tokyoCompactTimestamp } from "../../broadcastDay";
import type { ProgramEntry, TimefreeSessionResponse } from "../../types";
import { frameMillis, parseAdts, type AacConfig, type AacFrame } from "./aac";
import type { Diagnostics } from "./diagnostics";

export interface RangeAudio {
  config: AacConfig;
  frames: AacFrame[];
  /** 最后一帧结束的时间（毫秒）。正在播的节目追到直播点附近时会比请求的短。 */
  endMs: number;
}

/** 引擎从哪里拿音频：回听的某一档（TimefreeSource），或者直播（live.ts）。 */
export interface AudioSource {
  readonly programStart: number;
  readonly programEnd: number;
  fetchRange(startMs: number, endMs: number, signal: AbortSignal): Promise<RangeAudio | null>;
}

export interface Segment {
  url: string;
  startMs: number;
  durationMs: number;
}

export interface LoadedSegment {
  segment: Segment;
  config: AacConfig | null;
  payloads: Uint8Array[];
  bytes: number;
}

/** 直连时媒体列表最多等这么久。 */
const DIRECT_PLAYLIST_MS = 6_000;
const VIA_WORKER_MS = 10 * 60_000;

export class TimefreeSource implements AudioSource {
  private session: TimefreeSessionResponse | null = null;
  /** 直连失败过：到这个时间（performance.now()）之前都走 Worker。 */
  private viaWorkerUntil = 0;
  private sessionPromise: Promise<TimefreeSessionResponse> | null = null;
  readonly programStart: number;
  readonly programEnd: number;

  constructor(
    private readonly program: ProgramEntry,
    private readonly preferredAreaId: string,
    private readonly diag: Diagnostics,
    /** 播放器正在用的回听会话：同一档节目时先沿用它（省掉一次认证，样张里约 1–4 s），失效了再自己建。 */
    private readonly playerSession: () => TimefreeSessionResponse | null = () => null,
  ) {
    this.programStart = parseTokyoCompactTimestamp(program.startAt) ?? 0;
    this.programEnd = parseTokyoCompactTimestamp(program.endAt) ?? 0;
  }

  private async ensureSession(seekMs: number, renew = false): Promise<TimefreeSessionResponse> {
    if (!renew && this.session != null && Date.now() < this.session.expiresAtEpochMillis - 120_000) {
      return this.session;
    }
    if (!renew && this.session == null) {
      // 字幕和播放器常常同时开始（点了回听就开字幕），这时播放器的会话还在认证：最多等 10 秒，等到就沿用，同一档只认证一次。
      // （手机上实测等 4 秒不够：本机 wrangler 认证 3–4 s，播放器的会话晚到一点点，字幕就又自己认证了一次。）
      const t0 = performance.now();
      for (let waited = 0; waited <= 10_000; waited += 200) {
        const shared = this.playerSession();
        if (shared != null && shared.stationId === this.program.stationId && shared.program.startAt === this.program.startAt
          && Date.now() < shared.expiresAtEpochMillis - 120_000) {
          this.diag.event("session", `沿用播放器的回听会话（等了 ${Math.round(performance.now() - t0)} ms）`);
          this.session = shared;
          return shared;
        }
        await new Promise((resolve) => setTimeout(resolve, 200));
      }
    }
    this.sessionPromise ??= (async () => {
      const t0 = performance.now();
      try {
        const session = await api.createTimefreeSession({
          stationId: this.program.stationId,
          preferredAreaId: this.preferredAreaId,
          ft: this.program.startAt,
          to: this.program.endAt,
          seek: tokyoCompactTimestamp(new Date(seekMs)),
        });
        this.diag.event("session", `回听会话 ${Math.round(performance.now() - t0)} ms`);
        this.session = session;
        return session;
      } finally {
        this.sessionPromise = null;
      }
    })();
    return this.sessionPromise;
  }

  /** 直连没拿到：这十分钟改走 Worker。 */
  private leaveDirect(what: string, error: unknown): void {
    this.viaWorkerUntil = performance.now() + VIA_WORKER_MS;
    this.diag.event("route", `${what}直连失败（${(error as Error)?.message ?? error}），改走 Worker`);
  }

  private async listSegments(seekMs: number, seconds: number, signal: AbortSignal): Promise<{ segments: Segment[]; ended: boolean; direct: boolean }> {
    for (let attempt = 0; ; attempt++) {
      const session = await this.ensureSession(seekMs, attempt > 0);
      const t0 = performance.now();
      try {
        const direct = !directRouteBlocked() && performance.now() >= this.viaWorkerUntil;
        const masterUrl = `${session.streamUrl}?seek=${tokyoCompactTimestamp(new Date(seekMs))}&l=${seconds}`;
        const master = await fetchPlaylistText(direct ? withDirectRoute(masterUrl) : masterUrl, signal);
        const mediaUri = master.split("\n").map((line) => line.trim()).find((line) => line !== "" && !line.startsWith("#"));
        if (mediaUri == null) throw new Error("master 播放列表里没有媒体列表");
        const mediaUrl = new URL(mediaUri, location.href).toString();
        let media: string;
        try {
          media = await fetchPlaylistText(mediaUrl, signal, direct ? DIRECT_PLAYLIST_MS : undefined);
        } catch (error) {
          if (!direct || signal.aborted) throw error;
          this.leaveDirect("媒体列表", error);
          return await this.listSegments(seekMs, seconds, signal);
        }
        const { segments, ended } = parseMediaPlaylist(media, mediaUrl, seekMs);
        this.diag.timing("playlist", performance.now() - t0);
        return { segments, ended, direct };
      } catch (error) {
        // 会话过期（410）或上游拒绝（401/403）：换一个新会话再试一次。
        if (attempt === 0 && error instanceof HttpStatusError && [401, 403, 410].includes(error.status)) {
          this.diag.event("session", `会话失效（${error.status}），重建`);
          continue;
        }
        throw error;
      }
    }
  }

  /** 取 [startMs, endMs) 这段时间的 AAC 帧。 */
  async fetchRange(startMs: number, endMs: number, signal: AbortSignal): Promise<RangeAudio | null> {
    const seekMs = Math.max(this.programStart, Math.floor(startMs / 1000) * 1000 - 1000);
    const seconds = Math.min(300, Math.max(15, Math.ceil((endMs - seekMs) / 1000) + 6));
    const { segments, direct } = await this.listSegments(seekMs, seconds, signal);
    const wanted = segments.filter((segment) => segment.startMs + segment.durationMs > startMs && segment.startMs < endMs);
    if (wanted.length === 0) return null;

    const t0 = performance.now();
    let parsed: LoadedSegment[];
    try {
      parsed = await mapLimit(wanted, 4, (segment) => loadSegment(segment, signal));
    } catch (error) {
      if (!direct || signal.aborted) throw error;
      this.leaveDirect("分片", error);
      return this.fetchRange(startMs, endMs, signal);
    }
    this.diag.segments(wanted.length, parsed.reduce((sum, item) => sum + item.bytes, 0), performance.now() - t0);
    return collectFrames(parsed, startMs, endMs);
  }
}

// ───────────── 回听和直播（live.ts）共用 ─────────────

/** 取一份播放列表。timeoutMs：超时当失败（直连不通时好换路）。 */
export async function fetchPlaylistText(url: string, signal: AbortSignal, timeoutMs?: number): Promise<string> {
  // AbortSignal.any 要 Safari 17.4，自己接两个来源。
  const abort = new AbortController();
  const onAbort = () => abort.abort();
  if (signal.aborted) onAbort();
  signal.addEventListener("abort", onAbort);
  const timer = timeoutMs == null ? undefined : setTimeout(onAbort, timeoutMs);
  try {
    const response = await fetch(url, { signal: abort.signal, cache: "no-store" });
    if (!response.ok) {
      throw new HttpStatusError(response.status, `${response.status} ${url.split("?")[0]}`);
    }
    return await response.text();
  } finally {
    clearTimeout(timer);
    signal.removeEventListener("abort", onAbort);
  }
}

/** 媒体播放列表里的分片。没写 PROGRAM-DATE-TIME 的接着上一个算，第一个就没写时用 fallbackStartMs。 */
export function parseMediaPlaylist(media: string, mediaUrl: string, fallbackStartMs: number): { segments: Segment[]; ended: boolean } {
  const segments: Segment[] = [];
  let duration = 5;
  let pdt: number | null = null;
  let ended = false;
  for (const line of media.split("\n").map((l) => l.trim())) {
    if (line.startsWith("#EXTINF:")) duration = Number.parseFloat(line.slice(8)) || 5;
    else if (line.startsWith("#EXT-X-PROGRAM-DATE-TIME:")) pdt = Date.parse(line.slice(25));
    else if (line.startsWith("#EXT-X-ENDLIST")) ended = true;
    else if (line !== "" && !line.startsWith("#")) {
      const previous = segments[segments.length - 1];
      const startMs = pdt != null && Number.isFinite(pdt) ? pdt : previous != null ? previous.startMs + previous.durationMs : fallbackStartMs;
      segments.push({ url: new URL(line, mediaUrl).toString(), startMs, durationMs: duration * 1000 });
      pdt = null;
    }
  }
  return { segments, ended };
}

export async function loadSegment(segment: Segment, signal: AbortSignal): Promise<LoadedSegment> {
  const response = await fetch(segment.url, { signal, cache: "no-store" });
  if (!response.ok) throw new HttpStatusError(response.status, `分片 ${response.status}`);
  const buf = new Uint8Array(await response.arrayBuffer());
  return { segment, bytes: buf.length, ...parseAdts(buf) };
}

/** 按时间顺序拼出 [startMs, endMs) 的 AAC 帧；一帧都没有时返回 null。 */
export function collectFrames(loaded: readonly LoadedSegment[], startMs: number, endMs: number): RangeAudio | null {
  const config = loaded.find((item) => item.config != null)?.config;
  if (config == null) throw new Error("分片里没有 ADTS 帧");
  const step = frameMillis(config);
  const frames: AacFrame[] = [];
  for (const { segment, payloads } of loaded) {
    payloads.forEach((data, i) => {
      const t = segment.startMs + i * step;
      // 相邻分片的时间偶尔差几毫秒，按时间顺序去掉重叠的帧。
      if (t >= startMs - step && t < endMs && (frames.length === 0 || t >= frames[frames.length - 1].t + step * 0.5)) {
        frames.push({ t, data });
      }
    });
  }
  if (frames.length === 0) return null;
  return { config, frames, endMs: frames[frames.length - 1].t + step };
}

export class HttpStatusError extends Error {
  constructor(readonly status: number, message: string) {
    super(message);
  }
}

export async function mapLimit<T, R>(items: readonly T[], limit: number, fn: (item: T, index: number) => Promise<R>): Promise<R[]> {
  const results = new Array<R>(items.length);
  let next = 0;
  const workers = Array.from({ length: Math.min(limit, items.length) }, async () => {
    while (next < items.length) {
      const index = next++;
      results[index] = await fn(items[index], index);
    }
  });
  await Promise.all(workers);
  return results;
}
