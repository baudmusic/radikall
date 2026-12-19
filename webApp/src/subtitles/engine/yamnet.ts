/** 页面这边的 YAMNet：懒加载 Worker、下载进度、按段汇总、判断唱歌 / 纯音乐。 */
import { pickYamnetVariant, YAMNET_BUILDS, YAMNET_CACHE, YAMNET_MODEL } from "../yamnetAssets";
import type { YamnetInitInfo, YamnetWindow } from "./yamnet.worker";

export type { YamnetInitInfo, YamnetWindow };
export { YAMNET_DOWNLOAD_BYTES } from "../yamnetAssets";

/**
 * 整段判定：段内平均 speech < 0.1 且平均 music ≥ 0.5 → 唱歌或纯音乐，不送 ASR。
 * 12-18 人工标注（3 段 × 30 分钟、25 首歌、30 处 DJ 压着音乐说话，subtitle-lab/tune-yamnet.mjs）：
 * 2455 s 歌里只有 180 s 被送去转写；被丢的"说话"转写出来几乎都是电台 jingle、节目片头，真话只丢了一句（约 2 s）。
 * 阈值调到 0.15–0.2 会多丢 DJ 压着音乐说的话，调到 0.02–0.05 多送歌，都不如 0.1。
 */
export const MUSIC_RULE = { maxSpeech: 0.1, minMusic: 0.5 };

/**
 * 两头修剪：段保留时，开头或结尾连续 ≥ 5 个窗口（约 5 s）speech < 0.05 且 music ≥ 0.5，就把这一截剪掉再送 ASR
 * （留 1 个窗口余量）。DJ 压着前奏说完一句歌就开始，整段送过去歌词也会被转出来。
 * 标注上：送去转写的歌 180 s → 82 s；剪掉的部分转写出来是歌词和 jingle，留下的只剩 DJ 的话。
 */
export const EDGE_TRIM = { maxSpeech: 0.05, minMusic: 0.5, minWindows: 5 };

export interface ChunkMusicScore {
  speech: number;
  singing: number;
  music: number;
  windows: number;
  isMusic: boolean;
}

export function scoreRange(windows: readonly YamnetWindow[], fromSec: number, toSec: number): ChunkMusicScore | null {
  const inside = windows.filter((w) => w.t + 0.4875 >= fromSec && w.t + 0.4875 < toSec);
  if (inside.length === 0) return null;
  const mean = (key: "speech" | "singing" | "music") => inside.reduce((sum, w) => sum + w[key], 0) / inside.length;
  const speech = mean("speech");
  const music = mean("music");
  return { speech, singing: mean("singing"), music, windows: inside.length, isMusic: speech < MUSIC_RULE.maxSpeech && music >= MUSIC_RULE.minMusic };
}

/** 两头修剪后该送 ASR 的范围（秒，相对分类的音频开头）；剪完不到 1 s 返回 null（整段当音乐）。没剪就原样返回。 */
export function trimMusicEdges(windows: readonly YamnetWindow[], fromSec: number, toSec: number): [number, number] | null {
  const inside = windows.filter((w) => w.t + 0.4875 >= fromSec && w.t + 0.4875 < toSec).sort((a, b) => a.t - b.t);
  const isMusic = (w: YamnetWindow) => w.speech < EDGE_TRIM.maxSpeech && w.music >= EDGE_TRIM.minMusic;
  let lead = 0;
  while (lead < inside.length && isMusic(inside[lead])) lead++;
  let tail = 0;
  while (tail < inside.length - lead && isMusic(inside[inside.length - 1 - tail])) tail++;
  let a0 = fromSec;
  let a1 = toSec;
  if (lead >= EDGE_TRIM.minWindows) a0 = Math.max(a0, inside[lead - 1].t);
  if (tail >= EDGE_TRIM.minWindows) a1 = Math.min(a1, inside[inside.length - tail].t + 0.975);
  return a1 - a0 >= 1 ? [a0, a1] : null;
}

