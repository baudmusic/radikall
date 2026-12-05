import { useEffect, useRef, useState } from "react";
import type { CSSProperties, PointerEvent as ReactPointerEvent, RefObject } from "react";
import { api } from "../api/client";
import { broadcastClock, broadcastDayKey, broadcastDayKeyAt, isReplayableAt, programStatusAt } from "../broadcastDay";
import { favoriteKey, reminderId, type Reminder } from "../library";
import type { LibraryCopy } from "../libraryCopy";
import { AboutProgram } from "../nowPlaying/AboutProgram";
import { playerCopy } from "../nowPlaying/copy";
import { programDescriptionBlocks } from "../nowPlaying/programText";
import { dayLabel, monthDay, weekdayOf } from "../nowPlaying/time";
import { useProgramDetail } from "../nowPlaying/useProgramDetail";
import { BellButton, RoundButton } from "../search/SearchView";
import { seriesKey } from "../search/understand";
import { StationLogo } from "../StationCard";
import { haptic } from "../touchMotion";
import type { LanguageCode, ProgramEntry, StationSummary } from "../types";
import { BellIcon, SmallPlayIcon, StarIcon, XIcon } from "./icons";
import { SectionHead } from "./MainTabs";

/** 从哪一档打开的详情（搜索结果、排行、收藏的节目、提醒）。 */
export interface DetailTarget {
  stationId: string;
  title: string;
  performer: string;
  startAt: string;
  endAt: string;
  imageUrl: string | null;
}

export interface DetailActions {
  onDismiss: () => void;
  onPlayLive: (stationId: string) => void;
  onReplay: (program: ProgramEntry) => void;
  onRemind: (program: { stationId: string; title: string; performer: string; startAt: string; endAt: string }) => void;
  onToggleFavorite: (program: DetailTarget) => void;
}

const OPEN_MS = 440;
const CLOSE_MS = 360;
const SCHEDULE_TTL_MS = 5 * 60_000;
const scheduleCache = new Map<string, { at: number; programs: ProgramEntry[] }>();

/** 一个台过去 7 天 + 之后几天的节目表（和播放页同一个接口）；5 分钟内重复打开不再取。 */
function useStationWeek(stationId: string | null): { programs: ProgramEntry[] | null; failed: boolean } {
  const cached = stationId != null ? scheduleCache.get(stationId) : undefined;
  const fresh = cached != null && Date.now() - cached.at < SCHEDULE_TTL_MS ? cached.programs : null;
  const [state, setState] = useState<{ id: string | null; programs: ProgramEntry[] | null; failed: boolean }>({ id: stationId, programs: fresh, failed: false });
  useEffect(() => {
    if (stationId == null) return;
    const hit = scheduleCache.get(stationId);
    if (hit != null && Date.now() - hit.at < SCHEDULE_TTL_MS) {
      setState({ id: stationId, programs: hit.programs, failed: false });
      return;
    }
    setState({ id: stationId, programs: null, failed: false });
    let cancelled = false;
    api
      .getSchedule(stationId)
      .then((response) => {
        scheduleCache.set(stationId, { at: Date.now(), programs: response.weeklyPrograms });
        if (!cancelled) setState({ id: stationId, programs: response.weeklyPrograms, failed: false });
      })
      .catch(() => {
        if (!cancelled) setState({ id: stationId, programs: null, failed: true });
      });
    return () => {
      cancelled = true;
    };
  }, [stationId]);
  return state.id === stationId ? { programs: state.programs, failed: state.failed } : { programs: fresh, failed: false };
}

