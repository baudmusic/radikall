/**
 * 直播的音频（spec 第 5 节）。播放器落后最新的分片 LIVE_DELAY_SEC 秒播（见 ../liveDelay.ts），这里一有新分片就拿来处理，
 * 字幕就能赶在声音前面。
 *
 * radiko 直播的媒体列表最多能要 300 秒（12-22 实测；master 的 l 参数），每 5 秒多一个分片，最新的一段比真实时间晚 16–21 秒。
 * 列表的地址不变，隔几秒重新取一次就行；只有 master 经 Worker。和回听不同，直播的分片不会重新切，下载过的留着用。
 */
import { api } from "../../api/client";
import { directRouteBlocked, withDirectRoute } from "../../audioRoute";
import type { LiveSessionResponse } from "../../types";
import { LIVE_WINDOW_SEC } from "../liveDelay";
import type { Diagnostics } from "./diagnostics";
import { HttpStatusError, collectFrames, fetchPlaylistText, loadSegment, mapLimit, parseMediaPlaylist, type AudioSource, type LoadedSegment, type RangeAudio, type Segment } from "./timefree";

/** 分片约 5 秒一个：看到新的一个以后，过这么久再去看有没有下一个。 */
const NEXT_SEGMENT_MS = 4_600;
/** 还没到就隔这么久再看。 */
const RETRY_MS = 900;
/** 下载过的分片留多久（切段时要往前多看 20 秒，硬切处还要重叠 1.5 秒）。 */
const KEEP_MS = 90_000;
const PLAYLIST_TIMEOUT_MS = 6_000;
/** 直连不通改走 Worker 以后，过这么久再试一次直连（Worker 每天的请求数有限）。 */
const VIA_WORKER_MS = 10 * 60_000;

export class LiveSource implements AudioSource {
  /** 直播没有头尾：引擎不会「处理到节目结尾」。 */
  readonly programStart = -Infinity;
  readonly programEnd = Infinity;
  private mediaUrl: string | null = null;
  private direct = true;
  private retryDirectAt = 0;
  private segments: Segment[] = [];
  private readonly loaded = new Map<string, LoadedSegment>();
  private newestUrl: string | null = null;
  /** 见过几次「多出一个新分片」。第一次看到列表时不知道下一个什么时候来，先勤快一点。 */
  private arrivals = 0;
  private nextPollAt = 0;

  constructor(
    private readonly stationId: string,
    private readonly preferredAreaId: string,
    private readonly diag: Diagnostics,
    /** 播放器正在用的直播会话：沿用它，省掉一次认证。 */
    private readonly playerSession: () => LiveSessionResponse | null,
  ) {}

  /** 现在最新的音频到哪一刻（毫秒）；该看有没有新分片的时候会去取一次列表。还没有列表时返回 null。 */
  async newest(signal: AbortSignal): Promise<number | null> {
    if (performance.now() >= this.nextPollAt) await this.refresh(signal);
    const last = this.segments[this.segments.length - 1];
    return last == null ? null : last.startMs + last.durationMs;
  }

  /** 离下次该看列表还有多久。 */
  get pollInMs(): number {
    return Math.max(100, this.nextPollAt - performance.now());
  }

  async fetchRange(startMs: number, endMs: number, signal: AbortSignal): Promise<RangeAudio | null> {
    const wanted = this.segments.filter((segment) => segment.startMs + segment.durationMs > startMs && segment.startMs < endMs);
    if (wanted.length === 0) return null;
    const missing = wanted.filter((segment) => !this.loaded.has(segment.url));
    if (missing.length > 0) {
      const t0 = performance.now();
      let fresh: LoadedSegment[];
      try {
        fresh = await mapLimit(missing, 4, (segment) => loadSegment(segment, signal));
      } catch (error) {
        if (!signal.aborted) this.reopen("分片", error);
        throw error;
      }
      fresh.forEach((item) => this.loaded.set(item.segment.url, item));
      this.diag.segments(fresh.length, fresh.reduce((sum, item) => sum + item.bytes, 0), performance.now() - t0);
    }
    return collectFrames(wanted.map((segment) => this.loaded.get(segment.url)!), startMs, endMs);
  }

