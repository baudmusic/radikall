// 转写：每个片段 × 每个 ASR provider。
// 有时间戳的用长段（约 60 s，边界吸附到停顿，前后重叠 2 s，按时间戳去重）；
// 没时间戳的在停顿处切成 3–12 s 的短段，段内按字数比例估每句的时间（找不到停顿就硬切 8 s）。
// 每段的请求顺序发（模拟边播边转），记录往返耗时。
// 用法：node transcribe.mjs [--clips A-talk,B-bgm] [--asr groq-turbo,sf-qwen3asr]
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { CLIPS_DIR, cutAudio, findPauses, frameLoudness, LAB, loadKeys, OUT, planLongChunks, planPauseChunks, planShortChunks, readJson, RESULTS_DIR, timedFetch } from "./lib.mjs";
import { ASR, available } from "./providers.mjs";

const argv = process.argv.slice(2);
const arg = (name) => (argv.includes(`--${name}`) ? argv[argv.indexOf(`--${name}`) + 1]?.split(",") : null);
const clips = readJson(join(LAB, "clips.json")).filter((c) => !arg("clips") || arg("clips").includes(c.name));
const wanted = Object.keys(ASR).filter((id) => !arg("asr") || arg("asr").includes(id));
const providers = wanted.filter((id) => available(ASR[id]));
for (const id of wanted.filter((id) => !providers.includes(id))) console.log(`跳过 ${id}：没有可用的 key 或模型`);
const tag = arg("tag")?.[0] ?? ""; // 粗转时用 --tag prescreen，结果另存，不覆盖正式结果
const keys = loadKeys();

// Whisper 在静音和音乐上最常编出来的句子（YouTube / 歌词字幕训练数据留下的）。
// 「テーマ音楽」「(音楽)」是第二轮英文歌上 v3 编出来的（12-15 样张里看到才加的）。
const HALLUCINATIONS = /ご視聴ありがとうございました|ご清聴ありがとうございました|チャンネル登録|高評価|最後までご覧|字幕|作詞|作曲|編曲|初音ミク|おやすみなさい。?$|お疲れ様でした。?$|^[(（[［]?(テーマ|BGM|背景)?音楽[)）\]］]?。?$/;

/**
 * 音乐、片头曲上 Whisper 会把 prompt 原样吐出来：「出演：別所哲也。」「レイザーラモンHG、しんや。」「アン・セレイナ・アン」。
 * 判定：带「出演」，或者去掉节目名、出演者名和标点以后只剩 2 个字以内。
 */
function echoesPrompt(text, meta) {
  if (/出演/.test(text)) return true;
  const terms = meta.glossary
    .flatMap((g) => [g.ja, ...g.ja.split(/[\s「」『』()（）・]+/)])
    .filter((t) => t.length >= 2)
    .sort((a, b) => b.length - a.length);
  let rest = text;
  let hit = false;
  for (const t of terms) {
    if (rest.includes(t)) {
      hit = true;
      rest = rest.split(t).join("");
    }
  }
  return hit && rest.replace(/[\s、。,.!！?？・\-ー「」:：]/g, "").length <= 2;
}

/**
 * 硬过滤（不显示、不翻译）：常见幻觉句、复读 prompt、无语音、重复。
 * 低置信只做标记：avg_logprob 是按 30 秒解码窗口给的，整窗一个值，拿它过滤会把整段真话一起删掉。
 */
function flagWhisperSegment(s, meta, usedPrompt) {
  if (usedPrompt && echoesPrompt(s.text, meta)) return { flag: "复读 prompt" };
  if (HALLUCINATIONS.test(s.text.trim())) return { flag: "常见幻觉句" };
  if (s.no_speech_prob > 0.6 && s.avg_logprob < -1) return { flag: "无语音" };
  if (s.compression_ratio > 2.4) return { flag: "重复" };
  if (s.avg_logprob < -1) return { warn: "低置信" };
  return {};
}

