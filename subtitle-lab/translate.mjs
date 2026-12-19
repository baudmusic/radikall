// 翻译：每个片段 × 每个 ASR 结果 × 每个翻译模型。
// 字幕按约 40 s 一批发一次请求（回放时提前转好，不用一句一请求）；每批带节目信息、术语表、前 6 句原文和本模型自己的译文。
// 流式输出，记录首字耗时和总耗时。
// 用法：node translate.mjs [--clips A-talk] [--asr groq-turbo] [--tr sf-deepseek,groq-qwen]
import { mkdirSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { CLIPS_DIR, LAB, loadKeys, readJson, RESULTS_DIR, timedFetch } from "./lib.mjs";
import { ASR, available, TRANSLATORS } from "./providers.mjs";

const argv = process.argv.slice(2);
const arg = (name) => (argv.includes(`--${name}`) ? argv[argv.indexOf(`--${name}`) + 1]?.split(",") : null);
const clips = readJson(join(LAB, "clips.json")).filter((c) => !arg("clips") || arg("clips").includes(c.name));
const asrIds = Object.keys(ASR).filter((id) => !arg("asr") || arg("asr").includes(id));
const trIds = Object.keys(TRANSLATORS).filter((id) => (!arg("tr") || arg("tr").includes(id)) && available(TRANSLATORS[id]));
const keys = loadKeys();
const BATCH_SEC = 40;
const CONTEXT_LINES = 6;

function batchesOf(cues) {
  const batches = [];
  for (const cue of cues.filter((c) => !c.flag)) {
    const last = batches.at(-1);
    if (!last || cue.start - last[0].start >= BATCH_SEC) batches.push([cue]);
    else last.push(cue);
  }
  return batches;
}

function buildPrompt(meta, batch, context) {
  const glossary = meta.glossary.map((g) => `${g.ja} → ${g.zh}（${g.note}）`).join("\n");
  const ctx = context.length
    ? `前文（只供理解，不要翻译）：\n${context.map((c) => `日：${c.ja}\n中：${c.zh ?? "（缺）"}`).join("\n")}\n\n`
    : "";
  return (
    `你在给日本电台节目做中文字幕。节目：${meta.stationName}「${meta.title}」\n` +
    `术语表（人名、节目名照这个写，不要意译）：\n${glossary}\n\n` +
    ctx +
    `把下面每一行日语翻成自然、口语化的简体中文。听写可能有错字，结合上下文按最合理的意思翻，不要编造。` +
    `逐行对应，保留行首编号，只输出译文：\n` +
    batch.map((c, i) => `[${i + 1}] ${c.text}`).join("\n")
  );
}

function parseLines(text, n) {
  const map = {};
  for (const line of text.split(/\r?\n/)) {
    const m = line.match(/^\s*[[【(（]?(\d{1,3})[\]】)）.、:：]\s*(.+)$/);
    if (m && Number(m[1]) >= 1 && Number(m[1]) <= n && map[m[1]] == null) map[m[1]] = m[2].trim();
  }
  // 模型没带编号但行数对得上时按顺序对应。
  if (Object.keys(map).length === 0) {
    const plain = text.split(/\r?\n/).map((s) => s.trim()).filter(Boolean);
    if (plain.length === n) plain.forEach((s, i) => (map[i + 1] = s));
  }
  return map;
}

const noStreamUsage = new Set();
async function streamChat(t, prompt, sourceChars) {
  const payload = (withUsage) => JSON.stringify({
    model: t.model,
    messages: [{ role: "user", content: prompt }],
    temperature: 0.3,
    // Groq 免费档按声明的 max_tokens 预扣每分钟输出额度，设大了会被判"请求太大"，按原文长度给。
    max_tokens: Math.min(2000, 300 + 2 * sourceChars),
    stream: true,
    ...(withUsage ? { stream_options: { include_usage: true } } : {}),
    ...t.extra,
  });
  const go = (withUsage) => timedFetch(`${t.base}/chat/completions`, {
    method: "POST",
    headers: { Authorization: `Bearer ${keys[t.keyName]}`, "Content-Type": "application/json" },
    body: payload(withUsage),
  }, { label: t.model });

  let { res, t0 } = await go(!noStreamUsage.has(t.model));
  if (res.status === 400 && !noStreamUsage.has(t.model)) {
    noStreamUsage.add(t.model);
    ({ res, t0 } = await go(false));
  }
  if (!res.ok) throw new Error(`${t.model} HTTP ${res.status}: ${(await res.text()).slice(0, 300)}`);

  const decoder = new TextDecoder();
  let buffer = "";
  let content = "";
  let reasoning = "";
  let ttft = null;
  let usage = null;
  for await (const chunk of res.body) {
    buffer += decoder.decode(chunk, { stream: true });
    let nl;
    while ((nl = buffer.indexOf("\n")) >= 0) {
      const line = buffer.slice(0, nl).trim();
      buffer = buffer.slice(nl + 1);
      if (!line.startsWith("data:")) continue;
      const data = line.slice(5).trim();
      if (data === "[DONE]") continue;
      let j;
      try {
        j = JSON.parse(data);
      } catch {
        continue;
      }
      const delta = j.choices?.[0]?.delta ?? {};
      if (delta.reasoning_content || delta.reasoning) reasoning += delta.reasoning_content ?? delta.reasoning;
      if (delta.content) {
        if (ttft == null) ttft = performance.now() - t0;
        content += delta.content;
      }
      usage = j.usage ?? j.x_groq?.usage ?? usage;
    }
  }
  return { content, reasoning, ttftMs: Math.round(ttft ?? NaN), totalMs: Math.round(performance.now() - t0), usage };
}

async function runCombo(clip, meta, asrId, trId) {
  const t = TRANSLATORS[trId];
  const asr = readJson(join(RESULTS_DIR, clip.name, `asr-${asrId}.json`));
  if (!asr) return null;
  // --skip-done：已经全部成功的组合不再请求（省免费额度）。
  const done = readJson(join(RESULTS_DIR, clip.name, `tr-${asrId}--${trId}.json`));
  if (argv.includes("--skip-done") && done && done.summary.errors === 0 && done.summary.requests > 0) return null;
  const batches = batchesOf(asr.cues);
  const lines = {};
  const log = [];
  const history = [];
  // --retry-failed：上次成功的批次原样保留（也照常当后面的上下文），只重跑失败的批次。
  const prev = argv.includes("--retry-failed") ? done : null;
  for (const [bi, batch] of batches.entries()) {
    const old = prev?.batches[bi];
    if (old && !old.error && old.cueIds.join() === batch.map((c) => c.id).join()) {
      batch.forEach((cue) => {
        lines[cue.id] = prev.lines[cue.id] ?? null;
        history.push({ ja: cue.text, zh: prev.lines[cue.id] });
      });
      log.push(old);
      continue;
    }
    const prompt = buildPrompt(meta, batch, history.slice(-CONTEXT_LINES));
    try {
      const r = await streamChat(t, prompt, batch.reduce((n, c) => n + c.text.length, 0));
      const parsed = parseLines(r.content, batch.length);
      batch.forEach((cue, i) => {
        lines[cue.id] = parsed[i + 1] ?? null;
        history.push({ ja: cue.text, zh: parsed[i + 1] });
      });
      log.push({
        index: bi, start: batch[0].start, end: batch.at(-1).end, cueIds: batch.map((c) => c.id),
        ttftMs: r.ttftMs, totalMs: r.totalMs, usage: r.usage, missing: batch.length - Object.keys(parsed).length,
        reasoningChars: r.reasoning.length, raw: r.content,
      });
    } catch (e) {
      batch.forEach((cue) => history.push({ ja: cue.text, zh: null }));
      log.push({ index: bi, start: batch[0].start, end: batch.at(-1).end, cueIds: batch.map((c) => c.id), error: e.message });
    }
  }
  const ok = log.filter((b) => !b.error);
  const tokIn = ok.reduce((n, b) => n + (b.usage?.prompt_tokens ?? 0), 0);
  const tokOut = ok.reduce((n, b) => n + (b.usage?.completion_tokens ?? 0), 0);
  const result = {
    translator: trId, label: t.label, model: t.model, asr: asrId, batches: log, lines,
    summary: {
      requests: log.length,
      errors: log.length - ok.length,
      missingLines: ok.reduce((n, b) => n + b.missing, 0),
      meanTtftMs: Math.round(ok.reduce((n, b) => n + b.ttftMs, 0) / (ok.length || 1)),
      meanTotalMs: Math.round(ok.reduce((n, b) => n + b.totalMs, 0) / (ok.length || 1)),
      tokensIn: tokIn,
      tokensOut: tokOut,
      cny: t.price ? (tokIn * t.price.inCnyPerM + tokOut * t.price.outCnyPerM) / 1e6 : null,
    },
  };
  writeFileSync(join(RESULTS_DIR, clip.name, `tr-${asrId}--${trId}.json`), JSON.stringify(result, null, 2));
  return result;
}

async function pool(items, n, fn) {
  const queue = [...items];
  await Promise.all(Array.from({ length: n }, async () => {
    while (queue.length) await fn(queue.shift());
  }));
}

await Promise.all(
  trIds.map((trId) => {
    const combos = clips.flatMap((clip) => asrIds.map((asrId) => ({ clip, asrId })));
    return pool(combos, TRANSLATORS[trId].concurrency, async ({ clip, asrId }) => {
      const meta = readJson(join(CLIPS_DIR, `${clip.name}.meta.json`));
      mkdirSync(join(RESULTS_DIR, clip.name), { recursive: true });
      const r = await runCombo(clip, meta, asrId, trId);
      if (r) console.log(`✓ ${clip.name} ${asrId} → ${trId}: ${r.summary.requests} 批，首字均 ${r.summary.meanTtftMs} ms，总均 ${r.summary.meanTotalMs} ms，缺 ${r.summary.missingLines} 行，错 ${r.summary.errors}`);
    });
  }),
);
