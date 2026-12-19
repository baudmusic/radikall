// 转写和翻译的 provider 配置。价格是 2026-12-15 从官网核对的。
// 硅基流动分国内站（.cn）和国际站（.com），key 不通用，模型目录也不同：
// Qwen3-ASR、SenseVoice、Hunyuan-MT 只在国内站；DeepSeek-V4.1-Flash 两边看 probe 结果。
import { join } from "node:path";
import { loadKeys, readJson, RESULTS_DIR } from "./lib.mjs";

const GROQ = "https://api.groq.com/openai/v1";
export const SF_CN = "https://api.siliconflow.cn/v1";
export const SF_COM = "https://api.siliconflow.com/v1";

// probe.mjs 跑过以后，按实测结果决定硅基流动用哪把 key、模型名、参数和有没有时间戳。
const probe = readJson(join(RESULTS_DIR, "probe.json"), {});
const keys = loadKeys();
const cnKey = probe.sf?.cn ?? "SILICONFLOW_CN_API_KEY";

const whisperParams = (prompt) => ({
  language: "ja",
  response_format: "verbose_json",
  "timestamp_granularities[]": ["segment"],
  temperature: "0",
  ...(prompt ? { prompt } : {}),
});

export const ASR = {
  "groq-turbo": {
    label: "Groq · whisper-large-v3-turbo",
    short: "Whisper turbo",
    base: GROQ,
    keyName: "GROQ_API_KEY",
    model: "whisper-large-v3-turbo",
    timestamps: true,
    price: { per: "hour", usd: 0.04 },
    params: whisperParams,
  },
  "groq-turbo-np": {
    label: "Groq · whisper-large-v3-turbo · 不带 prompt",
    short: "turbo 无 prompt",
    base: GROQ,
    keyName: "GROQ_API_KEY",
    model: "whisper-large-v3-turbo",
    timestamps: true,
    noPrompt: true,
    price: { per: "hour", usd: 0.04 },
    params: () => whisperParams(null),
  },
  "groq-v3": {
    label: "Groq · whisper-large-v3",
    short: "Whisper v3",
    base: GROQ,
    keyName: "GROQ_API_KEY",
    model: "whisper-large-v3",
    timestamps: true,
    price: { per: "hour", usd: 0.111 },
    params: whisperParams,
  },
  "groq-v3-np": {
    label: "Groq · whisper-large-v3 · 不带 prompt",
    short: "v3 无 prompt",
    base: GROQ,
    keyName: "GROQ_API_KEY",
    model: "whisper-large-v3",
    timestamps: true,
    noPrompt: true,
    price: { per: "hour", usd: 0.111 },
    params: () => whisperParams(null),
  },
  "sf-qwen3asr": {
    label: "硅基流动 · Qwen3-ASR-1.7B",
    short: "Qwen3-ASR",
    base: SF_CN,
    keyName: cnKey,
    model: probe.models?.qwen3asr ?? "Qwen/Qwen3-ASR-1.7B",
    timestamps: probe.qwen3asr?.timestamps === true,
    price: { per: "second", cny: 0.00022 },
    params: (prompt) => sfParams(probe.qwen3asr, prompt),
  },
  // ── 第二轮：统一停顿短段（8–15 s），只在硬切处重叠并删重复 ──
  "groq-turbo-s": {
    label: "Groq · turbo · 停顿短段（旧 prompt）",
    short: "turbo 短段",
    base: GROQ,
    keyName: "GROQ_API_KEY",
    model: "whisper-large-v3-turbo",
    timestamps: true,
    segmentation: "pause",
    promptMode: "static",
    price: { per: "hour", usd: 0.04 },
    params: whisperParams,
  },
  "groq-v3-s-ctx": {
    label: "Groq · v3 · 停顿短段 · 新 prompt",
    short: "v3 新 prompt",
    base: GROQ,
    keyName: "GROQ_API_KEY",
    model: "whisper-large-v3",
    timestamps: true,
    segmentation: "pause",
    promptMode: "ctx",
    price: { per: "hour", usd: 0.111 },
    params: whisperParams,
  },
  "sf-qwen3asr-s": {
    label: "硅基流动 · Qwen3-ASR · 停顿短段 8–15 s",
    short: "Qwen3 短段",
    base: SF_CN,
    keyName: cnKey,
    model: probe.models?.qwen3asr ?? "Qwen/Qwen3-ASR-1.7B",
    timestamps: false,
    segmentation: "pause",
    promptMode: "static",
    price: { per: "second", cny: 0.00022 },
    params: (prompt) => sfParams(probe.qwen3asr, prompt),
  },
  "sf-qwen3asr-s-ctx": {
    label: "硅基流动 · Qwen3-ASR · 停顿短段 · 新 prompt",
    short: "Qwen3 新 prompt",
    base: SF_CN,
    keyName: cnKey,
    model: probe.models?.qwen3asr ?? "Qwen/Qwen3-ASR-1.7B",
    timestamps: false,
    segmentation: "pause",
    promptMode: "ctx",
    price: { per: "second", cny: 0.00022 },
    params: (prompt) => sfParams(probe.qwen3asr, prompt),
  },
  "sf-sensevoice": {
    label: "硅基流动 · SenseVoiceSmall",
    short: "SenseVoice",
    base: SF_CN,
    keyName: cnKey,
    model: "FunAudioLLM/SenseVoiceSmall",
    timestamps: probe.sensevoice?.timestamps === true,
    concurrency: 4, // 免费模型单次要 15–50 s，顺序发太慢

    price: { per: "second", cny: 0 },
    params: (prompt) => sfParams(probe.sensevoice, prompt),
  },
};

