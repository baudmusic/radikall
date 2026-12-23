/**
 * 解码（decodeAudioData → 16 kHz 单声道）、找停顿、在停顿处切段。规则见 spec 第 4 节，和 subtitle-lab/lib.mjs 的
 * frameLoudness / findPauses / planPauseChunks 一致（样张里调过的参数）。
 */

export const PCM_RATE = 16000;

/** 16 kHz 单声道，和每 20 ms 一帧的响度。 */
export interface MonoAudio {
  pcm: Float32Array;
  loudness: number[];
}

/** 解码出来的各声道混成单声道、降到 16 kHz、算响度；在后台线程里跑（audioWork.ts）。 */
export function toMono16k(channels: readonly Float32Array[], rate: number): MonoAudio {
  const pcm = resampleTo16k(downmix(channels), rate);
  return { pcm, loudness: frameLoudness(pcm) };
}

export interface DecodeResult extends MonoAudio {
  /** 走的哪条路：offline16k = 直接让 OfflineAudioContext 重采样到 16 kHz；resample = 按原采样率解码再自己降采样。 */
  path: string;
  ms: number;
}

type OfflineCtor = new (channels: number, length: number, sampleRate: number) => OfflineAudioContext;

let offline16kWorks: boolean | null = null;

function offlineCtor(): OfflineCtor {
  const w = window as unknown as { OfflineAudioContext?: OfflineCtor; webkitOfflineAudioContext?: OfflineCtor };
  const ctor = w.OfflineAudioContext ?? w.webkitOfflineAudioContext;
  if (ctor == null) {
    throw new Error("这个浏览器没有 OfflineAudioContext");
  }
  return ctor;
}

function decodeWith(ctx: BaseAudioContext, data: ArrayBuffer): Promise<AudioBuffer> {
  // 老 Safari 只有回调形式；新浏览器两种都支持，Promise 和回调只会有一个先到。
  return new Promise((resolve, reject) => {
    const maybe = ctx.decodeAudioData(data, resolve, (error) => reject(error ?? new Error("decodeAudioData failed")));
    if (maybe != null && typeof (maybe as Promise<AudioBuffer>).then === "function") {
      (maybe as Promise<AudioBuffer>).then(resolve, reject);
    }
  });
}

const channelsOf = (buffer: AudioBuffer): Float32Array[] => Array.from({ length: buffer.numberOfChannels }, (_, c) => buffer.getChannelData(c));

function downmix(channels: readonly Float32Array[]): Float32Array {
  if (channels.length === 1) {
    return channels[0].slice();
  }
  const out = new Float32Array(channels[0].length);
  for (const data of channels) {
    for (let i = 0; i < out.length; i++) out[i] += data[i];
  }
  const scale = 1 / channels.length;
  for (let i = 0; i < out.length; i++) out[i] *= scale;
  return out;
}

/** 降采样到 16 kHz：每个输出点取对应区间的平均（简单低通），够找停顿和 YAMNet 用。 */
function resampleTo16k(data: Float32Array, rate: number): Float32Array {
  if (rate === PCM_RATE) return data;
  const ratio = rate / PCM_RATE;
  const out = new Float32Array(Math.floor(data.length / ratio));
  for (let i = 0; i < out.length; i++) {
    const from = Math.floor(i * ratio);
    const to = Math.min(data.length, Math.max(from + 1, Math.floor((i + 1) * ratio)));
    let sum = 0;
    for (let k = from; k < to; k++) sum += data[k];
    out[i] = sum / (to - from);
  }
  return out;
}

/** 解码一段 m4a（或 ADTS）字节成 16 kHz 单声道。会复制一份字节（decodeAudioData 会占用传进去的 ArrayBuffer）。 */
export async function decodeMono16k(bytes: Uint8Array, mix: (channels: Float32Array[], rate: number) => Promise<MonoAudio>): Promise<DecodeResult> {
  const t0 = performance.now();
  const Ctor = offlineCtor();
  const copy = () => bytes.slice().buffer;
  if (offline16kWorks !== false) {
    try {
      const ctx = new Ctor(1, PCM_RATE, PCM_RATE);
      const buffer = await decodeWith(ctx, copy());
      offline16kWorks = true;
      return { ...(await mix(channelsOf(buffer), buffer.sampleRate)), path: buffer.sampleRate === PCM_RATE ? "offline16k" : `offline16k→${buffer.sampleRate}`, ms: performance.now() - t0 };
    } catch (error) {
      if (offline16kWorks === true) throw error;
      // 16 kHz 的 OfflineAudioContext 建不出来（老 Safari），下面按 48 kHz 解码再降采样。
      offline16kWorks = false;
    }
  }
  const ctx = new Ctor(1, 48000, 48000);
  const buffer = await decodeWith(ctx, copy());
  return { ...(await mix(channelsOf(buffer), buffer.sampleRate)), path: `resample ${buffer.sampleRate}→16k`, ms: performance.now() - t0 };
}

// ───────────── 找停顿 ─────────────

