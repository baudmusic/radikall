/**
 * 字幕（beta）的设置：开关（默认关）和硅基流动国内站的 key。只存在这台设备的 localStorage，不经过 Radikall 的服务器。
 * 设置页和播放页都读它，用 useSyncExternalStore 保持同步。
 */
import { useSyncExternalStore } from "react";

/** 「高级：自定义」里的一家 OpenAI 兼容接口。Base URL 和模型都填了才算启用，key 可以空（本机或内网的服务）。 */
export interface CustomEndpoint {
  baseUrl: string;
  apiKey: string;
  model: string;
}

export type SubtitleTextSize = "small" | "medium" | "large";

export interface SubtitleSettings {
  enabled: boolean;
  /** 硅基流动国内站的 key（默认的转写和翻译都用它）。 */
  apiKey: string;
  /** 显示日文原文（关掉只显示中文）。 */
  showJapanese: boolean;
  textSize: SubtitleTextSize;
  /** 高级：自定义转写（填了就不用硅基流动的 Qwen3-ASR）。 */
  customAsr: CustomEndpoint;
  /** 高级：自定义翻译（填了就不用硅基流动的 DeepSeek）。 */
  customMt: CustomEndpoint;
}

const STORAGE_KEY = "radikall.subtitles.v1";
const EMPTY_ENDPOINT: CustomEndpoint = { baseUrl: "", apiKey: "", model: "" };
const DEFAULTS: SubtitleSettings = { enabled: false, apiKey: "", showJapanese: true, textSize: "medium", customAsr: EMPTY_ENDPOINT, customMt: EMPTY_ENDPOINT };

function loadEndpoint(value: unknown): CustomEndpoint {
  const v = (value ?? {}) as Partial<CustomEndpoint>;
  const text = (x: unknown) => (typeof x === "string" ? x : "");
  return { baseUrl: text(v.baseUrl), apiKey: text(v.apiKey), model: text(v.model) };
}

function load(): SubtitleSettings {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (raw == null) return DEFAULTS;
    const parsed = JSON.parse(raw) as Partial<SubtitleSettings>;
    return {
      enabled: parsed.enabled === true,
      apiKey: typeof parsed.apiKey === "string" ? parsed.apiKey : "",
      showJapanese: parsed.showJapanese !== false,
      textSize: parsed.textSize === "small" || parsed.textSize === "large" ? parsed.textSize : "medium",
      customAsr: loadEndpoint(parsed.customAsr),
      customMt: loadEndpoint(parsed.customMt),
    };
  } catch {
    return DEFAULTS;
  }
}

let state: SubtitleSettings = typeof window === "undefined" ? DEFAULTS : load();
const listeners = new Set<() => void>();

export function getSubtitleSettings(): SubtitleSettings {
  return state;
}

export function updateSubtitleSettings(patch: Partial<SubtitleSettings>): void {
  state = { ...state, ...patch };
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(state));
  } catch {
    // 存不下（隐私模式等）时只在这次打开的页面里生效。
  }
  for (const listener of listeners) listener();
}

function subscribe(listener: () => void): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

export function useSubtitleSettings(): SubtitleSettings {
  return useSyncExternalStore(subscribe, getSubtitleSettings, getSubtitleSettings);
}
