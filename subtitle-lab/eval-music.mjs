// 音乐检测三层的评估（按第二轮的停顿短段逐段算）：
//   a) ASR 文本：Qwen3-ASR 要求 ja 却输出非日文 → 唱歌；Whisper 用黑名单 + 复读 prompt + compression_ratio，整段都被过滤掉才算"判为音乐"
//   b) radiko「ON AIR 曲」：段的中点落在歌曲时间窗口里（开始时间只精确到分钟，窗口 = 那一分钟起到下一首歌或最多 4.5 分钟）
//   c) 浏览器内 YAMNet：段内各窗口平均 speech < τ 且 music ≥ 0.5
// 对照 labels.json 的人工标注：段内一半以上是 music / singing 算"该丢"。漏检 = 该丢没丢，误杀 = 该留丢了。
// 用法：node eval-music.mjs
import { writeFileSync } from "node:fs";
import { join } from "node:path";
import { CLIPS_DIR, LAB, readJson, RESULTS_DIR } from "./lib.mjs";

const labels = readJson(join(LAB, "labels.json"));
const clips = readJson(join(LAB, "clips.json"));

function truth(clip, a, b) {
  let drop = 0;
  for (const [s, e, k] of labels[clip]) {
    const o = Math.max(0, Math.min(b, e) - Math.max(a, s));
    if (k === "music" || k === "singing") drop += o;
  }
  return drop / (b - a) >= 0.5;
}

async function onAirWindows(station, fromMs, toMs) {
  const iso = (ms) => new Date(ms + 9 * 3600_000).toISOString().replace(/\.\d+Z$/, "+09:00");
  const u = new URL(`https://api.radiko.jp/music/api/v1/noas/${station}`);
  u.searchParams.set("start_time_gte", iso(fromMs - 15 * 60_000));
  u.searchParams.set("end_time_lt", iso(toMs + 60_000));
  const data = (await (await fetch(u)).json()).data ?? [];
  const starts = data.map((d) => ({ t: Date.parse(d.displayed_start_time), title: d.title })).sort((a, b) => a.t - b.t);
  return starts.map((s, i) => ({ from: s.t, to: Math.min(starts[i + 1]?.t ?? Infinity, s.t + 270_000), title: s.title }));
}

const pct = (n, d) => (d ? `${n}/${d}` : "0/0");
const layers = {};
const rows = [];
const add = (layer, isDrop, flagged, where) => {
  const L = (layers[layer] ??= { tp: 0, fn: 0, fp: 0, tn: 0, misses: [], kills: [] });
  if (isDrop && flagged) L.tp++;
  else if (isDrop) {
    L.fn++;
    L.misses.push(where);
  } else if (flagged) {
    L.fp++;
    L.kills.push(where);
  } else L.tn++;
};

for (const clip of clips) {
  const meta = readJson(join(CLIPS_DIR, `${clip.name}.meta.json`));
  const qwen = readJson(join(RESULTS_DIR, clip.name, "asr-sf-qwen3asr-s.json"));
  const whisper = readJson(join(RESULTS_DIR, clip.name, clip.musicOnly ? "asr-groq-v3-s-ctx.json" : "asr-groq-turbo-s.json"));
  const yam = readJson(join(RESULTS_DIR, "music", `yamnet-${clip.name}.json`))?.results ?? [];
  const startMs = Date.parse(meta.startDate);
  const windows = await onAirWindows(clip.station, startMs, startMs + meta.duration * 1000);
  for (const ch of qwen.chunks) {
    const [a, b] = ch.own;
    const isDrop = truth(clip.name, a, b);
    const where = `${clip.label} ${Math.round(a)}–${Math.round(b)} s`;
    // a) Qwen3：非日语
    add("a · Qwen3-ASR 非日语", isDrop, Boolean(ch.nonJapanese), where);
    // a) Whisper：这一段的字幕全被过滤（黑名单 / 复读 prompt / compression_ratio）或没有字
    let whisperEmpty = null;
    if (whisper) {
      const wc = whisper.chunks.find((x) => Math.abs(x.own[0] - a) < 0.01);
      const kept = whisper.cues.filter((q) => q.chunk === wc?.index && !q.flag && q.text.replace(/[\s\p{P}]/gu, "").length >= 2);
      whisperEmpty = kept.length === 0;
      add(`a · Whisper ${clip.musicOnly ? "v3" : "turbo"} 过滤后无字`, isDrop, whisperEmpty, where);
      // 逐段 avg_logprob 能不能当音乐检测（短段 < 30 s，一段一个值）
      add("参考 · Whisper avg_logprob < −1", isDrop, wc?.lp != null && wc.lp < -1, where);
    }
    // b) ON AIR 窗口
    const mid = startMs + ((a + b) / 2) * 1000;
    const inWin = windows.find((w) => mid >= w.from && mid < w.to);
    add("b · ON AIR 曲时间窗口", isDrop, Boolean(inWin), where);
    // c) YAMNet
    const ws = yam.filter((w) => w.t >= a && w.t < b);
    const mean = (f) => ws.reduce((n, w) => n + w[f], 0) / (ws.length || 1);
    const sp = mean("speech");
    const mu = mean("music");
    for (const tau of [0.05, 0.1, 0.15]) add(`c · YAMNet speech < ${tau} 且 music ≥ 0.5`, isDrop, sp < tau && mu >= 0.5, where);
    const yamDrop = sp < 0.1 && mu >= 0.5;
    // 组合
    add("组合 · YAMNet 或 Qwen3 非日语", isDrop, yamDrop || Boolean(ch.nonJapanese), where);
    add("组合 · YAMNet 且 ON AIR 窗口", isDrop, yamDrop && Boolean(inWin), where);
    rows.push({ clip: clip.name, label: clip.label, a, b, truth: isDrop ? "丢" : "留", yamSpeech: +sp.toFixed(2), yamMusic: +mu.toFixed(2), yamDrop, qwenNonJa: Boolean(ch.nonJapanese), whisperEmpty, onAir: inWin?.title ?? null });
  }
}

const table = Object.entries(layers).map(([name, L]) => ({
  name,
  drop: L.tp + L.fn,
  keep: L.fp + L.tn,
  caught: pct(L.tp, L.tp + L.fn),
  missed: L.fn,
  killed: L.fp,
  misses: L.misses,
  kills: L.kills,
}));
writeFileSync(join(RESULTS_DIR, "music", "eval.json"), JSON.stringify({ table, rows }, null, 2));
for (const t of table) {
  console.log(`${t.name.padEnd(34)} 该丢 ${t.drop} 段抓到 ${t.caught} · 漏检 ${t.missed} · 误杀 ${t.killed}/${t.keep}`);
  if (t.missed) console.log(`    漏检：${t.misses.join("；")}`);
  if (t.killed) console.log(`    误杀：${t.kills.join("；")}`);
}
