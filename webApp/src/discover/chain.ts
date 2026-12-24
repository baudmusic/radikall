import { isReplayableAt } from "../broadcastDay";
import type { ProgramEntry } from "../types";
import { talkMillis, type Topic, type TopicTalk } from "./topics";

/**
 * 连着听：一个话题里能回听的那几档，从早到晚一段接一段放，自动换台。
 * 一段放到结尾就接下一段（App.tsx）；自己拖到别处、改放别的、点「留在这一档」就不再接着换。
 */
export interface Chain {
  topic: Topic;
  /** 哪一天的广播。 */
  dayKey: string;
  items: readonly TopicTalk[];
  index: number;
  /** 这一档里的第几段。 */
  part: number;
}

/** 能放的：还在回听期、radiko 没标记不能回听、这个台我们有。 */
export const playableTalks = (topic: Topic, now: number, known: (stationId: string) => boolean): TopicTalk[] =>
  topic.talks.filter((talk) => known(talk.stationId) && isReplayableAt(talk, now));

export const talkProgram = (talk: TopicTalk): ProgramEntry => ({
  stationId: talk.stationId,
  title: talk.title,
  description: "",
  performer: talk.performer || null,
  startAt: talk.startAt,
  endAt: talk.endAt,
  info: null,
  imageUrl: talk.imageUrl,
  url: null,
  timefreeAvailable: talk.timefreeAvailable,
});

/** 正在放的是不是这一档。 */
export const plays = (talk: TopicTalk, program: { stationId: string; startAt: string } | null | undefined): boolean =>
  program != null && program.stationId === talk.stationId && program.startAt === talk.startAt;

/** 播到这一档的第几毫秒（几段加起来算），和后面还剩多少。 */
export function chainProgress(chain: Chain, positionMillis: number): { elapsed: number; total: number; restCount: number; restMillis: number } {
  const talk = chain.items[chain.index];
  const total = talkMillis(talk);
  const before = talk.parts.slice(0, chain.part).reduce((sum, part) => sum + part.end - part.start, 0);
  const part = talk.parts[chain.part];
  const elapsed = before + Math.min(Math.max(positionMillis - part.start, 0), part.end - part.start);
  const rest = chain.items.slice(chain.index + 1);
  return { elapsed, total, restCount: rest.length, restMillis: total - elapsed + rest.reduce((sum, item) => sum + talkMillis(item), 0) };
}

const lengthOf = (part: { start: number; end: number }) => part.end - part.start;

/** 整个话题当成一条连续的时间线：全长多少，现在在第几毫秒。锁屏上的进度条、跨节目的快进快退都按它算。 */
export function chainTimeline(chain: Chain, positionMillis: number): { position: number; duration: number } {
  const { elapsed, restMillis } = chainProgress(chain, positionMillis);
  const before = chain.items.slice(0, chain.index).reduce((sum, item) => sum + talkMillis(item), 0);
  return { position: before + elapsed, duration: before + elapsed + restMillis };
}

/** 时间线上的第 [offset] 毫秒是哪一档、哪一段、那一刻的真实时间；过了结尾为 null。 */
export function chainPoint(chain: Chain, offset: number): { index: number; part: number; at: number } | null {
  let left = Math.max(0, offset);
  for (const [index, item] of chain.items.entries()) {
    for (const [part, span] of item.parts.entries()) {
      if (left < lengthOf(span)) return { index, part, at: span.start + left };
      left -= lengthOf(span);
    }
  }
  return null;
}

/** 从第一段的开头往前拖一点点、或者刚好放过了结尾：还算在这一段里。 */
const BEFORE_MS = 20_000;
const AFTER_MS = 15_000;

/**
 * 播到 [positionMillis] 时该怎么办：还在这一段里（还剩多久）、该换下一段了，或者用户自己去了别处（不再连着听）。
 */
export function chainStep(chain: Chain, positionMillis: number): { kind: "playing"; left: number } | { kind: "next" } | { kind: "part"; part: number } | { kind: "away" } {
  const { parts } = chain.items[chain.index];
  const part = parts[chain.part];
  if (positionMillis >= part.start - BEFORE_MS && positionMillis < part.end) return { kind: "playing", left: part.end - positionMillis };
  // 在字幕上点到了同一档的另一段。
  const other = parts.findIndex((it) => positionMillis >= it.start - 1_000 && positionMillis < it.end);
  if (other >= 0) return { kind: "part", part: other };
  return positionMillis >= part.end && positionMillis < part.end + AFTER_MS ? { kind: "next" } : { kind: "away" };
}
