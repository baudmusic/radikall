import { useEffect, useMemo, useState } from "react";
import { broadcastDayKeyAt, groupByBroadcastDay, oldestReplayableDay, programStatusAt } from "../broadcastDay";
import { useClock, useElementWidth, useMediaQuery } from "../hooks";
import { playerCopy } from "../nowPlaying/copy";
import { ChevronIcon, PlayIcon } from "../nowPlaying/icons";
import { monthDay } from "../nowPlaying/time";
import type { LanguageCode, ProgramEntry, StationSummary } from "../types";
import { buildHourScale, DAY_PARTS } from "./hourScale";
import type { DayPartKey } from "./hourScale";
import { ProgramDetail } from "./ProgramDetail";
import { broadcastDayStartMillis } from "./scheduleItems";
import { ScheduleList } from "./ScheduleList";
import { WeekGrid } from "./WeekGrid";
import type { GridJump } from "./WeekGrid";

/** 一屏最多显示几天：默认是过去 7 天加今天。 */
const WEEK_COLUMNS = 8;
/** 一列至少这么宽才放得下标题；窗口不够宽时少显示几天，用左右箭头翻。 */
const MIN_DAY_COLUMN = 104;
/** 页面左右留白、详情面板（一直留着位置，开关时列数不跳）、时间轴。 */
const RESERVED_WIDTH = 48 + 300 + 24 + 56;
/** 内容最宽这么多（和 styles.css 的 .schedule-desktop 一致），再宽的窗口两边留白。 */
const MAX_CONTENT_WIDTH = 1600;
/** 「现在」放在可见区域靠上的地方，前面还能看到这么多分钟。 */
const NOW_LEAD_MINUTES = 60;

/**
 * 完整节目表：按 radiko 播出日（05:00 换日），往前 7 天到之后几天。
 * 手机一天一页（ScheduleList）；桌面 ≥980px 是八列周视图（WeekGrid）加右边的详情面板。
 */
