/**
 * 拉回听分片。字幕自己建一个回听会话（和播放器的会话分开，互不影响），走 Worker 的同一套代理（同源，没有跨域问题）：
 * master.m3u8?seek=…&l=… → 媒体播放列表（每段约 5 s，带 EXT-X-PROGRAM-DATE-TIME）→ 分片（ID3 + ADTS）。
 * radiko 会按 seek 重新切分片，所以每个窗口单独请求，不跨请求拼分片。
 */
import { api } from "../../api/client";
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

interface Segment {
  url: string;
  startMs: number;
  durationMs: number;
}

export class TimefreeSource {
  private session: TimefreeSessionResponse | null = null;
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

  private async fetchText(url: string, signal: AbortSignal): Promise<string> {
    const response = await fetch(url, { signal, cache: "no-store" });
    if (!response.ok) {
      throw new HttpStatusError(response.status, `${response.status} ${url.split("?")[0]}`);
    }
    return response.text();
  }

  private async listSegments(seekMs: number, seconds: number, signal: AbortSignal): Promise<{ segments: Segment[]; ended: boolean }> {
    for (let attempt = 0; ; attempt++) {
      const session = await this.ensureSession(seekMs, attempt > 0);
      const t0 = performance.now();
      try {
        const master = await this.fetchText(`${session.streamUrl}?seek=${tokyoCompactTimestamp(new Date(seekMs))}&l=${seconds}`, signal);
        const mediaUri = master.split("\n").map((line) => line.trim()).find((line) => line !== "" && !line.startsWith("#"));
        if (mediaUri == null) throw new Error("master 播放列表里没有媒体列表");
        const mediaUrl = new URL(mediaUri, location.href).toString();
        const media = await this.fetchText(mediaUrl, signal);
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
            const startMs = pdt != null && Number.isFinite(pdt) ? pdt : previous != null ? previous.startMs + previous.durationMs : seekMs;
            segments.push({ url: new URL(line, mediaUrl).toString(), startMs, durationMs: duration * 1000 });
            pdt = null;
          }
        }
        this.diag.timing("playlist", performance.now() - t0);
        return { segments, ended };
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
    const { segments } = await this.listSegments(seekMs, seconds, signal);
    const wanted = segments.filter((segment) => segment.startMs + segment.durationMs > startMs && segment.startMs < endMs);
    if (wanted.length === 0) return null;

    const t0 = performance.now();
    let bytes = 0;
    const parsed = await mapLimit(wanted, 4, async (segment) => {
      const response = await fetch(segment.url, { signal, cache: "no-store" });
      if (!response.ok) throw new HttpStatusError(response.status, `分片 ${response.status}`);
      const buf = new Uint8Array(await response.arrayBuffer());
      bytes += buf.length;
      return { segment, ...parseAdts(buf) };
    });
    this.diag.segments(wanted.length, bytes, performance.now() - t0);

    const config = parsed.find((p) => p.config != null)?.config;
    if (config == null) throw new Error("分片里没有 ADTS 帧");
    const step = frameMillis(config);
    const frames: AacFrame[] = [];
    for (const { segment, payloads } of parsed) {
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
