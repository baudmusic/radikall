import { useEffect, useLayoutEffect, useRef, useState } from "react";
import type { FocusEvent, MouseEvent } from "react";
import { createPortal } from "react-dom";
import { broadcastClock, parseTokyoCompactTimestamp, programStatusAt, tokyoCompactTimestamp } from "../broadcastDay";
import type { PlayerCopy } from "../nowPlaying/copy";
import { PlayIcon } from "../nowPlaying/icons";
import { clockOf, dayOfMonth, weekdayOf } from "../nowPlaying/time";
import type { LanguageCode, ProgramEntry } from "../types";
import { blockLayout, DAY_MINUTES, dayPartAt } from "./hourScale";
import type { DayPartKey, HourScale } from "./hourScale";
import { broadcastDayStartMillis, scheduleItems } from "./scheduleItems";
import type { ScheduleDay } from "./ScheduleList";

const HOURS = Array.from({ length: 24 }, (_, index) => index + 5);
/** 鼠标停这么久才出提示；刚看过一个，挪到旁边马上就出。 */
const TIP_DELAY_MS = 260;
const TIP_WARM_MS = 400;

/** 请求滚到某一分钟：seq 每次加一，同一个位置点两次也算两次。 */
export interface GridJump {
  minute: number;
  smooth: boolean;
  seq: number;
}

interface BlockTip {
  program: ProgramEntry;
  dayKey: string;
  rect: DOMRect;
}

/**
 * 桌面周视图：默认过去 7 天 + 今天，纵轴是播出日的 05:00–29:00，每个小时的高度看这个小时有多挤（hourScale.ts）。
 * 方块的样子按四种状态区分（见 canvas「节目的四种状态」），选中的方块是瑠璃色边框。字没显示全的方块，鼠标悬停出完整的标题、主持人和时段。
 */
export function WeekGrid({
  copy,
  language,
  days,
  scale,
  columnWidth,
  todayKey,
  nowMillis,
  selectedStartAt,
  jump,
  onPartChange,
  onSelect,
  onOpenLive,
  onReplay,
}: {
  copy: PlayerCopy;
  language: LanguageCode;
  /** 当前窗口里的那几天（通常 8 天）。 */
  days: readonly ScheduleDay[];
  scale: HourScale;
  /** 一列大概多宽，用来估标题要几行。 */
  columnWidth: number;
  todayKey: string;
  nowMillis: number;
  selectedStartAt: string | null;
  jump: GridJump;
  /** 滚到了早上 / 白天 / 晚上 / 深夜哪一段。 */
  onPartChange: (part: DayPartKey) => void;
  onSelect: (program: ProgramEntry) => void;
  onOpenLive: () => void;
  onReplay: ((program: ProgramEntry) => void) | null;
}) {
  const bodyRef = useRef<HTMLDivElement | null>(null);
  const nowMinute = (nowMillis - broadcastDayStartMillis(todayKey)) / 60_000;
  const nowTop = scale.yOf(nowMinute);
  const showsNow = days.some((day) => day.dayKey === todayKey) && nowMinute >= 0 && nowMinute <= DAY_MINUTES;
  const { tip, showTip, hideTip } = useBlockTip();

  const opened = useRef(false);
  useEffect(() => {
    const body = bodyRef.current;
    if (body == null) {
      return;
    }
    // 刚打开时直接就位，不从 05:00 滑下来。
    const smooth = jump.smooth && opened.current;
    opened.current = true;
    const reduced = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    body.scrollTo({ top: scale.yOf(jump.minute), behavior: smooth && !reduced ? "smooth" : "auto" });
    // 只在打开、「回到现在」、点时段时滚动，时钟走动不跟着滚。
  }, [jump.seq]);

  // 纵轴变了（窗口宽度变了、节目表刷新了）：可见区域顶端还停在原来那个时刻。
  const previousScale = useRef(scale);
  useLayoutEffect(() => {
    const body = bodyRef.current;
    if (body != null && previousScale.current !== scale) {
      body.scrollTop = scale.yOf(previousScale.current.minuteAt(body.scrollTop));
    }
    previousScale.current = scale;
  }, [scale]);

  const reportPart = () => {
    const body = bodyRef.current;
    if (body != null) onPartChange(dayPartAt(scale, body.scrollTop, body.clientHeight));
  };
  useEffect(reportPart, [scale, onPartChange]);

  const columns = `56px repeat(${days.length}, minmax(0, 1fr))`;

  return (
    <div className="week-grid">
      <div className="week-head" style={{ gridTemplateColumns: columns }}>
        <div />
        {days.map((day) => (
          <div
            key={day.dayKey}
            className={`week-day ${day.dayKey === todayKey ? "today" : ""} ${day.dayKey < todayKey ? "past" : ""}`}
          >
            <span>{day.dayKey === todayKey ? copy.today : weekdayOf(day.dayKey, language)}</span>
            <strong className="tnum">{dayOfMonth(day.dayKey)}</strong>
          </div>
        ))}
      </div>

      <div
        ref={bodyRef}
        className="week-body"
        onScroll={() => {
          hideTip();
          reportPart();
        }}
      >
        <div className="week-canvas" style={{ gridTemplateColumns: columns, height: scale.total }}>
          {/* 整点一条线，半点一条更淡的线，短节目多的时候好对时间。 */}
          <div className="week-lines" aria-hidden="true">
            {HOURS.map((hour, index) => (
              <i key={hour} style={{ top: scale.offsets[index] }} />
            ))}
            {HOURS.map((hour, index) => (
              <i key={`half${hour}`} className="half" style={{ top: scale.yOf(index * 60 + 30) }} />
            ))}
          </div>
          <div className="week-hours">
            {HOURS.map((hour, index) => (
              // 「现在」的红字附近不再写整点，免得叠在一起。
              showsNow && Math.abs(scale.offsets[index] - nowTop) < 16 ? null : (
                <span key={hour} className="tnum" style={{ top: scale.offsets[index] - 7 }}>
                  {String(hour).padStart(2, "0")}:00
                </span>
              )
            ))}
            {showsNow ? (
              <span className="week-now-pill tnum" style={{ top: nowTop - 9 }}>
                {clockOf(tokyoCompactTimestamp(new Date(nowMillis)))}
              </span>
            ) : null}
          </div>
          {days.map((day) => (
            <div key={day.dayKey} className="week-column">
              {scheduleItems(day.programs).map((item) => {
                if (item.kind === "off-air") {
                  return null;
                }
                return (
                  <WeekBlock
                    key={item.program.startAt}
                    copy={copy}
                    program={item.program}
                    dayKey={day.dayKey}
                    scale={scale}
                    columnWidth={columnWidth}
                    nowMillis={nowMillis}
                    selected={item.program.startAt === selectedStartAt}
                    onShowTip={showTip}
                    onHideTip={hideTip}
                    onSelect={onSelect}
                    onOpenLive={onOpenLive}
                    onReplay={onReplay}
                  />
                );
              })}
              {day.dayKey === todayKey && showsNow ? (
                <>
                  <div className="week-now-line" style={{ top: nowTop - 1 }} />
                  <div className="week-now-dot" style={{ top: nowTop - 4 }} />
                </>
              ) : null}
            </div>
          ))}
        </div>
      </div>
      {tip != null ? <WeekTip copy={copy} tip={tip} nowMillis={nowMillis} /> : null}
    </div>
  );
}

