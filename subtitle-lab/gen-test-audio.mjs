// 设置页「测试」按钮用的 5 秒日语音频（spec 第 8 节）：用硅基流动国内站的 CosyVoice2 合成，
// ffmpeg 转成和字幕引擎送转写时一样的 m4a（AAC-LC 单声道），再用 Qwen3-ASR 转一遍确认听得清。
// 不用广播录音（有版权）。用法：node gen-test-audio.mjs
import { readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { ffmpeg, LAB, loadKeys, OUT } from "./lib.mjs";

const TEXT = "こんばんは。ラジオの字幕のテストです。今夜もよろしくお願いします。";
const key = loadKeys().SILICONFLOW_CN_API_KEY;
if (!key) throw new Error("keys.env 里没有 SILICONFLOW_CN_API_KEY");

const res = await fetch("https://api.siliconflow.cn/v1/audio/speech", {
  method: "POST",
  headers: { Authorization: `Bearer ${key}`, "Content-Type": "application/json" },
  body: JSON.stringify({
    model: "FunAudioLLM/CosyVoice2-0.5B",
    input: TEXT,
    voice: "FunAudioLLM/CosyVoice2-0.5B:anna",
    response_format: "mp3",
    sample_rate: 32000,
    stream: false,
  }),
});
if (!res.ok) throw new Error(`合成 HTTP ${res.status} ${(await res.text()).slice(0, 300)}`);
const mp3 = join(OUT, "test-ja.mp3");
writeFileSync(mp3, Buffer.from(await res.arrayBuffer()));

const m4a = join(LAB, "..", "webApp", "public", "subtitles", "test-ja.m4a");
ffmpeg(["-i", mp3, "-ac", "1", "-ar", "24000", "-c:a", "aac", "-b:a", "40k", "-movflags", "+faststart", m4a]);
const bytes = readFileSync(m4a);
const dur = ffmpeg(["-i", m4a, "-f", "null", "-"]).toString();
void dur;

const form = new FormData();
form.append("file", new Blob([bytes], { type: "audio/mp4" }), "test-ja.m4a");
form.append("model", "Qwen/Qwen3-ASR-1.7B");
form.append("language", "ja");
const t0 = performance.now();
const asr = await fetch("https://api.siliconflow.cn/v1/audio/transcriptions", { method: "POST", headers: { Authorization: `Bearer ${key}` }, body: form });
const text = asr.ok ? (await asr.json()).text : `HTTP ${asr.status} ${(await asr.text()).slice(0, 200)}`;
console.log(`写到 ${m4a}（${bytes.length} 字节）`);
console.log(`原文：${TEXT}`);
console.log(`转写：${text}（${Math.round(performance.now() - t0)} ms）`);
