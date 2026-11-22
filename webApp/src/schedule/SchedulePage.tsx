import { useEffect, useMemo, useState } from "react";
import { broadcastDayKeyAt, groupByBroadcastDay, oldestReplayableDay, programStatusAt } from "../broadcastDay";
import { useClock, useMediaQuery } from "../hooks";
import { playerCopy } from "../nowPlaying/copy";
import { ChevronIcon, PlayIcon } from "../nowPlaying/icons";
import { monthDay } from "../nowPlaying/time";
import type { LanguageCode, ProgramEntry, StationSummary } from "../types";
import { ProgramDetail } from "./ProgramDetail";
import { ScheduleList } from "./ScheduleList";
import { WeekGrid } from "./WeekGrid";

const WEEK_COLUMNS = 8;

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
  const days = useMemo(() => groupByBroadcastDay(programs), [programs]);
  const todayKey = broadcastDayKeyAt(nowMillis);
  const todayIndex = Math.max(0, days.findIndex((day) => day.dayKey === todayKey));
  const defaultWindowStart = clamp(todayIndex - (WEEK_COLUMNS - 1), 0, Math.max(0, days.length - WEEK_COLUMNS));

  const [selectedDayKey, setSelectedDayKey] = useState(todayKey);
  const [windowStart, setWindowStart] = useState(defaultWindowStart);
  const [selected, setSelected] = useState<ProgramEntry | null>(null);
  const [jumpSignal, setJumpSignal] = useState(0);

  // 节目表到了（或者换了台）以后，回到今天、默认窗口、正在播的那一档。
  useEffect(() => {
    setSelectedDayKey(todayKey);
    setWindowStart(defaultWindowStart);
    setSelected(programs.find((program) => programStatusAt(program, Date.now()) === "on-air") ?? null);
    setJumpSignal((value) => value + 1);
    // 只看节目表本身，时钟走动不重置。
  }, [programs]);

  function jumpToNow(): void {
    setSelectedDayKey(todayKey);
    setWindowStart(defaultWindowStart);
    setSelected(programs.find((program) => programStatusAt(program, nowMillis) === "on-air") ?? null);
    setJumpSignal((value) => value + 1);
  }

  const windowDays = days.slice(windowStart, windowStart + WEEK_COLUMNS);
  const rangeLabel = windowDays.length > 0
    ? `${monthDay(windowDays[0].dayKey)} – ${monthDay(windowDays[windowDays.length - 1].dayKey)}`
      + (windowStart === defaultWindowStart && todayIndex >= WEEK_COLUMNS - 1 ? ` · ${copy.pastWeek}` : "")
    : "";
  const maxWindowStart = Math.max(0, days.length - WEEK_COLUMNS);
  const oldestDay = oldestReplayableDay(nowMillis);

  return (
    <div className="schedule-page">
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
          <div className="week-nav">
            <button
              type="button"
              aria-label={copy.earlier}
              disabled={windowStart <= 0}
              onClick={() => setWindowStart((value) => clamp(value - (WEEK_COLUMNS - 1), 0, maxWindowStart))}
            >
              <ChevronIcon direction="left" size={18} />
            </button>
            <span className="tnum">{rangeLabel}</span>
            <button
              type="button"
              aria-label={copy.later}
              disabled={windowStart >= maxWindowStart}
              onClick={() => setWindowStart((value) => clamp(value + (WEEK_COLUMNS - 1), 0, maxWindowStart))}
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
            <div className="week-legend">
              <span><i className="replayable"><PlayIcon size={7} /></i>{copy.replayable}</span>
              <span><i className="not-replayable" />{copy.notReplayableLegend}</span>
              <span><i className="on-air" />{copy.onAir}</span>
              <span><i className="upcoming" />{copy.upcoming}</span>
              {days.some((day) => day.dayKey === oldestDay) ? (
                <span className="week-legend-note">{copy.expiryNote(monthDay(oldestDay))}</span>
              ) : null}
            </div>
            <WeekGrid
              copy={copy}
              language={language}
              days={windowDays}
              todayKey={todayKey}
              nowMillis={nowMillis}
              selectedStartAt={selected?.startAt ?? null}
              jumpSignal={jumpSignal}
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
