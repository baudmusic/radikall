/**
 * 一个地区一天的节目表：一次请求拿到所有电台，由浏览器直接向 radiko 要（约 150 KB，不经 Worker）。
 * 一天从早上 5 点算到第二天 5 点；有前 8 天到后 6 天的。
 */
import { isOffAirTitle } from "../nowPlaying/time";
import { parseTokyoCompactTimestamp } from "../broadcastDay";
import type { ProgramEntry } from "../types";
import { decodeXmlText } from "./programXml";
import { narrowAlphanumerics } from "./text";

export interface DayProgram extends ProgramEntry {
  /** 从早上 5 点算起的第几分钟。 */
  from: number;
  to: number;
  /** 停播时段的占位。 */
  offAir: boolean;
  /** radiko 标的类型编号：什么节目（P007……）、谁在说（C009……）。没标的为空。 */
  typeCode: string;
  hostCode: string;
}

/** 电台 → 这一天的节目，按开始时间排好。 */
export type AreaDay = ReadonlyMap<string, readonly DayProgram[]>;

export const DAY_MINUTES = 24 * 60;

const TIMEOUT_MS = 15_000;
/** 今天和以后的节目可能临时改动。 */
const FRESH_MS = 30 * 60_000;
/** 翻看过的留这么多份（一份约 500 档），再多就把最早的丢掉。「按类型找节目」一次要八份。 */
const MAX_KEPT = 16;

const kept = new Map<string, { at: number; day: AreaDay }>();
const running = new Map<string, Promise<AreaDay>>();

const keyOf = (areaId: string, dayKey: string) => `${areaId}|${dayKey}`;

/** 手上已经有的，不发请求；过了时效的也先给，免得画面空一下。 */
export function peekAreaDay(areaId: string, dayKey: string): AreaDay | null {
  return kept.get(keyOf(areaId, dayKey))?.day ?? null;
}

export function fetchAreaDay(areaId: string, dayKey: string): Promise<AreaDay> {
  const key = keyOf(areaId, dayKey);
  const known = kept.get(key);
  if (known != null && Date.now() - known.at < FRESH_MS) return Promise.resolve(known.day);
  const pending = running.get(key);
  if (pending != null) return pending;
  const task = load(areaId, dayKey).then((day) => {
    kept.delete(key);
    kept.set(key, { at: Date.now(), day });
    for (const old of [...kept.keys()].slice(0, Math.max(0, kept.size - MAX_KEPT))) kept.delete(old);
    return day;
  }).finally(() => running.delete(key));
  running.set(key, task);
  return task;
}

async function load(areaId: string, dayKey: string): Promise<AreaDay> {
  const controller = new AbortController();
  const timer = window.setTimeout(() => controller.abort(), TIMEOUT_MS);
  try {
    const response = await fetch(`https://radiko.jp/v3/program/date/${dayKey}/${areaId}.xml`, { signal: controller.signal, credentials: "omit" });
    if (!response.ok) throw new Error(`节目表 ${response.status}`);
    return parseAreaDay(await response.text(), dayKey);
  } finally {
    window.clearTimeout(timer);
  }
}

/** 整份有 900 多 KB，大半是简介：只挑表格用得到的几项，不整份解析。 */
export function parseAreaDay(xml: string, dayKey: string): AreaDay {
  const dayStart = parseTokyoCompactTimestamp(`${dayKey}050000`) ?? 0;
  const minuteOf = (stamp: string) => Math.round(((parseTokyoCompactTimestamp(stamp) ?? dayStart) - dayStart) / 60_000);
  const day = new Map<string, DayProgram[]>();
  for (const block of xml.split("<station id=\"").slice(1)) {
    const stationId = block.slice(0, block.indexOf("\""));
    const programs: DayProgram[] = [];
    for (const item of block.split("<prog ").slice(1)) {
      const head = item.slice(0, item.indexOf(">"));
      const startAt = /\bft="(\d{14})"/u.exec(head)?.[1];
      const endAt = /\bto="(\d{14})"/u.exec(head)?.[1];
      if (startAt == null || endAt == null) continue;
      const from = Math.max(0, minuteOf(startAt));
      const to = Math.min(DAY_MINUTES, minuteOf(endAt));
      if (to <= from) continue;
      const title = tidy(tag(item, "title"));
      programs.push({
        stationId, title, performer: performerOf(item), startAt, endAt,
        imageUrl: tag(item, "img") || null, description: "", info: null, url: null,
        timefreeAvailable: (tag(item, "ts_in_ng") || "0") === "0",
        from, to, offAir: isOffAirTitle(title),
        typeCode: codeOf(item, "program"), hostCode: codeOf(item, "personality"),
      });
    }
    if (programs.length > 0) day.set(stationId, programs.sort((a, b) => a.from - b.from));
  }
  return day;
}

/** 有的台没有主持人时写一个「-」。 */
function performerOf(item: string): string | null {
  const name = tidy(tag(item, "pfm"));
  return /[^\s\-－―]/u.test(name) ? name : null;
}

/** <genre> 里的 <program id="P007">、<personality id="C009">。 */
function codeOf(item: string, name: string): string {
  const mark = `<${name} id="`;
  const at = item.indexOf(mark);
  return at < 0 ? "" : item.slice(at + mark.length, item.indexOf("\"", at + mark.length));
}

function tag(xml: string, name: string): string {
  const open = xml.indexOf(`<${name}>`);
  const close = open < 0 ? -1 : xml.indexOf(`</${name}>`, open);
  return close < 0 ? "" : xml.slice(open + name.length + 2, close).trim();
}

const tidy = (text: string): string => narrowAlphanumerics(decodeXmlText(text)).replace(/[\s\u3000]+/gu, " ").trim();
