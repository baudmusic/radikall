// 按 clips.json 从原始窗口里截出样张片段，并从番組表取节目名和出演者，生成 Whisper 的 prompt 和翻译用的术语表。
import { writeFileSync } from "node:fs";
import { join } from "node:path";
import { CLIPS_DIR, cutAudio, frameLoudness, LAB, readJson } from "./lib.mjs";

const STATION_NAMES = { TBS: "TBSラジオ", LFR: "ニッポン放送", QRR: "文化放送", FMJ: "J-WAVE", FMT: "TOKYO FM", INT: "interfm" };
const argv = process.argv.slice(2);
const only = argv.includes("--clips") ? argv[argv.indexOf("--clips") + 1].split(",") : null;
const clips = readJson(join(LAB, "clips.json")).filter((c) => !only || only.includes(c.name));
const weeklyCache = {};

async function programMeta(station, ft) {
  weeklyCache[station] ??= await (await fetch(`https://api.radiko.jp/program/v3/weekly/${station}.xml`)).text();
  const m = weeklyCache[station].match(new RegExp(`<prog [^>]*?ft="${ft}"[^>]*?>([\\s\\S]*?)</prog>`));
  const pick = (tag) => m?.[1].match(new RegExp(`<${tag}>([\\s\\S]*?)</${tag}>`))?.[1]?.trim() ?? "";
  return { title: pick("title"), pfm: pick("pfm") };
}

/** 出演者字段拆成人名：「マヂカルラブリー（野田クリスタル／村上）　ゲスト：…」这类写法。 */
function splitNames(pfm) {
  return [
    ...new Set(
      pfm
        .replace(/ゲスト[:：]/g, "、")
        .split(/[、，,／/　\s()（）]+/)
        .map((s) => s.trim())
        .filter((s) => s.length >= 2),
    ),
  ];
}

for (const clip of clips) {
  const raw = readJson(join(CLIPS_DIR, `${clip.raw}.json`));
  const meta = await programMeta(clip.station, clip.ft);
  const stationName = STATION_NAMES[clip.station] ?? clip.station;
  const file = join(CLIPS_DIR, `${clip.name}.m4a`);
  cutAudio(join(CLIPS_DIR, `${clip.raw}.m4a`), file, clip.cropStart, clip.cropDur);
  const loud = frameLoudness(file);
  const names = splitNames(meta.pfm);
  const info = {
    ...clip,
    stationName,
    title: meta.title,
    pfm: meta.pfm,
    startDate: new Date(Date.parse(raw.firstSegmentDate) + clip.cropStart * 1000).toISOString(),
    duration: loud.db.length * loud.frameSec,
    // Whisper 的 prompt 上限 224 tokens，这里控制在 150 字以内。
    prompt: `${stationName}「${meta.title}」。出演：${names.join("、")}。`.slice(0, 150),
    glossary: [{ ja: meta.title, zh: meta.title, note: "节目名" }, ...names.map((n) => ({ ja: n, zh: n, note: "出演者" }))],
  };
  writeFileSync(join(CLIPS_DIR, `${clip.name}.meta.json`), JSON.stringify(info, null, 2));
  console.log(`${clip.name}\t${info.duration.toFixed(1)}s\t${stationName}「${meta.title}」\t${info.startDate}\n  prompt: ${info.prompt}`);
}