function WeekBlock({
  copy,
  program,
  dayKey,
  scale,
  columnWidth,
  nowMillis,
  selected,
  onShowTip,
  onHideTip,
  onSelect,
  onOpenLive,
  onReplay,
}: {
  copy: PlayerCopy;
  program: ProgramEntry;
  dayKey: string;
  scale: HourScale;
  columnWidth: number;
  nowMillis: number;
  selected: boolean;
  onShowTip: (tip: BlockTip) => void;
  onHideTip: () => void;
  onSelect: (program: ProgramEntry) => void;
  onOpenLive: () => void;
  onReplay: ((program: ProgramEntry) => void) | null;
}) {
  const dayStart = broadcastDayStartMillis(dayKey);
  const start = parseTokyoCompactTimestamp(program.startAt) ?? dayStart;
  const end = parseTokyoCompactTimestamp(program.endAt) ?? start;
  const top = scale.yOf((start - dayStart) / 60_000);
  const height = Math.max(4, scale.yOf((end - dayStart) / 60_000) - top - 2);
  const status = programStatusAt(program, nowMillis);
  const layout = blockLayout(height, program.title, program.performer, columnWidth);
  const time = broadcastClock(program.startAt, dayKey);

  const inlineTime = (
    <span className="tnum">
      {time}
      {status === "replayable" ? <PlayIcon size={7} /> : null}
    </span>
  );

  const body = layout.kind === "bare" ? null : layout.kind === "line" ? (
    <div className="clip1 week-block-line">
      {inlineTime} {program.title}
    </div>
  ) : layout.kind === "compact" ? (
    <div className="week-block-compact" style={{ WebkitLineClamp: layout.lines }}>
      {inlineTime} {program.title}
    </div>
  ) : (
    <>
      {status === "replayable" ? (
        <span className="week-block-play" aria-label={copy.replayable}>
          <PlayIcon size={10} />
        </span>
      ) : null}
      <div className="week-block-time tnum">{time}</div>
      <div className="week-block-title" style={{ WebkitLineClamp: layout.lines }}>{program.title}</div>
      {layout.performer ? <div className="clip1 week-block-performer">{program.performer}</div> : null}
    </>
  );

  /** 字都显示全了的方块不出提示。 */
  function offerTip(event: MouseEvent<HTMLElement> | FocusEvent<HTMLElement>): void {
    const element = event.currentTarget;
    const cut = [...element.querySelectorAll<HTMLElement>(".clip1, .week-block-title, .week-block-compact")]
      .some((text) => text.scrollHeight > text.clientHeight + 1 || text.scrollWidth > text.clientWidth + 1);
    const performerHidden = Boolean(program.performer) && !(layout.kind === "full" && layout.performer);
    if (layout.kind === "bare" || cut || performerHidden) {
      onShowTip({ program, dayKey, rect: element.getBoundingClientRect() });
    }
  }

  const className = `week-block ${status} ${selected ? "selected" : ""} ${layout.kind}`;
  const style = { top, height };
  const hover = { onMouseEnter: offerTip, onMouseLeave: onHideTip };
  // 不可回听的节目点了没有反应。
  if (status === "not-replayable") {
    return (
      <div className={className} style={style} {...hover}>
        {body}
      </div>
    );
  }

  function handleClick(): void {
    onHideTip();
    if (status === "on-air") {
      onOpenLive();
    } else if (status === "replayable" && onReplay != null) {
      onReplay(program);
    } else {
      onSelect(program);
    }
  }

  return (
    <button
      type="button"
      className={className}
      style={style}
      aria-pressed={selected}
      aria-label={layout.kind === "bare" ? `${time} ${program.title}` : undefined}
      onClick={handleClick}
      onFocus={(event) => {
        // 只有键盘走到这里时才出；鼠标点击也会聚焦，那时马上要打开别的页面了。
        if (event.currentTarget.matches(":focus-visible")) offerTip(event);
      }}
      onBlur={onHideTip}
      {...hover}
    >
      {body}
    </button>
  );
}

