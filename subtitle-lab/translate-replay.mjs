// 翻译重放：拿 Web 字幕引擎实际跑出来的批次（out/results/music/mt-<名字>.json，页面里抓的），
// 用现在的 translator.ts（buildPrompt / 术语表规则）按原来的分批依次重新翻一遍，和当时的译文逐行对照。
// 先打包：../webApp/node_modules/.bin/esbuild ../webApp/src/subtitles/engine/translator.ts --bundle --format=esm --platform=node --outfile=out/translator-lib.mjs
// 用法：node translate-replay.mjs <名字> [--variant new|noctx]
//   new：现在的 prompt（默认）；noctx：同样的 prompt 但不带前文（spec 第 7 节「带上下文 vs 不带上下文」）
import { readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { loadKeys, RESULTS_DIR } from "./lib.mjs";
import { Glossary, absorbGlossaryNotes, buildPrompt, parseTranslations } from "./out/translator-lib.mjs";

const name = process.argv[2];
const variant = process.argv.includes("--variant") ? process.argv[process.argv.indexOf("--variant") + 1] : "new";
if (!name) throw new Error("用法：node translate-replay.mjs <名字> [--variant new|noctx]");
const capture = JSON.parse(readFileSync(join(RESULTS_DIR, "music", `mt-${name}.json`), "utf8"));
const key = loadKeys().SILICONFLOW_CN_API_KEY;
if (!key) throw new Error("keys.env 里没有 SILICONFLOW_CN_API_KEY");

// 当时每批送了哪些行：从抓下来的 prompt 里取「[n] 日文」。
function batchLines(prompt) {
  const start = prompt.indexOf("只输出译文：\n");
  const end = prompt.indexOf("\n\n全部译完后");
  if (start < 0 || end < 0) return [];
  return prompt
    .slice(start + "只输出译文：\n".length, end)
    .split("\n")
    .map((line) => line.match(/^\[(\d+)\] (.*)$/)?.[2])
    .filter((line) => line != null);
}

async function chat(prompt, maxTokens) {
  for (let attempt = 1; ; attempt++) {
    const res = await fetch("https://api.siliconflow.cn/v1/chat/completions", {
      method: "POST",
      headers: { Authorization: `Bearer ${key}`, "Content-Type": "application/json" },
      body: JSON.stringify({
        model: "deepseek-ai/DeepSeek-V4.1-Flash",
        messages: [{ role: "user", content: prompt }],
        temperature: 0.3,
        max_tokens: maxTokens,
        enable_thinking: false,
      }),
    });
    if (res.ok) {
      const body = await res.json();
      return { content: body.choices?.[0]?.message?.content ?? "", usage: body.usage };
    }
    if (attempt >= 3 || !(res.status === 429 || res.status >= 500)) throw new Error(`HTTP ${res.status} ${(await res.text()).slice(0, 200)}`);
    await new Promise((r) => setTimeout(r, 1500 * attempt));
  }
}

// 术语表起点：番組表的出演者 / 节目和 ON AIR 曲（抓下来的最终术语表里去掉本期新增的那些）。
const glossary = new Glossary();
for (const entry of capture.glossary) if (entry.note !== "本期新增") glossary.add(entry);

const rows = [];
const done = [];
let tokensIn = 0;
let tokensOut = 0;
for (const [b, batch] of capture.batches.entries()) {
  const lines = batchLines(batch.prompt);
  if (lines.length === 0) continue;
  const old = parseTranslations(batch.content, lines.length, true);
  const context = variant === "noctx" ? [] : done.slice(-6);
  const prompt = buildPrompt(capture.stationName, capture.program, glossary, context, lines.map((ja) => ({ ja })));
  const sourceChars = lines.reduce((n, l) => n + l.length, 0);
  const { content, usage } = await chat(prompt, Math.min(2000, 400 + 2 * sourceChars));
  tokensIn += usage?.prompt_tokens ?? 0;
  tokensOut += usage?.completion_tokens ?? 0;
  const fresh = parseTranslations(content, lines.length, true);
  const notes = absorbGlossaryNotes(content, glossary, lines.join("\n"));
  lines.forEach((ja, i) => {
    const zh = fresh.get(i + 1) ?? null;
    rows.push({ batch: b, ja, oldZh: old.get(i + 1) ?? null, newZh: zh });
    if (zh != null) done.push({ ja, zh });
  });
  process.stdout.write(`batch ${b}: ${lines.length} 行${notes.added.length ? `，新增 ${notes.added.join("、")}` : ""}\n`);
}

const out = join(RESULTS_DIR, "music", `mt-${name}-${variant}.json`);
writeFileSync(out, JSON.stringify({ variant, rows, glossary: glossary.entries, candidates: [...glossary.candidates.values()].map((c) => c.entry), tokensIn, tokensOut }, null, 1));
const changed = rows.filter((r) => r.oldZh !== r.newZh).length;
console.log(`${rows.length} 行，译文不同 ${changed} 行；tokens 输入 ${tokensIn} / 输出 ${tokensOut}（约 ¥${((tokensIn * 2 + tokensOut * 8) / 1e6).toFixed(3)}，按 DeepSeek-V4.1-Flash 估）`);
console.log("术语表本期新增：" + glossary.entries.filter((e) => e.note === "本期新增").map((e) => (e.zh && e.zh !== e.ja ? `${e.ja}→${e.zh}` : e.ja)).join("、"));
console.log("写到 " + out);
