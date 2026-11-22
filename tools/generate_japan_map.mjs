// 生成「可收听地区」地图的轮廓数据，两端共用：
//   shared/src/commonMain/kotlin/com/radiko/ui/map/JapanMapData.kt
//   webApp/src/japanMap.ts
//
// 数据来自 Natural Earth 1:10m 一级行政区（公有领域，https://www.naturalearthdata.com/）。
// 只取日本 47 个都道府县，去掉约 120 km² 以下的小岛和九州以南的离岛，简化成整数坐标的 SVG path（两份加起来约 7 KB）。
// 冲绳单独画在右下角放大 2 倍的小框里。北方四岛在 Natural Earth 里归在俄罗斯萨哈林州下，这里单独取出来，
// 用同一个投影输出，界面上只画虚线轮廓。
//
// 用法（在仓库根目录）：
//   node tools/generate_japan_map.mjs <ne_10m_admin_1_states_provinces.geojson>
// geojson 约 40 MB，不进仓库，从 https://github.com/nvkelso/natural-earth-vector 的 geojson/ 目录下载。
// 只用 Node 自带模块。

import { readFileSync, writeFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const repoRoot = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const kotlinOut = resolve(repoRoot, "shared/src/commonMain/kotlin/com/radiko/ui/map/JapanMapData.kt");
const tsOut = resolve(repoRoot, "webApp/src/japanMap.ts");

const inputPath = process.argv[2];
if (!inputPath) {
  console.error("用法：node tools/generate_japan_map.mjs <ne_10m_admin_1_states_provinces.geojson>");
  process.exit(1);
}

/** 本岛部分的宽度（坐标单位）；北方四岛会让最终宽度再大一些。 */
const MAIN_WIDTH = 600;
const PAD = 6;
/** 简化容差（坐标单位）。 */
const TOLERANCE = 1.2;
/** 小于这个面积（经纬度平方，约 120 km²）的离岛不画，每个县最大的那块除外。 */
const MIN_AREA = 0.012;
/** 冲绳小框的放大倍数：按原比例它在手机上只有十几像素宽。 */
const INSET_SCALE = 2;
const INSET_PAD = 10;
const COS = Math.cos((36 * Math.PI) / 180);

const data = JSON.parse(readFileSync(inputPath, "utf8"));
const polygonsOf = (f) => (f.geometry.type === "Polygon" ? [f.geometry.coordinates] : f.geometry.coordinates);
const ringArea = (ring) => {
  let a = 0;
  for (let i = 0; i < ring.length - 1; i += 1) a += ring[i][0] * ring[i + 1][1] - ring[i + 1][0] * ring[i][1];
  return Math.abs(a / 2);
};
const centroid = (ring) => {
  let x = 0;
  let y = 0;
  for (const [lon, lat] of ring) {
    x += lon;
    y += lat;
  }
  return [x / ring.length, y / ring.length];
};

// 选出要画的外环（洞在这个尺寸下可以忽略）。
const main = new Map();
const okinawa = [];
for (const f of data.features.filter((feature) => feature.properties.adm0_a3 === "JPN")) {
  const id = "JP" + Number(f.properties.iso_3166_2.slice(3));
  const outers = polygonsOf(f).map((p) => p[0]);
  const largest = outers.reduce((best, r) => (ringArea(r) > ringArea(best) ? r : best), outers[0]);
  if (id === "JP47") {
    for (const r of outers) {
      const [lon, lat] = centroid(r);
      if (lon > 126.5 && lon < 128.5 && lat > 25.9 && lat < 27.0 && (r === largest || ringArea(r) >= MIN_AREA / 4)) okinawa.push(r);
    }
    continue;
  }
  main.set(id, outers.filter((r) => centroid(r)[1] >= 30.9 && (r === largest || ringArea(r) >= MIN_AREA)));
}
if (main.size !== 46 || okinawa.length === 0) {
  throw new Error(`都道府县不全：本岛部分 ${main.size} 个，冲绳 ${okinawa.length} 块`);
}
const kurils = data.features
  .filter((f) => f.properties.adm0_a3 === "RUS")
  .flatMap((f) => polygonsOf(f).map((p) => p[0]))
  .filter((r) => {
    const [lon, lat] = centroid(r);
    return lon > 145.3 && lon < 149.2 && lat > 43.2 && lat < 45.8;
  });

let lonMin = Infinity;
let lonMax = -Infinity;
let latMin = Infinity;
let latMax = -Infinity;
for (const rings of main.values()) {
  for (const r of rings) {
    for (const [lon, lat] of r) {
      lonMin = Math.min(lonMin, lon);
      lonMax = Math.max(lonMax, lon);
      latMin = Math.min(latMin, lat);
      latMax = Math.max(latMax, lat);
    }
  }
}
const k = (MAIN_WIDTH - 2 * PAD) / ((lonMax - lonMin) * COS);
const height = Math.ceil((latMax - latMin) * k + 2 * PAD);
const project = ([lon, lat]) => [PAD + (lon - lonMin) * COS * k, PAD + (latMax - lat) * k];

function perpendicular(p, a, b) {
  const dx = b[0] - a[0];
  const dy = b[1] - a[1];
  const len = Math.hypot(dx, dy);
  if (len === 0) return Math.hypot(p[0] - a[0], p[1] - a[1]);
  return Math.abs(dy * p[0] - dx * p[1] + b[0] * a[1] - b[1] * a[0]) / len;
}
function douglasPeucker(points, tol) {
  if (points.length < 3) return points;
  let maxD = 0;
  let idx = 0;
  for (let i = 1; i < points.length - 1; i += 1) {
    const d = perpendicular(points[i], points[0], points[points.length - 1]);
    if (d > maxD) {
      maxD = d;
      idx = i;
    }
  }
  if (maxD <= tol) return [points[0], points[points.length - 1]];
  return douglasPeucker(points.slice(0, idx + 1), tol).slice(0, -1).concat(douglasPeucker(points.slice(idx), tol));
}
function simplifyRing(points) {
  const open = points.slice(0, -1);
  let far = 0;
  let maxD = -1;
  for (let i = 1; i < open.length; i += 1) {
    const d = Math.hypot(open[i][0] - open[0][0], open[i][1] - open[0][1]);
    if (d > maxD) {
      maxD = d;
      far = i;
    }
  }
  const a = douglasPeucker(open.slice(0, far + 1), TOLERANCE);
  const b = douglasPeucker(open.slice(far).concat([open[0]]), TOLERANCE);
  return a.slice(0, -1).concat(b.slice(0, -1));
}
/** 一个环转成相对坐标的 path：M 绝对起点，之后 l 相对位移，负号兼作分隔符。 */
function ringPath(projected) {
  const pts = simplifyRing(projected).map(([x, y]) => [Math.round(x), Math.round(y)]);
  const clean = pts.filter((p, i) => i === 0 || p[0] !== pts[i - 1][0] || p[1] !== pts[i - 1][1]);
  if (clean.length < 3) return "";
  let deltas = "";
  for (let i = 1; i < clean.length; i += 1) {
    for (const n of [clean[i][0] - clean[i - 1][0], clean[i][1] - clean[i - 1][1]]) {
      deltas += n < 0 || deltas === "" ? String(n) : ` ${n}`;
    }
  }
  return `M${clean[0][0]} ${clean[0][1]}l${deltas}z`;
}
const pathOf = (rings, proj) => rings.map((r) => ringPath(r.map(proj))).filter(Boolean).join("");

const northernTerritories = pathOf(kurils, project);
let maxX = MAIN_WIDTH - PAD;
for (const r of kurils) for (const p of r) maxX = Math.max(maxX, project(p)[0]);
const width = Math.ceil(maxX + PAD);

// 冲绳小框放在加宽后的右下角（太平洋那一块是空的）。
let oLonMin = Infinity;
let oLonMax = -Infinity;
let oLatMin = Infinity;
let oLatMax = -Infinity;
for (const r of okinawa) {
  for (const [lon, lat] of r) {
    oLonMin = Math.min(oLonMin, lon);
    oLonMax = Math.max(oLonMax, lon);
    oLatMin = Math.min(oLatMin, lat);
    oLatMax = Math.max(oLatMax, lat);
  }
}
const ki = k * INSET_SCALE;
const insetW = Math.round((oLonMax - oLonMin) * COS * ki + 2 * INSET_PAD);
const insetH = Math.round((oLatMax - oLatMin) * ki + 2 * INSET_PAD);
const inset = { x: width - PAD - insetW, y: height - PAD - insetH, width: insetW, height: insetH };
const projectInset = ([lon, lat]) => [
  inset.x + INSET_PAD + (lon - oLonMin) * COS * ki,
  inset.y + INSET_PAD + (oLatMax - lat) * ki,
];

const prefectures = [...main.entries()]
  .sort((a, b) => Number(a[0].slice(2)) - Number(b[0].slice(2)))
  .map(([id, rings]) => [id, pathOf(rings, project)]);
prefectures.push(["JP47", pathOf(okinawa, projectInset)]);
const empty = prefectures.filter(([, d]) => !d).map(([id]) => id);
if (prefectures.length !== 47 || empty.length > 0 || !northernTerritories) {
  throw new Error(`输出不完整：${prefectures.length} 个，空的 ${empty.join(",")}，北方四岛 ${northernTerritories.length} 字`);
}

const header = [
  "// 自动生成，不要手改：node tools/generate_japan_map.mjs <ne_10m_admin_1_states_provinces.geojson>",
  "// 数据：Natural Earth 1:10m 一级行政区（公有领域）。简化过，只用来看覆盖范围，不代表任何领土立场。",
];

const kotlin = `${header.join("\n")}
package com.radiko.ui.map

/** 日本 47 个都道府县的简化轮廓，SVG path 写法，坐标系是 [WIDTH] × [HEIGHT]。 */
internal object JapanMapData {
    const val WIDTH = ${width}f
    const val HEIGHT = ${height}f

    /** 冲绳画在右下角放大 ${INSET_SCALE} 倍的小框里，这是小框的位置。 */
    const val OKINAWA_INSET_X = ${inset.x}f
    const val OKINAWA_INSET_Y = ${inset.y}f
    const val OKINAWA_INSET_WIDTH = ${inset.width}f
    const val OKINAWA_INSET_HEIGHT = ${inset.height}f

    /** 键是地区 id（JP1–JP47）。 */
    val prefectures: Map<String, String> = mapOf(
${prefectures.map(([id, d]) => `        "${id}" to "${d}",`).join("\n")}
    )

    /** 北方四岛：只画虚线轮廓，不填色，也不属于任何地区。 */
    const val NORTHERN_TERRITORIES = "${northernTerritories}"
}
`;

const ts = `${header.join("\n")}

/** 日本 47 个都道府县的简化轮廓，SVG path 写法，坐标系是 width × height。 */
export const JAPAN_MAP = {
  width: ${width},
  height: ${height},
  /** 冲绳画在右下角放大 ${INSET_SCALE} 倍的小框里，这是小框的位置。 */
  okinawaInset: { x: ${inset.x}, y: ${inset.y}, width: ${inset.width}, height: ${inset.height} },
  /** 键是地区 id（JP1–JP47）。 */
  prefectures: {
${prefectures.map(([id, d]) => `    ${id}: "${d}",`).join("\n")}
  } as Readonly<Record<string, string>>,
  /** 北方四岛：只画虚线轮廓，不填色，也不属于任何地区。 */
  northernTerritories: "${northernTerritories}",
} as const;
`;

writeFileSync(kotlinOut, kotlin);
writeFileSync(tsOut, ts);
const chars = prefectures.reduce((n, [, d]) => n + d.length, 0) + northernTerritories.length;
console.log(`${width}×${height}，47 个都道府县 + 北方四岛，路径共 ${chars} 字`);
console.log(`→ ${kotlinOut}\n→ ${tsOut}`);
