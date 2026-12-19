// 样张脚本共用的工具：读 key、ffmpeg、能量分析切段、带计时和重试的请求。
import { execFileSync } from "node:child_process";
import { existsSync, readFileSync } from "node:fs";
import { join } from "node:path";

export const LAB = import.meta.dirname;
export const OUT = join(LAB, "out");
export const CLIPS_DIR = join(OUT, "clips");
export const RESULTS_DIR = join(OUT, "results");

export function loadKeys() {
  const path = join(LAB, "keys.env");
  const keys = {};
  if (existsSync(path)) {
    for (const line of readFileSync(path, "utf8").split(/\r?\n/)) {
      const m = line.match(/^\s*([A-Z_]+)\s*=\s*(.*?)\s*$/);
      if (m && m[2]) keys[m[1]] = m[2];
    }
  }
  return keys;
}

export const readJson = (path, fallback = null) => (existsSync(path) ? JSON.parse(readFileSync(path, "utf8")) : fallback);

export function ffmpeg(args) {
  return execFileSync("ffmpeg", ["-y", "-hide_banner", "-loglevel", "error", ...args], { maxBuffer: 1 << 30 });
}

/** 只换容器、不重新编码地截一段（AAC 帧约 43 ms，起止对齐到帧）。 */
export function cutAudio(src, dst, startSec, durSec) {
  ffmpeg(["-ss", startSec.toFixed(3), "-i", src, "-t", durSec.toFixed(3), "-c", "copy", dst]);
}

/** 解码成 16 kHz 单声道，按 20 ms 一帧算响度（dB）。原型里浏览器用 decodeAudioData 做同样的事。 */
export function frameLoudness(src) {
  const pcm = ffmpeg(["-i", src, "-ac", "1", "-ar", "16000", "-f", "s16le", "-"]);
  const samples = new Int16Array(pcm.buffer, pcm.byteOffset, Math.floor(pcm.length / 2));
  const hop = 320;
  const db = [];
  for (let i = 0; i + hop <= samples.length; i += hop) {
    let sum = 0;
    for (let j = i; j < i + hop; j++) sum += samples[j] * samples[j];
    db.push(10 * Math.log10(sum / hop / (32768 * 32768) + 1e-10));
  }
  return { db, frameSec: hop / 16000 };
}

const percentile = (arr, p) => {
  const s = [...arr].sort((a, b) => a - b);
  return s[Math.min(s.length - 1, Math.floor(p * s.length))];
};

/**
 * 找"相对安静"的停顿：比整段的中位响度低 depthDb 以上、持续 minSec 以上。
 * 广播音频压得很满，说话间隙很少真正静音，所以用相对阈值；垫着 BGM 时停顿很浅，会找不到。
 */