/** SenseVoice 会在文本里夹事件和情绪标记，去掉后留纯文本；只剩标记说明这段不是说话。 */
function cleanText(text) {
  const events = [...text.matchAll(/<\|([A-Za-z_]+)\|>/g)].map((m) => m[1]);
  const emoji = [...text.matchAll(/[\u{1F300}-\u{1FAFF}☀-➿]/gu)].map((m) => m[0]);
  const clean = text
    .replace(/<\|[^|]*\|>/g, "")
    .replace(/[\u{1F300}-\u{1FAFF}☀-➿️]/gu, "")
    // SenseVoice 按词输出，词之间夹空格（「吉本 の 野田 クリスタル 君」），日文里去掉。
    .replace(/(?<=[぀-ヿ一-鿿、。！？])\s+(?=[぀-ヿ一-鿿、。！？])/gu, "")
    .trim();
  return { clean, marks: [...events, ...emoji] };
}

const norm = (s) => s.replace(/[\s、。,.!！?？・「」『』:：…~〜ー\-]/g, "");

function levenshtein(a, b) {
  const dp = Array.from({ length: b.length + 1 }, (_, j) => j);
  for (let i = 1; i <= a.length; i++) {
    let prev = dp[0];
    dp[0] = i;
    for (let j = 1; j <= b.length; j++) {
      const tmp = dp[j];
      dp[j] = Math.min(dp[j] + 1, dp[j - 1] + 1, prev + (a[i - 1] === b[j - 1] ? 0 : 1));
      prev = tmp;
    }
  }
  return dp[b.length];
}

/**
 * 长段之间重叠 2 秒，但 Whisper 一句常常 10–30 秒，按中点归属去不干净：后一段开头会重复前一段结尾。
 * 用文字比对找出重复的长度（容许少量错字），在 cue 上标 dupPrefix（原文里要去掉的前几个字）。
 * 样张里只标记、不删，免得重新翻译；原型里应在翻译前去掉。
 */
function markSeamDuplicates(cues) {
  for (let i = 1; i < cues.length; i++) {
    const next = cues[i];
    if (next.chunk === cues[i - 1].chunk) continue;
    const prev = [...cues.slice(0, i)].reverse().find((c) => c.chunk !== next.chunk && !c.flag);
    if (!prev || next.start > prev.end + 1) continue;
    const P = norm(prev.text);
    const N = norm(next.text);
    // 容许少量错字，但错一个字扣 3 分，免得多切掉后面不重复的字。
    let matched = 0;
    let best = 0;
    for (let k = Math.min(P.length, N.length, 60); k >= 3; k--) {
      const d = levenshtein(P.slice(-k), N.slice(0, k));
      const ok = (k <= 5 && d === 0) || (k > 5 && d / k <= 0.25);
      if (ok && k - 3 * d > best) {
        best = k - 3 * d;
        matched = k;
      }
    }
    if (!matched) continue;
    // 把规范化后的 k 个字换算回原文位置（连带后面的标点）。
    let count = 0;
    let cut = 0;
    while (cut < next.text.length && count < matched) {
      if (norm(next.text[cut])) count++;
      cut++;
    }
    while (cut < next.text.length && !norm(next.text[cut])) cut++;
    next.dupPrefix = cut;
    next.dupOf = prev.id;
    if (norm(next.text.slice(cut)).length <= 3) next.flag ??= "接缝重复";
  }
}

function splitSentences(text) {
  return text
    .split(/(?<=[。！？!?])/)
    .map((s) => s.trim())
    .filter(Boolean);
}

async function request(p, file, prompt) {
  const buf = readFileSync(file);
  const body = () => {
    const fd = new FormData();
    fd.append("file", new Blob([buf], { type: "audio/mp4" }), "chunk.m4a");
    fd.append("model", p.model);
    for (const [k, v] of Object.entries(p.params(prompt))) {
      for (const x of Array.isArray(v) ? v : [v]) fd.append(k, x);
    }
    return fd;
  };
  const { res, t0 } = await timedFetch(`${p.base}/audio/transcriptions`, { method: "POST", headers: { Authorization: `Bearer ${keys[p.keyName]}` }, body }, { label: p.model });
  const text = await res.text();
  const ms = performance.now() - t0;
  if (!res.ok) throw new Error(`${p.model} HTTP ${res.status}: ${text.slice(0, 300)}`);
  return { ms, bytes: buf.length, json: JSON.parse(text) };
}

// ───────────── 第二轮：停顿短段 + 新 prompt + 音乐检测（a）─────────────

const escapeRe = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");

/**
 * 去掉「名字：台词」式前缀：prompt 里的人名 + 冒号，以及 Whisper 自己编的短标签 + 冒号 + 「（如「カラー:「」）。
 * 返回去掉后的文本和去掉的标签。
 */
