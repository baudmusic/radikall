/**
 * 页面文字的翻译：排队、限速、记住译过的。时间轴、节目详情、人物简介、每一期的介绍、读全文共用。
 *
 * - 同时最多两个请求，用户点的先走；开着字幕时自动翻的只占一个。字幕永远先走（turn.ts）：自动翻的要等字幕攒够一分钟。
 * - 限速、断网时自动翻的停一会儿再试，页面上照旧显示日文，不报错；用户点的才说明原因。
 * - 译文里有原文没有的名字、作品、数字就不用（prompts.ts 的 invented），再翻一次还是这样就显示日文。
 * - 译文记在这台设备上，同一段文字不翻第二遍。字幕和逐字稿不走这里，不存盘。
 */
import type { Provider } from "../subtitles/providers";
import { recordChat } from "../subtitles/usage";
import type { LanguageCode } from "../types";
import { BATCH, buildPrompt, invented, maxTokens, parseLines, type TextFormat } from "./prompts";
import { subtitlesNeedTurn, subtitlesRunning } from "./turn";

export type TranslateProblem = "key" | "balance" | "limit" | "rejected" | "network" | "other";

export interface Wanted {
  provider: Provider;
  format: TextFormat;
  language: LanguageCode;
  /** 哪档节目、哪个人，写进提示词。 */
  context: string;
  sources: readonly string[];
  /** 用户点了才翻的：排在自动翻的前面，出错时告诉他。 */
  tapped: boolean;
}

interface Job extends Omit<Wanted, "sources"> {
  sources: string[];
  /** 还有几处要用；离开了页面、还没开始翻的就不翻了。 */
  refs: number;
  running: boolean;
  attempts: number;
  since: number;
}

const STORAGE_KEY = "radikall.translations.v1";
/** 存的译文总共这么多字，超过时先删最久没用到的。 */
const MAX_CHARS = 300_000;
const DAY_MS = 86_400_000;
/** 自动翻的要等字幕领先这么多；用户点的只在下一句字幕都没翻好时才等，也不会等太久。 */
const SUBTITLE_LEAD_MS = 60_000;
const TAPPED_LEAD_MS = 10_000;
const TAPPED_WAIT_MS = 5_000;
const CHECK_MS = 1_200;
const PAUSE_MS = 30_000;
const MAX_ATTEMPTS = 3;
/** 提示词改过以后，以前记下的译文不再用。 */
const EDITION = "3";
const TEMPERATURE = 0.1;

/** 译文，和最后一次用到是哪一天。 */
const texts = new Map<string, { text: string; day: number }>();
const failed = new Set<string>();
const jobs: Job[] = [];
const listeners = new Set<() => void>();
let loaded = false;
let version = 0;
let pausedUntil = 0;
/** 这把 key 不能用（无效、没余额）：换掉之前不再自动请求。 */
let blocked: string | null = null;
let timer = 0;
let saveTimer = 0;
let onProblem: ((problem: TranslateProblem) => void) | null = null;

const today = () => Math.floor(Date.now() / DAY_MS);

/** 53 位的字符串散列（cyrb53）：只用来认同一段文字，不用来保密。 */
function hash(text: string): string {
  let a = 0xdeadbeef;
  let b = 0x41c6ce57;
  for (let i = 0; i < text.length; i++) {
    const code = text.charCodeAt(i);
    a = Math.imul(a ^ code, 2654435761);
    b = Math.imul(b ^ code, 1597334677);
  }
  a = Math.imul(a ^ (a >>> 16), 2246822507) ^ Math.imul(b ^ (b >>> 13), 3266489909);
  b = Math.imul(b ^ (b >>> 16), 2246822507) ^ Math.imul(a ^ (a >>> 13), 3266489909);
  return (4294967296 * (2097151 & b) + (a >>> 0)).toString(36);
}

const keyOf = (format: TextFormat, language: LanguageCode, source: string) => `${EDITION}|${language}|${format}|${hash(source)}`;
const providerKey = (provider: Provider) => `${provider.baseUrl}|${provider.model}|${provider.apiKey}`;

function load(): void {
  if (loaded) return;
  loaded = true;
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    const saved = raw == null ? {} : (JSON.parse(raw) as Record<string, [string, number]>);
    for (const [key, [text, day]] of Object.entries(saved)) {
      if (key.startsWith(`${EDITION}|`) && typeof text === "string" && typeof day === "number") texts.set(key, { text, day });
    }
  } catch {
    // 读不出来就当没有，重新翻。
  }
}

function save(): void {
  window.clearTimeout(saveTimer);
  saveTimer = window.setTimeout(() => {
    let total = 0;
    const kept: Record<string, [string, number]> = {};
    for (const [key, { text, day }] of [...texts].sort((x, y) => y[1].day - x[1].day)) {
      total += text.length + key.length;
      if (total > MAX_CHARS) break;
      kept[key] = [text, day];
    }
    try {
      window.localStorage.setItem(STORAGE_KEY, JSON.stringify(kept));
    } catch {
      // 存不下时只在这次打开的页面里记着。
    }
  }, 800);
}

function changed(): void {
  version++;
  for (const listener of listeners) listener();
}

export function subscribeTexts(listener: () => void): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

export const textsVersion = (): number => version;

/** 译文；还没翻的是 undefined。 */
export function textFor(format: TextFormat, language: LanguageCode, source: string): string | undefined {
  load();
  const entry = texts.get(keyOf(format, language, source));
  if (entry == null) return undefined;
  if (entry.day !== today()) {
    entry.day = today();
    save();
  }
  return entry.text;
}

export const textFailed = (format: TextFormat, language: LanguageCode, source: string): boolean => failed.has(keyOf(format, language, source));