export function findPauses({ db, frameSec }, { depthDb = 14, minSec = 0.18 } = {}) {
  const smooth = db.map((_, i) => {
    let s = 0;
    let n = 0;
    for (let k = Math.max(0, i - 2); k <= Math.min(db.length - 1, i + 2); k++) {
      s += db[k];
      n++;
    }
    return s / n;
  });
  const median = percentile(smooth, 0.5);
  const thr = median - depthDb;
  const pauses = [];
  let runStart = -1;
  for (let i = 0; i <= smooth.length; i++) {
    const quiet = i < smooth.length && smooth[i] < thr;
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
  return { pauses, median, thr };
}

/** 有时间戳的 provider：长段（约 targetSec），边界吸附到附近最深的停顿，前后各重叠 overlapSec。 */
export function planLongChunks(duration, pauses, { targetSec = 60, overlapSec = 2, snapSec = 6 } = {}) {
  const bounds = [0];
  while (duration - bounds.at(-1) > targetSec * 1.35) {
    const ideal = bounds.at(-1) + targetSec;
    const near = pauses.filter((p) => Math.abs(p.center - ideal) <= snapSec);
    const best = near.sort((a, b) => b.len * b.depth - a.len * a.depth)[0];
    bounds.push(best ? best.center : ideal);
  }
  bounds.push(duration);
  return bounds.slice(0, -1).map((b, i) => ({
    index: i,
    own: [b, bounds[i + 1]],
    start: Math.max(0, b - (i === 0 ? 0 : overlapSec)),
    end: Math.min(duration, bounds[i + 1] + (i === bounds.length - 2 ? 0 : overlapSec)),
  }));
}

/** 没有时间戳的 provider：在停顿处切成短段（minSec–maxSec），找不到停顿就硬切（forced）。 */
export function planShortChunks(duration, pauses, { minSec = 3, maxSec = 12, fallbackSec = 8 } = {}) {
  const chunks = [];
  let start = 0;
  while (duration - start > maxSec) {
    const cands = pauses.filter((p) => p.center >= start + minSec && p.center <= start + maxSec);
    // 偏向又长又深、位置靠后的停顿，让段尽量接近一句话。
    const best = cands.sort((a, b) => b.len * b.depth * (b.center - start) - a.len * a.depth * (a.center - start))[0];
    const end = best ? best.center : start + fallbackSec;
    chunks.push({ index: chunks.length, start, end, own: [start, end], forced: !best });
    start = end;
  }
  chunks.push({ index: chunks.length, start, end: duration, own: [start, duration], forced: false });
  return chunks;
}

/**
 * 第二轮的统一切法（不分 provider）：在停顿处切 8–15 s 的段；8–15 s 内没有停顿就放宽到 25 s 找；
 * 还没有才在 15 s 处硬切（forced），硬切处前后各重叠 overlapSec，交给文字去重。
 * 单次请求最长 25 + 2 × 1.5 = 28 s，在 Whisper 30 s 的解码窗口以内（avg_logprob 就是每段一个值）。
 */
export function planPauseChunks(duration, pauses, { minSec = 8, maxSec = 15, hardMaxSec = 25, overlapSec = 1.5 } = {}) {
  const score = (p) => p.len * p.depth;
  const bounds = [{ t: 0, forced: false }];
  while (duration - bounds.at(-1).t > maxSec) {
    const start = bounds.at(-1).t;
    let cands = pauses.filter((p) => p.center >= start + minSec && p.center <= start + maxSec);
    if (!cands.length) cands = pauses.filter((p) => p.center > start + maxSec && p.center <= Math.min(start + hardMaxSec, duration - 2));
    const best = cands.sort((a, b) => score(b) - score(a))[0];
    bounds.push(best ? { t: best.center, forced: false } : { t: start + maxSec, forced: true });
  }
  // 最后剩下的太短就并进上一段（不超过硬上限时）。
  if (bounds.length > 1 && duration - bounds.at(-1).t < minSec / 2 && duration - bounds.at(-2).t <= hardMaxSec) bounds.pop();
  bounds.push({ t: duration, forced: false });
  return bounds.slice(0, -1).map((b, i) => {
    const next = bounds[i + 1];
    return {
      index: i,
      own: [b.t, next.t],
      start: Math.max(0, b.t - (b.forced ? overlapSec : 0)),
      end: Math.min(duration, next.t + (next.forced ? overlapSec : 0)),
      forced: next.forced, // 这一段的结尾是硬切
      forcedStart: b.forced, // 这一段的开头是硬切（和上一段重叠）
    };
  });
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

/** 带重试的请求：429/5xx 按 retry-after 等。返回 { res, ms }，ms 是最后一次成功请求的往返耗时。 */
export async function timedFetch(url, init, { label = "", tries = 6 } = {}) {
  for (let attempt = 1; ; attempt++) {
    const body = typeof init.body === "function" ? init.body() : init.body;
    const t0 = performance.now();
    const res = await fetch(url, { ...init, body });
    if (res.ok || attempt >= tries || !(res.status === 429 || res.status >= 500)) {
      return { res, t0 };
    }
    const ra = Number(res.headers.get("retry-after"));
    const wait = Number.isFinite(ra) && ra > 0 ? ra * 1000 + 250 : 2000 * attempt;
    console.warn(`  ${label} HTTP ${res.status}，${(wait / 1000).toFixed(1)} s 后重试`);
    await res.arrayBuffer().catch(() => {});
    await sleep(wait);
  }
}

export const fmtTime = (s) => `${Math.floor(s / 60)}:${(s % 60).toFixed(1).padStart(4, "0")}`;