function stripSpeakerLabels(text, meta) {
  const removed = [];
  let t = text;
  const names = meta.glossary.filter((g) => g.note === "出演者").map((g) => g.ja);
  for (const n of names) {
    t = t.replace(new RegExp(`(^|[\\s。、！？!?」])${escapeRe(n)}\\s*[:：]\\s*「?`, "gu"), (m, pre) => {
      removed.push(m.trim());
      return pre;
    });
  }
  t = t.replace(/(^|[\s。、！？!?」])([\p{L}\p{N}ー・]{1,10})\s*[:：]\s*「/gu, (m, pre) => {
    removed.push(m.trim());
    return pre;
  });
  // 去掉标签后落单的「」」
  const opens = (t.match(/「/g) ?? []).length;
  let extra = (t.match(/」/g) ?? []).length - opens;
  if (extra > 0) t = t.replace(/」/g, (m) => (extra-- > 0 ? "" : m));
  return { text: t.trim(), removed };
}

/**
 * 音乐检测（a）：要求 language=ja 却输出大段非日文 → 判为唱歌。
 * 日语句子几乎都有假名；Qwen3-ASR 在歌词上会改用中文（没有假名）或英文（拉丁字母）输出。
 */
function nonJapanese(text) {
  const s = text.replace(/[\s\p{P}\p{S}\d０-９]/gu, "");
  if (s.length < 4) return { flag: false, kanaRatio: null };
  const kana = (s.match(/[぀-ヿ]/g) ?? []).length;
  const latin = (s.match(/[A-Za-zＡ-Ｚａ-ｚ]/g) ?? []).length;
  const kanaRatio = kana / s.length;
  return { flag: kanaRatio < 0.1 || latin / s.length > 0.6, kanaRatio };
}

/** 新 prompt 的固定部分：自然句子里带节目名和人名（不用「出演：」这种冒号列表）。 */
function namesSentence(meta) {
  const names = meta.glossary.filter((g) => g.note === "出演者").map((g) => `${g.ja}さん`);
  return `「${meta.title}」、${names.join("、")}の番組です。`;
}

/** a 是不是 b 的复读：8 字以上且包含在 b 里，或者和 b 的结尾几乎一样。短句（「素晴らしい」）不算。 */
const similar = (a, b) => {
  const A = norm(a);
  const B = norm(b);
  if (A.length < 8) return false;
  if (B.includes(A)) return true;
  return levenshtein(A, B.slice(-A.length)) / A.length <= 0.2;
};

/** 接缝去重：上一段结尾和这一段开头重复了多少个字（规范化后，容许少量错字，错一个字扣 3 分）。 */
function seamMatchLen(prevText, nextText) {
  const P = norm(prevText);
  const N = norm(nextText);
  let matched = 0;
  let best = 0;
  for (let k = Math.min(P.length, N.length, 60); k >= 3; k--) {
    const d = levenshtein(P.slice(-k), N.slice(0, k));
    const ok = (k <= 5 && d === 0) || (k > 5 && d / k <= 0.25);
    if (ok && k - 3 * d > best) {
      best = k - 3 * d;
      matched = k;
    }
  }
  return matched;
}

/** 规范化后的前 k 个字对应原文的位置（连带后面的标点）。 */
function cutNormalized(text, k) {
  let count = 0;
  let cut = 0;
  while (cut < text.length && count < k) {
    if (norm(text[cut])) count++;
    cut++;
  }
  while (cut < text.length && !norm(text[cut])) cut++;
  return cut;
}

