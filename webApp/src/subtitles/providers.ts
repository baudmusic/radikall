/**
 * 转写和翻译各用哪家（spec 第 2 节）：默认硅基流动国内站、模型固定，用户只填一把 key；
 * 设置页「高级：自定义」填了 Base URL 和模型，就换成那一家的 OpenAI 兼容接口（转写、翻译各自独立）。
 * 这个文件在主包里（设置页、播放页都要判断能不能打开字幕），请求代码在字幕引擎的 chunk 里。
 */
import { normalizeKey } from "./keyFormat";
import type { CustomEndpoint, SubtitleSettings } from "./settings";

export const SF_BASE = "https://api.siliconflow.cn/v1";
export const SF_INTL_BASE = "https://api.siliconflow.com/v1";
export const ASR_MODEL = "Qwen/Qwen3-ASR-1.7B";
export const MT_MODEL = "deepseek-ai/DeepSeek-V4.1-Flash";

export interface Provider {
  /** 用户自定义的接口（不是硅基流动国内站的默认组合）：请求里不带硅基流动专有的参数，诊断里不按硅基流动的价格估算。 */
  custom: boolean;
  baseUrl: string;
  /** 空串表示不带 Authorization（本机或内网的服务）。 */
  apiKey: string;
  model: string;
}

/** 去掉结尾的斜杠；顺手去掉误粘进来的 /chat/completions、/audio/transcriptions、/models。 */
export function normalizeBaseUrl(raw: string): string {
  return raw
    .trim()
    .replace(/\/+(chat\/completions|audio\/transcriptions|models)\/*$/i, "")
    .replace(/\/+$/, "");
}

export function customReady(endpoint: CustomEndpoint): boolean {
  return /^https?:\/\/\S+$/i.test(normalizeBaseUrl(endpoint.baseUrl)) && endpoint.model.trim() !== "";
}

function customProvider(endpoint: CustomEndpoint): Provider {
  return { custom: true, baseUrl: normalizeBaseUrl(endpoint.baseUrl), apiKey: normalizeKey(endpoint.apiKey), model: endpoint.model.trim() };
}

/** 转写、翻译各自的服务；缺 key 的那一项是 null（这时不能打开字幕）。 */
export function resolveProviders(settings: SubtitleSettings): { asr: Provider | null; mt: Provider | null } {
  const sfKey = normalizeKey(settings.apiKey);
  const pick = (endpoint: CustomEndpoint, model: string): Provider | null =>
    customReady(endpoint) ? customProvider(endpoint) : sfKey !== "" ? { custom: false, baseUrl: SF_BASE, apiKey: sfKey, model } : null;
  return { asr: pick(settings.customAsr, ASR_MODEL), mt: pick(settings.customMt, MT_MODEL) };
}

export function subtitlesReady(settings: SubtitleSettings): boolean {
  const { asr, mt } = resolveProviders(settings);
  return asr != null && mt != null;
}

/** 诊断报告里的一行：用的哪家、哪个模型（不含 key）。 */
export function providerLabel(provider: Provider): string {
  if (!provider.custom) return `硅基流动国内站 ${provider.model}`;
  let host = provider.baseUrl;
  try {
    host = new URL(provider.baseUrl).host;
  } catch {
    // 不是合法地址就原样显示。
  }
  return `自定义 ${host} ${provider.model}`;
}