/** 硅基流动的转写接口接受哪些参数由 probe 实测决定；接受的才带。 */
function sfParams(result, prompt) {
  const p = {};
  if (result?.accepts?.language) p.language = "ja";
  if (result?.accepts?.prompt && prompt) p.prompt = prompt;
  if (result?.timestamps) {
    p.response_format = "verbose_json";
    p["timestamp_granularities[]"] = ["segment"];
  }
  return p;
}

const ds = probe.deepseek ?? { base: SF_COM, keyName: "SILICONFLOW_API_KEY", model: "deepseek-ai/DeepSeek-V4.1-Flash" };

export const TRANSLATORS = {
  "sf-deepseek": {
    label: `硅基流动${ds.base === SF_COM ? "国际站" : ""} · ${ds.model.split("/").pop()}`,
    short: "DeepSeek",
    base: ds.base,
    keyName: ds.keyName,
    model: ds.model,
    extra: probe.chatExtra?.["sf-deepseek"] ?? { enable_thinking: false },
    price: ds.price ?? null,
    concurrency: 3,
  },
  "sf-hunyuan": {
    label: "硅基流动 · Hunyuan-MT-7B（免费）",
    short: "Hunyuan-MT",
    base: SF_CN,
    keyName: cnKey,
    model: "tencent/Hunyuan-MT-7B",
    extra: {},
    price: { inCnyPerM: 0, outCnyPerM: 0 },
    concurrency: 3,
  },
  "groq-qwen": {
    label: `Groq · ${(probe.models?.groqChat ?? "qwen/qwen3.8-27b").split("/").pop()}`,
    short: "Groq Qwen",
    base: GROQ,
    keyName: "GROQ_API_KEY",
    model: probe.models?.groqChat ?? "qwen/qwen3.8-27b",
    extra: probe.chatExtra?.["groq-qwen"] ?? { reasoning_effort: "none" },
    price: null,
    concurrency: 1,
  },
  // 硅基流动国际站没余额时的对照：推理模型，思考关不掉，只能调到 low。
  "groq-gptoss": {
    label: "Groq · gpt-oss-120b（推理 low）",
    short: "gpt-oss",
    base: GROQ,
    keyName: "GROQ_API_KEY",
    model: "openai/gpt-oss-120b",
    extra: { reasoning_effort: "low", include_reasoning: false },
    price: null,
    concurrency: 1,
  },
};

/** 有 key 的才跑；国内站 key 没填时，硅基流动的转写和 Hunyuan-MT 跳过。 */
export const available = (p) => Boolean(keys[p.keyName]) && !(probe.unavailable ?? []).includes(p.model);