async function runPauseProvider(clip, meta, pid) {
  const p = ASR[pid];
  const src = join(CLIPS_DIR, `${clip.name}.m4a`);
  const { pauses } = findPauses(frameLoudness(src), { depthDb: 12 });
  const plan = planPauseChunks(meta.duration, pauses);
  const chunkDir = join(OUT, "chunks", clip.name);
  mkdirSync(chunkDir, { recursive: true });
  const resultPath = join(RESULTS_DIR, clip.name, `asr-${pid}.json`);
  const cached = argv.includes("--reflag") ? readJson(resultPath) : null;
  const fixedPart = p.promptMode === "ctx" ? namesSentence(meta) : null;

  const chunks = [];
  const cues = [];
  let tail = ""; // 上一段（已过滤）转写的结尾，给新 prompt 用
  for (const c of plan) {
    const prompt = p.promptMode === "static" ? meta.prompt : p.promptMode === "ctx" ? (fixedPart + tail.slice(-60)).slice(0, 150) : null;
    let r;
    let sentPrompt = prompt;
    const old = cached?.chunks[c.index];
    if (old && Math.abs(old.start - c.start) < 0.01 && Math.abs(old.end - c.end) < 0.01) {
      // --reflag 只重新过滤；新 prompt 以当时实际发出去的为准
      r = { ms: old.ms, bytes: old.bytes, json: old.raw };
      sentPrompt = old.prompt;
    } else {
      if (cached) throw new Error(`--reflag：${clip.name} ${pid} 第 ${c.index} 段的切法变了，得重新请求`);
      const file = join(chunkDir, `${pid}-${String(c.index).padStart(2, "0")}.m4a`);
      cutAudio(src, file, c.start, c.end - c.start);
      r = await request(p, file, prompt);
      process.stdout.write(`  ${clip.name} ${pid} #${c.index} ${(c.end - c.start).toFixed(1)}s${c.forced ? " 硬切" : ""} → ${Math.round(r.ms)} ms\n`);
    }

    // 这一段的句子（和上一段结尾比的复读检查放到接缝去重之后）
    const local = [];
    const isEcho = (t) => (sentPrompt && echoesPrompt(t, meta)) || (p.promptMode === "ctx" && similar(t, fixedPart));
    let lang = null;
    if (p.timestamps) {
      for (const s of r.json.segments ?? []) {
        const start = c.start + s.start;
        const end = c.start + s.end;
        const mid = (start + end) / 2;
        if (mid < c.own[0] - 0.5 || mid >= c.own[1] + 0.5) continue;
        const stripped = stripSpeakerLabels(s.text.trim(), meta);
        if (!stripped.text) continue;
        let flag = null;
        if (isEcho(stripped.text)) flag = "复读 prompt";
        else if (HALLUCINATIONS.test(stripped.text)) flag = "常见幻觉句";
        else if (s.compression_ratio > 2.4) flag = "重复";
        local.push({
          start, end, text: stripped.text, labels: stripped.removed, chunk: c.index, est: false, flag, warn: s.avg_logprob < -1 ? "低置信" : null,
          stats: { nsp: s.no_speech_prob, lp: s.avg_logprob, cr: s.compression_ratio },
        });
      }
    } else {
      const { clean, marks } = cleanText(r.json.text ?? "");
      lang = nonJapanese(clean);
      const sentences = splitSentences(clean);
      const total = sentences.reduce((n, s) => n + s.length, 0);
      let t = c.start;
      for (const s of sentences) {
        const d = ((c.end - c.start) * s.length) / total;
        const stripped = stripSpeakerLabels(s, meta);
        let flag = null;
        if (lang.flag) flag = "非日语（疑似唱歌）";
        else if (isEcho(stripped.text)) flag = "复读 prompt";
        else if (HALLUCINATIONS.test(stripped.text)) flag = "常见幻觉句";
        local.push({ start: t, end: t + d, text: stripped.text, labels: stripped.removed, chunk: c.index, est: true, flag, warn: null, marks });
        t += d;
      }
    }

    // 硬切处和上一段重叠了 1.5 s：把开头重复的部分删掉（不是只标记）。
    // 拿上一段保留下来的文字结尾（80 字）比，重复可能跨这一段开头的好几句。
    if (c.forcedStart) {
      const prevKept = cues.filter((x) => x.chunk === c.index - 1 && !x.flag).map((x) => x.text).join("");
      const keptLocal = local.filter((x) => !x.flag);
      const N = keptLocal.map((x) => x.text).join("");
      let remaining = prevKept && N ? seamMatchLen(prevKept.slice(-80), N) : 0;
      for (const cue of keptLocal) {
        if (remaining <= 0) break;
        const n = norm(cue.text).length;
        if (n <= remaining) {
          cue.dupText = cue.text;
          cue.text = "";
          cue.flag = "接缝重复";
          remaining -= n;
        } else {
          const cut = cutNormalized(cue.text, remaining);
          cue.dupText = cue.text.slice(0, cut);
          cue.text = cue.text.slice(cut).trim();
          remaining = 0;
        }
      }
    } else if (p.promptMode === "ctx" && tail) {
      // 不重叠的段开头又出现上一段的结尾 → 是把 prompt 里的"上一段结尾"复读了
      const first = local.find((x) => !x.flag);
      if (first && similar(first.text, tail.slice(-60))) first.flag = "复读 prompt";
    }

    const kept = local.filter((x) => !x.flag).map((x) => x.text).join("");
    if (kept) tail = kept;
    const lps = [...new Set((r.json.segments ?? []).map((s) => s.avg_logprob))];
    chunks.push({
      index: c.index, start: c.start, end: c.end, own: c.own, forced: c.forced, forcedStart: c.forcedStart,
      ms: Math.round(r.ms), bytes: r.bytes, prompt: sentPrompt, raw: r.json,
      lp: lps.length ? Math.min(...lps) : null, lpCount: lps.length,
      nsp: r.json.segments?.length ? Math.max(...r.json.segments.map((s) => s.no_speech_prob)) : null,
      cr: r.json.segments?.length ? Math.max(...r.json.segments.map((s) => s.compression_ratio)) : null,
      nonJapanese: lang?.flag ?? null, kanaRatio: lang?.kanaRatio ?? null,
    });
    cues.push(...local);
  }
  cues.forEach((cue, i) => (cue.id = `${pid}:${i}`));

  const audioSec = chunks.reduce((n, c) => n + (c.end - c.start), 0);
  const result = {
    provider: pid, label: p.label, model: p.model, timestamps: p.timestamps, prompt: p.promptMode ? (p.promptMode === "ctx" ? `${fixedPart}＋上一段结尾` : meta.prompt) : null,
    promptMode: p.promptMode ?? null,
    strategy: "停顿处切 8–15 s（找不到放宽到 25 s，再不行 15 s 硬切）· 只在硬切处重叠 1.5 s 并删掉重复",
    chunks, cues,
    summary: {
      requests: chunks.length,
      audioSec,
      forcedCuts: chunks.filter((c) => c.forced).length,
      meanMs: Math.round(chunks.reduce((n, c) => n + c.ms, 0) / chunks.length),
      maxMs: Math.max(...chunks.map((c) => c.ms)),
      filtered: cues.filter((c) => c.flag).length,
      seamTrims: cues.filter((c) => c.dupText).length,
      labelStrips: cues.reduce((n, c) => n + (c.labels?.length ?? 0), 0),
      nonJapaneseChunks: chunks.filter((c) => c.nonJapanese).length,
      cost: p.price.usd != null ? { usd: (chunks.reduce((n, c) => n + Math.max(10, c.end - c.start), 0) / 3600) * p.price.usd } : { cny: audioSec * p.price.cny },
    },
  };
  mkdirSync(join(RESULTS_DIR, clip.name), { recursive: true });
  writeFileSync(resultPath, JSON.stringify(result, null, 2));
  return result;
}

