/**
 * 五音谱的颜色（用户定的两组）：直播 #4072AF 和 #F8F6F8，回听 #FE9495 和 #FFF4E5。从低音到高音五档，中间按 OKLab 过渡，不发灰。
 * 浅色模式主色在正中间，往下深、往上浅；深色模式主色在第二档，一路亮到那个浅色。
 */
type Lab = readonly [number, number, number];

const PALETTES = {
  live: {
    light: ["#2B5488", "#3764A0", "#4072AF", "#7297C6", "#A3BBDB"],
    dark: ["#35629B", "#4072AF", "#7FA3D3", "#BCD0EA", "#F8F6F8"],
  },
  replay: {
    light: ["#EF6F76", "#F7828A", "#FE9495", "#FFAFA2", "#FFC9AE"],
    dark: ["#EF6F76", "#FE9495", "#FFB5A9", "#FFD6C6", "#FFF4E5"],
  },
} as const;

export type ScoreMode = keyof typeof PALETTES;

function toLab(hex: string): Lab {
  const [r, g, b] = [1, 3, 5].map((i) => {
    const v = Number.parseInt(hex.slice(i, i + 2), 16) / 255;
    return v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4;
  });
  const l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b);
  const m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b);
  const s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b);
  return [
    0.2104542553 * l + 0.793617785 * m - 0.0040720468 * s,
    1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s,
    0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s,
  ];
}

function toCss([L, a, b]: Lab, alpha = 1): string {
  const l = (L + 0.3963377774 * a + 0.2158037573 * b) ** 3;
  const m = (L - 0.1055613458 * a - 0.0638541728 * b) ** 3;
  const s = (L - 0.0894841775 * a - 1.291485548 * b) ** 3;
  const channel = (v: number) => {
    const c = Math.max(0, Math.min(1, v));
    return Math.round(255 * (c <= 0.0031308 ? 12.92 * c : 1.055 * c ** (1 / 2.4) - 0.055));
  };
  const red = channel(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s);
  const green = channel(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s);
  const blue = channel(-0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s);
  return `rgba(${red},${green},${blue},${alpha})`;
}

const mix = (a: Lab, b: Lab, f: number): Lab => [a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f];

/** 一行的颜色：平时的，和点亮那一瞬间的（浅色模式更浓，深色模式更亮，之后落回平时的）。 */
export class RowColor {
  constructor(private readonly base: Lab, private readonly flash: Lab) {}

  /** strength：同一行里用力的音稍亮一点；lit：1 是刚点亮，0 是已经落回来。 */
  fill(strength: number, lit: number): string {
    const base: Lab = [this.base[0] + (strength - 0.75) * 0.03, this.base[1], this.base[2]];
    return toCss(lit > 0.01 ? mix(base, this.flash, lit) : base);
  }

  outline(alpha: number): string {
    return toCss(this.base, alpha);
  }
}

export function rowColors(mode: ScoreMode, dark: boolean, rows: number): RowColor[] {
  const stops = PALETTES[mode][dark ? "dark" : "light"].map(toLab);
  const at = (p: number): Lab => {
    const x = Math.max(0, Math.min(1, p)) * (stops.length - 1);
    const i = Math.min(stops.length - 2, Math.floor(x));
    return mix(stops[i], stops[i + 1], x - i);
  };
  return Array.from({ length: rows }, (_, row) => {
    const p = rows > 1 ? row / (rows - 1) : 0;
    const base = at(p);
    if (dark) return new RowColor(base, [Math.min(1, base[0] + 0.2), base[1] * 0.8, base[2] * 0.8]);
    // 往同一组颜色里更深的那档变；最下面几行没有更深的了，再压暗一点。
    const deeper = at(p - 0.45);
    const more = Math.max(0, 0.45 - p);
    return new RowColor(base, [deeper[0] - more * 0.2, deeper[1] * (1 + more * 0.5), deeper[2] * (1 + more * 0.5)]);
  });
}
