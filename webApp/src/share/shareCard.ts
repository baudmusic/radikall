import { knownCover } from "../covers/songCovers";
import { isGreyCover } from "../covers/greyCover";
import type { SongRef } from "../moments";
import { colorBlocks } from "../nowPlaying/colorBlocks";
import { qrMatrix } from "./qr";

/*
 * 分享图（canvas「② 保存下来的图」）：时间是主角，下面一条是这一刻在整档节目里的位置，再下面是在放的歌或在聊的事，右下角二维码。
 * 按 540×720 的稿子画，两倍输出。字幕、逐字稿的内容不放在图上。
 */

export interface ShareCard {
  link: string;
  imageUrl: string | null;
  /** 「14:46」 */
  time: string;
  /** 「2026/12/20 周日」 */
  date: string;
  stationName: string;
  /** 分段的边界和这一刻（占整档的比例）。 */
  breaks: readonly number[];
  at: number;
  title: string;
  subtitle: string;
  /** 歌用封面（没有就用色块），嘉宾用照片，节目开头不放图。 */
  art: { kind: "song"; song: SongRef } | { kind: "person"; imageUrl: string } | null;
  scanText: string;
}

const W = 540;
const H = 720;
const SCALE = 2;
const LEFT = 36;
const WIDTH = W - LEFT * 2;
const INK = "#1c1c1c";
const INK_2 = "#656765";
const PAPER = "#fffffb";
const RED = "#d0104c";
const FONT = '"Noto Sans JP Web", "PingFang SC", "Hiragino Sans", "Microsoft YaHei UI", sans-serif';

/** radiko 的图不允许别的网站画进图片里，经 Worker 转一次；别家的（亚马逊、苹果）可以直接取。取不到就不画这张。 */
async function loadImage(url: string): Promise<ImageBitmap | null> {
  try {
    const own = new URL(url, window.location.href).hostname.endsWith("radiko.jp");
    const response = await fetch(own ? `/api/image?u=${encodeURIComponent(url)}` : url, { cache: own ? "default" : "no-store", referrerPolicy: "no-referrer" });
    return response.ok ? await createImageBitmap(await response.blob()) : null;
  } catch {
    return null;
  }
}

function roundedRect(g: CanvasRenderingContext2D, x: number, y: number, w: number, h: number, r: number): void {
  g.beginPath();
  g.moveTo(x + r, y);
  g.arcTo(x + w, y, x + w, y + h, r);
  g.arcTo(x + w, y + h, x, y + h, r);
  g.arcTo(x, y + h, x, y, r);
  g.arcTo(x, y, x + w, y, r);
  g.closePath();
}

/** 图片铺满一块圆角的地方，多出来的裁掉；[top] 时从上面留起（人物照的脸在上面）。 */
function drawCover(g: CanvasRenderingContext2D, image: ImageBitmap, x: number, y: number, w: number, h: number, r: number, top = false): void {
  const scale = Math.max(w / image.width, h / image.height);
  const width = image.width * scale;
  const height = image.height * scale;
  g.save();
  roundedRect(g, x, y, w, h, r);
  g.clip();
  g.drawImage(image, x + (w - width) / 2, top ? y : y + (h - height) / 2, width, height);
  g.restore();
}

function drawBlocks(g: CanvasRenderingContext2D, song: SongRef, x: number, y: number, size: number, r: number): void {
  const { colors, shapes, turns } = colorBlocks(song.title, song.artist);
  g.save();
  roundedRect(g, x, y, size, size, r);
  g.clip();
  g.translate(x + size / 2, y + size / 2);
  g.rotate((turns * Math.PI) / 2);
  g.scale(size, size);
  g.translate(-0.5, -0.5);
  g.fillStyle = colors[0];
  g.fillRect(0, 0, 1, 1);
  for (const shape of shapes) {
    g.fillStyle = colors[shape.color];
    g.beginPath();
    if (shape.kind === "rect") g.rect(shape.x, shape.y, shape.width, shape.height);
    else if (shape.kind === "circle") g.arc(shape.x, shape.y, shape.radius, 0, Math.PI * 2);
    else {
      const [x1, y1, x2, y2, x3, y3] = shape.points;
      g.moveTo(x1, y1);
      g.lineTo(x2, y2);
      g.lineTo(x3, y3);
      g.closePath();
    }
    g.fill();
  }
  g.restore();
}

/** 最多两行，放不下的用省略号。日文、中文逐字断，英文尽量不断在单词中间。 */
function wrap(g: CanvasRenderingContext2D, text: string, width: number, max: number): string[] {
  const words = text.match(/[\x21-\x7e]+\s*|\s+|[^\x21-\x7e\s]/gu) ?? [];
  const lines: string[] = [];
  let line = "";
  for (const word of words) {
    if (line !== "" && g.measureText(line + word.trimEnd()).width > width) {
      lines.push(line.trimEnd());
      line = word.trimStart();
    } else {
      line += word;
    }
  }
  if (line.trim() !== "") lines.push(line.trimEnd());
  if (lines.length <= max && lines.every((item) => g.measureText(item).width <= width)) return lines;
  const kept = lines.slice(0, max);
  let last = lines.length > max ? `${kept[max - 1]}…` : kept[kept.length - 1];
  while (last.length > 2 && g.measureText(last).width > width) last = `${last.replace(/…$/u, "").slice(0, -1)}…`;
  kept[kept.length - 1] = last;
  return kept;
}