const FRAME = 320; // 20 ms @ 16 kHz

export interface Pause {
  start: number;
  end: number;
  center: number;
  len: number;
  depth: number;
}

/** 每 20 ms 一帧的响度（dB）。 */
export function frameLoudness(pcm: Float32Array): number[] {
  const db: number[] = [];
  for (let i = 0; i + FRAME <= pcm.length; i += FRAME) {
    let sum = 0;
    for (let j = i; j < i + FRAME; j++) sum += pcm[j] * pcm[j];
    db.push(10 * Math.log10(sum / FRAME + 1e-10));
  }
  return db;
}

/**
 * 找"相对安静"的停顿：比这一窗的中位响度低 depthDb 以上、持续 minSec 以上（样张：12 dB、0.18 s）。
 * 广播音频压得很满，说话间隙很少真正静音，所以用相对阈值。返回的时间是相对 pcm 开头的秒数。
 */
export function findPauses(db: number[], depthDb = 12, minSec = 0.18): Pause[] {
  const frameSec = FRAME / PCM_RATE;
  const smooth = db.map((_, i) => {
    let s = 0;
    let n = 0;
    for (let k = Math.max(0, i - 2); k <= Math.min(db.length - 1, i + 2); k++) {
      s += db[k];
      n++;
    }
    return s / n;
  });
  if (smooth.length === 0) return [];
  const sorted = [...smooth].sort((a, b) => a - b);
  const median = sorted[Math.floor(sorted.length / 2)];
  const threshold = median - depthDb;
  const pauses: Pause[] = [];
  let runStart = -1;
  for (let i = 0; i <= smooth.length; i++) {
    const quiet = i < smooth.length && smooth[i] < threshold;
    if (quiet && runStart < 0) runStart = i;
    if (!quiet && runStart >= 0) {
      const len = (i - runStart) * frameSec;
      if (len >= minSec) {
        let min = Infinity;
        for (let k = runStart; k < i; k++) min = Math.min(min, smooth[k]);
        pauses.push({ start: runStart * frameSec, end: i * frameSec, center: ((runStart + i) / 2) * frameSec, len, depth: median - min });
      }
      runStart = -1;
    }
  }
  return pauses;
}

// ───────────── 切段 ─────────────

export interface PlannedChunk {
  /** 送 ASR 的范围（秒，相对 pcm 开头；硬切处前后各多 overlapSec）。 */
  start: number;
  end: number;
  /** 这一段"自己的"范围（不含重叠），字幕时间按它算。 */
  ownStart: number;
  ownEnd: number;
  /** 结尾是硬切（和下一段重叠）。 */
  forcedEnd: boolean;
  /** 开头是硬切（和上一段重叠，转写结果要和上一段去重）。 */
  forcedStart: boolean;
}

export interface PlanOptions {
  /** 第一段从哪里开始（秒）。上一窗结尾是硬切时，前面留出 overlapSec 的重叠。 */
  firstStart: number;
  firstForced: boolean;
  minSec?: number;
  maxSec?: number;
  hardMaxSec?: number;
  overlapSec?: number;
}

/**
 * 在停顿处切 8–15 s；8–15 s 内没有停顿就放宽到 25 s 找；还没有才在 15 s 处硬切，硬切处前后各重叠 1.5 s。
 * 单次请求最长 25 + 2 × 1.5 = 28 s。
 */
export function planPauseChunks(duration: number, pauses: Pause[], options: PlanOptions): PlannedChunk[] {
  const { firstStart, firstForced, minSec = 8, maxSec = 15, hardMaxSec = 25, overlapSec = 1.5 } = options;
  const score = (p: Pause) => p.len * p.depth;
  const bounds: { t: number; forced: boolean }[] = [{ t: firstStart, forced: firstForced }];
  while (duration - bounds[bounds.length - 1].t > maxSec) {
    const start = bounds[bounds.length - 1].t;
    let candidates = pauses.filter((p) => p.center >= start + minSec && p.center <= start + maxSec);
    if (candidates.length === 0) {
      candidates = pauses.filter((p) => p.center > start + maxSec && p.center <= Math.min(start + hardMaxSec, duration - 2));
    }
    const best = candidates.sort((a, b) => score(b) - score(a))[0];
    bounds.push(best != null ? { t: best.center, forced: false } : { t: start + maxSec, forced: true });
  }
  bounds.push({ t: duration, forced: false });
  const chunks: PlannedChunk[] = [];
  for (let i = 0; i < bounds.length - 1; i++) {
    const b = bounds[i];
    const next = bounds[i + 1];
    if (next.t - b.t < 0.3) continue;
    chunks.push({
      start: Math.max(0, b.t - (b.forced ? overlapSec : 0)),
      end: Math.min(duration, next.t + (next.forced ? overlapSec : 0)),
      ownStart: b.t,
      ownEnd: next.t,
      forcedEnd: next.forced,
      forcedStart: b.forced,
    });
  }
  return chunks;
}
