import { useEffect, useMemo, useRef, useState } from "react";
import { broadcastClock, oldestReplayableDay, programStatusAt } from "../broadcastDay";
import type { ProgramStatus } from "../broadcastDay";
import type { PlayerCopy } from "../nowPlaying/copy";
import { ChevronIcon, PlayIcon } from "../nowPlaying/icons";
import { dayOfMonth, fractionWithin, minutesUntil, weekdayOf } from "../nowPlaying/time";
import type { LanguageCode, ProgramEntry } from "../types";
import { ProgramDetail } from "./ProgramDetail";
import { broadcastHour, itemStart, scheduleItems } from "./scheduleItems";
import type { ScheduleItem } from "./scheduleItems";

export interface ScheduleDay {
  dayKey: string;
  programs: ProgramEntry[];
}

/**
 * 手机节目表：顶部日期条（往前 7 天到之后几天，今天写「今天」），一天一页，分早上 / 白天 / 晚上 / 深夜四组。
 * 每行右边按状态：可回听 ▶、不可回听（字最浅、点了没反应）、正在播（红点红线）、未播出 ⌄（就地展开详情）。
 */
export function ScheduleList({
  copy,
  language,
  days,
  todayKey,
  nowMillis,
  selectedDayKey,
  jumpSignal,
  onSelectDay,
  onOpenLive,
  onReplay,
}: {
  copy: PlayerCopy;
  language: LanguageCode;
  days: readonly ScheduleDay[];
  todayKey: string;
  nowMillis: number;
  selectedDayKey: string;
  /** 每次「回到现在」加一，滚到正在播的那一行。 */
  jumpSignal: number;
  onSelectDay: (dayKey: string) => void;
  onOpenLive: () => void;
  /** 点可回听的节目；为 null 时（回听没接好之前）就地展开详情。 */
  onReplay: ((program: ProgramEntry) => void) | null;
}) {
  const stripRef = useRef<HTMLDivElement | null>(null);
  const listRef = useRef<HTMLDivElement | null>(null);
  const [expanded, setExpanded] = useState<string | null>(null);
  const day = days.find((item) => item.dayKey === selectedDayKey) ?? null;
  const items = useMemo(() => (day == null ? [] : scheduleItems(day.programs)), [day]);
  const oldestDay = oldestReplayableDay(nowMillis);

  const groups = useMemo(() => {
    const ranges: Array<{ name: string; range: string; note?: string; from: number; to: number }> = [
      { name: copy.morning, range: "05:00 – 10:00", from: 5, to: 10 },
      { name: copy.daytime, range: "10:00 – 17:00", from: 10, to: 17 },
      { name: copy.evening, range: "17:00 – 24:00", from: 17, to: 24 },
      { name: copy.lateNight, range: "24:00 – 29:00", note: copy.lateNightNote, from: 24, to: 99 },
    ];
    return ranges
      .map((range) => ({
        ...range,
        items: items.filter((item) => {
          const hour = broadcastHour(itemStart(item), selectedDayKey);
          return hour >= range.from && hour < range.to;
        }),
      }))
      .filter((group) => group.items.length > 0);
  }, [copy, items, selectedDayKey]);

  useEffect(() => {
    setExpanded(null);
    const strip = stripRef.current;
    const tab = strip?.querySelector<HTMLElement>('[aria-selected="true"]');
    if (strip != null && tab != null) {
      strip.scrollTo({ left: tab.offsetLeft - (strip.clientWidth - tab.offsetWidth) / 2, behavior: "smooth" });
    }
  }, [selectedDayKey]);

  // 打开今天、或者按了「回到现在」，滚到正在播的那一行。
  useEffect(() => {
    if (selectedDayKey !== todayKey) {
      return;
    }
    const frame = window.requestAnimationFrame(() => {
      listRef.current?.querySelector<HTMLElement>('[data-status="on-air"]')?.scrollIntoView({ block: "center" });
    });
    return () => window.cancelAnimationFrame(frame);
  }, [jumpSignal, selectedDayKey, todayKey]);

  return (
    <div className="schedule-list">
      <div ref={stripRef} className="day-strip" role="tablist" aria-label={copy.dates}>
        {days.map((item) => {
          const selected = item.dayKey === selectedDayKey;
          return (
            <button
              key={item.dayKey}
              type="button"
              role="tab"
              aria-selected={selected}
              className={`day-tab ${selected ? "selected" : ""} ${item.dayKey < todayKey ? "past" : ""}`}
              onClick={() => onSelectDay(item.dayKey)}
            >
              <span>{item.dayKey === todayKey ? copy.today : weekdayOf(item.dayKey, language)}</span>
              <strong className="tnum">{dayOfMonth(item.dayKey)}</strong>
            </button>
          );
        })}
      </div>

      {selectedDayKey === oldestDay && selectedDayKey !== todayKey ? (
        <div className="schedule-hint">{copy.oldestDayHint}</div>
      ) : null}

      <div ref={listRef}>
        {groups.length === 0 ? <p className="schedule-empty">{copy.noPrograms}</p> : null}
        {groups.map((group) => (
          <section key={group.name} className="schedule-group">
            <div className="schedule-group-head">
              <span className="schedule-group-name">{group.name}</span>
              <span className="tnum">
                {group.range}
                {group.note ? ` · ${group.note}` : ""}
              </span>
            </div>
            {group.items.map((item) => (
              <ScheduleRow
                key={itemStart(item)}
                copy={copy}
                language={language}
                item={item}
                dayKey={selectedDayKey}
                todayKey={todayKey}
                nowMillis={nowMillis}
                expanded={item.kind === "program" && expanded === item.program.startAt}
                onToggle={(startAt) => setExpanded((value) => (value === startAt ? null : startAt))}
                onOpenLive={onOpenLive}
                onReplay={onReplay}
              />
            ))}
          </section>
        ))}
      </div>
    </div>
  );
}

