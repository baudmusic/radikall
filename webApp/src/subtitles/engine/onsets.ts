/**
 * 歌曲段里每个音什么时候响、在哪个音区、多用力：放歌时的「五音谱」照它画。
 * 引擎本来就要把音频解码出来判断是不是歌，这里顺手在同一份数据上算，不多下载什么。
 * 平时在 Worker 里算（audioWork.ts）：一分钟的歌在手机上要两三百毫秒，放在页面上算，正好在拖播放页时就会顿。
 */
import { ONSET_BANDS } from "./onsetBands";

export interface Onset {
  /** 绝对时刻（毫秒）。 */
  at: number;
  /** 0（最低）到 9（最高）。 */
  band: number;
  /** 0–1。 */
  strength: number;
  /** 响得长一点的音。 */
  long: boolean;
}

const RATE = 16_000;
const SIZE = 2048;
const HOP = 800; // 50 ms
const EDGES = [40, 95, 170, 280, 430, 650, 1000, 1550, 2500, 4200, 8000];
const FLOOR_DB = 14;

const WINDOW = Float32Array.from({ length: SIZE }, (_, i) => 0.5 - 0.5 * Math.cos((2 * Math.PI * i) / SIZE));
const COS = Float32Array.from({ length: SIZE / 2 }, (_, i) => Math.cos((-2 * Math.PI * i) / SIZE));
const SIN = Float32Array.from({ length: SIZE / 2 }, (_, i) => Math.sin((-2 * Math.PI * i) / SIZE));

function fft(re: Float32Array, im: Float32Array): void {
  for (let i = 1, j = 0; i < SIZE; i++) {
    let bit = SIZE >> 1;
    for (; j & bit; bit >>= 1) j ^= bit;
    j ^= bit;
    if (i < j) {
      const r = re[i];
      re[i] = re[j];
      re[j] = r;
      const m = im[i];
      im[i] = im[j];
      im[j] = m;
    }
  }
  for (let len = 2; len <= SIZE; len <<= 1) {
    const half = len >> 1;
    const step = SIZE / len;
    for (let i = 0; i < SIZE; i += len) {
      for (let k = 0; k < half; k++) {
        const c = COS[k * step];
        const s = SIN[k * step];
        const q = i + k + half;
        const r = re[q] * c - im[q] * s;
        const m = re[q] * s + im[q] * c;
        re[q] = re[i + k] - r;
        im[q] = im[i + k] - m;
        re[i + k] += r;
        im[i + k] += m;
      }
    }
  }
}

/** 每算这么久就让一让：Worker 用不了、只好在页面上算时，不卡住界面。 */
const SLICE_MS = 5;
const pause = () => new Promise<void>((resolve) => setTimeout(resolve, 0));

/** pcm 是 16 kHz 单声道；只看 [fromSec, toSec)，originMs 是 pcm 开头的绝对时刻。 */
export async function detectOnsets(pcm: Float32Array, fromSec: number, toSec: number, originMs: number): Promise<Onset[]> {
  const first = Math.max(0, Math.floor(fromSec * RATE));
  const last = Math.min(pcm.length, Math.floor(toSec * RATE));
  const frames = Math.floor((last - first - SIZE) / HOP) + 1;
  if (frames < 8) return [];
  const levels = Array.from({ length: ONSET_BANDS }, () => new Float32Array(frames));
  const re = new Float32Array(SIZE);
  const im = new Float32Array(SIZE);
  let since = performance.now();
  for (let f = 0; f < frames; f++) {
    if (performance.now() - since > SLICE_MS) {
      await pause();
      since = performance.now();
    }
    const offset = first + f * HOP;
    for (let i = 0; i < SIZE; i++) re[i] = pcm[offset + i] * WINDOW[i];
    im.fill(0);
    fft(re, im);
    for (let b = 0; b < ONSET_BANDS; b++) {
      let sum = 0;
      const to = Math.min(SIZE / 2, Math.ceil((EDGES[b + 1] * SIZE) / RATE));
      for (let i = Math.ceil((EDGES[b] * SIZE) / RATE); i < to; i++) sum += re[i] * re[i] + im[i] * im[i];
      levels[b][f] = 10 * Math.log10(sum + 1e-9);
    }
  }
  const onsets: Onset[] = [];
  levels.forEach((series, band) => {
    const sorted = Float32Array.from(series).sort();
    const high = sorted[Math.floor(frames * 0.985)];
    // 几乎没有起伏的音区（广播里被滤掉的高频）不要把底噪放大成一串音。
    const low = Math.min(sorted[Math.floor(frames * 0.1)], high - FLOOR_DB);
    const at = (i: number) => Math.max(0, Math.min(1, (series[i] - low) / (high - low)));
    let previous = -9;
    for (let i = 2; i < frames - 1; i++) {
      const level = at(i);
      if (level <= 0.4 || i - previous < 4 || level < at(i + 1) - 0.05 || level - Math.min(at(i - 1), at(i - 2)) <= 0.16) continue;
      let hold = i;
      while (hold < frames - 1 && at(hold) > level * 0.55 && hold - i < 12) hold++;
      // 一帧的能量集中在窗的中间。
      onsets.push({ at: originMs + ((first + i * HOP + SIZE / 2) / RATE) * 1000, band, strength: level, long: hold - i > 2 });
      previous = i;
    }
  });
  return onsets.sort((a, b) => a.at - b.at);
}