export function onTranslateProblem(handler: ((problem: TranslateProblem) => void) | null): void {
  onProblem = handler;
}

/** 清掉这台设备上记的译文（设置里的「清除缓存」）。 */
export function clearTexts(): void {
  load();
  texts.clear();
  failed.clear();
  window.clearTimeout(saveTimer);
  try {
    window.localStorage.removeItem(STORAGE_KEY);
  } catch {
    // 删不掉就算了。
  }
  changed();
}

/** 要这几段的译文。返回「不要了」：还没开始翻的就不翻了，已经在翻的翻完记下来。 */
export function wantTexts(wanted: Wanted): () => void {
  load();
  const { format, language, provider } = wanted;
  if (wanted.tapped) {
    // 用户又点了一次：之前没翻成的、停下来的都重来。
    for (const source of wanted.sources) failed.delete(keyOf(format, language, source));
    blocked = null;
    pausedUntil = 0;
  }
  if (blocked != null && blocked !== providerKey(provider)) {
    blocked = null;
    failed.clear();
  }
  const missing = [...new Set(wanted.sources)].filter((source) => {
    const key = keyOf(format, language, source);
    return source.trim() !== "" && !texts.has(key) && !failed.has(key);
  });
  const mine: Job[] = [];
  const rest = missing.filter((source) => {
    const same = jobs.find((job) => job.format === format && job.language === language && job.sources.includes(source));
    if (same == null) return true;
    if (!mine.includes(same)) {
      same.refs++;
      same.tapped ||= wanted.tapped;
      mine.push(same);
    }
    return false;
  });
  const { items, chars } = BATCH[format];
  let batch: string[] = [];
  let size = 0;
  const flush = () => {
    if (batch.length === 0) return;
    const job: Job = { ...wanted, sources: batch, refs: 1, running: false, attempts: 0, since: Date.now() };
    jobs.push(job);
    mine.push(job);
    batch = [];
    size = 0;
  };
  for (const source of rest) {
    if (batch.length >= items || (size > 0 && size + source.length > chars)) flush();
    batch.push(source);
    size += source.length;
  }
  flush();
  pump();
  let released = false;
  return () => {
    if (released) return;
    released = true;
    for (const job of mine) {
      job.refs--;
      if (job.refs <= 0 && !job.running) drop(job);
    }
  };
}

function drop(job: Job): void {
  const index = jobs.indexOf(job);
  if (index >= 0) jobs.splice(index, 1);
}

function later(ms: number): void {
  window.clearTimeout(timer);
  timer = window.setTimeout(pump, ms);
}

function pump(): void {
  const now = Date.now();
  const tapped = jobs.find((job) => job.tapped && !job.running);
  if (tapped != null && jobs.filter((job) => job.running).length < 2) {
    if (subtitlesNeedTurn(TAPPED_LEAD_MS) && now - tapped.since < TAPPED_WAIT_MS) later(CHECK_MS);
    else void run(tapped);
  }
  const auto = jobs.find((job) => !job.tapped && !job.running);
  if (auto == null || jobs.filter((job) => job.running).length >= (subtitlesRunning() ? 1 : 2)) return;
  if (blocked === providerKey(auto.provider)) {
    fail(auto);
    pump();
  } else if (now < pausedUntil) {
    later(pausedUntil - now + 50);
  } else if (subtitlesNeedTurn(SUBTITLE_LEAD_MS)) {
    later(CHECK_MS);
  } else {
    void run(auto);
    if (jobs.some((job) => !job.running)) pump();
  }
}

/** 这几段不翻了：页面照旧显示日文，用户可以再点一次。 */
function fail(job: Job): void {
  drop(job);
  for (const source of job.sources) failed.add(keyOf(job.format, job.language, source));
  changed();
}

function problemOf(status: number): TranslateProblem {
  if (status === 401 || status === 403) return "key";
  if (status === 402) return "balance";
  if (status === 429) return "limit";
  if (status === 0) return "network";
  return status >= 400 && status < 500 ? "rejected" : "other";
}

async function run(job: Job): Promise<void> {
  job.running = true;
  job.attempts++;
  const { format, language, provider } = job;
  const batch = [...job.sources];
  const apply = (content: string, complete: boolean) => {
    let added = false;
    for (const [n, text] of parseLines(content, batch.length, complete)) {
      const key = keyOf(format, language, batch[n - 1]);
      if (texts.has(key)) continue;
      if (invented(batch[n - 1] + job.context, text)) continue;
      texts.set(key, { text, day: today() });
      added = true;
    }
    if (!added) return;
    save();
    changed();
  };
  try {
    // 请求代码和字幕引擎共用，单独一个 chunk。
    const { streamChat } = await import("../subtitles/engine/siliconflow");
    const result = await streamChat(provider, buildPrompt(format, language, job.context, batch), maxTokens(batch), (content) => apply(content, false), undefined, job.tapped ? 3 : 1, TEMPERATURE);
    recordChat(provider.custom, result.usage);
    apply(result.content, true);
    job.sources = batch.filter((source) => !texts.has(keyOf(format, language, source)));
    job.running = false;
    // 少译了几段、或者有编造的：只补一次。
    if (job.sources.length === 0) drop(job);
    else if (job.attempts >= 2) fail(job);
  } catch (error) {
    job.running = false;
    const problem = problemOf((error as { status?: number }).status ?? 0);
    if (problem === "key" || problem === "balance") blocked = providerKey(provider);
    if (job.tapped) {
      fail(job);
      onProblem?.(problem);
    } else if (problem === "key" || problem === "balance" || problem === "rejected" || job.attempts >= MAX_ATTEMPTS) {
      fail(job);
    } else {
      pausedUntil = Date.now() + PAUSE_MS * job.attempts;
    }
  }
  if (job.refs <= 0) drop(job);
  pump();
}
