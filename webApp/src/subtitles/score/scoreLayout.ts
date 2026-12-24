/**
 * 「五音谱」的排法（canvas 第八轮定稿）：只有正方和细条两种方块，长短和间距都照 Radikall 的五方块标志；
 * 全部对齐到同一张格子。一格 = 一根细条加一道缝，正方占三格。
 */
import type { Onset } from "../engine/onsets";
import { ONSET_BANDS } from "../engine/onsetBands";

/** 缝是方块高的 0.16，一格是 0.38667：三格减一道缝正好是正方。 */
export const GAP = 0.16;
export const CELL = 0.38667;

export interface ScoreBlock {
  /** 第几格（从 1970 年数起，和歌的时间一一对应，拖动、重画都落在同一处）。 */
  column: number;
  square: boolean;
  /** 真正响的时刻：方块在这时点亮，位置最多差半格。 */
  at: number;
  strength: number;
  /** 哪一刻才有的（画面的时间，毫秒）：正看着的地方刚分析出来的音淡入，不突然冒出一片。 */
  born: number;
}

/** 按这么多格一块地排。每一块只看自己那段时间里的音，所以画面怎么滚，已经排好的都不会变。 */
const PAGE = 48;

export class ScoreLayout {
  private readonly pages = new Map<number, { version: number; rows: ScoreBlock[][] }>();

  constructor(
    readonly rows: number,
    readonly cellMs: number,
  ) {}

  /** [from, to] 这段时间里要画的方块，每行一个数组，第 0 行是最低的音。[time] 是画面的时间，用来记哪些是刚出来的。 */
  visit(onsets: readonly Onset[], version: number, from: number, to: number, time: number, draw: (row: number, block: ScoreBlock) => void): void {
    const first = Math.floor(from / this.cellMs / PAGE);
    const last = Math.floor(to / this.cellMs / PAGE);
    for (let page = first; page <= last; page++) {
      let entry = this.pages.get(page);
      if (entry == null || entry.version !== version) {
        entry = { version, rows: this.layoutPage(onsets, page, entry?.rows ?? null, time) };
        this.pages.set(page, entry);
      }
      entry.rows.forEach((blocks, row) => {
        for (const block of blocks) draw(row, block);
      });
    }
    // 听几个小时也只留附近的几块。
    for (const page of this.pages.keys()) if (page < first - 4 || page > last + 4) this.pages.delete(page);
  }

  private layoutPage(onsets: readonly Onset[], page: number, before: ScoreBlock[][] | null, time: number): ScoreBlock[][] {
    const start = page * PAGE;
    const perRow = ONSET_BANDS / this.rows;
    // 同一格里有几个音时留最用力的那个。
    const cells = Array.from({ length: this.rows }, () => new Map<number, Onset>());
    for (let i = lowerBound(onsets, (start - 0.5) * this.cellMs); i < onsets.length; i++) {
      const onset = onsets[i];
      const column = Math.round(onset.at / this.cellMs);
      if (column >= start + PAGE) break;
      if (column < start) continue;
      const row = cells[Math.min(this.rows - 1, Math.floor(onset.band / perRow))];
      const taken = row.get(column);
      if (taken == null || taken.strength < onset.strength) row.set(column, onset);
    }
    return cells.map((row, number) => {
      const known = before == null ? null : new Map(before[number].map((block) => [block.column, block.born]));
      const columns = [...row.keys()].sort((a, b) => a - b);
      const blocks: ScoreBlock[] = [];
      let end = -Infinity;
      columns.forEach((column, i) => {
        // 紧挨在正方后面的音已经被它盖住了。
        if (column < end) return;
        const onset = row.get(column)!;
        const room = (columns[i + 1] ?? start + PAGE) - column;
        const square = start + PAGE - column >= 3 && ((room >= 3 && (onset.strength > 0.5 || onset.long)) || (room === 2 && onset.strength > 0.78));
        blocks.push({ column, square, at: onset.at, strength: onset.strength, born: known == null ? -Infinity : known.get(column) ?? time });
        end = column + (square ? 3 : 1);
      });
      return blocks;
    });
  }
}

function lowerBound(onsets: readonly Onset[], at: number): number {
  let low = 0;
  let high = onsets.length;
  while (low < high) {
    const middle = (low + high) >> 1;
    if (onsets[middle].at < at) low = middle + 1;
    else high = middle;
  }
  return low;
}