/** 「周一至周四 22:00–24:00」「每周日 14:00–14:55」：同一时刻开始的几次播出按星期写；不规律时为 null。 */
function weeklySlot(copy: LibraryCopy, language: LanguageCode, airings: ProgramEntry[], ref: ProgramEntry): string | null {
  const refDay = broadcastDayKey(ref.startAt);
  const start = broadcastClock(ref.startAt, refDay);
  const end = broadcastClock(ref.endAt, refDay);
  const sameSlot = airings.filter((it) => broadcastClock(it.startAt) === start);
  const days = [...new Set(sameSlot.map((it) => broadcastDayKey(it.startAt)))];
  // 星期几（周一 = 0）。
  const weekdays = [...new Set(days.map((key) => (new Date(Date.UTC(+key.slice(0, 4), +key.slice(4, 6) - 1, +key.slice(6, 8))).getUTCDay() + 6) % 7))].sort((a, b) => a - b);
  if (weekdays.length === 0) return null;
  // 找一个这周的星期几对应的日期，拿来让 Intl 写星期的名字。
  const sample = (weekday: number) => {
    const base = new Date(Date.UTC(2026, 10, 23 + weekday)); // 2026-11-23 是周一
    return `${base.getUTCFullYear()}${String(base.getUTCMonth() + 1).padStart(2, "0")}${String(base.getUTCDate()).padStart(2, "0")}`;
  };
  const name = (weekday: number) => {
    const text = weekdayOf(sample(weekday), language);
    return language === "ja" || language === "ko" ? text.replace(/[曜요일]+$/u, "") : text;
  };
  const time = `${start}–${end}`;
  if (weekdays.length === 1) return copy.weeklyAt(name(weekdays[0]), time);
  const consecutive = weekdays.every((day, index) => index === 0 || day === weekdays[index - 1] + 1);
  const label = consecutive && weekdays.length >= 3
    ? copy.weekdayRange(name(weekdays[0]), name(weekdays[weekdays.length - 1]))
    : copy.weekdayList(weekdays.map(name));
  return `${label} ${time}`;
}

/**
 * 节目详情（canvas「第六轮 · 节目详情」）：手机从下面推上来一张卡片（没有灰色遮罩，上面露出一截原来的页面），
 * 桌面是右边一栏。节目图（原比例）、台、节目名、时段；收听 / 回听、提醒、收藏三个胶囊；关于本节目；最近的播出。
 * 播出列表来自这个台的节目表（过去 7 天 + 之后几天），按节目名归成同一档；简介取「下一次还没播的那一期」的完整信息，取到了淡入。
 */
export function ProgramDetailSheet({
  language,
  copy,
  target,
  wide,
  stationsById,
  favoriteKeys,
  reminderIds,
  reminders,
  now,
  actions,
}: {
  language: LanguageCode;
  copy: LibraryCopy;
  target: DetailTarget | null;
  wide: boolean;
  stationsById: Map<string, StationSummary>;
  favoriteKeys: Set<string>;
  reminderIds: Set<string>;
  reminders: Reminder[];
  now: number;
  actions: DetailActions;
}) {
  const [shown, setShown] = useState<DetailTarget | null>(target);
  const [stage, setStage] = useState<"opening" | "open" | "closing">("opening");
  const sheetRef = useRef<HTMLElement | null>(null);
  const scrollRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (target != null) {
      const wasOpen = shown != null && stage !== "closing";
      setShown(target);
      scrollRef.current?.scrollTo({ top: 0 });
      if (wasOpen) return;
      setStage("opening");
      const frame = window.requestAnimationFrame(() => window.requestAnimationFrame(() => setStage("open")));
      return () => window.cancelAnimationFrame(frame);
    }
    if (shown == null) return;
    setStage("closing");
    const timer = window.setTimeout(() => setShown(null), CLOSE_MS);
    return () => window.clearTimeout(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [target]);

  useEffect(() => {
    if (target == null) return;
    const handleKey = (event: KeyboardEvent) => {
      if (event.key === "Escape") actions.onDismiss();
    };
    window.addEventListener("keydown", handleKey);
    return () => window.removeEventListener("keydown", handleKey);
  }, [target, actions]);

  const drag = useDragToDismiss(sheetRef, !wide, actions.onDismiss);
  usePullToClose(scrollRef, sheetRef, !wide && shown != null, actions.onDismiss);

  if (shown == null) return null;
  return (
    <div
      className={`detail-layer ${wide ? "wide" : ""}`}
      data-stage={stage}
      style={{ "--open-ms": `${OPEN_MS}ms`, "--close-ms": `${CLOSE_MS}ms` } as CSSProperties}
    >
      {wide ? null : <div className="detail-catcher" onClick={actions.onDismiss} />}
      <section ref={sheetRef} className="detail-sheet" role="dialog" aria-modal={!wide} aria-label={copy.programDetailTitle}>
        <div className="detail-handle" {...drag}>
          {wide ? null : <span className="reminder-grab" aria-hidden="true" />}
          <button type="button" className="detail-close" aria-label={copy.closeAction} onClick={actions.onDismiss}>
            <XIcon size={15} />
          </button>
        </div>
        <div ref={scrollRef} className="detail-scroll">
          <DetailBody
            key={`${shown.stationId}|${shown.title}`}
            language={language}
            copy={copy}
            target={shown}
            wide={wide}
            station={stationsById.get(shown.stationId) ?? null}
            favorite={favoriteKeys.has(favoriteKey(shown))}
            reminderIds={reminderIds}
            reminders={reminders}
            now={now}
            actions={actions}
          />
        </div>
      </section>
    </div>
  );
}

