import { PCM_RATE, toMono16k, type MonoAudio } from "./audio";
import { detectOnsets, type Onset } from "./onsets";

export type AudioJob =
  | { kind: "mono"; channels: Float32Array[]; rate: number }
  | { kind: "onsets"; pcm: Float32Array; originMs: number };

/**
 * 解码以后的混音、响度、节拍分析交给后台线程：一分钟音频在手机上要几十到几百毫秒，放在页面上算，
 * 正好在拖播放页、字幕换成放歌动画的时候就会顿一下。Worker 建不起来、出错时退回在页面上算。
 */
export class AudioWork {
  private worker: Worker | null = null;
  private broken = false;
  private disposed = false;
  private nextId = 1;
  private readonly pending = new Map<number, { resolve: (value: unknown) => void; reject: (error: Error) => void }>();

  async mono(channels: Float32Array[], rate: number): Promise<MonoAudio> {
    try {
      // 解码出来的那一份以后不再用，直接交过去，不复制（一分钟双声道有 8 MB）。
      return await this.run<MonoAudio>({ kind: "mono", channels, rate }, channels.map((data) => data.buffer as ArrayBuffer));
    } catch (error) {
      if (this.disposed) throw error;
      return toMono16k(channels, rate);
    }
  }

  /** pcm 是 16 kHz 单声道；只看 [fromSec, toSec)，originMs 是 pcm 开头的绝对时刻。 */
  async onsets(pcm: Float32Array, fromSec: number, toSec: number, originMs: number): Promise<Onset[]> {
    const from = Math.max(0, Math.floor(fromSec * PCM_RATE));
    const part = pcm.slice(from, Math.max(from, Math.floor(toSec * PCM_RATE)));
    const partOrigin = originMs + (from / PCM_RATE) * 1000;
    try {
      return await this.run<Onset[]>({ kind: "onsets", pcm: part, originMs: partOrigin });
    } catch {
      return this.disposed ? [] : detectOnsets(part, 0, Infinity, partOrigin);
    }
  }

  dispose(): void {
    this.disposed = true;
    this.stop("disposed");
  }

  private run<T>(job: AudioJob, transfer: Transferable[] = []): Promise<T> {
    const worker = this.start();
    if (worker == null) return Promise.reject(new Error("没有后台线程"));
    return new Promise<T>((resolve, reject) => {
      const id = this.nextId++;
      this.pending.set(id, { resolve: resolve as (value: unknown) => void, reject });
      try {
        worker.postMessage({ id, job }, transfer);
      } catch {
        // 有的浏览器不让把解码结果直接交出去：复制一份。
        worker.postMessage({ id, job });
      }
    });
  }

  private start(): Worker | null {
    if (this.worker != null || this.broken || this.disposed) return this.worker;
    try {
      const worker = new Worker(new URL("./audio.worker.ts", import.meta.url), { type: "module" });
      worker.onmessage = (event: MessageEvent<{ id: number; result?: unknown; error?: string }>) => {
        const { id, result, error } = event.data;
        const job = this.pending.get(id);
        this.pending.delete(id);
        if (error != null) job?.reject(new Error(error));
        else job?.resolve(result);
      };
      worker.onerror = () => {
        this.broken = true;
        this.stop("后台线程出错");
      };
      this.worker = worker;
    } catch {
      this.broken = true;
    }
    return this.worker;
  }

  private stop(reason: string): void {
    this.worker?.terminate();
    this.worker = null;
    for (const job of this.pending.values()) job.reject(new Error(reason));
    this.pending.clear();
  }
}
