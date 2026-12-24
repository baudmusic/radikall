import { useLayoutEffect, useRef, useState, type CSSProperties, type RefObject } from "react";
import { parseTokyoCompactTimestamp } from "../broadcastDay";
import type { DiscoverCopy } from "./copy";
import type { Topic } from "./topics";

const DAY_MS = 86_400_000;
/** 超过一分半的画成长块。 */
const LONG_MS = 90_000;
const SHORT = 6;
const LONG = 14;
const GAP = 2;
/** 一层：方块 6 加间隔 2。 */
const STEP = 8;
/** 颜色只有五档，叠得再高也用最浅的那档。 */
const SHADES = 5;

interface Block {
  key: string;
  owner: string;
  news: boolean;
  long: boolean;
  x: number;
  level: number;
}

function layout(topic: Topic, dayKey: string, width: number): { blocks: Block[]; levels: number } {
  const dayStart = parseTokyoCompactTimestamp(`${dayKey}050000`) ?? 0;
  const pieces = [...topic.talks.map((talk) => ({ talk, news: false })), ...topic.news.map((talk) => ({ talk, news: true }))]
    .flatMap(({ talk, news }) => talk.parts.map((part) => ({ owner: talk.id, news, part })))
    .sort((a, b) => a.part.start - b.part.start);
  // 每一层最右边到哪儿了：放得下就放最下面一层，和别的挤在一起就往上叠。
  const ends: number[] = [];
  const blocks = pieces.map(({ owner, news, part }, index) => {
    const long = part.end - part.start > LONG_MS;
    const size = long ? LONG : SHORT;
    const x = Math.max(0, Math.min(((part.start - dayStart) / DAY_MS) * width, width - size));
    let level = 0;
    while (ends[level] != null && ends[level] + GAP > x) level += 1;
    ends[level] = x + size;
    return { key: `${owner}-${index}`, owner, news, long, x, level };
  });
  return { blocks, levels: Math.max(1, ends.length) };
}

/**
 * 一天的谱（canvas「发现页」）：横着是早上 5 点到第二天 5 点，一块就是一段，同一时间聊的往上叠。
 * 长块超过一分半，空心的是新闻播报。颜色是用户给回听定的那一组，越往上越浅。只用来看，操作都在下面的列表里。
 */
export function DayStrip({ topic, dayKey, width, active = null }: {
  topic: Topic;
  dayKey: string;
  /** 实际有多宽（像素）：方块不随宽度缩放，叠不叠要按真的宽度算。 */
  width: number;
  /** 正在听的那一档。 */
  active?: string | null;
}) {
  const { blocks, levels } = layout(topic, dayKey, width);
  return (
    <div className="day-score" aria-hidden="true" style={{ height: 5 + levels * STEP }}>
      {blocks.map((block) => (
        <i
          key={block.key}
          className={`${block.long ? "long" : ""} ${block.news ? "news" : ""} ${block.owner === active ? "on" : ""}`.trim()}
          style={{ left: block.x, bottom: 3 + block.level * STEP, "--k": `var(--day-${Math.min(block.level, SHADES - 1)})` } as CSSProperties}
        />
      ))}
    </div>
  );
}

const AXIS = [0, 7 / 24, 13 / 24, 19 / 24, 1];

export function DayAxis({ copy }: { copy: DiscoverCopy }) {
  return (
    <div className="day-score-axis tnum" aria-hidden="true">
      {AXIS.map((at, index) => <span key={at} style={{ left: `${(at * 100).toFixed(2)}%` }}>{copy.axis[index]}</span>)}
    </div>
  );
}

/** 谱画在多宽的地方。量到之前先按屏幕宽度估一个，第一帧就差不多是对的。 */
export function useStripWidth(guess: () => number): [RefObject<HTMLDivElement>, number] {
  const ref = useRef<HTMLDivElement>(null);
  const [width, setWidth] = useState(guess);
  useLayoutEffect(() => {
    const element = ref.current;
    if (element == null) return;
    const measure = () => {
      const next = element.clientWidth;
      if (next > 0) setWidth(next);
    };
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    return () => observer.disconnect();
  }, []);
  return [ref, width];
}
