// 汇总：每个转写模型、每个翻译模型的耗时和覆盖率，写结论用。
import { existsSync, readdirSync } from "node:fs";
import { join } from "node:path";
import { LAB, readJson, RESULTS_DIR } from "./lib.mjs";

const clips = readJson(join(LAB, "clips.json"));
const asrRows = {};
const trRows = {};
for (const clip of clips) {
  const dir = join(RESULTS_DIR, clip.name);
  if (!existsSync(dir)) continue;
  for (const f of readdirSync(dir)) {
    const r = readJson(join(dir, f));
    if (f.startsWith("asr-")) {
      const id = f.slice(4, -5);
      const kept = r.cues.filter((c) => !c.flag);
      (asrRows[id] ??= []).push({
        clip: clip.label,
        ms: r.chunks.map((c) => c.ms),
        covered: kept.reduce((n, c) => n + (c.end - c.start), 0),
        dur: clip.cropDur,
        flagged: r.cues.length - kept.length,
        dups: r.cues.filter((c) => c.dupPrefix).length,
      });
    } else if (f.startsWith("tr-")) {
      const id = f.slice(3, -5).split("--")[1];
      const ok = r.batches.filter((b) => !b.error);
      (trRows[id] ??= []).push(...ok.map((b) => ({ ttft: b.ttftMs, total: b.totalMs, missing: b.missing, reasoning: b.reasoningChars })));
      (trRows[`${id}#errors`] ??= []).push(r.summary.errors);
    }
  }
}

const pct = (arr, p) => [...arr].sort((a, b) => a - b)[Math.min(arr.length - 1, Math.floor(p * arr.length))];
console.log("转写（每段约 60 s）：");
for (const [id, rows] of Object.entries(asrRows)) {
  const ms = rows.flatMap((r) => r.ms);
  console.log(`  ${id.padEnd(14)} 中位 ${pct(ms, 0.5)} ms · p90 ${pct(ms, 0.9)} ms · 最长 ${Math.max(...ms)} ms · 覆盖 ${rows.map((r) => `${r.clip} ${Math.round((100 * r.covered) / r.dur)}%`).join("，")} · 过滤 ${rows.reduce((n, r) => n + r.flagged, 0)} · 接缝重复 ${rows.reduce((n, r) => n + r.dups, 0)}`);
}
console.log("翻译（每批约 40 s 字幕）：");
for (const [id, rows] of Object.entries(trRows)) {
  if (id.endsWith("#errors")) continue;
  console.log(`  ${id.padEnd(12)} ${rows.length} 批 · 首字中位 ${pct(rows.map((r) => r.ttft), 0.5)} ms · p90 ${pct(rows.map((r) => r.ttft), 0.9)} ms · 完成中位 ${pct(rows.map((r) => r.total), 0.5)} ms · p90 ${pct(rows.map((r) => r.total), 0.9)} ms · 缺行 ${rows.reduce((n, r) => n + r.missing, 0)} · 失败批 ${trRows[`${id}#errors`].reduce((a, b) => a + b, 0)}`);
}
