import { useEffect, useRef } from "react";
import type { SubtitleFeed } from "../feed";
import { rowColors, type RowColor, type ScoreMode } from "./scoreColors";
import { ScoreClock } from "./scoreClock";
import { CELL, GAP, ScoreLayout } from "./scoreLayout";

/** 画面往左走的速度（px / 秒）。 */
const SPEED = 88;
/** 「现在」在画面的什么位置：左边是响过的（实色），右边是就要来的（细框）。 */
const NOW_AT = 0.56;
/** 刚分析出来的音这么久淡入。 */
const BORN_MS = 400;

/**
 * 放歌时的动画：歌里真的响的每个音是一块，从右边走来时是细框，响的那一刻变成实色，然后走出画面。
 * 位置跟着播放器，暂停时画面也停住；系统开了「减少动态效果」时只画一帧，不动。
 */
export function MusicScore({
  engine,
  getPosition,
  isPlaying,
  mode,
  rows,
  className = "",
}: {
  engine: SubtitleFeed;
  getPosition: () => number | null;
  isPlaying: boolean;
  mode: ScoreMode;
  /** 5 或 10 行。 */
  rows: number;
  className?: string;
}) {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const playingRef = useRef(isPlaying);
  playingRef.current = isPlaying;

  useEffect(() => {
    const canvas = canvasRef.current;
    const context = canvas?.getContext("2d");
    if (canvas == null || context == null) return;
    const reduced = window.matchMedia("(prefers-reduced-motion: reduce)");
    let width = 0;
    let height = 0;
    let layout: ScoreLayout | null = null;
    let colors: RowColor[] = [];
    let colorsDark: boolean | null = null;
    const clock = new ScoreClock();
    let previous = 0;
    let frame = 0;

    const resize = () => {
      const scale = Math.min(3, window.devicePixelRatio || 1);
      // 开始观察时会马上报一次同样的大小：画布不用再建一遍。
      if (canvas.clientWidth === width && canvas.clientHeight === height && canvas.width === Math.round(width * scale)) return;
      width = canvas.clientWidth;
      height = canvas.clientHeight;
      canvas.width = Math.round(width * scale);
      canvas.height = Math.round(height * scale);
      context.setTransform(scale, 0, 0, scale, 0, 0);
      layout = null;
    };
    resize();
    const observer = typeof ResizeObserver === "undefined" ? null : new ResizeObserver(resize);
    observer?.observe(canvas);

    const paint = (now: number, time: number, shown: number) => {
      if (width === 0 || height === 0) return;
      const size = height / (rows + (rows - 1) * GAP);
      const cell = size * CELL;
      const gap = size * GAP;
      layout ??= new ScoreLayout(rows, (cell / SPEED) * 1000);
      const dark = document.documentElement.dataset.theme === "dark";
      if (dark !== colorsDark) {
        colorsDark = dark;
        colors = rowColors(mode, dark, rows);
      }
      const nowX = width * NOW_AT;
      const perMs = SPEED / 1000;
      const { cellMs } = layout;
      context.clearRect(0, 0, width, height);
      layout.visit(engine.onsets, engine.onsetVersion, now - nowX / perMs - 500, now + (width - nowX) / perMs, time, (row, block) => {
        const x = nowX + (block.column * cellMs - now) * perMs;
        const w = block.square ? size : cell - gap;
        if (x + w < 0 || x > width) return;
        const y = (rows - 1 - row) * (size + gap);
        const since = (now - block.at) / 1000;
        const color = colors[row];
        context.globalAlpha = shown * Math.min(1, Math.max(0, (time - block.born) / BORN_MS));
        if (since < 0) {
          const near = 1 - Math.min(1, Math.max(0, x - nowX) / (width - nowX));
          context.lineWidth = 1;
          context.strokeStyle = color.outline(0.75 * near * near + 0.08);
          context.strokeRect(x + 0.5, y + 0.5, w - 1, size - 1);
          return;
        }
        const pop = since < 0.8 ? 1 + 0.14 * Math.exp(-since * 9) * Math.cos(since * 14) : 1;
        context.fillStyle = color.fill(block.strength, since < 0.8 ? Math.exp(-since * 9) : 0);
        context.fillRect(x - (w * (pop - 1)) / 2, y - (size * (pop - 1)) / 2, w * pop, size * pop);
      });
      context.globalAlpha = 1;
    };

    const step = (time: number) => {
      const elapsed = previous === 0 ? 0 : Math.min(200, time - previous);
      previous = time;
      const position = getPosition();
      if (position != null) paint(clock.step(position, elapsed, playingRef.current), time, 1 - clock.veil);
      frame = window.requestAnimationFrame(step);
    };

    /** 不动的版本：每段音乐只画一帧，画在它开头几秒后，方块正好铺开。 */
    let still = 0;
    const drawStill = () => {
      const position = getPosition();
      const span = position == null ? null : engine.musicAt(position, 2_000);
      if (span != null) paint(Math.min(span.end, span.start + 5_000), Infinity, 1);
    };
    const begin = () => {
      window.cancelAnimationFrame(frame);
      window.clearInterval(still);
      previous = 0;
      if (reduced.matches) {
        drawStill();
        still = window.setInterval(drawStill, 1_000);
      } else {
        frame = window.requestAnimationFrame(step);
      }
    };
    begin();
    reduced.addEventListener?.("change", begin);
    return () => {
      window.cancelAnimationFrame(frame);
      window.clearInterval(still);
      reduced.removeEventListener?.("change", begin);
      observer?.disconnect();
    };
  }, [engine, getPosition, mode, rows]);

  return <canvas ref={canvasRef} className={`music-score ${className}`} aria-hidden="true" />;
}
