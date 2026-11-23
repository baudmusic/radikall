import { useEffect, useRef } from "react";
import { broadcastClock, parseTokyoCompactTimestamp, programStatusAt, tokyoCompactTimestamp } from "../broadcastDay";
import type { PlayerCopy } from "../nowPlaying/copy";
import { PlayIcon } from "../nowPlaying/icons";
import { clockOf, dayOfMonth, weekdayOf } from "../nowPlaying/time";
import type { LanguageCode, ProgramEntry } from "../types";
import { broadcastDayStartMillis, scheduleItems } from "./scheduleItems";
import type { ScheduleDay } from "./ScheduleList";

/**
 * 每分钟 2px，一个播出日（05:00–29:00）高 2880px，在格子里上下滚动。
 * 草案里的 1px / 分钟只够画 J-WAVE 那种一档一小时的电台；10 分钟、30 分钟的节目一多，就只剩看不清的细缝。
 */
const MINUTE_PX = 2;
const DAY_MINUTES = 24 * 60;
const HOURS = Array.from({ length: 24 }, (_, index) => index + 5);

/**
 * 桌面周视图：八列（默认过去 7 天 + 今天），纵轴是播出日的 05:00–29:00，节目按时长画成方块。
 * 方块的样子按四种状态区分（见 canvas「节目的四种状态」），选中的方块是瑠璃色边框。
 */
export function WeekGrid({
  copy,
  language,
  days,
  todayKey,
  nowMillis,
  selectedStartAt,
  jumpSignal,
  onSelect,
  onOpenLive,
  onReplay,
}: {
  copy: PlayerCopy;
  language: LanguageCode;
  /** 当前窗口里的那几天（通常 8 天）。 */
  days: readonly ScheduleDay[];
  todayKey: string;
  nowMillis: number;
  selectedStartAt: string | null;
  /** 每次「回到现在」加一，滚到现在的时刻。 */
  jumpSignal: number;
  onSelect: (program: ProgramEntry) => void;
  onOpenLive: () => void;
  onReplay: ((program: ProgramEntry) => void) | null;
}) {
  const bodyRef = useRef<HTMLDivElement | null>(null);
  const todayStart = broadcastDayStartMillis(todayKey);
  const nowTop = ((nowMillis - todayStart) / 60_000) * MINUTE_PX;
  const showsToday = days.some((day) => day.dayKey === todayKey);

  useEffect(() => {
    const body = bodyRef.current;
    if (body == null) {
      return;
    }
    // 「现在」放在可见区域靠上的地方，前面还能看到一个小时。
    body.scrollTop = Math.max(0, nowTop - 60 * MINUTE_PX);
    // 只在打开和「回到现在」时滚动，时钟走动不跟着滚。
  }, [jumpSignal]);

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

      <div ref={bodyRef} className="week-body">
        <div className="week-canvas" style={{ gridTemplateColumns: columns, height: DAY_MINUTES * MINUTE_PX }}>
          <div className="week-hours">
            {HOURS.map((hour) => (
              <span key={hour} className="tnum" style={{ top: (hour - 5) * 60 * MINUTE_PX - 7 }}>
                {String(hour).padStart(2, "0")}:00
              </span>
            ))}
            {showsToday && nowTop >= 0 && nowTop <= DAY_MINUTES * MINUTE_PX ? (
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
                    nowMillis={nowMillis}
                    selected={item.program.startAt === selectedStartAt}
                    onSelect={onSelect}
                    onOpenLive={onOpenLive}
                    onReplay={onReplay}
                  />
                );
              })}
              {day.dayKey === todayKey && nowTop >= 0 && nowTop <= DAY_MINUTES * MINUTE_PX ? (
                <>
                  <div className="week-now-line" style={{ top: nowTop - 1 }} />
                  <div className="week-now-dot" style={{ top: nowTop - 4 }} />
                </>
              ) : null}
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}

function WeekBlock({
  copy,
  program,
  dayKey,
  nowMillis,
  selected,
  onSelect,
  onOpenLive,
  onReplay,
}: {
  copy: PlayerCopy;
  program: ProgramEntry;
  dayKey: string;
  nowMillis: number;
  selected: boolean;
  onSelect: (program: ProgramEntry) => void;
  onOpenLive: () => void;
  onReplay: ((program: ProgramEntry) => void) | null;
}) {
  const dayStart = broadcastDayStartMillis(dayKey);
  const start = parseTokyoCompactTimestamp(program.startAt) ?? dayStart;
  const end = parseTokyoCompactTimestamp(program.endAt) ?? start;
  const top = Math.max(0, (start - dayStart) / 60_000) * MINUTE_PX;
  const bottom = Math.min(DAY_MINUTES, (end - dayStart) / 60_000) * MINUTE_PX;
  const height = Math.max(12, bottom - top - 2);
  const status = programStatusAt(program, nowMillis);
  // 太矮（不到 8 分钟左右）的方块放不下一行字，只画色块，鼠标悬停看标题，点它在右边看详情。
  const bare = height < 16;
  const tiny = !bare && height < 40;
  const showPerformer = !bare && !tiny && height >= 96 && program.performer;
  const lines = Math.max(1, Math.min(5, Math.floor((height - 8 - 15 - (showPerformer ? 16 : 0)) / 17)));
  const time = broadcastClock(program.startAt, dayKey);

  const body = bare ? null : tiny ? (
    <div className="clip1 week-block-line">
      <span className="tnum">{time}</span> {program.title}
    </div>
  ) : (
    <>
      {status === "replayable" ? (
        <span className="week-block-play" aria-label={copy.replayable}>
          <PlayIcon size={10} />
        </span>
      ) : null}
      <div className="week-block-time tnum">{time}</div>
      <div className="week-block-title" style={{ WebkitLineClamp: lines }}>{program.title}</div>
      {showPerformer ? <div className="clip1 week-block-performer">{program.performer}</div> : null}
    </>
  );

  const className = `week-block ${status} ${selected ? "selected" : ""} ${tiny ? "tiny" : ""} ${bare ? "bare" : ""}`;
  const style = { top, height };
  // 不可回听的节目点了没有反应。
  if (status === "not-replayable") {
    return (
      <div className={className} style={style} title={`${program.title} · ${copy.notReplayable}`}>
        {body}
      </div>
    );
  }

  function handleClick(): void {
    if (status === "on-air") {
      onOpenLive();
    } else if (status === "replayable" && onReplay != null) {
      onReplay(program);
    } else {
      onSelect(program);
    }
  }

  return (
    <button type="button" className={className} style={style} aria-pressed={selected} title={program.title} onClick={handleClick}>
      {body}
    </button>
  );
}