  private async refresh(signal: AbortSignal): Promise<void> {
    const t0 = performance.now();
    if (!this.direct && t0 >= this.retryDirectAt && !directRouteBlocked()) {
      this.direct = true;
      this.mediaUrl = null;
    }
    try {
      const reused = this.mediaUrl != null;
      try {
        await this.loadList(signal);
      } catch (error) {
        // 一两分钟没来取（锁屏、切到别的 App），radiko 就不认这个地址了（404，12-23 iPhone）：马上从 master 换一个，不算出错。
        if (!reused || signal.aborted || !(error instanceof HttpStatusError)) throw error;
        this.diag.event("session", `媒体列表过期（${error.status}），换一个`);
        this.mediaUrl = null;
        await this.loadList(signal);
      }
    } catch (error) {
      if (!signal.aborted) this.reopen("列表", error);
      throw error;
    }
    this.diag.timing("playlist", performance.now() - t0);
    const newestUrl = this.segments[this.segments.length - 1]?.url ?? null;
    const arrived = newestUrl != null && newestUrl !== this.newestUrl;
    if (arrived && this.newestUrl != null) this.arrivals++;
    this.newestUrl = newestUrl;
    this.nextPollAt = performance.now() + (arrived && this.arrivals > 0 ? NEXT_SEGMENT_MS : RETRY_MS);
    const oldest = (this.segments[this.segments.length - 1]?.startMs ?? 0) - KEEP_MS;
    for (const [url, item] of this.loaded) if (item.segment.startMs < oldest) this.loaded.delete(url);
  }

  private async loadList(signal: AbortSignal): Promise<void> {
    const mediaUrl = (this.mediaUrl ??= await this.openMediaList(signal));
    this.segments = parseMediaPlaylist(await fetchPlaylistText(mediaUrl, signal, PLAYLIST_TIMEOUT_MS), mediaUrl, Date.now()).segments;
  }

  /** 会话过期、直连不通、切了网络：下次从 master 重新来；直连连不上的话改走 Worker。 */
  private reopen(what: string, error: unknown): void {
    if (this.mediaUrl != null && this.direct && !(error instanceof HttpStatusError)) {
      this.direct = false;
      this.retryDirectAt = performance.now() + VIA_WORKER_MS;
      this.diag.event("route", `直播${what}直连失败（${(error as Error)?.message ?? error}），改走 Worker`);
    }
    this.mediaUrl = null;
    this.nextPollAt = performance.now() + RETRY_MS;
  }

  private async openMediaList(signal: AbortSignal): Promise<string> {
    const session = await this.session();
    const masterUrl = `${session.streamUrl}?l=${LIVE_WINDOW_SEC}`;
    if (this.direct && directRouteBlocked()) {
      this.direct = false;
      this.retryDirectAt = performance.now() + VIA_WORKER_MS;
    }
    const master = await fetchPlaylistText(this.direct ? withDirectRoute(masterUrl) : masterUrl, signal);
    const uri = master.split("\n").map((line) => line.trim()).find((line) => line !== "" && !line.startsWith("#"));
    if (uri == null) throw new Error("master 播放列表里没有媒体列表");
    return new URL(uri, location.href).toString();
  }

  private async session(): Promise<LiveSessionResponse> {
    // 打开字幕时播放器也在重新接流，它的会话还在认证：等一等就能沿用，只认证一次。
    const t0 = performance.now();
    for (let waited = 0; waited <= 8_000; waited += 200) {
      const shared = this.playerSession();
      if (shared != null && shared.stationId === this.stationId) {
        // 播放器的会话快过期了：再等也不会变，自己建一个。
        if (Date.now() >= shared.expiresAtEpochMillis - 60_000) break;
        this.diag.event("session", `沿用播放器的直播会话（等了 ${Math.round(performance.now() - t0)} ms）`);
        return shared;
      }
      await new Promise((resolve) => setTimeout(resolve, 200));
    }
    const session = await api.createLiveSession({ stationId: this.stationId, preferredAreaId: this.preferredAreaId });
    this.diag.event("session", `直播会话 ${Math.round(performance.now() - t0)} ms`);
    return session;
  }
}
