import { parseTokyoCompactTimestamp } from "../broadcastDay";
import { isOffAirTitle } from "../nowPlaying/time";
import type { ProgramEntry } from "../types";

/*
 * 周视图的纵轴：每个小时的高度按「这个小时里最挤的那天需要多高」来定，最少 60px。
 * 以前全局每分钟 2px：为了 TOKYO FM 那种 5 分钟、25 分钟的节目把比例放大，J-WAVE 一档一小时的台也跟着要滚两倍的距离，
 * 而 TOKYO FM 的 25 分钟节目还是只放得下一行。改成弹性以后（12-22 用真实节目表算过）J-WAVE 约 1830px、FM802 约 1490px（原来都是 2880），
 * TOKYO FM 仍约 2870px，但 25–30 分钟的节目能放两三行。
 *
 * 高度按节目表里的全部日子算，不只看当前窗口：翻页时纵轴不变，格子不会上下跳。
 * 原生端是同一套规则（ScheduleHourScale.kt），改这里要一起改。
 */

export const DAY_MINUTES = 24 * 60;
export const MIN_HOUR_PX = 60;
const MAX_HOUR_PX = 150;
/** 方块之间留的缝。 */
const GAP_PX = 2;
/** 格子两边的空白、方块的内边距和边框。 */
const BLOCK_CHROME_PX = 22;
/** 右上角 ▶ 占的宽度。 */
const PLAY_ICON_PX = 10;

export interface HourScale {
  /** 05:00 起每个整点的位置，一共 25 个（最后一个是总高度）。 */
  offsets: readonly number[];
  total: number;
  /** 播出日第几分钟在什么高度。 */
  yOf: (minute: number) => number;
  /** 某个高度是第几分钟（保持滚动位置用）。 */
  minuteAt: (y: number) => number;
}

export function buildHourScale(days: readonly { dayKey: string; programs: readonly ProgramEntry[] }[], columnWidth: number): HourScale {
  const inner = Math.max(40, columnWidth - BLOCK_CHROME_PX);
  const heights = new Array<number>(24).fill(MIN_HOUR_PX);
  for (const { dayKey, programs } of days) {
    const dayStart = parseTokyoCompactTimestamp(`${dayKey}050000`) ?? 0;
    for (const program of programs) {
      if (isOffAirTitle(program.title)) continue;
      const start = Math.max(0, ((parseTokyoCompactTimestamp(program.startAt) ?? dayStart) - dayStart) / 60_000);
      const end = Math.min(DAY_MINUTES, ((parseTokyoCompactTimestamp(program.endAt) ?? dayStart) - dayStart) / 60_000);
      const minutes = end - start;
      const need = neededHeight(minutes, program.title, inner);
      if (need <= 0) continue;
      const hourHeight = Math.min(MAX_HOUR_PX, (need / minutes) * 60);
      for (let hour = Math.floor(start / 60); hour < 24 && hour * 60 < end; hour++) {
        // 只伸进这个小时一小截的节目不把它撑开。
        const overlap = Math.min(end, (hour + 1) * 60) - Math.max(start, hour * 60);
        if (overlap >= Math.min(60, minutes * 0.5)) heights[hour] = Math.max(heights[hour], hourHeight);
      }
    }
  }
  const offsets = [0];
  for (const height of heights) offsets.push(offsets[offsets.length - 1] + Math.ceil(height));
  const total = offsets[24];
  return {
    offsets,
    total,
    yOf: (minute) => {
      const clamped = Math.min(DAY_MINUTES, Math.max(0, minute));
      const hour = Math.min(23, Math.floor(clamped / 60));
      return offsets[hour] + ((offsets[hour + 1] - offsets[hour]) * (clamped - hour * 60)) / 60;
    },
    minuteAt: (y) => {
      const clamped = Math.min(total, Math.max(0, y));
      let hour = 0;
      while (hour < 23 && offsets[hour + 1] <= clamped) hour++;
      return (hour + (clamped - offsets[hour]) / (offsets[hour + 1] - offsets[hour])) * 60;
    },
  };
}

