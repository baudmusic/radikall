/**
 * 字幕花了多少（设置页显示）：每次转写、翻译完按返回的用量记一笔，按硅基流动国内站的公开价格估算（spec 第 2 节，12-15 核对）。
 * 只存在这台设备的 localStorage。硅基流动查余额的接口（/v1/user/info）12-20 已经停用（410），只能自己记；以控制台账单为准。
 * 自定义服务（高级）的用量单独记，不估算费用。
 */
import { useSyncExternalStore } from "react";

const STORAGE_KEY = "radikall.subtitles.usage.v1";

/** Qwen/Qwen3-ASR-1.7B：每秒音频 ¥0.00022。 */
export const ASR_YUAN_PER_SEC = 0.00022;
/** deepseek-ai/DeepSeek-V4.1-Flash：每百万 tokens 输入 ¥2、缓存命中 ¥0.04、输出 ¥8；北京时间 2:00–8:00 半价。 */
export const MT_YUAN_PER_M = { input: 2, cacheHit: 0.04, output: 8 };

export interface UsageBucket {
  /** 送硅基流动转写的音频秒数。 */
  asrSec: number;
  /** 硅基流动翻译的 tokens（输入里有多少是缓存命中）。 */
  inTok: number;
  cacheTok: number;
  outTok: number;
  /** 上面这些按价格估算的金额（元）。 */
  yuan: number;
  /** 自定义服务（不估算费用）。 */
  customAsrSec: number;
  customTok: number;
}

interface UsageStore {
  /** 从什么时候开始记（毫秒）。 */
  since: number;
  /** 按本机的年月（"2026-12"）分桶。 */
  months: Record<string, UsageBucket>;
}

export interface ChatUsage {
  prompt_tokens?: number;
  completion_tokens?: number;
  prompt_cache_hit_tokens?: number;
}

const emptyBucket = (): UsageBucket => ({ asrSec: 0, inTok: 0, cacheTok: 0, outTok: 0, yuan: 0, customAsrSec: 0, customTok: 0 });

function load(): UsageStore | null {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (raw == null) return null;
    const parsed = JSON.parse(raw) as UsageStore;
    return typeof parsed.since === "number" && parsed.months != null ? parsed : null;
  } catch {
    return null;
  }
}

let version = 0;
const listeners = new Set<() => void>();

function notify(): void {
  version++;
  for (const listener of listeners) listener();
}

function update(at: number, change: (bucket: UsageBucket) => void): void {
  const store = load() ?? { since: at, months: {} };
  const month = monthKey(at);
  const bucket = { ...emptyBucket(), ...store.months[month] };
  change(bucket);
  store.months[month] = bucket;
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(store));
  } catch {
    // 存不下（隐私模式等）就不记了。
  }
  notify();
}

export function monthKey(at: number): string {
  const date = new Date(at);
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, "0")}`;
}

/** 北京时间 2:00–8:00 翻译半价。 */
function nightDiscount(at: number): number {
  const beijingHour = new Date(at + 8 * 3600_000).getUTCHours();
  return beijingHour >= 2 && beijingHour < 8 ? 0.5 : 1;
}

export function chatYuan(usage: ChatUsage, at: number): number {
  const input = usage.prompt_tokens ?? 0;
  const cache = Math.min(input, usage.prompt_cache_hit_tokens ?? 0);
  const output = usage.completion_tokens ?? 0;
  const yuan = ((input - cache) * MT_YUAN_PER_M.input + cache * MT_YUAN_PER_M.cacheHit + output * MT_YUAN_PER_M.output) / 1e6;
  return yuan * nightDiscount(at);
}

/** 转写完一段记一笔（seconds 是送去转写的音频长度）。 */
export function recordAsr(custom: boolean, seconds: number, at: number = Date.now()): void {
  if (!(seconds > 0)) return;
  update(at, (bucket) => {
    if (custom) {
      bucket.customAsrSec += seconds;
    } else {
      bucket.asrSec += seconds;
      bucket.yuan += seconds * ASR_YUAN_PER_SEC;
    }
  });
}

/** 翻译完一批记一笔（usage 是接口返回的用量；自定义服务常常不返回，就只能不记）。 */
export function recordChat(custom: boolean, usage: ChatUsage | null, at: number = Date.now()): void {
  if (usage == null) return;
  update(at, (bucket) => {
    if (custom) {
      bucket.customTok += (usage.prompt_tokens ?? 0) + (usage.completion_tokens ?? 0);
    } else {
      bucket.inTok += usage.prompt_tokens ?? 0;
      bucket.cacheTok += usage.prompt_cache_hit_tokens ?? 0;
      bucket.outTok += usage.completion_tokens ?? 0;
      bucket.yuan += chatYuan(usage, at);
    }
  });
}

export function resetUsage(): void {
  try {
    window.localStorage.removeItem(STORAGE_KEY);
  } catch {
    // 删不掉就算了。
  }
  notify();
}

export interface UsageSummary {
  since: number | null;
  thisMonth: UsageBucket;
  total: UsageBucket;
}

export function readUsage(now: number = Date.now()): UsageSummary {
  const store = load();
  const total = emptyBucket();
  for (const bucket of Object.values(store?.months ?? {})) {
    for (const key of Object.keys(total) as (keyof UsageBucket)[]) total[key] += bucket[key] ?? 0;
  }
  return { since: store?.since ?? null, thisMonth: { ...emptyBucket(), ...store?.months[monthKey(now)] }, total };
}

function subscribe(listener: () => void): () => void {
  listeners.add(listener);
  // 另一个标签页里记的账也要跟着变。
  const onStorage = (event: StorageEvent) => {
    if (event.key === STORAGE_KEY) notify();
  };
  window.addEventListener("storage", onStorage);
  return () => {
    listeners.delete(listener);
    window.removeEventListener("storage", onStorage);
  };
}

/** 设置页用：用量一变就重新渲染。 */
export function useUsage(): UsageSummary {
  const current = useSyncExternalStore(subscribe, () => version, () => version);
  void current;
  return readUsage();
}
