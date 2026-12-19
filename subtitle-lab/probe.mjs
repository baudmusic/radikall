// 先摸清楚各家接口的实际行为，结果写进 out/results/probe.json，后面的脚本按它来调：
// - 硅基流动：哪把 key 属于国内站 / 国际站、模型名、转写接口认不认 language / prompt、Qwen3-ASR 和 SenseVoice 有没有时间戳
// - 翻译模型：能不能关掉思考、守不守编号格式
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { CLIPS_DIR, cutAudio, loadKeys, RESULTS_DIR } from "./lib.mjs";

const SF_CN = "https://api.siliconflow.cn/v1";
const SF_COM = "https://api.siliconflow.com/v1";
const GROQ = "https://api.groq.com/openai/v1";
const keys = loadKeys();
mkdirSync(RESULTS_DIR, { recursive: true });
const auth = (k) => ({ Authorization: `Bearer ${k}` });
const out = { checkedAt: new Date().toISOString(), sf: { cn: null, com: null }, models: {}, chatExtra: {}, unavailable: [] };

// 1. 硅基流动的 key 各属于哪个站
const sfModels = { cn: [], com: [] };
for (const name of ["SILICONFLOW_CN_API_KEY", "SILICONFLOW_API_KEY"]) {
  if (!keys[name]) continue;
  for (const [site, base] of [["cn", SF_CN], ["com", SF_COM]]) {
    if (out.sf[site]) continue;
    const res = await fetch(`${base}/models`, { headers: auth(keys[name]) });
    if (res.ok) {
      out.sf[site] = name;
      sfModels[site] = (await res.json()).data?.map((m) => m.id) ?? [];
      break;
    }
  }
}
out.sfModelsOfInterest = Object.fromEntries(Object.entries(sfModels).map(([s, ids]) => [s, ids.filter((id) => /ASR|SenseVoice|DeepSeek-V4|Hunyuan-MT/i.test(id))]));
const groqModels = (await (await fetch(`${GROQ}/models`, { headers: auth(keys.GROQ_API_KEY) })).json()).data?.map((m) => m.id) ?? [];
out.groqModels = groqModels;
out.models.groqChat = groqModels.find((id) => /^qwen\//i.test(id)) ?? groqModels.find((id) => /minimax/i.test(id)) ?? "openai/gpt-oss-120b";

// DeepSeek：优先用点名的 V4.1-Flash；按 国内站 V4.1 → 国际站 V4.1 → 国内站 V4-Flash → 国际站 V4-Flash 的顺序，
// 用第一个真能返回结果的（国际站没余额时是 402）。
const dsCandidates = [];
for (const model of ["deepseek-ai/DeepSeek-V4.1-Flash", "deepseek-ai/DeepSeek-V4-Flash"]) {
  if (out.sf.cn && sfModels.cn.includes(model)) dsCandidates.push({ base: SF_CN, keyName: out.sf.cn, model, ...(model.endsWith("V4-Flash") ? { price: { inCnyPerM: 3, outCnyPerM: 9 } } : {}) });
  if (out.sf.com && sfModels.com.includes(model)) dsCandidates.push({ base: SF_COM, keyName: out.sf.com, model });
}
out.deepseekTried = [];
for (const c of dsCandidates) {
  const res = await fetch(`${c.base}/chat/completions`, {
    method: "POST",
    headers: { ...auth(keys[c.keyName]), "Content-Type": "application/json" },
    body: JSON.stringify({ model: c.model, messages: [{ role: "user", content: "こんにちは を中国語に" }], max_tokens: 10, enable_thinking: false }),
  });
  out.deepseekTried.push({ model: c.model, base: c.base, status: res.status, body: (await res.text()).slice(0, 120) });
  if (res.ok) {
    out.deepseek = c;
    break;
  }
}

// 2. 转写接口（只有国内站有这两个模型）：拿纯聊天那段里 12 秒试
const sample = join(CLIPS_DIR, "probe-12s.m4a");
cutAudio(join(CLIPS_DIR, "rawA-talk.m4a"), sample, 30, 12);
const audio = readFileSync(sample);

async function asr(base, key, model, fields) {
  const fd = new FormData();
  fd.append("file", new Blob([audio], { type: "audio/mp4" }), "probe.m4a");
  fd.append("model", model);
  for (const [k, v] of Object.entries(fields)) fd.append(k, v);
  const t0 = performance.now();
  const res = await fetch(`${base}/audio/transcriptions`, { method: "POST", headers: auth(key), body: fd });
  const ms = Math.round(performance.now() - t0);
  const text = await res.text();
  let json = null;
  try {
    json = JSON.parse(text);
  } catch {}
  return { status: res.status, ms, keys: json ? Object.keys(json) : null, body: text.slice(0, 600) };
}

out.models.qwen3asr = sfModels.cn.find((id) => /Qwen3-ASR/i.test(id)) ?? "Qwen/Qwen3-ASR-1.7B";
for (const [name, model] of [["qwen3asr", out.models.qwen3asr], ["sensevoice", "FunAudioLLM/SenseVoiceSmall"]]) {
  if (!out.sf.cn) {
    out[name] = { model, skipped: "没有国内站 key" };
    out.unavailable.push(model);
    continue;
  }
  const call = (f) => asr(SF_CN, keys[out.sf.cn], model, f);
  const r = {
    plain: await call({}),
    language: await call({ language: "ja" }),
    prompt: await call({ prompt: "TBSラジオ「JUNK 伊集院光 深夜の馬鹿力」。出演：伊集院光。" }),
    verbose: await call({ response_format: "verbose_json", "timestamp_granularities[]": "segment" }),
    words: await call({ response_format: "verbose_json", "timestamp_granularities[]": "word" }),
    srt: await call({ response_format: "srt" }),
  };
  const hasTimes = (v) => v.status === 200 && /"(segments|words)"\s*:\s*\[\s*\{/.test(v.body) && /"start"\s*:/.test(v.body);
  out[name] = {
    model,
    variants: r,
    accepts: { language: r.language.status === 200, prompt: r.prompt.status === 200 },
    timestamps: hasTimes(r.verbose) || hasTimes(r.words),
    srtLooksTimed: r.srt.status === 200 && /\d\d:\d\d:\d\d,\d{3}\s*-->/.test(r.srt.body),
  };
  if (r.plain.status !== 200) out.unavailable.push(model);
}

// 3. 翻译模型：关思考的参数认不认，守不守编号
async function chat(base, key, model, extra, content) {
  const t0 = performance.now();
  const res = await fetch(`${base}/chat/completions`, {
    method: "POST",
    headers: { ...auth(key), "Content-Type": "application/json" },
    body: JSON.stringify({ model, messages: [{ role: "user", content }], max_tokens: 300, temperature: 0.2, ...extra }),
  });
  const ms = Math.round(performance.now() - t0);
  const text = await res.text();
  let json = null;
  try {
    json = JSON.parse(text);
  } catch {}
  const msg = json?.choices?.[0]?.message;
  return { status: res.status, ms, content: msg?.content ?? text.slice(0, 300), reasoning: (msg?.reasoning ?? msg?.reasoning_content ?? "").slice(0, 200), usage: json?.usage };
}
const tiny = "把下面每一行日语翻译成简体中文，保持编号，只输出译文：\n[1] 今日はちょっと寒いですね。\n[2] じゃあ、最初のメールいきましょう。";
const chatTargets = [["groq-qwen", GROQ, keys.GROQ_API_KEY, out.models.groqChat, [{ reasoning_effort: "none" }, { reasoning_format: "hidden" }, {}]]];
if (out.deepseek) chatTargets.push(["sf-deepseek", out.deepseek.base, keys[out.deepseek.keyName], out.deepseek.model, [{ enable_thinking: false }, {}]]);
if (out.sf.cn) chatTargets.push(["sf-hunyuan", SF_CN, keys[out.sf.cn], "tencent/Hunyuan-MT-7B", [{}]]);
else out.unavailable.push("tencent/Hunyuan-MT-7B");
for (const [id, base, key, model, extras] of chatTargets) {
  const tries = [];
  for (const extra of extras) {
    const r = await chat(base, key, model, extra, tiny);
    tries.push({ extra, ...r });
    if (r.status === 200) {
      out.chatExtra[id] = extra;
      break;
    }
  }
  out[`chat_${id}`] = { model, tries };
  if (!tries.some((t) => t.status === 200)) out.unavailable.push(model);
}

writeFileSync(join(RESULTS_DIR, "probe.json"), JSON.stringify(out, null, 2));

// 摘要（不打印 key）
console.log("硅基流动 key：国内站 =", out.sf.cn ?? "无", "；国际站 =", out.sf.com ?? "无");
console.log("硅基流动相关模型：", JSON.stringify(out.sfModelsOfInterest));
console.log("DeepSeek：", out.deepseek ? `${out.deepseek.model} @ ${out.deepseek.base}` : "无");
console.log("Groq chat：", out.models.groqChat);
console.log("不可用：", out.unavailable.join(", ") || "无");
for (const name of ["qwen3asr", "sensevoice"]) {
  const r = out[name];
  if (r.skipped) {
    console.log(`\n== ${name}: 跳过（${r.skipped}）`);
    continue;
  }
  console.log(`\n== ${name} (${r.model})  时间戳=${r.timestamps}  srt带时间=${r.srtLooksTimed}  认language=${r.accepts.language}  认prompt=${r.accepts.prompt}`);
  for (const [v, x] of Object.entries(r.variants)) console.log(`  ${v}: HTTP ${x.status} ${x.ms}ms keys=${x.keys}  ${x.body.slice(0, 160).replace(/\n/g, " ")}`);
}
for (const [id] of chatTargets) {
  for (const t of out[`chat_${id}`].tries) console.log(`\n== ${id} ${JSON.stringify(t.extra)} HTTP ${t.status} ${t.ms}ms usage=${JSON.stringify(t.usage)}\n${t.content}\n${t.reasoning ? `[思考] ${t.reasoning}` : ""}`);
}