export async function drawShareCard(card: ShareCard): Promise<Blob | null> {
  const cover = card.art?.kind === "song"
    ? isGreyCover(card.art.song.imageUrl) ? knownCover(card.art.song) : card.art.song.imageUrl
    : null;
  const [picture, art, logo] = await Promise.all([
    card.imageUrl == null ? null : loadImage(card.imageUrl),
    card.art == null ? null : card.art.kind === "person" ? loadImage(card.art.imageUrl) : cover == null ? null : loadImage(cover),
    loadImage("/logo3.png"),
    // 字体是按字切片的：画到的字都要列上，没列的那几个字会用系统字体画（「…」是 wrap 截断时加的）。
    document.fonts.load(`700 78px ${FONT}`, `${card.time}${card.date}${card.stationName}${card.title}…`).catch(() => []),
    document.fonts.load(`400 19px ${FONT}`, `${card.stationName}${card.subtitle}${card.scanText}…`).catch(() => []),
  ]);
  const canvas = document.createElement("canvas");
  canvas.width = W * SCALE;
  canvas.height = H * SCALE;
  const g = canvas.getContext("2d");
  if (g == null) return null;
  g.scale(SCALE, SCALE);
  g.fillStyle = PAPER;
  g.fillRect(0, 0, W, H);
  g.imageSmoothingQuality = "high";

  if (picture != null) {
    drawCover(g, picture, LEFT, 32, WIDTH, 292, 14);
  } else {
    // 没有节目图：同样的地方放大写节目所在的台。
    g.fillStyle = INK;
    g.font = `700 44px ${FONT}`;
    g.textBaseline = "middle";
    wrap(g, card.stationName, WIDTH, 2).forEach((line, i) => g.fillText(line, LEFT, 150 + i * 58));
  }

  g.textBaseline = "alphabetic";
  g.fillStyle = INK;
  g.font = `700 78px ${FONT}`;
  g.fillText(card.time, LEFT - 4, 408);
  g.textAlign = "right";
  g.font = `600 18px ${FONT}`;
  g.fillText(card.date, LEFT + WIDTH, 378);
  g.fillStyle = INK_2;
  g.font = `400 18px ${FONT}`;
  g.fillText(wrap(g, card.stationName, 220, 1)[0] ?? "", LEFT + WIDTH, 404);
  g.textAlign = "left";

  // 这一刻在节目里的位置：有分段的亮那一段，没有分段的亮一小格。
  const edges = [0, ...card.breaks, 1];
  const stripY = 434;
  for (let i = 0; i + 1 < edges.length; i += 1) {
    const on = card.breaks.length > 0 && card.at >= edges[i] && card.at < edges[i + 1];
    g.fillStyle = on ? RED : "rgba(28, 28, 28, 0.13)";
    g.fillRect(LEFT + edges[i] * WIDTH, stripY, Math.max(1.5, (edges[i + 1] - edges[i]) * WIDTH - (i + 2 < edges.length ? 3 : 0)), 12);
  }
  if (card.breaks.length === 0) {
    g.fillStyle = RED;
    g.fillRect(LEFT + Math.min(1 - 12 / WIDTH, card.at) * WIDTH, stripY, 12, 12);
  }

  const artY = 468;
  const artSize = 84;
  const textX = card.art == null ? LEFT : LEFT + artSize + 18;
  const textWidth = LEFT + WIDTH - textX;
  if (card.art?.kind === "song") {
    if (art != null) drawCover(g, art, LEFT, artY, artSize, artSize, 8);
    else drawBlocks(g, card.art.song, LEFT, artY, artSize, 8);
  } else if (art != null) {
    drawCover(g, art, LEFT, artY, artSize, artSize, artSize / 2, true);
  }
  g.fillStyle = INK;
  g.font = `700 28px ${FONT}`;
  let titleSize = 28;
  if (g.measureText(card.title).width > textWidth) {
    titleSize = 22;
    g.font = `700 ${titleSize}px ${FONT}`;
  }
  const title = wrap(g, card.title, textWidth, 2);
  const lineHeight = titleSize * 1.36;
  const block = title.length * lineHeight + (card.subtitle === "" ? 0 : 28);
  let y = artY + (artSize - block) / 2 + titleSize * 1.02;
  for (const line of title) {
    g.fillText(line, textX, y);
    y += lineHeight;
  }
  if (card.subtitle !== "") {
    g.fillStyle = INK_2;
    g.font = `400 18px ${FONT}`;
    g.fillText(wrap(g, card.subtitle, textWidth, 1)[0] ?? "", textX, y - titleSize * 1.02 + 20);
  }

  const qrSize = 100;
  const qrX = LEFT + WIDTH - qrSize;
  const qrY = 580;
  const matrix = qrMatrix(card.link);
  if (matrix != null) {
    // 按整数像素画，边缘才清楚。
    const cell = Math.floor((qrSize * SCALE) / matrix.length) / SCALE;
    const size = cell * matrix.length;
    g.fillStyle = INK;
    matrix.forEach((row, j) => row.forEach((dark, i) => {
      if (dark) g.fillRect(qrX + qrSize - size + i * cell, qrY + qrSize - size + j * cell, cell, cell);
    }));
  }
  if (logo != null) {
    const width = 128;
    g.drawImage(logo, LEFT - 4, 588, width, (width * logo.height) / logo.width);
  }
  g.fillStyle = INK_2;
  g.font = `400 16px ${FONT}`;
  g.fillText(card.scanText, LEFT, 674);

  return new Promise((resolve) => canvas.toBlob(resolve, "image/png"));
}