/** 一档节目想把字放下要多高（含缝）。不到 10 分钟的不要求：硬塞一行字，那个小时要撑到两百多，改成窄条加悬停提示。 */
function neededHeight(minutes: number, title: string, inner: number): number {
  if (minutes < 10) return 0;
  if (minutes < 20) return 18 + GAP_PX;
  if (minutes < 45) return 6 + 15 * Math.min(3, compactLines(title, inner)) + GAP_PX;
  return 23 + 17 * Math.min(2, fullLines(title, inner)) + GAP_PX;
}

/** 时间和标题排在一起要几行（11.5px 的字，时间和 ▶ 约 46px）。 */
const compactLines = (title: string, inner: number) => Math.max(1, Math.ceil((textEm(title) * 11.5 + 46) / inner));
/** 时间单独一行时，标题要几行（12px 的字）。 */
const fullLines = (title: string, inner: number) => Math.max(1, Math.ceil((textEm(title) * 12) / (inner - PLAY_ICON_PX)));

/** 估一段字有多宽（单位是字号）：全角 1，半角按字母宽窄。只用来定行数，差一点没关系。 */
export function textEm(text: string): number {
  let width = 0;
  for (const char of text) {
    if ((char.codePointAt(0) ?? 0) >= 0x1100) width += 1;
    else if (/[A-Z@%&mw]/.test(char)) width += 0.68;
    else if (/[ilI.,'!| ]/.test(char)) width += 0.3;
    else width += 0.55;
  }
  return width;
}

export type BlockLayout =
  /** 放不下一行字：只画窄条，悬停看标题。 */
  | { kind: "bare" }
  /** 一行：时间 + 标题。 */
  | { kind: "line" }
  /** 时间和标题排在一起，占几行。 */
  | { kind: "compact"; lines: number }
  /** 时间一行，标题几行，放得下再加主持人。 */
  | { kind: "full"; lines: number; performer: boolean };

/** 方块有这么高（不含缝）时，里面怎么排。 */
export function blockLayout(height: number, title: string, performer: string | null, columnWidth: number): BlockLayout {
  if (height < 16) return { kind: "bare" };
  if (height < 34) return { kind: "line" };
  const compact: BlockLayout = { kind: "compact", lines: Math.floor((height - 6) / 15) };
  if (height < 56) return compact;
  const room = height - 23;
  const wanted = fullLines(title, Math.max(40, columnWidth - BLOCK_CHROME_PX));
  // 标题长、时间单独占一行就放不下的，也排在一起，能多出一行。
  if (height < 76 && wanted > Math.floor(room / 17)) return compact;
  const withPerformer = performer != null && performer !== "" && room - 18 >= Math.min(wanted, 5) * 17;
  return { kind: "full", lines: Math.min(5, Math.max(1, Math.floor((room - (withPerformer ? 18 : 0)) / 17))), performer: withPerformer };
}

/** 早上 / 白天 / 晚上 / 深夜从第几分钟开始（05:00 起算），和手机节目表的分组一样。 */
export const DAY_PARTS = [
  { key: "morning", minute: 0 },
  { key: "daytime", minute: 5 * 60 },
  { key: "evening", minute: 12 * 60 },
  { key: "lateNight", minute: 19 * 60 },
] as const;

export type DayPartKey = (typeof DAY_PARTS)[number]["key"];

/** 滚到这个高度时算在哪一段：看可见区域靠上一点的位置。 */
export function dayPartAt(scale: HourScale, scrollTop: number, viewport: number): DayPartKey {
  // 滚到底时后面的段到不了顶端，直接算最后一段。
  if (scrollTop + viewport >= scale.total - 2) return "lateNight";
  const minute = scale.minuteAt(scrollTop + 24);
  let current: DayPartKey = "morning";
  for (const part of DAY_PARTS) if (minute >= part.minute) current = part.key;
  return current;
}
