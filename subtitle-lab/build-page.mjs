// 把转写和翻译结果拼成一个本地 HTML 对照页：out/report.html（音频引用 out/clips/ 里的 m4a）。
import { existsSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { CLIPS_DIR, LAB, OUT, readJson, RESULTS_DIR } from "./lib.mjs";
import { ASR, TRANSLATORS } from "./providers.mjs";

const clips = readJson(join(LAB, "clips.json"));
const probe = readJson(join(RESULTS_DIR, "probe.json"), null);
const musicEval = readJson(join(RESULTS_DIR, "music", "eval.json"), null);
const segEval = readJson(join(RESULTS_DIR, "seg-eval.json"), null);
const labelsTruth = readJson(join(LAB, "labels.json"), {});
const notesPath = join(LAB, "notes.html");

const data = {
  generatedAt: new Date().toISOString(),
  asr: Object.fromEntries(Object.entries(ASR).map(([id, p]) => [id, { label: p.label, short: p.short }])),
  tr: Object.fromEntries(Object.entries(TRANSLATORS).map(([id, t]) => [id, { label: t.label, short: t.short }])),
  probe: probe && {
    qwen3asr: { model: probe.qwen3asr?.model, skipped: probe.qwen3asr?.skipped, timestamps: probe.qwen3asr?.timestamps, srt: probe.qwen3asr?.srtLooksTimed, accepts: probe.qwen3asr?.accepts, verbose: probe.qwen3asr?.variants?.verbose?.body },
    sensevoice: { model: probe.sensevoice?.model, skipped: probe.sensevoice?.skipped, timestamps: probe.sensevoice?.timestamps, accepts: probe.sensevoice?.accepts },
    models: probe.models,
    sf: probe.sf,
    deepseek: probe.deepseek,
    unavailable: probe.unavailable,
  },
  notes: existsSync(notesPath) ? readFileSync(notesPath, "utf8") : "",
  musicTable: musicEval?.table ?? null,
  segEval,
  // 默认先收起第一轮的几个对照列，只留基线和第二轮的新方案（页面上可以再打开）
  defaultHidden: ["groq-turbo-np", "groq-v3", "groq-v3-np", "sf-sensevoice"],
  clips: clips.map((clip) => {
    const meta = readJson(join(CLIPS_DIR, `${clip.name}.meta.json`));
    const asr = {};
    for (const id of Object.keys(ASR)) {
      const r = readJson(join(RESULTS_DIR, clip.name, `asr-${id}.json`));
      if (!r) continue;
      asr[id] = {
        strategy: r.strategy, timestamps: r.timestamps, summary: r.summary, prompt: r.prompt ?? null,
        chunks: r.chunks.map(({ raw, ...c }) => c),
        cues: r.cues,
      };
    }
    const tr = {};
    for (const a of Object.keys(asr)) {
      for (const t of Object.keys(TRANSLATORS)) {
        const r = readJson(join(RESULTS_DIR, clip.name, `tr-${a}--${t}.json`));
        if (!r) continue;
        tr[`${a}--${t}`] = { summary: r.summary, lines: r.lines, batches: r.batches.map(({ raw, usage, ...b }) => b) };
      }
    }
    return {
      musicOnly: Boolean(clip.musicOnly),
      truth: labelsTruth[clip.name] ?? [],
      music: (musicEval?.rows ?? []).filter((r) => r.clip === clip.name),
      name: clip.name, label: clip.label, why: clip.why ?? "", stationName: meta.stationName, title: meta.title, pfm: meta.pfm,
      startDate: meta.startDate, duration: meta.duration, prompt: meta.prompt, audio: `clips/${clip.name}.m4a`, asr, tr,
    };
  }),
};

const json = JSON.stringify(data).replace(/</g, "\\u003c");

const html = `<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Radikall 字幕样张</title>
<style>
:root {
  --gofun: #fffffb; --sumi: #1c1c1c; --nibi: #656765; --ginnezumi: #91989f;
  --kurenai: #d0104c; --ruri: #005caf; --suou: #8e354a;
  --ink: var(--sumi); --ink-2: var(--nibi); --ink-3: var(--ginnezumi);
  --line: color-mix(in srgb, var(--sumi) 9%, transparent);
  --line-strong: color-mix(in srgb, var(--sumi) 16%, transparent);
  --ease: cubic-bezier(0.22, 1, 0.36, 1);
  --spring: linear(0, 0.0534, 0.1885, 0.3699, 0.5667, 0.755, 0.9178, 1.0454, 1.1344, 1.186, 1.2049, 1.198, 1.1728, 1.1369, 1.0966, 1.0573, 1.0227, 0.995, 0.9752, 0.9633, 0.9582, 0.9587, 0.9633, 0.9704, 0.9786, 0.9868, 0.9941, 1.0001, 1.0044, 1.0072, 1.0085, 1.0086, 1.0078, 1.0064, 1.0047, 1.003, 1.0015, 1.0002, 0.9992, 0.9986, 1);
  color-scheme: light;
}
* { box-sizing: border-box; }
[hidden] { display: none !important; }
html, body { margin: 0; height: 100%; }
body {
  background: var(--gofun); color: var(--ink);
  font: 14px/1.65 "PingFang SC", "Hiragino Sans", "Noto Sans JP", "Microsoft YaHei UI", sans-serif;
  display: flex; flex-direction: column; overflow: hidden;
  -webkit-font-smoothing: antialiased;
}
button { font: inherit; color: inherit; background: none; border: 0; padding: 0; cursor: pointer; }
.top { padding: 22px 32px 0; flex: none; }
.brand { display: flex; align-items: baseline; gap: 14px; }
.brand h1 { margin: 0; font-size: 17px; font-weight: 600; letter-spacing: .02em; }
.brand span { color: var(--ink-3); font-size: 12px; }
.tabs { display: flex; gap: 30px; margin-top: 14px; border-bottom: 1px solid var(--line); overflow-x: auto; scrollbar-width: none; }
.tab { position: relative; padding: 8px 0 12px; text-align: left; color: var(--ink-3); transition: color .35s var(--ease); white-space: nowrap; }
.tab b { display: block; font-size: 14.5px; font-weight: 600; }
.tab small { font-size: 11.5px; }
.tab:hover { color: var(--ink-2); }
.tab.on { color: var(--ink); }
.tab::after { content: ""; position: absolute; left: 0; right: 0; bottom: -1px; height: 2px; background: var(--kurenai); transform: scaleX(0); transform-origin: left; transition: transform .45s var(--ease); }
.tab.on::after { transform: scaleX(1); }
.tab:active { transform: scale(.97); transition: transform .12s; }

.bar { flex: none; display: flex; flex-wrap: wrap; align-items: center; gap: 12px 18px; padding: 14px 32px 12px; border-bottom: 1px solid var(--line); }
.bar .opts { flex-basis: 100%; gap: 14px 28px; }
.play { width: 38px; height: 38px; border-radius: 50%; border: 1.5px solid var(--ink); display: grid; place-items: center; flex: none; transition: transform .5s var(--spring), border-color .3s var(--ease); }
.play:hover { border-color: var(--kurenai); }
.play:active { transform: scale(.88); transition: transform .1s; }
.play svg { width: 14px; height: 14px; fill: var(--ink); }
.clock { font-variant-numeric: tabular-nums; font-size: 12.5px; color: var(--ink-2); min-width: 92px; }
.track { position: relative; flex: 1; height: 22px; cursor: pointer; min-width: 120px; }
.track i { position: absolute; left: 0; right: 0; top: 10px; height: 2px; background: var(--line-strong); border-radius: 1px; }
.track em { position: absolute; left: 0; top: 10px; height: 2px; background: var(--ruri); border-radius: 1px; width: 0; }
.track u { position: absolute; top: 6px; width: 10px; height: 10px; margin-left: -5px; border-radius: 50%; background: var(--ruri); transform: scale(0); transition: transform .3s var(--ease); }
.track:hover u, .track.drag u { transform: scale(1); }
.track .chunk-tick { position: absolute; top: 4px; width: 1px; height: 14px; background: var(--line-strong); }
.opts { display: flex; align-items: center; gap: 20px; flex-wrap: wrap; }
.seg { display: flex; gap: 14px; font-size: 12.5px; }
.seg button { position: relative; color: var(--ink-3); padding: 2px 0; transition: color .3s var(--ease); }
.seg button:hover { color: var(--ink-2); }
.seg button.on { color: var(--ink); }
.seg button::after { content: ""; position: absolute; left: 0; right: 0; bottom: -2px; height: 1.5px; background: var(--kurenai); transform: scaleX(0); transition: transform .4s var(--ease); }
.seg button.on::after { transform: scaleX(1); }
.seg .cap { color: var(--ink-3); font-size: 12px; cursor: default; }
.toggle { font-size: 12.5px; color: var(--ink-3); display: flex; gap: 6px; align-items: center; transition: color .3s var(--ease); }
.toggle .dot { width: 26px; height: 15px; border-radius: 8px; border: 1.2px solid var(--line-strong); position: relative; transition: border-color .3s var(--ease); }
.toggle .dot::after { content: ""; position: absolute; top: 2px; left: 2px; width: 9px; height: 9px; border-radius: 50%; background: var(--ink-3); transition: transform .45s var(--spring), background .3s var(--ease); }
.toggle.on { color: var(--ink); }
.toggle.on .dot { border-color: var(--ruri); }
.toggle.on .dot::after { transform: translateX(11px); background: var(--ruri); }

.meta { flex: none; padding: 10px 32px; font-size: 12px; color: var(--ink-3); display: flex; gap: 16px; flex-wrap: wrap; border-bottom: 1px solid var(--line); }
.meta b { color: var(--ink-2); font-weight: 500; }

.cols { flex: 1; min-height: 0; display: grid; grid-template-columns: repeat(var(--n, 4), minmax(0, 1fr)); }
.col { display: flex; flex-direction: column; min-height: 0; border-right: 1px solid var(--line); }
.col:last-child { border-right: 0; }
.colhead { flex: none; padding: 14px 18px 12px; border-bottom: 1px solid var(--line); }
.colhead h2 { margin: 0 0 4px; font-size: 13.5px; font-weight: 600; }
.colhead p { margin: 0; font-size: 11.5px; color: var(--ink-3); line-height: 1.55; }
.colhead p .k { color: var(--ink-2); }
.colhead .ts-real { color: var(--ruri); }
.colhead .ts-est { color: var(--suou); }
.list { flex: 1; min-height: 0; overflow-y: auto; padding: 6px 0 40vh; scrollbar-width: thin; scrollbar-color: var(--line-strong) transparent; }

.cue { position: relative; padding: 7px 18px 8px 20px; cursor: pointer; transition: opacity .35s var(--ease); }
.cue::before { content: ""; position: absolute; left: 0; top: 8px; bottom: 8px; width: 2.5px; border-radius: 2px; background: var(--kurenai); transform: scaleY(0); transition: transform .4s var(--ease); }
.cue:hover::before { transform: scaleY(.35); }
.cue.on::before { transform: scaleY(1); }
.cue:active { transform: scale(.985); transition: transform .1s; }
.cue .t { font-size: 10.5px; color: var(--ink-3); font-variant-numeric: tabular-nums; transition: color .3s var(--ease); }
.cue.on .t { color: var(--kurenai); }
.cue .ja { font-size: 14.5px; color: color-mix(in srgb, var(--ink) 84%, transparent); transition: color .3s var(--ease); }
.cue .zh { font-size: 14px; color: var(--ink-2); margin-top: 1px; transition: color .3s var(--ease); }
.cue .zh .who { font-size: 10px; color: var(--ink-3); margin-right: 6px; letter-spacing: .04em; }
.cue .zh.missing { color: var(--ink-3); font-style: italic; }
.cue:hover .ja, .cue.on .ja { color: var(--ink); }
.cue.on .zh { color: var(--ink); }
.cue.flagged .ja { text-decoration: line-through; text-decoration-color: color-mix(in srgb, var(--kurenai) 60%, transparent); color: var(--ink-3); }
.flag { display: inline-block; font-size: 10px; line-height: 15px; padding: 0 5px; margin-left: 6px; border: 1px solid color-mix(in srgb, var(--kurenai) 55%, transparent); color: var(--kurenai); border-radius: 3px; vertical-align: 1px; }
.hide-filtered .cue.flagged { display: none; }
.cue .marks { margin-left: 6px; font-size: 11px; opacity: .75; }
.cue .ja s.dup { color: var(--ink-3); text-decoration-color: color-mix(in srgb, var(--kurenai) 60%, transparent); }
.hide-filtered .cue .ja s.dup, .hide-filtered .cue .ja s.dup + .flag { display: none; }
.warn { display: inline-block; font-size: 10px; line-height: 15px; padding: 0 5px; margin-left: 6px; border: 1px solid color-mix(in srgb, var(--ruri) 45%, transparent); color: var(--ruri); border-radius: 3px; vertical-align: 1px; }
.meta .why { flex-basis: 100%; color: var(--ink-2); }
.lanes { flex: none; display: grid; grid-template-columns: 150px 1fr; gap: 4px 14px; align-items: center; padding: 10px 32px 12px; border-bottom: 1px solid var(--line); font-size: 11px; color: var(--ink-3); }
.lanes .legend { grid-column: 2; display: flex; gap: 16px; flex-wrap: wrap; }
.lanes .sw { display: inline-block; width: 14px; height: 7px; border-radius: 2px; vertical-align: 0; margin-right: 5px; }
.lane { position: relative; height: 12px; cursor: pointer; }
.lane::before { content: ""; position: absolute; left: 0; right: 0; top: 5.5px; height: 1px; background: var(--line-strong); }
.lane i { position: absolute; top: 2px; height: 8px; border-radius: 2px; transition: opacity .3s var(--ease); }
.lane i.drop { background: color-mix(in srgb, var(--kurenai) 82%, transparent); }
.lane i.bgm { background: color-mix(in srgb, var(--ruri) 28%, transparent); }
.lane i.kill { border: 1.5px solid var(--kurenai); background: transparent; }
.lane i.miss { border: 1.5px dashed var(--ruri); background: transparent; }
.lane .head { position: absolute; top: -3px; bottom: -3px; width: 1.5px; background: var(--ink); border-radius: 1px; pointer-events: none; }

.mk { display: flex; align-items: center; gap: 8px; padding: 10px 18px 4px 20px; font-size: 10.5px; font-variant-numeric: tabular-nums; white-space: nowrap; overflow: hidden; }
.mk::after { content: ""; flex: 1; height: 1px; background: currentColor; opacity: .22; }
.mk.asr { color: var(--ruri); }
.mk.trb { color: var(--suou); padding-top: 4px; }
.mk.forced { color: var(--suou); }
.hide-timing .mk { display: none; }
.fade { animation: fade .5s var(--ease) both; }
@keyframes fade { from { opacity: 0; transform: translateY(4px); } to { opacity: 1; transform: none; } }

.summary { flex: 1; min-height: 0; overflow-y: auto; padding: 8px 32px 80px; }
.summary h2 { font-size: 15px; font-weight: 600; margin: 26px 0 10px; }
.summary h3 { font-size: 13.5px; font-weight: 600; margin: 18px 0 8px; color: var(--ink-2); }
.summary table { border-collapse: collapse; font-size: 12.5px; font-variant-numeric: tabular-nums; margin-bottom: 8px; }
.summary th, .summary td { text-align: left; padding: 6px 18px 6px 0; border-bottom: 1px solid var(--line); vertical-align: top; }
.summary th { color: var(--ink-3); font-weight: 500; }
.summary td.n { text-align: right; padding-right: 22px; }
.summary .notes { max-width: 860px; font-size: 13.5px; }
.summary .notes li { margin: 4px 0; }
.summary code { font-size: 12px; color: var(--ruri); }
.summary pre { font-size: 11.5px; color: var(--ink-2); white-space: pre-wrap; border-left: 2px solid var(--line-strong); padding-left: 12px; max-width: 860px; }
.empty { padding: 30px 20px; color: var(--ink-3); font-size: 13px; }
</style>
</head>
<body>
<div class="top">
  <div class="brand"><h1>Radikall 字幕样张</h1><span id="gen"></span></div>
  <div class="tabs" id="tabs"></div>
</div>
<div class="bar" id="bar">
  <button class="play" id="play" aria-label="播放"><svg viewBox="0 0 16 16" id="playIcon"><path d="M4 2.5v11l9.5-5.5z"/></svg></button>
  <div class="clock" id="clock">0:00 / 0:00</div>
  <div class="track" id="track"><i></i><em id="prog"></em><u id="knob"></u></div>
  <div class="opts">
    <div class="seg" id="asrSeg"></div>
    <div class="seg" id="trSeg"></div>
    <button class="toggle on" id="tgFiltered"><span class="dot"></span>被过滤的句子</button>
    <button class="toggle on" id="tgTiming"><span class="dot"></span>请求耗时</button>
  </div>
</div>
<div class="meta" id="meta"></div>
<div class="lanes" id="lanes"></div>
<div class="cols" id="cols"></div>
<div class="summary" id="summary" hidden></div>
<audio id="audio" preload="auto"></audio>
<script type="application/json" id="data">${json}</script>
<script>
const D = JSON.parse(document.getElementById("data").textContent);
const $ = (id) => document.getElementById(id);
const audio = $("audio");
const ASR_IDS = Object.keys(D.asr);
// 只列出真正跑出结果的翻译模型（没 key、没余额的不显示，原因写在「汇总与发现」里）。
const TR_IDS = Object.keys(D.tr).filter((t) => D.clips.some((c) => Object.entries(c.tr).some(([k, r]) => k.endsWith("--" + t) && r.summary.errors < r.summary.requests)));
const state = { clip: 0, tr: TR_IDS[0], filtered: true, timing: true, summary: false, hiddenAsr: new Set(D.defaultHidden ?? []) };

// 转写列的开关（6 列在笔记本上偏挤，可以关掉几列）。
function renderAsrSeg() {
  const ids = ASR_IDS.filter((id) => D.clips.some((c) => c.asr[id]));
  $("asrSeg").innerHTML = '<span class="cap">转写</span>' + ids.map((id) => '<button data-id="' + id + '" class="' + (state.hiddenAsr.has(id) ? "" : "on") + '">' + esc(D.asr[id].short) + "</button>").join("");
  $("asrSeg").querySelectorAll("button").forEach((b) => b.onclick = () => {
    const id = b.dataset.id;
    if (state.hiddenAsr.has(id)) state.hiddenAsr.delete(id);
    else if (ids.length - state.hiddenAsr.size > 1) state.hiddenAsr.add(id);
    renderAsrSeg(); renderCols();
  });
}
const fmt = (s) => { s = Math.max(0, s); return Math.floor(s / 60) + ":" + (s % 60).toFixed(1).padStart(4, "0"); };
const fmt0 = (s) => Math.floor(s / 60) + ":" + String(Math.floor(s % 60)).padStart(2, "0");
const sec = (ms) => (ms / 1000).toFixed(2) + " s";
const esc = (s) => String(s ?? "").replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]));
const tokyo = (iso, plus = 0) => new Date(Date.parse(iso) + plus * 1000).toLocaleString("ja-JP", { timeZone: "Asia/Tokyo", month: "numeric", day: "numeric", hour: "2-digit", minute: "2-digit", second: "2-digit" });

$("gen").textContent = "生成于 " + new Date(D.generatedAt).toLocaleString("zh-CN");

function renderTabs() {
  const tabs = D.clips.map((c, i) => '<button class="tab' + (!state.summary && i === state.clip ? " on" : "") + '" data-i="' + i + '"><b>' + esc(c.label) + "</b><small>" + esc(c.stationName + " · " + c.title) + "</small></button>");
  tabs.push('<button class="tab' + (state.summary ? " on" : "") + '" data-i="sum"><b>汇总与发现</b><small>耗时 · 费用 · 结论</small></button>');
  $("tabs").innerHTML = tabs.join("");
  $("tabs").querySelectorAll(".tab").forEach((b) => b.onclick = () => {
    if (b.dataset.i === "sum") { state.summary = true; audio.pause(); }
    else { state.summary = false; if (state.clip !== +b.dataset.i) { state.clip = +b.dataset.i; loadClip(); } }
    renderTabs(); renderView();
  });
}

function renderSeg() {
  const opts = TR_IDS.map((id) => [id, D.tr[id].short]).concat([["all", "全部"]]);
  $("trSeg").innerHTML = '<span class="cap">翻译</span>' + opts.map(([id, l]) => '<button data-id="' + id + '" class="' + (state.tr === id ? "on" : "") + '">' + esc(l) + "</button>").join("");
  $("trSeg").querySelectorAll("button").forEach((b) => b.onclick = () => { state.tr = b.dataset.id; renderSeg(); renderCols(); });
}

$("tgFiltered").onclick = () => { state.filtered = !state.filtered; $("tgFiltered").classList.toggle("on", state.filtered); $("cols").classList.toggle("hide-filtered", !state.filtered); };
$("tgTiming").onclick = () => { state.timing = !state.timing; $("tgTiming").classList.toggle("on", state.timing); $("cols").classList.toggle("hide-timing", !state.timing); };

const clip = () => D.clips[state.clip];

function loadClip() {
  audio.src = clip().audio;
  audio.load();
  activeIds = {};
}

function renderView() {
  const s = state.summary;
  $("bar").hidden = s; $("meta").hidden = s; $("cols").hidden = s; $("summary").hidden = !s; $("lanes").hidden = s;
  if (s) renderSummary(); else { renderMeta(); renderLanes(); renderCols(); }
}

/** 音乐检测时间轴：人工标注 + 三层判断（按段），点一下跳到那里。 */
function renderLanes() {
  const c = clip();
  if (!c.music?.length) { $("lanes").hidden = true; return; }
  $("lanes").hidden = false;
  const d = c.duration;
  const pos = (a, b) => 'style="left:' + (a / d) * 100 + "%;width:" + ((b - a) / d) * 100 + '%"';
  const truthBlocks = c.truth.filter(([, , k]) => k !== "speech").map(([a, b, k]) => '<i class="' + (k === "speech+music" ? "bgm" : "drop") + '" ' + pos(a, b) + ' title="' + k + '"></i>').join("");
  const lane = (name, pick) => {
    const blocks = c.music.map((r) => {
      const v = pick(r);
      if (v == null) return "";
      const drop = r.truth === "丢";
      const cls = v && drop ? "drop" : v && !drop ? "kill" : !v && drop ? "miss" : "";
      return cls ? '<i class="' + cls + '" ' + pos(r.a, r.b) + ' title="' + Math.round(r.a) + "–" + Math.round(r.b) + " s · 人工：" + r.truth + " · " + (v ? "判为音乐" : "判为说话") + (r.onAir ? " · ON AIR：" + esc(r.onAir) : "") + " · YAMNet speech " + r.yamSpeech + " / music " + r.yamMusic + '"></i>' : "";
    }).join("");
    return "<span>" + name + '</span><div class="lane">' + blocks + '<span class="head"></span></div>';
  };
  const hasWhisper = c.music.some((r) => r.whisperEmpty != null);
  $("lanes").innerHTML =
    '<span>人工标注</span><div class="lane">' + truthBlocks + '<span class="head"></span></div>' +
    lane("a · Qwen3 非日语", (r) => r.qwenNonJa) +
    (hasWhisper ? lane("a · Whisper 过滤后无字", (r) => r.whisperEmpty) : "") +
    lane("b · ON AIR 曲窗口", (r) => Boolean(r.onAir)) +
    lane("c · YAMNet", (r) => r.yamDrop) +
    '<span></span><div class="legend"><span><i class="sw" style="background:color-mix(in srgb,var(--kurenai) 82%,transparent)"></i>音乐 / 唱歌（判对）</span><span><i class="sw" style="background:color-mix(in srgb,var(--ruri) 28%,transparent)"></i>说话垫音乐</span><span><i class="sw" style="border:1.5px solid var(--kurenai)"></i>误杀（把说话判成音乐）</span><span><i class="sw" style="border:1.5px dashed var(--ruri)"></i>漏检（音乐没判出来）</span></div>';
  $("lanes").querySelectorAll(".lane").forEach((el) => el.onclick = (e) => { const r = el.getBoundingClientRect(); seekAndPlay(((e.clientX - r.left) / r.width) * c.duration); });
}

function renderMeta() {
  const c = clip();
  $("meta").innerHTML = "<span><b>" + esc(c.stationName) + "</b> " + esc(c.title) + "</span><span>" + esc(c.pfm) + "</span><span>放送时间 " + tokyo(c.startDate) + " – " + tokyo(c.startDate, c.duration).split(" ").pop() + "（东京）</span><span>prompt：" + esc(c.prompt) + "</span>" + (c.why ? '<span class="why">' + esc(c.why) + "</span>" : "");
}

function trLines(c, asrId) {
  const ids = state.tr === "all" ? TR_IDS : [state.tr];
  return ids.map((id) => [id, c.tr[asrId + "--" + id]]).filter(([, r]) => r);
}

function renderCols() {
  const c = clip();
  const ids = ASR_IDS.filter((id) => c.asr[id] && !state.hiddenAsr.has(id));
  $("cols").style.setProperty("--n", Math.max(1, ids.length));
  if (!ids.length) { $("cols").innerHTML = '<div class="empty">这一段还没有转写结果。</div>'; return; }
  $("cols").innerHTML = ids.map((id) => {
    const a = c.asr[id];
    const s = a.summary;
    const cost = s.cost.usd != null ? "$" + s.cost.usd.toFixed(4) : (s.cost.cny ? "¥" + s.cost.cny.toFixed(3) : "免费");
    const trs = trLines(c, id).map(([tid, r]) => '<p><span class="k">' + esc(D.tr[tid].short) + "</span> " + r.summary.requests + " 批 · 首字均 " + sec(r.summary.meanTtftMs) + " · 完成均 " + sec(r.summary.meanTotalMs) + (r.summary.missingLines ? " · 缺 " + r.summary.missingLines + " 行" : "") + (r.summary.errors ? " · 失败 " + r.summary.errors + " 批" : "") + "</p>").join("");
    return '<section class="col" data-asr="' + id + '"><div class="colhead"><h2>' + esc(D.asr[id].label) + "</h2>" +
      "<p>" + esc(a.strategy) + " · " + (a.prompt ? "带 prompt" : "不带 prompt") + "</p>" +
      '<p><span class="' + (a.timestamps ? "ts-real" : "ts-est") + '">' + (a.timestamps ? "真实时间戳" : "时间按字数估算") + "</span> · " + s.requests + " 次请求 · 均 " + sec(s.meanMs) + " · 最长 " + sec(s.maxMs) + (s.forcedCuts ? " · 硬切 " + s.forcedCuts + " 处" : "") + " · 过滤 " + s.filtered + " 句 · " + cost + "</p>" + trs +
      '</div><div class="list">' + renderCues(c, id) + "</div></section>";
  }).join("");
  $("cols").classList.toggle("hide-filtered", !state.filtered);
  $("cols").classList.toggle("hide-timing", !state.timing);
  $("cols").querySelectorAll(".cue").forEach((el) => el.onclick = () => seekAndPlay(+el.dataset.s + 0.01));
  $("cols").querySelectorAll(".list").forEach((el) => {
    const mark = () => (el._userAt = performance.now());
    el.addEventListener("wheel", mark, { passive: true });
    el.addEventListener("touchmove", mark, { passive: true });
  });
  activeIds = {};
  tick(true);
}

function renderCues(c, asrId) {
  const a = c.asr[asrId];
  const trs = trLines(c, asrId);
  const batchStart = {};
  for (const [tid, r] of trs) for (const b of r.batches) (batchStart[b.cueIds[0]] ??= []).push([tid, b]);
  let lastChunk = -1;
  const out = [];
  for (const cue of a.cues) {
    if (cue.chunk !== lastChunk) {
      const ch = a.chunks[cue.chunk];
      lastChunk = cue.chunk;
      out.push('<div class="mk asr' + (ch.forced ? " forced" : "") + '">转写 #' + (ch.index + 1) + " · " + fmt0(ch.start) + "–" + fmt0(ch.end) + " · " + sec(ch.ms) + " · " + Math.round(ch.bytes / 1024) + " KB" + (ch.forced ? " · 无停顿硬切" : "") + "</div>");
    }
    for (const [tid, b] of batchStart[cue.id] ?? []) {
      out.push('<div class="mk trb">' + esc(D.tr[tid].short) + " 批 #" + (b.index + 1) + (b.error ? " · 失败" : " · 首字 " + sec(b.ttftMs) + " · 完成 " + sec(b.totalMs)) + "</div>");
    }
    const tip = cue.stats ? "no_speech_prob " + cue.stats.nsp?.toFixed(2) + " · avg_logprob " + cue.stats.lp?.toFixed(2) + " · compression_ratio " + cue.stats.cr?.toFixed(2) : (cue.marks?.length ? "标记：" + cue.marks.join(" ") : "");
    const zh = trs.map(([tid, r]) => {
      const line = r.lines[cue.id];
      const who = state.tr === "all" ? '<span class="who">' + esc(D.tr[tid].short) + "</span>" : "";
      if (cue.flag) return "";
      return '<div class="zh' + (line ? "" : " missing") + '">' + who + esc(line ?? "（没有译文）") + "</div>";
    }).join("");
    out.push('<div class="cue' + (cue.flag ? " flagged" : "") + '" data-id="' + esc(cue.id) + '" data-s="' + cue.start + '" data-e="' + cue.end + '" title="' + esc(tip) + '">' +
      '<div class="t">' + (cue.est ? "≈" : "") + fmt(cue.start) + "</div>" +
      '<div class="ja">' + (cue.dupText ? '<s class="dup" title="和上一段重叠的部分，已删掉，不翻译">' + esc(cue.dupText) + "</s>" : "") + (cue.labels?.length ? '<span class="warn" title="去掉了说话人前缀：' + esc(cue.labels.join(" ")) + '">去前缀</span> ' : "") + (cue.dupPrefix && !cue.flag ? '<s class="dup" title="和上一段结尾重复，原型里应在翻译前去掉">' + esc(cue.text.slice(0, cue.dupPrefix)) + "</s>" + esc(cue.text.slice(cue.dupPrefix)) + '<span class="flag">接缝重复</span>' : esc(cue.text)) + (cue.flag ? '<span class="flag">' + esc(cue.flag) + "</span>" : "") + (cue.warn ? '<span class="warn">' + esc(cue.warn) + "</span>" : "") + (cue.marks?.length && !cue.flag ? '<span class="marks" title="SenseVoice 的事件 / 情绪标记：🎼 背景音乐，😊😡😮 情绪">' + esc([...new Set(cue.marks)].join("")) + "</span>" : "") + "</div>" + zh + "</div>");
  }
  return out.join("");
}

let activeIds = {};
function tick(force) {
  const t = audio.currentTime || 0;
  const d = audio.duration || clip().duration || 1;
  $("clock").textContent = fmt0(t) + " / " + fmt0(d);
  $("prog").style.width = (t / d) * 100 + "%";
  $("knob").style.left = (t / d) * 100 + "%";
  document.querySelectorAll(".lane .head").forEach((h) => (h.style.left = (t / d) * 100 + "%"));
  $("cols").querySelectorAll(".col").forEach((col) => {
    const id = col.dataset.asr;
    const cues = [...col.querySelectorAll(".cue")].filter((el) => state.filtered || !el.classList.contains("flagged"));
    let cur = null;
    for (const el of cues) { if (+el.dataset.s <= t + 0.05) cur = el; else break; }
    if (cur && t > +cur.dataset.e + 1.5) cur = null;
    const curId = cur?.dataset.id ?? null;
    if (!force && activeIds[id] === curId) return;
    activeIds[id] = curId;
    col.querySelectorAll(".cue.on").forEach((el) => el.classList.remove("on"));
    if (!cur) return;
    cur.classList.add("on");
    const list = col.querySelector(".list");
    // 用户手动滚过这一列的 4 秒内不抢滚动（没滚过就不限制）。
    if (!force && list._userAt != null && performance.now() - list._userAt < 4000) return;
    const top = cur.offsetTop - list.offsetTop - list.clientHeight * 0.32;
    list.scrollTo({ top, behavior: force ? "auto" : "smooth" });
  });
}

/** 刚切换片段时元数据还没到，设 currentTime 不会立刻生效：等元数据到了再跳。 */
function seekAndPlay(t) {
  const go = () => { audio.currentTime = t; audio.play(); tick(true); };
  if (audio.readyState >= 1) go();
  else audio.addEventListener("loadedmetadata", go, { once: true });
}

let raf = 0;
const loop = () => { tick(false); raf = requestAnimationFrame(loop); };
audio.addEventListener("play", () => { $("playIcon").innerHTML = '<path d="M4 2.5h3v11H4zM9 2.5h3v11H9z"/>'; cancelAnimationFrame(raf); loop(); });
audio.addEventListener("pause", () => { $("playIcon").innerHTML = '<path d="M4 2.5v11l9.5-5.5z"/>'; cancelAnimationFrame(raf); tick(false); });
audio.addEventListener("seeked", () => tick(true));
audio.addEventListener("loadedmetadata", () => tick(true));
$("play").onclick = () => (audio.paused ? audio.play() : audio.pause());

const track = $("track");
const seekTo = (e) => { const r = track.getBoundingClientRect(); const d = audio.duration || clip().duration; audio.currentTime = Math.min(1, Math.max(0, (e.clientX - r.left) / r.width)) * d; tick(true); };
track.addEventListener("pointerdown", (e) => { track.setPointerCapture(e.pointerId); track.classList.add("drag"); seekTo(e); });
track.addEventListener("pointermove", (e) => { if (track.classList.contains("drag")) seekTo(e); });
track.addEventListener("pointerup", () => track.classList.remove("drag"));
document.addEventListener("keydown", (e) => {
  if (state.summary || e.target.closest("input,textarea")) return;
  if (e.code === "Space") { e.preventDefault(); audio.paused ? audio.play() : audio.pause(); }
  if (e.code === "ArrowLeft") audio.currentTime = Math.max(0, audio.currentTime - 5);
  if (e.code === "ArrowRight") audio.currentTime += 5;
});

function renderSummary() {
  const rows = [];
  rows.push('<div class="notes fade">' + (D.notes || "<p>（还没写结论）</p>") + "</div>");
  if (D.musicTable) {
    rows.push("<h2>第二轮 · 音乐检测（按停顿短段逐段算）</h2><table><tr><th>层</th><th class=n>该丢的段抓到</th><th class=n>漏检</th><th class=n>误杀</th><th>漏检 / 误杀在哪</th></tr>" +
      D.musicTable.map((t) => "<tr><td>" + esc(t.name) + "</td><td class=n>" + t.caught + "</td><td class=n>" + t.missed + "</td><td class=n>" + t.killed + " / " + t.keep + "</td><td>" + esc([...t.misses.map((m) => "漏：" + m), ...t.kills.map((k) => "误杀：" + k)].slice(0, 4).join("；") + (t.misses.length + t.kills.length > 4 ? "……" : "")) + "</td></tr>").join("") + "</table>");
  }
  if (D.segEval) {
    const LBL = { "A-talk": "纯聊天", "B-bgm": "说话垫 BGM", "C-song": "歌曲前后衔接", "D-multi": "多人抢话" };
    const names = [...new Set(D.segEval.cer.map((x) => x.name))];
    rows.push("<h2>第二轮 · 分段对比：近似字错率</h2><p class=notes>没有人工逐字稿。R1 = v3 不带 prompt 的长段，R2 = Qwen3 3–12 s；统一去标点、片假名转平假名后逐字比。只能比相对高低；跨模型时会被口头语等写法差异放大（Qwen3 保留「あの」「えっと」，v3 会删）。歌曲段里字少反而可能是好事（没转歌词）。</p>" +
      "<table><tr><th>方案</th>" + Object.values(LBL).map((l) => "<th class=n>" + l + "（R1 / R2）</th>").join("") + "</tr>" +
      names.map((n) => "<tr><td>" + esc(n) + "</td>" + Object.keys(LBL).map((c) => { const x = D.segEval.cer.find((y) => y.clip === c && y.name === n); return "<td class=n>" + (x ? (x.cerR1 ?? "—") + " / " + (x.cerR2 ?? "—") : "") + "</td>"; }).join("") + "</tr>").join("") + "</table>");
    rows.push("<h2>第二轮 · 接缝</h2><table><tr><th>方案</th><th class=n>接缝（硬切）</th><th class=n>发现并去掉的重复</th><th class=n>去重后残留</th><th class=n>残留的「名字：」前缀</th></tr>" +
      names.map((n) => { const xs = D.segEval.seams.filter((x) => x.name === n); const s = (f) => xs.reduce((a, x) => a + x[f], 0); return "<tr><td>" + esc(n) + "</td><td class=n>" + s("boundaries") + "（" + s("forced") + "）</td><td class=n>" + s("detected") + "</td><td class=n>" + s("residual") + "</td><td class=n>" + s("speakerLabelsLeft") + "</td></tr>"; }).join("") + "</table>");
  }
  rows.push("<h2>转写：每段请求往返</h2><table><tr><th>片段</th><th>模型</th><th>策略</th><th class=n>请求</th><th class=n>音频秒数</th><th class=n>平均</th><th class=n>最长</th><th class=n>硬切</th><th class=n>句数</th><th class=n>过滤</th><th class=n>费用</th></tr>" +
    D.clips.flatMap((c) => ASR_IDS.filter((id) => c.asr[id]).map((id) => {
      const s = c.asr[id].summary;
      const cost = s.cost.usd != null ? "$" + s.cost.usd.toFixed(4) : (s.cost.cny ? "¥" + s.cost.cny.toFixed(3) : "免费");
      return "<tr><td>" + esc(c.label) + "</td><td>" + esc(D.asr[id].short) + "</td><td>" + (c.asr[id].timestamps ? "长段" : "短段") + "</td><td class=n>" + s.requests + "</td><td class=n>" + s.audioSec.toFixed(0) + "</td><td class=n>" + sec(s.meanMs) + "</td><td class=n>" + sec(s.maxMs) + "</td><td class=n>" + s.forcedCuts + "</td><td class=n>" + c.asr[id].cues.length + "</td><td class=n>" + s.filtered + "</td><td class=n>" + cost + "</td></tr>";
    })).join("") + "</table>");
  rows.push("<h2>翻译：每批（约 40 s 字幕）</h2><table><tr><th>片段</th><th>转写</th><th>翻译</th><th class=n>批</th><th class=n>首字均</th><th class=n>完成均</th><th class=n>缺行</th><th class=n>失败</th><th class=n>tokens 入/出</th><th class=n>费用</th></tr>" +
    D.clips.flatMap((c) => ASR_IDS.flatMap((a) => TR_IDS.map((t) => [a, t, c.tr[a + "--" + t]]).filter(([, , r]) => r).map(([a, t, r]) => {
      const s = r.summary;
      return "<tr><td>" + esc(c.label) + "</td><td>" + esc(D.asr[a].short) + "</td><td>" + esc(D.tr[t].short) + "</td><td class=n>" + s.requests + "</td><td class=n>" + sec(s.meanTtftMs) + "</td><td class=n>" + sec(s.meanTotalMs) + "</td><td class=n>" + s.missingLines + "</td><td class=n>" + s.errors + "</td><td class=n>" + s.tokensIn + " / " + s.tokensOut + "</td><td class=n>" + (s.cny == null ? "—" : s.cny ? "¥" + s.cny.toFixed(4) : "免费") + "</td></tr>";
    }))).join("") + "</table>");
  if (D.probe) {
    const q = D.probe.qwen3asr;
    const sv = D.probe.sensevoice;
    rows.push("<h2>接口实测</h2><table><tr><th>项目</th><th>结果</th></tr>" +
      "<tr><td>硅基流动的 key</td><td>国内站：" + esc(D.probe.sf?.cn ? "有" : "没有") + "；国际站：" + esc(D.probe.sf?.com ? "有" : "没有") + "</td></tr>" +
      "<tr><td>Qwen3-ASR 时间戳</td><td>" + (q.skipped ? "没测（" + esc(q.skipped) + "）" : (q.timestamps ? "有（verbose_json 带 segments）" : "没有") + (q.srt ? "；srt 带时间" : "")) + "</td></tr>" +
      (q.skipped ? "" : "<tr><td>Qwen3-ASR 认 language / prompt</td><td>" + (q.accepts?.language ? "认" : "报错") + " / " + (q.accepts?.prompt ? "认" : "报错") + "</td></tr>") +
      "<tr><td>SenseVoice 时间戳</td><td>" + (sv.skipped ? "没测（" + esc(sv.skipped) + "）" : sv.timestamps ? "有" : "没有") + "</td></tr>" +
      "<tr><td>DeepSeek</td><td>" + esc(D.probe.deepseek ? D.probe.deepseek.model + " @ " + D.probe.deepseek.base : "无") + "（国际站账户余额不足时返回 402）</td></tr>" +
      "<tr><td>Groq 翻译模型</td><td>" + esc(D.probe.models?.groqChat) + "、openai/gpt-oss-120b</td></tr>" +
      "<tr><td>不可用</td><td>" + esc((D.probe.unavailable ?? []).join("、") || "无") + "</td></tr></table>" +
      (q.skipped ? "" : "<h3>Qwen3-ASR 请求 verbose_json 时的原始返回（截断）</h3><pre>" + esc(q.verbose) + "</pre>"));
  }
  $("summary").innerHTML = rows.join("");
}

renderTabs(); renderAsrSeg(); renderSeg(); loadClip(); renderView();
</script>
</body>
</html>
`;

writeFileSync(join(OUT, "report.html"), html);
console.log(`写好了：${join(OUT, "report.html")}`);
