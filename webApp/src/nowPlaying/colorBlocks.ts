/*
 * 没有封面的歌用的彩色色块：按歌名和歌手算出配色、图形和朝向，每首不同，同一首每次都一样。
 * 颜色是日本传统色（和界面同一个色系），按色相排成一圈，隔几格取一个，所以四块颜色总是拉得开。
 * 原生端的 shared/.../ui/screens/ColorBlocks.kt 是同一套颜色、图形和算法。
 */

const COLORS = [
  "#d0104c", // 韓紅花
  "#f05e1c", // 黄丹
  "#ffb11b", // 山吹
  "#bec23f", // 鶸
  "#5dac81", // 若竹
  "#00896c", // 青竹
  "#33a6b8", // 浅葱
  "#005caf", // 瑠璃
  "#113285", // 紺青
  "#8a6bbe", // 藤
  "#c1328e", // 牡丹
  "#f596aa", // 桃
];

/** 另外三块离底色几格：四块颜色两两至少隔两格。 */
const STEPS: number[][] = [];
for (let a = 2; a <= 10; a += 1) {
  for (let b = 2; b <= 10; b += 1) {
    for (let c = 2; c <= 10; c += 1) {
      if (Math.abs(a - b) >= 2 && Math.abs(b - c) >= 2 && Math.abs(a - c) >= 2) STEPS.push([a, b, c]);
    }
  }
}

/** 边长为 1 的正方形里的图形；color 是第几块颜色，0 是底色。 */
export type BlockShape =
  | { kind: "rect"; color: number; x: number; y: number; width: number; height: number }
  | { kind: "circle"; color: number; x: number; y: number; radius: number }
  | { kind: "triangle"; color: number; points: readonly [number, number, number, number, number, number] };

const rect = (color: number, x: number, y: number, width: number, height: number): BlockShape => ({ kind: "rect", color, x, y, width, height });
const circle = (color: number, x: number, y: number, radius: number): BlockShape => ({ kind: "circle", color, x, y, radius });
const triangle = (color: number, ...points: [number, number, number, number, number, number]): BlockShape => ({ kind: "triangle", color, points });

const LAYOUTS: readonly (readonly BlockShape[])[] = [
  [triangle(1, 0, 1, 1, 1, 1, 0), circle(2, 0.32, 0.32, 0.2), rect(3, 0.72, 0.72, 0.28, 0.28)],
  [circle(1, 0, 1, 0.86), circle(2, 0, 1, 0.48), rect(3, 0.7, 0, 0.3, 0.3)],
  [rect(1, 0.5, 0, 0.5, 0.5), rect(2, 0, 0.5, 0.5, 0.5), circle(3, 0.5, 0.5, 0.26)],
  [rect(1, 0.36, 0, 0.26, 1), rect(2, 0.62, 0, 0.2, 1), rect(3, 0.82, 0, 0.18, 1)],
  [circle(1, 0.5, 1, 0.56), rect(2, 0, 0, 1, 0.24), circle(3, 0.76, 0.24, 0.17)],
  [triangle(1, 0, 0, 1, 0, 0, 1), triangle(2, 0, 0, 0.56, 0, 0, 0.56), circle(3, 0.74, 0.74, 0.18)],
];

export interface ColorBlocks {
  /** 四块颜色，第一个铺满整块当底。 */
  colors: string[];
  shapes: readonly BlockShape[];
  /** 整块顺时针转几个 90°。 */
  turns: number;
}

export function colorBlocks(title: string, artist: string): ColorBlocks {
  const text = `${title}\n${artist}`;
  let hash = 17;
  for (let i = 0; i < text.length; i += 1) hash = (Math.imul(hash, 31) + text.charCodeAt(i)) | 0;
  // 把高位搅进来，不然只差最后一个字的歌会很像。
  hash = Math.imul(hash ^ (hash >>> 15), 0x2c1b3c6d);
  let rest = (hash ^ (hash >>> 13)) >>> 0;
  const take = (count: number) => {
    const picked = rest % count;
    rest = Math.floor(rest / count);
    return picked;
  };
  const shapes = LAYOUTS[take(LAYOUTS.length)];
  const turns = take(4);
  const base = take(COLORS.length);
  const steps = STEPS[take(STEPS.length)];
  return { colors: [0, ...steps].map((step) => COLORS[(base + step) % COLORS.length]), shapes, turns };
}