/** 悬停提示什么时候出、什么时候收。 */
function useBlockTip() {
  const [tip, setTip] = useState<BlockTip | null>(null);
  const timer = useRef<number | undefined>(undefined);
  const hiddenAt = useRef(0);
  const shown = useRef(false);
  const actions = useRef({
    showTip: (next: BlockTip) => {
      window.clearTimeout(timer.current);
      const warm = performance.now() - hiddenAt.current < TIP_WARM_MS;
      timer.current = window.setTimeout(() => {
        shown.current = true;
        setTip(next);
      }, warm ? 0 : TIP_DELAY_MS);
    },
    hideTip: () => {
      window.clearTimeout(timer.current);
      if (!shown.current) return;
      shown.current = false;
      hiddenAt.current = performance.now();
      setTip(null);
    },
  });
  useEffect(() => () => window.clearTimeout(timer.current), []);
  return { tip, ...actions.current };
}

const TIP_WIDTH = 260;

/** 悬停提示：完整的标题、主持人和时段。放在方块右边，右边放不下就放左边；挂在 body 上，不受页面滑动动画影响。 */
function WeekTip({ copy, tip, nowMillis }: { copy: PlayerCopy; tip: BlockTip; nowMillis: number }) {
  const { program, dayKey, rect } = tip;
  const ref = useRef<HTMLDivElement | null>(null);
  const [top, setTop] = useState(rect.top);
  useLayoutEffect(() => {
    const height = ref.current?.offsetHeight ?? 0;
    setTop(Math.max(8, Math.min(rect.top, window.innerHeight - height - 8)));
  }, [rect]);
  const right = rect.right + 8;
  const left = right + TIP_WIDTH <= window.innerWidth - 8 ? right : Math.max(8, rect.left - 8 - TIP_WIDTH);
  const status = { "on-air": copy.onAir, replayable: copy.replayable, "not-replayable": copy.notReplayable, upcoming: copy.upcoming }[
    programStatusAt(program, nowMillis)
  ];
  return createPortal(
    <div ref={ref} className="week-tip" role="tooltip" style={{ left, top, width: TIP_WIDTH }}>
      <div className="week-tip-when tnum">
        {broadcastClock(program.startAt, dayKey)} – {broadcastClock(program.endAt, dayKey)} · {status}
      </div>
      <strong>{program.title}</strong>
      {program.performer ? <div className="week-tip-performer">{program.performer}</div> : null}
    </div>,
    document.body,
  );
}