async function runProvider(clip, meta, pid) {
  const p = ASR[pid];
  if (!keys[p.keyName]) throw new Error(`keys.env 里没有 ${p.keyName}`);
  if (p.segmentation === "pause") return runPauseProvider(clip, meta, pid);
  const src = join(CLIPS_DIR, `${clip.name}.m4a`);
  const loud = frameLoudness(src);
  const { pauses } = findPauses(loud, { depthDb: 12 });
  const plan = p.timestamps ? planLongChunks(meta.duration, pauses) : planShortChunks(meta.duration, pauses);
  const chunkDir = join(OUT, "chunks", clip.name);
  mkdirSync(chunkDir, { recursive: true });

  const resultPath = join(RESULTS_DIR, clip.name, `${tag ? `${tag}-` : ""}asr-${pid}.json`);
  // --reflag：不重新请求，用上次保存的原始返回重新切句、过滤。
  const cached = argv.includes("--reflag") ? readJson(resultPath) : null;
  const prompt = p.noPrompt ? null : meta.prompt;
  // 先把每段的请求发完（慢的 provider 可以并发，每次请求单独计时），再按顺序拼字幕。
  const responses = new Array(plan.length);
  const queue = [...plan];
  await Promise.all(Array.from({ length: p.concurrency ?? 1 }, async () => {
    while (queue.length) {
      const c = queue.shift();
      const old = cached?.chunks[c.index];
      if (old && Math.abs(old.start - c.start) < 0.01 && Math.abs(old.end - c.end) < 0.01) {
        responses[c.index] = { ms: old.ms, bytes: old.bytes, json: old.raw };
        continue;
      }
      if (cached) throw new Error(`--reflag：${clip.name} ${pid} 第 ${c.index} 段的切法变了，得重新请求`);
      const file = join(chunkDir, `${pid}-${String(c.index).padStart(2, "0")}.m4a`);
      cutAudio(src, file, c.start, c.end - c.start);
      responses[c.index] = await request(p, file, prompt);
      process.stdout.write(`  ${clip.name} ${pid} #${c.index} ${(c.end - c.start).toFixed(1)}s → ${Math.round(responses[c.index].ms)} ms\n`);
    }
  }));

  const chunks = [];
  const cues = [];
  for (const c of plan) {
    const r = responses[c.index];
    chunks.push({ index: c.index, start: c.start, end: c.end, own: c.own, forced: c.forced ?? false, ms: Math.round(r.ms), bytes: r.bytes, raw: r.json });

    if (p.timestamps) {
      for (const s of r.json.segments ?? []) {
        const start = c.start + s.start;
        const end = c.start + s.end;
        const mid = (start + end) / 2;
        if (mid < c.own[0] || mid >= c.own[1]) continue; // 重叠区里属于相邻段的句子
        const text = s.text.trim();
        if (!text) continue;
        const { flag = null, warn = null } = flagWhisperSegment({ ...s, text }, meta, Boolean(prompt));
        cues.push({
          start, end, text, chunk: c.index, est: false, flag, warn,
          stats: { nsp: s.no_speech_prob, lp: s.avg_logprob, cr: s.compression_ratio },
        });
      }
    } else {
      const { clean, marks } = cleanText(r.json.text ?? "");
      const sentences = splitSentences(clean);
      const totalChars = sentences.reduce((n, s) => n + s.length, 0);
      let t = c.start;
      for (const s of sentences) {
        const d = ((c.end - c.start) * s.length) / totalChars;
        const flag = prompt && echoesPrompt(s, meta) ? "复读 prompt" : HALLUCINATIONS.test(s) ? "常见幻觉句" : null;
        cues.push({ start: t, end: t + d, text: s, chunk: c.index, est: true, flag, warn: null, marks });
        t += d;
      }
      if (sentences.length === 0 && marks.length > 0) {
        cues.push({ start: c.start, end: c.end, text: `（${marks.join(" ")}）`, chunk: c.index, est: true, flag: "非语音标记", marks });
      }
    }
  }
  cues.forEach((cue, i) => (cue.id = `${pid}:${i}`));
  if (p.timestamps) markSeamDuplicates(cues);

  const audioSec = chunks.reduce((n, c) => n + (c.end - c.start), 0);
  const result = {
    provider: pid, label: p.label, model: p.model, timestamps: p.timestamps, prompt,
    strategy: p.timestamps ? "长段约 60 s · 停顿处切 · 重叠 2 s · 按时间戳去重" : "停顿处切 3–12 s 短段 · 段内按字数估时间",
    chunks, cues,
    summary: {
      requests: chunks.length,
      audioSec,
      forcedCuts: chunks.filter((c) => c.forced).length,
      meanMs: Math.round(chunks.reduce((n, c) => n + c.ms, 0) / chunks.length),
      maxMs: Math.max(...chunks.map((c) => c.ms)),
      filtered: cues.filter((c) => c.flag).length,
      cost: p.price.usd != null ? { usd: (Math.max(10, audioSec) / 3600) * p.price.usd } : { cny: audioSec * p.price.cny },
    },
  };
  mkdirSync(join(RESULTS_DIR, clip.name), { recursive: true });
  writeFileSync(resultPath, JSON.stringify(result, null, 2));
  return result;
}

// 不同 provider 并行，同一 provider 内顺序发。
await Promise.all(
  providers.map(async (pid) => {
    for (const clip of clips) {
      if (clip.onlyAsr && !clip.onlyAsr.includes(pid)) continue; // 只做音乐检测的片段不跑其他模型（省额度）
      const meta = readJson(join(CLIPS_DIR, `${clip.name}.meta.json`));
      try {
        const r = await runProvider(clip, meta, pid);
        console.log(`✓ ${clip.name} ${pid}: ${r.summary.requests} 次请求，均 ${r.summary.meanMs} ms，${r.cues.length} 句（过滤 ${r.summary.filtered}）`);
      } catch (e) {
        console.error(`✗ ${clip.name} ${pid}: ${e.message}`);
      }
    }
  }),
);
