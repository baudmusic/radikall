import { useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import type { KeyboardEvent, PointerEvent, ReactNode } from "react";
import { createPortal } from "react-dom";
import { broadcastClock, broadcastDayKeyAt, parseTokyoCompactTimestamp, tokyoCompactTimestamp } from "../broadcastDay";
import { discoverCopy } from "../discover/copy";
import { DayAxis } from "../discover/DayStrip";
import type { Reminder } from "../library";
import { reminderId } from "../library";
import { playerCopy } from "../nowPlaying/copy";
import { dayOfMonth, weekdayOf } from "../nowPlaying/time";
import { DAY_MINUTES, type DayProgram } from "../radiko/areaDay";
import { StarIcon } from "../sections/icons";
import { usePresence } from "../hooks";
import { haptic } from "../touchMotion";
import type { LanguageCode, StationSummary } from "../types";
import { timetableCopy } from "./copy";
import { PickedProgram, type PickedActions } from "./PickedProgram";
import { PHONE_SIZE, TimetableGrid, WIDE_SIZE, type GridHandle, type PlayingKey } from "./TimetableGrid";
import { useAreaDays } from "./useAreaDays";

const DAY_MS = 86_400_000;
/** 能看的日期：能回听的前 7 天、今天、节目表已经排出来的后 6 天。 */
const DAYS = Array.from({ length: 14 }, (_, index) => index - 7);
/** 打开时「现在」左边至少露出这么多分钟，再对齐到半点。 */
const LEAD_MINUTES = 10;
/** 离打开时的位置这么远（几分之一屏），才出「回到现在」。 */
const AWAY = 0.5;
/** 底下卡片连同菜单一共挡住多高。 */
const CARD_COVER = 270;

const keyOf = (program: { stationId: string; startAt: string }) => `${program.stationId}@${program.startAt}`;
const dayStart = (dayKey: string) => parseTokyoCompactTimestamp(`${dayKey}050000`) ?? 0;

/**
 * 「节目表」这一页：上面是地区和日期，一根线是一整天（红的一小段是现在看到的范围，拖它跳时间），下面是全部电台的表。
 * 点一档，手机上从底下出一张卡片，桌面在右边；不直接播放。
 */
export function Timetable({
  language, wide, now, areaPicker, areaName, stations, areaIds, favorites, favoriteAreaIds, onlyFavorites, onOnlyFavorites, playing, reminders, picked, onPick, onStation, actions,
}: {
  language: LanguageCode;
  wide: boolean;
  now: number;
  /** 手机上的地区菜单（桌面在顶栏里）。 */
  areaPicker: ReactNode;
  /** 桌面顶栏选的是「全国」时，写明表里是哪个地区。 */
  areaName: string | null;
  stations: readonly StationSummary[];
  areaIds: readonly string[];
  favorites: readonly StationSummary[];
  favoriteAreaIds: readonly string[];
  onlyFavorites: boolean;
  onOnlyFavorites: (on: boolean) => void;
  playing: PlayingKey | null;
  reminders: readonly Reminder[];
  picked: DayProgram | null;
  onPick: (program: DayProgram | null) => void;
  onStation: (station: StationSummary) => void;
  actions: PickedActions;
}) {
  const copy = useMemo(() => timetableCopy(language), [language]);
  const pcopy = playerCopy(language);
  const size = wide ? WIDE_SIZE : PHONE_SIZE;
  const todayKey = broadcastDayKeyAt(now);
  /** 选了别的日期；null 是今天，过了早上 5 点跟着换。 */
  const [chosen, setChosen] = useState<string | null>(null);
  const dayKey = chosen ?? todayKey;
  const { day, loading, failed, retry } = useAreaDays(onlyFavorites ? favoriteAreaIds : areaIds, dayKey);
  // 这一天的数据里没有的台不列（radiko 以外的台、没有节目表的频道）。
  const rows = useMemo(() => {
    const listed = onlyFavorites ? favorites : stations;
    return loading || failed ? listed.filter((station) => !station.liveOnly) : listed.filter((station) => day.has(station.id));
  }, [day, failed, favorites, loading, onlyFavorites, stations]);

  const nowMinute = dayKey === todayKey ? (now - dayStart(todayKey)) / 60_000 : null;
  const home = () => Math.max(0, Math.floor(((Date.now() - dayStart(todayKey)) / 60_000 - LEAD_MINUTES) / 30) * 30);
  const [startMinute] = useState(home);
  const grid = useRef<GridHandle>(null);
  const track = useRef<HTMLDivElement>(null);
  const tick = useRef<HTMLElement>(null);
  const [away, setAway] = useState(false);
  const view = useRef({ minute: startMinute, span: 100 });

  function handleView(minute: number, span: number): void {
    view.current = { minute, span };
    const width = track.current?.clientWidth ?? 0;
    if (tick.current != null && width > 0) {
      const length = Math.max(26, (span / DAY_MINUTES) * width);
      tick.current.style.width = `${length}px`;
      tick.current.style.transform = `translateX(${(Math.min(1, minute / Math.max(1, DAY_MINUTES - span)) * (width - length)).toFixed(1)}px)`;
    }
    setAway(Math.abs(minute - home()) > span * AWAY);
  }

  function selectDay(next: string): void {
    if (next === dayKey) return;
    haptic();
    onPick(null);
    setChosen(next === todayKey ? null : next);
    grid.current?.slide(next > dayKey ? 1 : -1);
  }

  function backToNow(): void {
    haptic();
    if (chosen != null) {
      grid.current?.slide(todayKey > dayKey ? 1 : -1);
      setChosen(null);
      onPick(null);
      grid.current?.scrollTo(home(), false);
    } else {
      grid.current?.scrollTo(home(), true);
    }
  }

  // 选中的日期一直在中间露着。
  const strip = useRef<HTMLDivElement>(null);
  const settled = useRef(false);
  useLayoutEffect(() => {
    const tab = strip.current?.querySelector<HTMLElement>('[aria-selected="true"]');
    if (strip.current == null || tab == null) return;
    strip.current.scrollTo({ left: tab.offsetLeft - (strip.current.clientWidth - tab.offsetWidth) / 2, behavior: settled.current ? "smooth" : "auto" });
    settled.current = true;
  }, [dayKey]);

  // 打开时，红的一小段从早上滑到现在。
  useLayoutEffect(() => {
    const element = tick.current;
    if (element == null || window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;
    element.animate([{ transform: "translateX(0)", opacity: 0 }, { opacity: 1, offset: 0.25 }, { transform: element.style.transform || "none", opacity: 1 }], { duration: 680, delay: 60, easing: "cubic-bezier(0.32, 0.72, 0, 1)", fill: "backwards" });
  }, []);

  // ───── 一整天的那根线 ─────
  const holding = useRef(false);
  function jumpTo(clientX: number): void {
    const box = track.current?.getBoundingClientRect();
    if (box == null) return;
    const at = Math.min(1, Math.max(0, (clientX - box.left) / box.width)) * DAY_MINUTES;
    grid.current?.scrollTo(Math.max(0, at - view.current.span / 2), false);
  }
  const hold = (event: PointerEvent<HTMLDivElement>) => {
    holding.current = true;
    event.currentTarget.setPointerCapture(event.pointerId);
    event.currentTarget.dataset.hold = "";
    event.currentTarget.closest(".timetable")?.setAttribute("data-hold", "");
    haptic();
    jumpTo(event.clientX);
  };
  const drag = (event: PointerEvent<HTMLDivElement>) => {
    if (holding.current) jumpTo(event.clientX);
  };
  const release = (event: PointerEvent<HTMLDivElement>) => {
    holding.current = false;
    delete event.currentTarget.dataset.hold;
    event.currentTarget.closest(".timetable")?.removeAttribute("data-hold");
  };
  const step = (event: KeyboardEvent<HTMLDivElement>) => {
    const by = event.key === "ArrowLeft" ? -30 : event.key === "ArrowRight" ? 30 : 0;
    if (by === 0) return;
    event.preventDefault();
    grid.current?.scrollTo(Math.max(0, Math.round(view.current.minute / 30) * 30 + by), true);
  };
  const reminderIds = useMemo(() => new Set(reminders.map(reminderId)), [reminders]);
  const marks = reminders
    .map((reminder) => ({ id: reminderId(reminder), at: ((parseTokyoCompactTimestamp(reminder.startAt) ?? 0) - dayStart(dayKey)) / 60_000 }))
    .filter(({ at }) => at >= 0 && at < DAY_MINUTES);

  // ───── 选中的那一档 ─────
  // 收起时还要放一小段退场：先留着刚才那一档。
  const presence = usePresence(picked != null, wide ? 200 : 240);
  const lastPicked = useRef(picked);
  if (picked != null) lastPicked.current = picked;
  const shown = picked ?? (presence.mounted ? lastPicked.current : null);
  const line = shown == null ? null : day.get(shown.stationId) ?? null;
  const index = shown == null || line == null ? -1 : line.findIndex((program) => program.startAt === shown.startAt);
  const near = (by: -1 | 1): DayProgram | null => {
    if (line == null || index < 0) return null;
    for (let at = index + by; at >= 0 && at < line.length; at += by) if (!line[at].offAir) return line[at];
    return null;
  };
  const shownStation = shown == null ? null : [...rows, ...stations].find((station) => station.id === shown.stationId) ?? null;
  const pickedKey = picked == null ? null : keyOf(picked);
  useEffect(() => {
    if (picked == null) return;
    const row = rows.findIndex((station) => station.id === picked.stationId);
    if (row >= 0) grid.current?.reveal(row, picked, wide ? 110 : CARD_COVER);
    // 只在换了一档时。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pickedKey, wide]);
  const card = shown == null || shownStation == null ? null : (
    <PickedProgram
      language={language}
      copy={copy}
      variant={wide ? "pane" : "card"}
      closing={picked == null}
      program={shown}
      station={shownStation}
      now={now}
      todayKey={todayKey}
      previous={near(-1)}
      next={near(1)}
      listening={playing != null && playing.stationId === shown.stationId && playing.startAt == null}
      reminded={reminderIds.has(keyOf(shown))}
      actions={actions}
      onPick={onPick}
      onClose={() => onPick(null)}
    />
  );

  const nowButton = away || chosen != null ? (
    <button type="button" className="tt-back appear" data-press="pill" onClick={backToNow}>{pcopy.jumpToNow}</button>
  ) : null;
  const toggleFavorites = () => {
    haptic();
    onPick(null);
    onOnlyFavorites(!onlyFavorites);
  };
  const dates = (
    <div ref={strip} className="tt-dates" role="tablist" aria-label={pcopy.dates}>
      {DAYS.map((offset) => {
        const key = tokyoCompactTimestamp(new Date(dayStart(todayKey) + offset * DAY_MS)).slice(0, 8);
        return (
          <button key={key} type="button" role="tab" aria-selected={key === dayKey} onClick={() => selectDay(key)}>
            <span>{offset === 0 ? pcopy.today : weekdayOf(key, language)}</span>
            <strong className="tnum">{dayOfMonth(key)}</strong>
          </button>
        );
      })}
    </div>
  );

  return (
    <div className={`timetable ${wide ? "wide" : ""}`}>
      <div className="tt-head">
        {wide ? (
          <div className="tt-tools">
            {areaName != null ? <span className="tt-area-name">{areaName}</span> : null}
            {dates}
            <span className="tt-gap" />
            {nowButton}
            <button type="button" className="tt-only" aria-pressed={onlyFavorites} onClick={toggleFavorites}>{copy.onlyFavorites}</button>
          </div>
        ) : (
          <>
            <div className="tt-bar">
              {areaPicker}
              <span className="tt-gap" />
              {nowButton}
              <button type="button" className="tt-star" data-press="round" aria-label={copy.onlyFavorites} aria-pressed={onlyFavorites} onClick={toggleFavorites}>
                <StarIcon on={onlyFavorites} />
              </button>
            </div>
            {dates}
          </>
        )}
        <div
          ref={track}
          className="tt-day"
          role="slider"
          tabIndex={0}
          aria-label={copy.dayline}
          aria-valuemin={5}
          aria-valuemax={29}
          aria-valuenow={Math.round(view.current.minute / 60) + 5}
          onPointerDown={hold}
          onPointerMove={drag}
          onPointerUp={release}
          onPointerCancel={release}
          onKeyDown={step}
        >
          <i className="tt-day-tick" ref={tick} />
          {nowMinute != null ? <i className="tt-day-now" style={{ left: `${(nowMinute / DAY_MINUTES) * 100}%` }} /> : null}
          {marks.map((mark) => <i key={mark.id} className="tt-day-mark" style={{ left: `${(mark.at / DAY_MINUTES) * 100}%` }} />)}
          <DayAxis copy={discoverCopy(language)} />
        </div>
      </div>
      <div className="tt-main">
        {onlyFavorites && favorites.length === 0 ? (
          <div className="tt-empty appear">
            <p>{copy.noFavorites}</p>
            <button type="button" className="tt-only" onClick={toggleFavorites}>{copy.showAll}</button>
          </div>
        ) : failed && day.size === 0 ? (
          <div className="tt-empty appear">
            <p>{copy.failed}</p>
            <button type="button" className="tt-only" onClick={retry}>{copy.retry}</button>
          </div>
        ) : (
          <TimetableGrid
            ref={grid}
            copy={copy}
            size={size}
            stations={rows}
            day={day}
            loading={loading}
            dayKey={dayKey}
            nowMinute={nowMinute}
            nowMillis={now}
            nowLabel={broadcastClock(tokyoCompactTimestamp(new Date(now)), todayKey)}
            startMinute={startMinute}
            selectedKey={pickedKey}
            playing={playing}
            reminderIds={reminderIds}
            onPick={(program) => {
              haptic();
              onPick(program);
            }}
            onStation={onStation}
            onView={handleView}
          />
        )}
        {wide ? card : null}
      </div>
      {/* 播放条也浮在页面上面：卡片要压住它，放到页面最外层。 */}
      {!wide && card != null ? createPortal(card, document.body) : null}
    </div>
  );
}
