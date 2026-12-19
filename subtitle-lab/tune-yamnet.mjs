// 用人工标注（label.html → music-labels/*.json）重新定 YAMNet 的判定阈值。
//
// 1. 按 App 里字幕引擎同样的办法切段：第一窗 24 s、之后 60 s 一窗，窗内按中位响度 −12 dB 找停顿，切 8–15 s 的段
//    （src/subtitles/engine/audio.ts 的 planPauseChunks）。
// 2. 每段对照标注算三种秒数：歌（标成歌、又不是 DJ 说话的部分）、DJ 压着音乐说话（talkover）、其他（平常说话，没标）。
// 3. 比较几种规则：段丢掉时损失的说话秒数（talkover 最要紧）、段送 ASR 时白送的歌的秒数（花钱、可能出乱码）。
//    - 平均：段内平均 speech < τ 且平均 music ≥ μ（App 现在用 τ = 0.1、μ = 0.5）
//    - 峰值：段内每个窗口的 speech 都 < τ 且平均 music ≥ μ（DJ 只说两三秒也能保住这段）
//    - 逐窗：按 YAMNet 的每个 0.975 s 窗口判断，只把"有人说话"的窗口（前后各多留 1 个）送 ASR
// 用法：node tune-yamnet.mjs [--labels 目录] [--detail 0.1,0.5] [--asr]
//   --detail τ,μ：按「平均 speech<τ 且 music≥μ」逐段列出：被丢、但标注里有说话的段；被送去转写、但标注里是歌的段
//   --asr：把上面列出的段送 Qwen3-ASR 转一下，看被丢的段里到底有没有话、被送的歌转出了什么（结果缓存，不重复花钱）
import { existsSync, mkdirSync, readdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { LAB, OUT, RESULTS_DIR, cutAudio, findPauses, frameLoudness, fmtTime, loadKeys } from "./lib.mjs";

const args = process.argv.slice(2);
const detail = args.includes("--detail") ? args[args.indexOf("--detail") + 1].split(",").map(Number) : null;
const doAsr = args.includes("--asr");
// --trim-detail run,τw：列出「两头剪」剪掉的、标注里有说话的部分（配 --asr 转写剪掉的那一截和留下的那一截）
const trimDetail = args.includes("--trim-detail") ? args[args.indexOf("--trim-detail") + 1].split(",").map(Number) : null;
const asrCachePath = join(RESULTS_DIR, "music", "tune-asr-cache.json");
const asrCache = existsSync(asrCachePath) ? JSON.parse(readFileSync(asrCachePath, "utf8")) : {};
async function qwen(clipName, a0, a1) {
  const key = `${clipName}@${a0.toFixed(2)}-${a1.toFixed(2)}`;
  if (asrCache[key] != null) return asrCache[key];
  const tmpDir = join(OUT, "label", "tmp");
  mkdirSync(tmpDir, { recursive: true });
  const tmp = join(tmpDir, "chunk.m4a");
  cutAudio(join(OUT, "label", `${clipName}.m4a`), tmp, a0, a1 - a0);
  const fd = new FormData();
  fd.append("file", new Blob([readFileSync(tmp)], { type: "audio/mp4" }), "chunk.m4a");
  fd.append("model", "Qwen/Qwen3-ASR-1.7B");
  fd.append("language", "ja");
  const res = await fetch("https://api.siliconflow.cn/v1/audio/transcriptions", { method: "POST", headers: { Authorization: `Bearer ${loadKeys().SILICONFLOW_CN_API_KEY}` }, body: fd });
  const text = res.ok ? ((await res.json()).text ?? "") : `HTTP ${res.status}`;
  asrCache[key] = text;
  writeFileSync(asrCachePath, JSON.stringify(asrCache, null, 2));
  return text;
}
const topClasses = (ws) => {
  const count = new Map();
  for (const w of ws) for (const [name] of (w.top ?? []).slice(0, 2)) count.set(name, (count.get(name) ?? 0) + 1);
  return [...count].sort((a, b) => b[1] - a[1]).slice(0, 3).map(([n, c]) => `${n}×${c}`).join(" ");
};
const labelsDir = args.includes("--labels") ? args[args.indexOf("--labels") + 1] : join(LAB, "music-labels");
if (!existsSync(labelsDir)) {
  console.log(`还没有标注（${labelsDir}）。先双击 label.cmd 标几段。`);
  process.exit(0);
}

// ── 和 App 一样的切段（src/subtitles/engine/audio.ts）──
function planPauseChunks(duration, pauses, { firstStart, firstForced, minSec = 8, maxSec = 15, hardMaxSec = 25, overlapSec = 1.5 }) {
  const score = (p) => p.len * p.depth;
  const bounds = [{ t: firstStart, forced: firstForced }];
  while (duration - bounds.at(-1).t > maxSec) {
    const start = bounds.at(-1).t;
    let cands = pauses.filter((p) => p.center >= start + minSec && p.center <= start + maxSec);
    if (!cands.length) cands = pauses.filter((p) => p.center > start + maxSec && p.center <= Math.min(start + hardMaxSec, duration - 2));
    const best = cands.sort((a, b) => score(b) - score(a))[0];
    bounds.push(best ? { t: best.center, forced: false } : { t: start + maxSec, forced: true });
  }
  bounds.push({ t: duration, forced: false });
  const chunks = [];
  for (let i = 0; i < bounds.length - 1; i++) {
    const b = bounds[i];
    const next = bounds[i + 1];
    if (next.t - b.t < 0.3) continue;
    chunks.push({ start: Math.max(0, b.t - (b.forced ? overlapSec : 0)), end: Math.min(duration, next.t + (next.forced ? overlapSec : 0)), ownStart: b.t, ownEnd: next.t, forcedEnd: next.forced });
  }
  return chunks;
}

/** 模拟引擎的窗口循环，返回整段音频上的段（秒）。 */
function engineChunks(loud, duration) {
  const frameSec = loud.frameSec;
  const chunks = [];
  let runEnd = 0;
  let forcedEnd = false;
  let fresh = true;
  while (runEnd < duration - 0.3) {
    const fetchStart = runEnd - (forcedEnd ? 1.5 : 0);
    const windowEnd = Math.min(duration, runEnd + (fresh ? 24 : 60));
    const reached = windowEnd >= duration - 0.05;
    const db = loud.db.slice(Math.floor(fetchStart / frameSec), Math.ceil(windowEnd / frameSec));
    const { pauses } = findPauses({ db, frameSec }, { depthDb: 12 });
    let planned = planPauseChunks(windowEnd - fetchStart, pauses, { firstStart: runEnd - fetchStart, firstForced: forcedEnd });
    if (!reached && planned.length > 1) planned = planned.slice(0, -1);
    for (const p of planned) chunks.push({ start: fetchStart + p.start, end: fetchStart + p.end, ownStart: fetchStart + p.ownStart, ownEnd: fetchStart + p.ownEnd });
    const last = planned.at(-1);
    runEnd = fetchStart + last.ownEnd;
    forcedEnd = last.forcedEnd;
    fresh = false;
  }
  return chunks;
}

const overlap = (a0, a1, ranges) => ranges.reduce((sum, [b0, b1]) => sum + Math.max(0, Math.min(a1, b1) - Math.max(a0, b0)), 0);

/** 一段时间里：歌（不含 DJ 说话）、DJ 压着音乐说话、其他，各多少秒。 */
function truth(a0, a1, label) {
  const talk = overlap(a0, a1, label.talkover);
  const songAll = overlap(a0, a1, label.songs);
  const song = Math.max(0, songAll - talk);
  return { song, talk, other: Math.max(0, a1 - a0 - song - talk) };
}

const rules = [];
for (const tau of [0.02, 0.05, 0.1, 0.15, 0.2, 0.3]) {
  for (const mu of [0.3, 0.5, 0.7]) {
    rules.push({ name: `平均 speech<${tau} 且 music≥${mu}`, kind: "chunk", drop: (ws) => mean(ws, "speech") < tau && mean(ws, "music") >= mu });
  }
}
for (const tau of [0.1, 0.2, 0.3, 0.5]) {
  rules.push({ name: `峰值 每窗 speech<${tau} 且平均 music≥0.5`, kind: "chunk", drop: (ws) => Math.max(...ws.map((w) => w.speech)) < tau && mean(ws, "music") >= 0.5 });
}
for (const tau of [0.05, 0.1, 0.2, 0.3]) {
  rules.push({ name: `逐窗 speech<${tau} 且 music≥0.5（前后各留 1 窗）`, kind: "window", isMusic: (w) => w.speech < tau && w.music >= 0.5 });
}
// 两头修剪：段按「平均」规则保留时，再把开头 / 结尾连续 ≥ run 个纯音乐窗口（speech<τw 且 music≥0.5）剪掉，留 1 个窗口的余量。
for (const tw of [0.05, 0.1, 0.2]) {
  for (const run of [3, 5]) {
    rules.push({ name: `平均 0.1/0.5 + 两头剪 ≥${run} 窗 speech<${tw}`, kind: "trim", tau: 0.1, mu: 0.5, tw, run });
  }
}
/** 两头修剪后真正送去转写的范围（秒）；null 表示整段丢掉。 */
function trimRange(c, ws, rule) {
  if (ws.length && mean(ws, "speech") < rule.tau && mean(ws, "music") >= rule.mu) return null;
  const isMusic = (w) => w.speech < rule.tw && w.music >= 0.5;
  let lead = 0;
  while (lead < ws.length && isMusic(ws[lead])) lead++;
  let tail = 0;
  while (tail < ws.length - lead && isMusic(ws[ws.length - 1 - tail])) tail++;
  let a0 = c.ownStart;
  let a1 = c.ownEnd;
  if (lead >= rule.run) a0 = Math.max(a0, ws[lead - 1].t);
  if (tail >= rule.run) a1 = Math.min(a1, ws[ws.length - tail].t + 0.975);
  return a1 - a0 >= 1 ? [a0, a1] : null;
}
function mean(ws, key) {
  return ws.reduce((s, w) => s + w[key], 0) / Math.max(1, ws.length);
}

const clips = JSON.parse(readFileSync(join(LAB, "label-clips.json"), "utf8"));
const files = readdirSync(labelsDir).filter((f) => f.endsWith(".json"));
const totals = new Map(rules.map((r) => [r.name, { songSent: 0, talkDropped: 0, otherDropped: 0, songTotal: 0, talkTotal: 0, chunksDropped: 0 }]));
const perClip = [];

for (const file of files) {
  const label = JSON.parse(readFileSync(join(labelsDir, file), "utf8"));
  const clip = clips.find((c) => c.name === label.clip);
  const yam = JSON.parse(readFileSync(join(RESULTS_DIR, "music", `yamnet-${label.clip}.json`), "utf8")).results;
  if (clip == null || yam == null) {
    console.log(`跳过 ${file}：找不到片段或 YAMNet 结果（先在浏览器里跑 yamnet.html?dir=label&clips=${label.clip}）`);
    continue;
  }
  if (label.openSong != null) label.songs.push([label.openSong, label.duration]);
  if (label.openTalk != null) label.talkover.push([label.openTalk, label.duration]);
  const loud = frameLoudness(join(OUT, "label", `${label.clip}.m4a`));
  const duration = loud.db.length * loud.frameSec;
  // 只评估标过的部分：标完的段用全长，没标完的只到最后一个标注后 30 s（后面还没听，不知道有没有歌）。
  const lastMark = Math.max(0, ...label.songs.flat(), ...label.talkover.flat());
  const evalEnd = label.done ? duration : Math.min(duration, lastMark + 30);
  const chunks = engineChunks(loud, duration).filter((c) => c.ownEnd <= evalEnd);
  const windowsIn = (a0, a1) => yam.filter((w) => w.t + 0.4875 >= a0 && w.t + 0.4875 < a1);
  const all = truth(0, evalEnd, label);
  perClip.push({ clip: label.clip, evalSec: Math.round(evalEnd), songSec: Math.round(all.song), talkSec: Math.round(all.talk), chunks: chunks.length, songs: label.songs.length, talkovers: label.talkover.length, done: label.done });

  if (detail != null) {
    const [tau, mu] = detail;
    console.log(`\n── ${label.clip}：平均 speech<${tau} 且 music≥${mu} ──`);
    for (const c of chunks) {
      const ws = windowsIn(c.ownStart, c.ownEnd);
      const tr = truth(c.ownStart, c.ownEnd, label);
      const drop = ws.length > 0 && mean(ws, "speech") < tau && mean(ws, "music") >= mu;
      const lost = tr.talk + tr.other;
      if (!(drop && lost >= 2) && !(!drop && tr.song >= 5)) continue;
      const head = `${drop ? "丢" : "送"} ${fmtTime(c.ownStart)}–${fmtTime(c.ownEnd)} 歌 ${tr.song.toFixed(0)}s 压说 ${tr.talk.toFixed(0)}s 其他 ${tr.other.toFixed(0)}s | sp 均 ${mean(ws, "speech").toFixed(2)} 峰 ${Math.max(...ws.map((w) => w.speech)).toFixed(2)} mu ${mean(ws, "music").toFixed(2)} | ${topClasses(ws)}`;
      console.log(head);
      if (doAsr) console.log(`    ASR：${(await qwen(label.clip, c.ownStart, c.ownEnd)).slice(0, 90) || "（空）"}`);
    }
  }

  if (trimDetail != null) {
    const [run, tw] = trimDetail;
    const rule = { tau: 0.1, mu: 0.5, run, tw };
    console.log(`\n── ${label.clip}：两头剪 ≥${run} 窗 speech<${tw} ──`);
    for (const c of chunks) {
      const ws = windowsIn(c.ownStart, c.ownEnd);
      const kept = trimRange(c, ws, rule);
      if (kept == null || (kept[0] === c.ownStart && kept[1] === c.ownEnd)) continue;
      const cuts = [[c.ownStart, kept[0]], [kept[1], c.ownEnd]].filter(([a, b]) => b - a > 0.05);
      for (const [a, b] of cuts) {
        const tr = truth(a, b, label);
        const lost = tr.talk + tr.other;
        const keptTruth = truth(kept[0], kept[1], label);
        console.log(`剪 ${fmtTime(a)}–${fmtTime(b)}（留 ${fmtTime(kept[0])}–${fmtTime(kept[1])}）剪掉的：歌 ${tr.song.toFixed(1)} 压说 ${tr.talk.toFixed(1)} 其他 ${tr.other.toFixed(1)}；留下的：歌 ${keptTruth.song.toFixed(1)}`);
        if (doAsr && lost >= 1.5 && b - a >= 1) console.log(`    剪掉部分 ASR：${(await qwen(label.clip, a, b)).slice(0, 80) || "（空）"}`);
      }
      if (doAsr && truth(c.ownStart, c.ownEnd, label).song >= 5) console.log(`    留下部分 ASR：${(await qwen(label.clip, kept[0], kept[1])).slice(0, 80) || "（空）"}`);
    }
  }

  for (const rule of rules) {
    const t = totals.get(rule.name);
    t.songTotal += all.song;
    t.talkTotal += all.talk;
    if (rule.kind === "trim") {
      for (const c of chunks) {
        const ws = windowsIn(c.ownStart, c.ownEnd);
        const kept = trimRange(c, ws, rule);
        const whole = truth(c.ownStart, c.ownEnd, label);
        if (kept == null) {
          t.talkDropped += whole.talk;
          t.otherDropped += whole.other;
          continue;
        }
        const sent = truth(kept[0], kept[1], label);
        t.songSent += sent.song;
        t.talkDropped += whole.talk - sent.talk;
        t.otherDropped += whole.other - sent.other;
      }
    } else if (rule.kind === "chunk") {
      for (const c of chunks) {
        const ws = windowsIn(c.ownStart, c.ownEnd);
        const tr = truth(c.ownStart, c.ownEnd, label);
        if (ws.length && rule.drop(ws)) {
          t.talkDropped += tr.talk;
          t.otherDropped += tr.other;
          t.chunksDropped++;
        } else {
          t.songSent += tr.song;
        }
      }
    } else {
      // 逐窗：被判成音乐、而且前后一个窗口也是音乐的窗口才丢（说话边缘多留一点）。
      const music = yam.map(rule.isMusic);
      yam.forEach((w, i) => {
        if (w.t >= evalEnd) return;
        const a0 = w.t;
        const a1 = w.t + 0.975;
        const tr = truth(a0, a1, label);
        const drop = music[i] && (music[i - 1] ?? true) && (music[i + 1] ?? true);
        if (drop) {
          t.talkDropped += tr.talk;
          t.otherDropped += tr.other;
        } else {
          t.songSent += tr.song;
        }
      });
    }
  }
}

if (perClip.length === 0) {
  console.log("没有可用的标注。");
  process.exit(0);
}
console.log("片段：");
for (const c of perClip) console.log(`  ${c.clip}${c.done ? "" : "（没标完，只算到最后一个标注后 30 s）"}：评估 ${c.evalSec} s，歌 ${c.songs} 首 ${c.songSec} s，DJ 压着音乐说话 ${c.talkovers} 处 ${c.talkSec} s，切成 ${c.chunks} 段`);
const rows = rules.map((r) => {
  const t = totals.get(r.name);
  return {
    rule: r.name,
    talkDropped: +t.talkDropped.toFixed(1),
    talkTotal: +t.talkTotal.toFixed(1),
    otherDropped: +t.otherDropped.toFixed(1),
    songSent: +t.songSent.toFixed(1),
    songTotal: +t.songTotal.toFixed(1),
  };
});
console.log("\n规则 | DJ 压着音乐说话被丢（秒）| 其他说话被丢（秒，含没标的 jingle）| 歌被送去转写（秒）");
for (const r of rows) {
  console.log(`${r.rule.padEnd(36)} | ${String(r.talkDropped).padStart(6)} / ${r.talkTotal} | ${String(r.otherDropped).padStart(6)} | ${String(r.songSent).padStart(7)} / ${r.songTotal}`);
}
// 不自动推荐：「其他」一列里大半是没标的电台 jingle、节目片头（12-18 用 --detail --asr 转写核对过），直接按秒数比会选错。
// 12-18 的结论（3 段 × 30 分钟）：平均 0.1 / 0.5 + 两头剪 ≥5 窗 speech<0.05。送去转写的歌 180 s → 82 s，
// 多算的"丢失"转写出来是歌词和 jingle；App 里用的就是这个（webApp/src/subtitles/engine/yamnet.ts）。
console.log("\n「其他」里大半是没标的 jingle / 节目片头，别只看秒数：用 --detail τ,μ --asr 或 --trim-detail 5,0.05 --asr 转写核对。");
const best = rows.find((r) => r.rule.startsWith("平均 0.1/0.5 + 两头剪 ≥5 窗 speech<0.05"));
writeFileSync(join(RESULTS_DIR, "music", "tune.json"), JSON.stringify({ perClip, rows, best }, null, 2));
