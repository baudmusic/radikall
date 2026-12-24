/**
 * 面板上每个名字印在哪：按名字的宽度排成几条刻度，每段都从刻度线上起头（[STEP] 的倍数），
 * 同一条里平时节目多的那段长一些。手机上三条，桌面上一条，名字长的语言多一两条。
 */
export const STEP = 5;
/** 第一段前面留一小截，没打开时红针停在那儿。 */
export const LEAD = 10;
/** 名字左边离立柱、右边离下一根立柱各留多少。 */
const PADDING = 15;
/** 排成几条时，节目多的那几段先占多少地方。 */
const SHARE = 1.2;

export interface Segment {
  id: string;
  x: number;
  width: number;
}

interface Item {
  id: string;
  /** 名字有多宽。 */
  label: number;
  usual: number;
}

export function placeBands(items: readonly Item[], width: number): Segment[][] {
  const room = Math.floor((width - LEAD) / STEP);
  const least = items.map((item) => Math.ceil((item.label + PADDING) / STEP));
  const wanted = items.map((item, index) => least[index] + (SHARE * Math.sqrt(item.usual)) / STEP);
  for (let bands = 1; bands <= items.length; bands += 1) {
    const cuts = split(least, wanted, bands, room);
    if (cuts != null) return cuts.map(([from, to]) => stretch(items.slice(from, to), least.slice(from, to), room));
  }
  return items.map((item) => [{ id: item.id, x: LEAD, width: Math.max(least[0], room) * STEP }]);
}

/** 顺序不变，切成 [bands] 条，让最挤的一条尽量不挤；放不下时为 null。 */
function split(least: readonly number[], wanted: readonly number[], bands: number, room: number): [number, number][] | null {
  const count = least.length;
  const sum = (values: readonly number[], from: number, to: number) => values.slice(from, to).reduce((a, b) => a + b, 0);
  // best[b][n]：前 n 个排成 b 条时，最挤的一条要多宽；from 记着最后一条从哪个开始。
  const best = Array.from({ length: bands + 1 }, () => new Array<number>(count + 1).fill(Infinity));
  const from = Array.from({ length: bands + 1 }, () => new Array<number>(count + 1).fill(0));
  best[0][0] = 0;
  for (let band = 1; band <= bands; band += 1) {
    for (let to = 1; to <= count; to += 1) {
      for (let start = to - 1; start >= 0 && sum(least, start, to) <= room; start -= 1) {
        const cost = Math.max(best[band - 1][start], sum(wanted, start, to));
        if (cost < best[band][to]) {
          best[band][to] = cost;
          from[band][to] = start;
        }
      }
    }
  }
  if (best[bands][count] === Infinity) return null;
  const cuts: [number, number][] = [];
  for (let band = bands, to = count; band > 0; band -= 1) {
    cuts.unshift([from[band][to], to]);
    to = from[band][to];
  }
  return cuts;
}

/** 一条里多出来的地方分给每一段，铺满整条。 */
function stretch(items: readonly Item[], least: readonly number[], room: number): Segment[] {
  const spare = room - least.reduce((a, b) => a + b, 0);
  const weights = items.map((item) => Math.sqrt(item.usual));
  const total = weights.reduce((a, b) => a + b, 0);
  let x = LEAD;
  let used = 0;
  return items.map((item, index) => {
    const extra = index === items.length - 1 ? spare - used : Math.min(spare - used, Math.round((spare * weights[index]) / total));
    used += extra;
    const width = (least[index] + extra) * STEP;
    const segment = { id: item.id, x, width };
    x += width;
    return segment;
  });
}

let brush: CanvasRenderingContext2D | null = null;

/** 名字印出来有多宽（按选中时的粗体量，选中了也不会挤出去）。 */
export function labelWidth(text: string, font: string): number {
  brush ??= document.createElement("canvas").getContext("2d");
  if (brush == null) return text.length * 15;
  brush.font = font;
  return Math.ceil(brush.measureText(text).width);
}