function DetailBody({
  language,
  copy,
  target,
  wide,
  station,
  favorite,
  reminderIds,
  reminders,
  now,
  actions,
}: {
  language: LanguageCode;
  copy: LibraryCopy;
  target: DetailTarget;
  wide: boolean;
  station: StationSummary | null;
  favorite: boolean;
  reminderIds: Set<string>;
  reminders: Reminder[];
  now: number;
  actions: DetailActions;
}) {
  const week = useStationWeek(target.stationId);
  const key = seriesKey(target.title);
  const airings = (week.programs ?? [])
    .filter((program) => seriesKey(program.title) === key)
    .sort((a, b) => b.startAt.localeCompare(a.startAt));
  const statusOf = (program: ProgramEntry) => programStatusAt(program, now);
  const onAir = airings.find((program) => statusOf(program) === "on-air") ?? null;
  const replayable = airings.filter((program) => statusOf(program) === "replayable");
  const upcoming = airings.filter((program) => statusOf(program) === "upcoming").sort((a, b) => a.startAt.localeCompare(b.startAt));
  const past = airings.filter((program) => statusOf(program) === "replayable" || statusOf(program) === "not-replayable");
  // 详情（图、主持人、关于本节目）写的是下一次还没播的那一期；节目表里没有将播出的才退回正在播 / 最近播过的。
  const ref = upcoming[0] ?? onAir ?? replayable[0] ?? past[0] ?? null;
  // 节目表还没回来时先不取简介（收藏的节目记的可能是几周前那一次）。
  const settled = week.programs != null || week.failed;
  const detail = useProgramDetail(settled ? ref?.stationId ?? target.stationId : null, settled ? ref?.startAt ?? target.startAt : null);
  const info = detail.program ?? ref;
  const imageUrl = info?.imageUrl ?? target.imageUrl;
  const performer = info?.performer ?? target.performer;
  const slot = ref != null ? weeklySlot(copy, language, airings, ref) : null;
  const refDay = broadcastDayKey((ref ?? target).startAt);
  const fallbackSlot = `${dayLabel(refDay, language)} ${broadcastClock((ref ?? target).startAt, refDay)}–${broadcastClock((ref ?? target).endAt, refDay)}`;
  const next = upcoming[0] ?? null;
  const weeklyOn = reminders.some((it) => it.weekly && it.stationId === target.stationId && seriesKey(it.title) === key);
  const nextOn = next != null && (weeklyOn || reminderIds.has(reminderId(next)));
  const pcopy = playerCopy(language);
  const blocks = programDescriptionBlocks(detail.program ?? null);
  const listed = [...upcoming.slice(0, 2).reverse(), ...(onAir ? [onAir] : []), ...past];
  const todayKey = broadcastDayKeyAt(now);
  const whenOf = (program: ProgramEntry) => {
    const day = broadcastDayKey(program.startAt);
    return `${day === todayKey ? copy.today : dayLabel(day, language)} ${broadcastClock(program.startAt, day)}`;
  };

  const head = (
    <>
      <div className="detail-station">
        {station ? (
          <span className="detail-plate">
            <StationLogo station={station} size={{ maxW: 52, maxH: 15, area: 520 }} scale={1} />
          </span>
        ) : null}
        <span className="clip1">{station?.name ?? target.stationId}</span>
      </div>
      <h2 className="detail-title">{target.title}</h2>
      <p className="detail-meta">{[slot ?? fallbackSlot, performer].filter(Boolean).join(" · ")}</p>
    </>
  );
  const art = imageUrl ? (
    <img className="detail-art" src={imageUrl} alt="" referrerPolicy="no-referrer" />
  ) : null;

  return (
    <div className="detail-body">
      {wide ? (
        <div className="detail-top wide">
          {art ? <div className="detail-art-box">{art}</div> : null}
          <div className="detail-top-x">{head}</div>
        </div>
      ) : (
        <div className="detail-top">
          {art}
          {head}
        </div>
      )}

      <div className="detail-actions">
        {onAir ? (
          <button type="button" className="pill live" data-press="pill" onClick={() => actions.onPlayLive(onAir.stationId)}>
            {copy.listenLive}
          </button>
        ) : replayable[0] ? (
          <button type="button" className="pill" data-press="pill" onClick={() => actions.onReplay(replayable[0])}>
            <SmallPlayIcon size={12} />
            {copy.replayOn(monthDay(broadcastDayKey(replayable[0].startAt)))}
          </button>
        ) : null}
        {next ? (
          <button
            type="button"
            className={`pill bell ${nextOn ? "on" : ""}`}
            data-press="pill"
            aria-pressed={nextOn}
            onClick={() => actions.onRemind({ ...next, performer: next.performer ?? "" })}
          >
            <BellIcon on={nextOn} size={15} />
            {weeklyOn ? copy.weeklyReminderOn : copy.remindOn(monthDay(broadcastDayKey(next.startAt)))}
          </button>
        ) : null}
        <FavoritePill
          copy={copy}
          on={favorite}
          onToggle={() => {
            haptic();
            actions.onToggleFavorite({ ...target, performer: performer ?? "", imageUrl: imageUrl ?? null });
          }}
        />
      </div>

      <section className="detail-section detail-about">
        <SectionHead title={pcopy.aboutTitle}>
          {ref != null && ref === next ? <span className="section-sub tnum">{`${copy.upcomingTag} · ${whenOf(ref)}`}</span> : null}
        </SectionHead>
        <div>
          <AboutProgram copy={pcopy} blocks={blocks} url={detail.program?.url ?? null} pending={detail.loading || !settled} />
        </div>
      </section>

      <section className="detail-section">
        <SectionHead title={copy.recentAirings}>
          <span className="section-sub">{copy.recentAiringsHint}</span>
        </SectionHead>
        {week.programs != null && listed.length === 0 ? <p className="empty-line appear">{copy.noAiringsFound}</p> : null}
        {listed.map((program, index) => {
          const status = statusOf(program);
          return (
            <div key={`${program.stationId}@${program.startAt}`} className="detail-airing stagger" style={{ "--i": Math.min(index, 8) } as CSSProperties}>
              <span className="detail-airing-x">
                <span className={`detail-airing-when tnum ${status === "not-replayable" ? "dim" : ""}`}>{whenOf(program)}</span>
                <span className="detail-airing-m clip1">
                  {status === "on-air" ? <span className="live-tag">{copy.onAirNowTag}</span> : null}
                  {status === "on-air" && program.performer ? " · " : null}
                  {status === "upcoming" ? copy.upcomingTag : program.performer ?? ""}
                </span>
              </span>
              {status === "on-air" ? (
                <RoundButton className="red" label={copy.listenLive} onClick={() => actions.onPlayLive(program.stationId)}>
                  <SmallPlayIcon />
                </RoundButton>
              ) : status === "replayable" ? (
                <RoundButton label={copy.playAction} onClick={() => actions.onReplay(program)}>
                  <SmallPlayIcon />
                </RoundButton>
              ) : status === "upcoming" ? (
                <BellButton
                  on={weeklyOn || reminderIds.has(reminderId(program))}
                  label={copy.remindAction}
                  onClick={() => actions.onRemind({ ...program, performer: program.performer ?? "" })}
                />
              ) : (
                <span className="row-note">{copy.notReplayable}</span>
              )}
            </div>
          );
        })}
      </section>
    </div>
  );
}