export interface YamnetProgress {
  received: number;
  total: number;
}

export class YamnetClient {
  private worker: Worker | null = null;
  private ready: Promise<YamnetInitInfo> | null = null;
  private pending = new Map<number, { resolve: (value: { windows: YamnetWindow[]; ms: number; heapBytes: number | null }) => void; reject: (error: Error) => void }>();
  private nextId = 1;
  private received = new Map<string, number>();
  info: YamnetInitInfo | null = null;
  failed: string | null = null;

  constructor(private readonly onProgress: (progress: YamnetProgress) => void) {}

  /** 开始加载（只会真的加载一次）。 */
  load(): Promise<YamnetInitInfo> {
    if (this.ready != null) return this.ready;
    const variant = pickYamnetVariant();
    const build = YAMNET_BUILDS[variant];
    const total = build.loader.size + build.wasm.size + YAMNET_MODEL.size;
    this.ready = new Promise<YamnetInitInfo>((resolve, reject) => {
      let worker: Worker;
      try {
        worker = new Worker(new URL("./yamnet.worker.ts", import.meta.url), { type: "module" });
      } catch (error) {
        reject(error instanceof Error ? error : new Error(String(error)));
        return;
      }
      this.worker = worker;
      worker.onmessage = (event: MessageEvent) => {
        const message = event.data as { type: string; [key: string]: unknown };
        if (message.type === "progress") {
          this.received.set(message.name as string, message.received as number);
          let received = 0;
          for (const value of this.received.values()) received += value;
          this.onProgress({ received, total });
        } else if (message.type === "ready") {
          this.info = message.info as YamnetInitInfo;
          resolve(this.info);
        } else if (message.type === "error") {
          this.failed = message.message as string;
          reject(new Error(this.failed));
        } else if (message.type === "result") {
          const job = this.pending.get(message.id as number);
          this.pending.delete(message.id as number);
          if (job == null) return;
          if (message.error != null) job.reject(new Error(message.error as string));
          else job.resolve({ windows: message.windows as YamnetWindow[], ms: message.ms as number, heapBytes: message.heapBytes as number | null });
        }
      };
      worker.onerror = (event) => {
        this.failed = event.message || "YAMNet Worker 出错";
        reject(new Error(this.failed));
      };
      worker.postMessage({ type: "init", cacheName: YAMNET_CACHE, variant, ...build, model: YAMNET_MODEL });
    });
    this.ready.catch(() => undefined);
    return this.ready;
  }

  get isReady(): boolean {
    return this.info != null;
  }

  /** 分类一段 16 kHz 单声道音频（会复制一份传给 Worker）。 */
  classify(pcm: Float32Array): Promise<{ windows: YamnetWindow[]; ms: number; heapBytes: number | null }> {
    const worker = this.worker;
    if (worker == null || this.info == null) return Promise.reject(new Error("YAMNet 还没加载"));
    const id = this.nextId++;
    const copy = pcm.slice();
    return new Promise((resolve, reject) => {
      this.pending.set(id, { resolve, reject });
      worker.postMessage({ type: "classify", id, pcm: copy, sampleRate: 16000 }, [copy.buffer]);
    });
  }

  dispose(): void {
    this.worker?.terminate();
    this.worker = null;
    for (const job of this.pending.values()) job.reject(new Error("disposed"));
    this.pending.clear();
  }
}

/** 已经缓存过模型了吗（设置页显示「已下载」用）。 */
export async function yamnetCached(): Promise<boolean> {
  try {
    const cache = await caches.open(YAMNET_CACHE);
    const wasm = YAMNET_BUILDS[pickYamnetVariant()].wasm.url;
    return (await cache.match(wasm)) != null && (await cache.match(YAMNET_MODEL.url)) != null;
  } catch {
    return false;
  }
}
