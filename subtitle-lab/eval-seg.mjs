// 分段方案对比（第二轮）：长段 vs 停顿短段，近似字错率、接缝重复、逐段 avg_logprob。
// 没有人工逐字稿：以 v3 不带 prompt 的长段（第一轮最准）为参考 R1，Qwen3-ASR 3–12 s 短段为参考 R2，
// 统一 NFKC、去标点空格、片假名转平假名后逐字比对。只能看相对高低，不是真实准确率。
// 用法：node eval-seg.mjs
import { writeFileSync } from "node:fs";
import { join } from "node:path";
import { readJson, RESULTS_DIR } from "./lib.mjs";

const CLIPS = ["A-talk", "B-bgm", "C-song", "D-multi"];
const LABEL = { "A-talk": "纯聊天", "B-bgm": "说话垫 BGM", "C-song": "歌曲前后衔接", "D-multi": "多人抢话" };
const SYSTEMS = [
  ["groq-turbo", "turbo 长段 · 旧 prompt"],
  ["groq-turbo-s", "turbo 短段 · 旧 prompt"],
  ["groq-v3", "v3 长段 · 旧 prompt"],
  ["groq-v3-s-ctx", "v3 短段 · 新 prompt"],
  ["sf-qwen3asr", "Qwen3 3–12 s"],
  ["sf-qwen3asr-s", "Qwen3 8–15 s"],
  ["sf-qwen3asr-s-ctx", "Qwen3 8–15 s · 新 prompt"],
];
const REFS = [["groq-v3-np", "R1 v3 无 prompt 长段"], ["sf-qwen3asr", "R2 Qwen3 3–12 s"]];

const normalize = (s) =>
  s
    .normalize("NFKC")
    .toLowerCase()
    .replace(/[\s\p{P}\p{S}]/gu, "")
    .replace(/[ァ-ヶ]/g, (c) => String.fromCharCode(c.charCodeAt(0) - 0x60));

function lev(a, b) {
  let prev = Array.from({ length: b.length + 1 }, (_, j) => j);
  for (let i = 1; i <= a.length; i++) {
    const cur = [i];
    for (let j = 1; j <= b.length; j++) cur[j] = Math.min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1));
    prev = cur;
  }
  return prev[b.length];
}

/** 保留下来的字幕文本（旧结果里标了 dupPrefix 的，按去掉重复后计）。 */
function keptText(r) {
  return r.cues
    .filter((c) => !c.flag)
    .map((c) => (c.dupPrefix ? c.text.slice(c.dupPrefix) : c.text))
    .join("");
}

/** 去重后还残留的接缝重复：相邻两段交界处，前一段结尾和后一段开头还有 4 字以上相同。 */
function residualDups(r) {
  let n = 0;
  for (let i = 1; i < r.chunks.length; i++) {
    const prev = normalize(r.cues.filter((c) => c.chunk === i - 1 && !c.flag).map((c) => (c.dupPrefix ? c.text.slice(c.dupPrefix) : c.text)).join("")).slice(-40);
    const next = normalize(r.cues.filter((c) => c.chunk === i && !c.flag).map((c) => (c.dupPrefix ? c.text.slice(c.dupPrefix) : c.text)).join("")).slice(0, 40);
    for (let k = Math.min(prev.length, next.length); k >= 4; k--) {
      if (lev(prev.slice(-k), next.slice(0, k)) / k <= 0.25) {
        n++;
        break;
      }
    }
  }
  return n;
}

const out = { cer: [], seams: [], logprob: [] };
for (const clip of CLIPS) {
  const refs = REFS.map(([id]) => normalize(keptText(readJson(join(RESULTS_DIR, clip, `asr-${id}.json`)))));
  for (const [id, name] of SYSTEMS) {
    const r = readJson(join(RESULTS_DIR, clip, `asr-${id}.json`));
    if (!r) continue;
    const hyp = normalize(keptText(r));
    const cer = refs.map((ref, i) => (REFS[i][0] === id ? null : +(lev(hyp, ref) / ref.length).toFixed(3)));
    out.cer.push({ clip, id, name, chars: hyp.length, refChars: refs[0].length, cerR1: cer[0], cerR2: cer[1] });
    out.seams.push({
      clip, id, name,
      boundaries: r.chunks.length - 1,
      forced: r.chunks.filter((c) => c.forced).length,
      detected: r.cues.filter((c) => c.dupPrefix || c.dupText).length,
      residual: residualDups(r),
      labelStrips: r.cues.reduce((n, c) => n + (c.labels?.length ?? 0), 0),
      speakerLabelsLeft: r.cues.filter((c) => !c.flag && /[\p{L}ー・]{1,10}\s*[:：]\s*「/u.test(c.text)).length,
    });
    if (id === "groq-turbo-s" || id === "groq-v3-s-ctx") {
      for (const ch of r.chunks) {
        out.logprob.push({ clip, id, a: ch.own[0], b: ch.own[1], lp: ch.lp, lpCount: ch.lpCount, nsp: ch.nsp, cr: ch.cr, text: r.cues.filter((c) => c.chunk === ch.index).map((c) => (c.flag ? `[${c.flag}]` : "") + c.text).join(" ").slice(0, 60) });
      }
    }
  }
}
writeFileSync(join(RESULTS_DIR, "seg-eval.json"), JSON.stringify(out, null, 2));

console.log("近似字错率（越低越接近参考；R1 = v3 无 prompt 长段，R2 = Qwen3 3–12 s）");
for (const clip of CLIPS) {
  console.log(`  ${LABEL[clip]}`);
  for (const x of out.cer.filter((x) => x.clip === clip)) console.log(`    ${x.name.padEnd(24)} R1 ${x.cerR1 ?? "—"}  R2 ${x.cerR2 ?? "—"}  （${x.chars} 字 / 参考 ${x.refChars} 字）`);
}
console.log("\n接缝");
for (const [id, name] of SYSTEMS) {
  const xs = out.seams.filter((x) => x.id === id);
  if (!xs.length) continue;
  const s = (f) => xs.reduce((n, x) => n + x[f], 0);
  console.log(`  ${name.padEnd(24)} 接缝 ${s("boundaries")}（硬切 ${s("forced")}）· 发现重复 ${s("detected")} · 去重后残留 ${s("residual")} · 删掉的说话人前缀 ${s("labelStrips")} · 残留前缀 ${s("speakerLabelsLeft")}`);
}
console.log("\n逐段 avg_logprob（短段 < 30 s，一段一个值？lpCount = 这一段里不同的 avg_logprob 个数）");
for (const x of out.logprob.sort((p, q) => (p.lp ?? 0) - (q.lp ?? 0)).slice(0, 14)) console.log(`  ${x.id.padEnd(14)} ${LABEL[x.clip]} ${x.a.toFixed(0)}–${x.b.toFixed(0)}s lp ${x.lp?.toFixed(2)} (${x.lpCount}) nsp ${x.nsp?.toFixed(2)} cr ${x.cr?.toFixed(2)}  ${x.text}`);