export function SchedulePage({
  language,
  station,
  areaLabel,
  programs,
  loading,
  onBack,
  onOpenLive,
  onReplay,
}: {
  language: LanguageCode;
  station: StationSummary | null;
  areaLabel: string | null;
  programs: readonly ProgramEntry[];
  loading: boolean;
  onBack: () => void;
  /** 点了正在播的那一档：回到直播播放页。 */
  onOpenLive: () => void;
  /** 点了可回听的节目；为 null 时（回听没接好之前）只显示详情。 */
  onReplay: ((program: ProgramEntry) => void) | null;
}) {
  const copy = playerCopy(language);
  const nowMillis = useClock(30_000).getTime();
  const wide = useMediaQuery("(min-width: 980px)");
  const [pageWidth, pageRef] = useElementWidth<HTMLDivElement>();
  const columns = pageWidth === 0 ? WEEK_COLUMNS : clamp(Math.floor((pageWidth - RESERVED_WIDTH) / MIN_DAY_COLUMN), 3, WEEK_COLUMNS);
  const step = columns > 3 ? columns - 1 : columns;
  const days = useMemo(() => groupByBroadcastDay(programs), [programs]);
  const todayKey = broadcastDayKeyAt(nowMillis);
  const todayIndex = Math.max(0, days.findIndex((day) => day.dayKey === todayKey));
  // 默认最右边一列是今天，往左是过去几天。
  const defaultWindowStart = clamp(todayIndex - (columns - 1), 0, Math.max(0, days.length - columns));

  const [selectedDayKey, setSelectedDayKey] = useState(todayKey);
  const [windowStart, setWindowStart] = useState(defaultWindowStart);
  const [selected, setSelected] = useState<ProgramEntry | null>(null);
  const [jumpSignal, setJumpSignal] = useState(0);
  // 纵轴按全部日子算，列宽按详情面板开着时算：翻页、关掉详情时格子都不会上下跳。
  const columnWidth = Math.max(MIN_DAY_COLUMN * 0.9, (Math.min(pageWidth || MAX_CONTENT_WIDTH, MAX_CONTENT_WIDTH) - RESERVED_WIDTH) / columns);
  const scale = useMemo(() => buildHourScale(days, columnWidth), [days, columnWidth]);
  const nowMinute = () => Math.max(0, (Date.now() - broadcastDayStartMillis(todayKey)) / 60_000 - NOW_LEAD_MINUTES);
  const [gridJump, setGridJump] = useState<GridJump>(() => ({ minute: nowMinute(), smooth: false, seq: 0 }));
  const [part, setPart] = useState<DayPartKey>("morning");
  const scrollGrid = (minute: number, smooth: boolean) => setGridJump((value) => ({ minute, smooth, seq: value.seq + 1 }));

  // 窗口宽度变了、能放的列数变了，回到默认窗口（最右边是今天）。
  useEffect(() => {
    setWindowStart(defaultWindowStart);
    // 只看列数，节目表和时钟变化另有处理。
  }, [columns]);

  // 节目表到了（或者换了台）以后，回到今天、默认窗口、正在播的那一档。
  useEffect(() => {
    setSelectedDayKey(todayKey);
    setWindowStart(defaultWindowStart);
    setSelected(programs.find((program) => programStatusAt(program, Date.now()) === "on-air") ?? null);
    setJumpSignal((value) => value + 1);
    scrollGrid(nowMinute(), false);
    // 只看节目表本身，时钟走动不重置。
  }, [programs]);

  function jumpToNow(): void {
    setSelectedDayKey(todayKey);
    setWindowStart(defaultWindowStart);
    setSelected(programs.find((program) => programStatusAt(program, nowMillis) === "on-air") ?? null);
    setJumpSignal((value) => value + 1);
    scrollGrid(nowMinute(), true);
  }

  const windowDays = days.slice(windowStart, windowStart + columns);
  const rangeLabel = windowDays.length > 0
    ? `${monthDay(windowDays[0].dayKey)} – ${monthDay(windowDays[windowDays.length - 1].dayKey)}`
      // 「过去 7 天和今天」只在八列都放得下、停在默认位置时写。
      + (columns === WEEK_COLUMNS && windowStart === defaultWindowStart && todayIndex >= WEEK_COLUMNS - 1 ? ` · ${copy.pastWeek}` : "")
    : "";
  const maxWindowStart = Math.max(0, days.length - columns);
  const oldestDay = oldestReplayableDay(nowMillis);

  return (
    <div ref={pageRef} className="schedule-page">
      <header className="schedule-topbar">
        <button type="button" className="schedule-back" aria-label={copy.backToPlayer} onClick={onBack}>
          <ChevronIcon direction="left" />
        </button>
        <div className="schedule-heading">
          <h1>{copy.scheduleTitle}</h1>
          <div className="clip1">
            {station?.name ?? ""}
            {areaLabel ? ` · ${areaLabel}` : ""}
          </div>
        </div>
        {wide && windowDays.length > 0 ? (
          <div className="week-parts" role="group" aria-label={copy.dayParts}>
            {DAY_PARTS.map((item) => (
              <button
                key={item.key}
                type="button"
                className={part === item.key ? "current" : ""}
                aria-current={part === item.key ? "true" : undefined}
                onClick={() => scrollGrid(item.minute, true)}
              >
                {copy[item.key]}
              </button>
            ))}
          </div>
        ) : null}
        {wide && windowDays.length > 0 ? (
          <div className="week-nav">
            <button
              type="button"
              aria-label={copy.earlier}
              disabled={windowStart <= 0}
              onClick={() => setWindowStart((value) => clamp(value - step, 0, maxWindowStart))}
            >
              <ChevronIcon direction="left" size={18} />
            </button>
            <span className="tnum">{rangeLabel}</span>
            <button
              type="button"
              aria-label={copy.later}
              disabled={windowStart >= maxWindowStart}
              onClick={() => setWindowStart((value) => clamp(value + step, 0, maxWindowStart))}
            >
              <ChevronIcon direction="right" size={18} />
            </button>
          </div>
        ) : null}
        <button type="button" className="schedule-now" onClick={jumpToNow}>
          {copy.jumpToNow}
        </button>
      </header>

      {days.length === 0 ? (
        <p className="schedule-empty">{loading ? copy.loading : copy.noSchedule}</p>
      ) : wide ? (
        <div className="schedule-desktop">
          <div className="schedule-desktop-main">
            {/* 图例讲的是能不能回听；整张表都不能回听的台不用画。 */}
            {programs.some((program) => program.timefreeAvailable !== false) ? <div className="week-legend">
              <span><i className="replayable"><PlayIcon size={7} /></i>{copy.replayable}</span>
              <span><i className="not-replayable" />{copy.notReplayableLegend}</span>
              <span><i className="on-air" />{copy.onAir}</span>
              <span><i className="upcoming" />{copy.upcoming}</span>
              {days.some((day) => day.dayKey === oldestDay) ? (
                <span className="week-legend-note">{copy.expiryNote(monthDay(oldestDay))}</span>
              ) : null}
            </div> : null}
            <WeekGrid
              copy={copy}
              language={language}
              days={windowDays}
              scale={scale}
              columnWidth={columnWidth}
              todayKey={todayKey}
              nowMillis={nowMillis}
              selectedStartAt={selected?.startAt ?? null}
              jump={gridJump}
              onPartChange={setPart}
              onSelect={setSelected}
              onOpenLive={onOpenLive}
              onReplay={onReplay}
            />
          </div>
          {selected != null ? (
            <aside className="schedule-detail-pane">
              <ProgramDetail
                copy={copy}
                language={language}
                program={selected}
                status={programStatusAt(selected, nowMillis)}
                nowMillis={nowMillis}
                todayKey={todayKey}
                variant="pane"
                onClose={() => setSelected(null)}
              />
            </aside>
          ) : null}
        </div>
      ) : (
        <ScheduleList
          copy={copy}
          language={language}
          days={days}
          todayKey={todayKey}
          nowMillis={nowMillis}
          selectedDayKey={selectedDayKey}
          jumpSignal={jumpSignal}
          onSelectDay={setSelectedDayKey}
          onOpenLive={onOpenLive}
          onReplay={onReplay}
        />
      )}
    </div>
  );
}

function clamp(value: number, min: number, max: number): number {
  return Math.min(Math.max(value, min), max);
}