/** 收藏胶囊：收藏时星星弹一下（StarIcon 自己会弹）、边框和字 240ms 变成韓紅花；取消时淡回墨色。 */
function FavoritePill({ copy, on, onToggle }: { copy: LibraryCopy; on: boolean; onToggle: () => void }) {
  return (
    <button type="button" className={`pill fav ${on ? "on" : ""}`} data-press="pill" aria-pressed={on} onClick={onToggle}>
      <StarIcon on={on} size={16} />
      {on ? copy.favoritedLabel : copy.favoriteAction}
    </button>
  );
}

/**
 * 手机上内容已经滚到最顶上时，在内容任何地方往下拉：卡片跟着手指往下走，松手时和拖把手一样决定关掉还是弹回去。
 * 内容还没到顶时先正常往上滚，到顶以后同一下继续往下拉就开始拉卡片。往上推是正常滚动。
 */
function usePullToClose(
  scrollRef: RefObject<HTMLElement | null>,
  sheetRef: RefObject<HTMLElement | null>,
  enabled: boolean,
  onDismiss: () => void,
) {
  const dismissRef = useRef(onDismiss);
  dismissRef.current = onDismiss;
  useEffect(() => {
    const scroller = scrollRef.current;
    if (!enabled || scroller == null) return;
    let startY: number | null = null;
    let pulling = false;
    let last = { y: 0, t: 0 };
    let previous = { y: 0, t: 0 };
    const set = (dy: number, animate: boolean) => {
      const element = sheetRef.current;
      if (!element) return;
      element.style.transition = animate ? "" : "none";
      element.style.transform = dy > 0 ? `translateY(${dy}px)` : "";
    };
    const onStart = (event: TouchEvent) => {
      if (event.touches.length !== 1) {
        startY = null;
        return;
      }
      startY = event.touches[0].clientY;
      pulling = false;
      last = previous = { y: startY, t: performance.now() };
    };
    const onMove = (event: TouchEvent) => {
      if (startY == null) return;
      const y = event.touches[0].clientY;
      if (!pulling) {
        if (y < startY) {
          // 往上推：正常滚动，这一下不再管。
          startY = null;
          return;
        }
        if (scroller.scrollTop > 0 || y - startY < 6) return;
        pulling = true;
        startY = y;
      }
      event.preventDefault();
      previous = last;
      last = { y, t: performance.now() };
      set(Math.max(0, y - startY), false);
    };
    const onEnd = () => {
      const begin = startY;
      const wasPulling = pulling;
      startY = null;
      pulling = false;
      if (begin == null || !wasPulling) return;
      const dy = last.y - begin;
      const speed = (last.y - previous.y) / Math.max(1, last.t - previous.t);
      set(0, true);
      if (dy > 120 || (dy > 30 && speed > 0.6)) dismissRef.current();
    };
    scroller.addEventListener("touchstart", onStart, { passive: true });
    scroller.addEventListener("touchmove", onMove, { passive: false });
    scroller.addEventListener("touchend", onEnd);
    scroller.addEventListener("touchcancel", onEnd);
    return () => {
      scroller.removeEventListener("touchstart", onStart);
      scroller.removeEventListener("touchmove", onMove);
      scroller.removeEventListener("touchend", onEnd);
      scroller.removeEventListener("touchcancel", onEnd);
    };
  }, [enabled, scrollRef, sheetRef]);
}