function ScheduleRow({
  copy,
  language,
  item,
  dayKey,
  todayKey,
  nowMillis,
  expanded,
  onToggle,
  onOpenLive,
  onReplay,
}: {
  copy: PlayerCopy;
  language: LanguageCode;
  item: ScheduleItem;
  dayKey: string;
  todayKey: string;
  nowMillis: number;
  expanded: boolean;
  onToggle: (startAt: string) => void;
  onOpenLive: () => void;
  onReplay: ((program: ProgramEntry) => void) | null;
}) {
  if (item.kind === "off-air") {
    const start = broadcastClock(item.startAt, dayKey);
    return (
      <div className="schedule-off-air">
        <span className="schedule-time tnum">{start}</span>
        <span>
          {copy.offAir} · {start} – {broadcastClock(item.endAt, dayKey)}
        </span>
      </div>
    );
  }

  const { program } = item;
  const status: ProgramStatus = programStatusAt(program, nowMillis);
  const content = (
    <>
      <div className="schedule-time tnum">
        <strong>{broadcastClock(program.startAt, dayKey)}</strong>
        <span>{broadcastClock(program.endAt, dayKey)}</span>
      </div>
      <div className="schedule-copy">
        <div className="schedule-title-line">
          {status === "on-air" ? <i className="schedule-live-dot" aria-hidden="true" /> : null}
          <div className="clip1 schedule-title">{program.title}</div>
        </div>
        {program.performer ? <div className="clip1 schedule-performer">{program.performer}</div> : null}
        {status === "on-air" ? (
          <div className="schedule-on-air tnum">
            {copy.onAir} · {copy.remaining(copy.duration(minutesUntil(nowMillis, program.endAt) ?? 0))}
          </div>
        ) : null}
      </div>
      {status === "replayable" ? (
        <span className="schedule-play" aria-label={copy.replayable}>
          <PlayIcon size={12} />
        </span>
      ) : status === "not-replayable" ? (
        <span className="schedule-blocked">{copy.notReplayable}</span>
      ) : status === "upcoming" ? (
        <span className={`schedule-chevron ${expanded ? "open" : ""}`}>
          <ChevronIcon direction="down" size={18} />
        </span>
      ) : null}
      {status === "on-air" ? (
        <span
          className="schedule-progress"
          style={{ width: `${(fractionWithin(nowMillis, program.startAt, program.endAt) * 100).toFixed(1)}%` }}
        />
      ) : null}
    </>
  );

  const className = `schedule-row ${status} ${expanded ? "expanded" : ""}`;
  // 不可回听：radiko 标记了不能回听的节目，点了没有任何反应，所以不做成按钮。
  if (status === "not-replayable") {
    return (
      <div className={className} data-status={status}>
        {content}
      </div>
    );
  }

  function handleClick(): void {
    if (status === "on-air") {
      onOpenLive();
    } else if (status === "replayable" && onReplay != null) {
      onReplay(program);
    } else {
      onToggle(program.startAt);
    }
  }

  return (
    <>
      <button
        type="button"
        className={className}
        data-status={status}
        aria-expanded={status === "on-air" ? undefined : expanded}
        onClick={handleClick}
      >
        {content}
      </button>
      {expanded ? (
        <div className="schedule-expansion">
          <ProgramDetail
            copy={copy}
            language={language}
            program={program}
            status={status}
            nowMillis={nowMillis}
            todayKey={todayKey}
            variant="inline"
          />
        </div>
      ) : null}
    </>
  );
}