/**
 * 手机上按住卡片顶上（把手、✕ 那一条）往下拖：卡片跟着手指走，拖过 120px 或往下甩就关掉，否则弹回去。
 * 只看竖直方向；直接改元素的 transform，不经过 React。
 */
function useDragToDismiss(ref: RefObject<HTMLElement | null>, enabled: boolean, onDismiss: () => void) {
  const start = useRef<{ y: number; t: number; id: number } | null>(null);
  const last = useRef<{ y: number; t: number }>({ y: 0, t: 0 });
  if (!enabled) return {};
  const set = (dy: number, animate: boolean) => {
    const element = ref.current;
    if (!element) return;
    element.style.transition = animate ? "" : "none";
    element.style.transform = dy > 0 ? `translateY(${dy}px)` : "";
  };
  return {
    onPointerDown: (event: ReactPointerEvent) => {
      if ((event.target as HTMLElement).closest("button")) return;
      start.current = { y: event.clientY, t: performance.now(), id: event.pointerId };
      last.current = { y: event.clientY, t: performance.now() };
      (event.currentTarget as HTMLElement).setPointerCapture(event.pointerId);
    },
    onPointerMove: (event: ReactPointerEvent) => {
      if (start.current == null || event.pointerId !== start.current.id) return;
      last.current = { y: event.clientY, t: performance.now() };
      set(Math.max(0, event.clientY - start.current.y), false);
    },
    onPointerUp: (event: ReactPointerEvent) => {
      const begin = start.current;
      start.current = null;
      if (begin == null) return;
      const dy = event.clientY - begin.y;
      const dt = Math.max(1, performance.now() - last.current.t);
      const fling = (event.clientY - last.current.y) / dt > 0.6;
      if (dy > 120 || (dy > 30 && fling)) {
        set(0, true);
        onDismiss();
      } else {
        set(0, true);
      }
    },
    onPointerCancel: () => {
      start.current = null;
      set(0, true);
    },
  };
}
