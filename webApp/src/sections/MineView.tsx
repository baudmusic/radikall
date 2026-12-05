import { useEffect, useLayoutEffect, useRef, useState } from "react";
import type { CSSProperties, ReactNode, RefObject } from "react";
import { broadcastDayKey, broadcastDayKeyAt, parseTokyoCompactTimestamp, tokyoCompactTimestamp } from "../broadcastDay";
import { favoriteKey, historyKey, nextStart, reminderId, type FavoriteProgram, type HistoryEntry, type LibraryState, type Reminder } from "../library";
import type { LibraryCopy } from "../libraryCopy";
import { monthDay, weekdayOf } from "../nowPlaying/time";
import { BellButton, dayAndClock, RoundButton } from "../search/SearchView";
import { StationArt, StationLogo } from "../StationCard";
import { isTouchDevice } from "../touchMotion";
import type { LanguageCode, StationProgramSlot, StationSummary } from "../types";
import { SectionHead } from "./MainTabs";
import { BellIcon, ClockIcon, SmallPlayIcon, StarIcon, XIcon } from "./icons";
import type { DetailTarget } from "./ProgramDetailSheet";
import { useLongPress } from "./StationMenu";

export interface MineActions {
  onResume: (entry: HistoryEntry) => void;
  onPlayStation: (station: StationSummary) => void;
  /** 收藏的节目旁的铃铛：打开开播提醒卡片（默认每周）。 */
  onBell: (program: FavoriteProgram) => void;
  onRemoveReminder: (id: string) => void;
  onAddStation: () => void;
  /** 点收藏的节目、提醒那一行：打开节目详情。 */
  onOpenDetail: (target: DetailTarget) => void;
  /** 编辑时点 ✕：移出收藏（调用方负责「撤销」）。 */
  onRemoveStation: (station: StationSummary) => void;
  onRemoveProgram: (program: FavoriteProgram) => void;
  /** 长按 / 右键电台格子（withArt：按住的是带节目图的那种格子）。 */
  onStationMenu: (station: StationSummary, element: HTMLElement, withArt: boolean) => void;
  onToggleEdit: () => void;
}

/**
 * 「我的」（canvas「第五轮 · 我的」）：继续收听（只有回听：从停下的地方接着听）、最近听过的台（直播，每个台一格）、
 * 收藏的电台（台标格子）、收藏的节目（铃铛 = 开播提醒）、即将提醒。桌面三栏。Compose 的 MineScreen 是同一套设计。
 * 直播和回听分开放：直播点了是「现在」的节目，不是记录里那一档，混在一起会让人以为能接着听那一档。
 */
export function MineView({
  language,
  copy,
  library,
  stationsById,
  playingStationId,
  wide,
  now,
  editing,
  nowSlot,
  actions,
}: {
  language: LanguageCode;
  copy: LibraryCopy;
  library: LibraryState;
  stationsById: Map<string, StationSummary>;
  playingStationId: string | null;
  wide: boolean;
  now: number;
  /** 「编辑」：电台格子左上角 ✕、收藏的节目右边 ✕。 */
  editing: boolean;
  /** 这个台现在在播的节目（格子下面那行小字、底边进度线）。 */
  nowSlot: (stationId: string) => StationProgramSlot | null;
  actions: MineActions;
}) {
  const stationName = (id: string) => stationsById.get(id)?.name ?? id;
  const weeklyKeys = new Set(library.reminders.filter((it) => it.weekly).map((it) => favoriteKey(it)));
  const favoriteStations = library.favoriteStations.map((id) => stationsById.get(id)).filter((it): it is StationSummary => it != null);
  const replays = library.history.filter((entry) => entry.replay);
  // 直播的记录按台算（以前的记录里同一个台可能有好几档，只留最近的那次）。
  const liveStations: StationSummary[] = [];
  for (const entry of library.history) {
    const station = entry.replay ? null : stationsById.get(entry.stationId);
    if (station && !liveStations.includes(station)) liveStations.push(station);
  }

  const history = (
    <section className="mine-section">
      <SectionHead title={copy.continueListening} />
      {replays.length === 0 ? <EmptyHint icons={[<ClockIcon key="c" size={17} />]} text={copy.continueListeningEmpty} /> : null}
      {replays.slice(0, wide ? 8 : 4).map((entry) => (
        <HistoryRow key={historyKey(entry)} language={language} copy={copy} entry={entry} station={stationsById.get(entry.stationId) ?? null} onResume={() => actions.onResume(entry)} />
      ))}
    </section>
  );
  const recent = liveStations.length === 0 ? null : (
    <section className="mine-section">
      <SectionHead title={copy.recentStationsTitle}>
        <span className="section-sub">{copy.recentStationsHint}</span>
      </SectionHead>
      <div className="recent-strip">
        {liveStations.slice(0, 12).map((station) => (
          <RecentCell key={station.id} station={station} on={station.id === playingStationId} actions={actions} />
        ))}
      </div>
    </section>
  );
  const editButton = wide ? (
    <button type="button" className={`text-button mine-edit ${editing ? "done" : ""}`} onClick={actions.onToggleEdit}>
      {editing ? copy.doneAction : copy.editAction}
    </button>
  ) : null;
  const stations = (
    <section className="mine-section">
      <SectionHead title={copy.favoriteStationsTitle}>
        <span className="section-sub">
          {editing ? copy.removeHint : favoriteStations.length === 0 ? copy.favoriteStationsHint : isTouchDevice() ? copy.favoriteStationsHintTouch : copy.favoriteStationsHintMouse}
        </span>
        {editButton}
      </SectionHead>
      {favoriteStations.length === 0 ? <EmptyHint icons={[<StarIcon key="s" on={false} size={17} />]} text={copy.noFavoriteStationsYet} /> : null}
      <StationGrid
        copy={copy}
        stations={favoriteStations}
        playingStationId={playingStationId}
        editing={editing}
        nowSlot={nowSlot}
        actions={actions}
      />
    </section>
  );
  const programs = (
    <section className="mine-section">
      <SectionHead title={copy.favoriteProgramsTitle}>
        <span className="section-sub">{editing ? copy.removeHint : library.favoritePrograms.length > 0 ? copy.favoriteProgramsTapHint : copy.favoriteProgramsHint}</span>
      </SectionHead>
      <RemovableList
        items={library.favoritePrograms}
        idOf={favoriteKey}
        empty={<EmptyHint icons={[<StarIcon key="s" on={false} size={17} />, <BellIcon key="b" on={false} size={17} />]} text={copy.noFavoriteProgramsYet} appear />}
        render={(program, leave) => (
          <FavoriteRow
            language={language}
            copy={copy}
            program={program}
            stationName={stationName(program.stationId)}
            weekly={weeklyKeys.has(favoriteKey(program))}
            now={now}
            editing={editing}
            onOpen={() => actions.onOpenDetail({ ...program })}
            onBell={() => actions.onBell(program)}
            onRemove={leave}
          />
        )}
        onRemove={(program) => actions.onRemoveProgram(program)}
      />
    </section>
  );
  const reminders = (
    <section className="mine-section">
      <SectionHead title={copy.upcomingRemindersTitle} />
      <RemovableList
        items={library.reminders}
        idOf={reminderId}
        empty={<EmptyHint icons={[<BellIcon key="b" on={false} size={17} />]} text={copy.noRemindersYet} appear />}
        render={(reminder, leave) => (
          <ReminderRow
            language={language}
            copy={copy}
            reminder={reminder}
            stationName={stationName(reminder.stationId)}
            onOpen={() => actions.onOpenDetail({ ...reminder, imageUrl: null })}
            onRemove={leave}
          />
        )}
        onRemove={(reminder) => actions.onRemoveReminder(reminderId(reminder))}
      />
      <p className="mine-note">{copy.reminderWebNote}</p>
    </section>
  );

  return wide ? (
    <div className="mine-view wide">
      <div className="mine-col">
        {history}
        {recent}
      </div>
      <div className="mine-col">
        {stations}
        {programs}
      </div>
      <div className="mine-col">{reminders}</div>
    </div>
  ) : (
    <div className="mine-view">
      {history}
      {recent}
      {stations}
      {programs}
      {reminders}
    </div>
  );
}

/** 还没有内容的一节：虚线细框里写怎么用（新版导览：空的地方直接教，不用小纸条）。 */
function EmptyHint({ icons, text, appear = false }: { icons: ReactNode[]; text: string; appear?: boolean }) {
  return (
    <div className={`empty-hint ${appear ? "appear" : ""}`}>
      <span className="empty-hint-icons" aria-hidden="true">
        {icons.map((icon, index) => (
          <span key={index} className="empty-hint-icon">
            {icon}
          </span>
        ))}
      </span>
      <p>{text}</p>
    </div>
  );
}

function HistoryRow({
  language,
  copy,
  entry,
  station,
  onResume,
}: {
  language: LanguageCode;
  copy: LibraryCopy;
  entry: HistoryEntry;
  station: StationSummary | null;
  onResume: () => void;
}) {
  const start = entry.programStartAt ? parseTokyoCompactTimestamp(entry.programStartAt) : null;
  const end = entry.programEndAt ? parseTokyoCompactTimestamp(entry.programEndAt) : null;
  const position = entry.positionAt ? parseTokyoCompactTimestamp(entry.positionAt) : null;
  const progress = entry.replay && start != null && end != null && position != null && end > start
    ? Math.min(1, Math.max(0, (position - start) / (end - start)))
    : null;
  const day = dayAndClock(entry.programStartAt ?? tokyoCompactTimestamp(new Date(entry.listenedAtMillis)), language)[0];
  const detail = entry.replay && end != null && position != null
    ? copy.remainingShort(Math.max(0, Math.round((end - position) / 60_000)))
    : copy.listenedFor(Math.max(1, Math.round(entry.listenedMillis / 60_000)));
  return (
    <div className="history-row appear">
      <button type="button" className="history-main" onClick={onResume}>
        <span className="history-art">
          {entry.imageUrl ? (
            <img src={entry.imageUrl} alt="" loading="lazy" referrerPolicy="no-referrer" />
          ) : station ? (
            <StationLogo station={station} size={{ maxW: 60, maxH: 16, area: 600 }} scale={1} />
          ) : null}
        </span>
        <span className="history-x">
          <span className="history-t clip1">{entry.title}</span>
          <span className="history-m clip1">
            {[station?.name ?? entry.stationId, day, detail].join(" · ")}
          </span>
          {progress != null ? (
            <span className="history-bar">
              <i style={{ width: `${(progress * 100).toFixed(1)}%` }} />
            </span>
          ) : null}
        </span>
      </button>
      <RoundButton label={copy.playAction} onClick={onResume}>
        <SmallPlayIcon />
      </RoundButton>
    </div>
  );
}

function FavoriteRow({
  language,
  copy,
  program,
  stationName,
  weekly,
  now,
  editing,
  onOpen,
  onBell,
  onRemove,
}: {
  language: LanguageCode;
  copy: LibraryCopy;
  program: FavoriteProgram;
  stationName: string;
  weekly: boolean;
  now: number;
  editing: boolean;
  onOpen: () => void;
  onBell: () => void;
  onRemove: () => void;
}) {
  const [, clock] = dayAndClock(program.startAt, language);
  const weekday = weekdayOf(broadcastDayKey(program.startAt), language);
  const next = nextStart(program, now);
  let nextLabel: string | null = null;
  if (next != null) {
    const key = broadcastDayKeyAt(next);
    nextLabel = key === broadcastDayKeyAt(now) ? copy.tonight : monthDay(key);
  }
  return (
    <div className="fav-row appear">
      <button type="button" className="row-open fav-x" disabled={editing} onClick={onOpen}>
        <span className="fav-t clip1">{program.title}</span>
        <span className="fav-m clip1">
          {`${stationName} · ${copy.weeklyAt(weekday, clock)}`}
          {nextLabel ? (
            <>
              {" · "}
              <b>{copy.nextOn(nextLabel)}</b>
            </>
          ) : null}
        </span>
      </button>
      <span className="swap-action" data-editing={editing ? "" : undefined}>
        <span className="swap-a">
          <BellButton on={weekly} label={copy.reminderWeekly} onClick={onBell} />
        </span>
        <span className="swap-b">
          <RoundButton className="quiet" label={copy.removeFromFavorites} onClick={onRemove}>
            <XIcon size={13} />
          </RoundButton>
        </span>
      </span>
    </div>
  );
}

function ReminderRow({
  language,
  copy,
  reminder,
  stationName,
  onOpen,
  onRemove,
}: {
  language: LanguageCode;
  copy: LibraryCopy;
  reminder: Reminder;
  stationName: string;
  onOpen: () => void;
  onRemove: () => void;
}) {
  const [day, clock] = dayAndClock(reminder.startAt, language);
  const lead = reminder.leadMinutes === 0 ? copy.reminderAtStart : copy.reminderMinutesBefore(reminder.leadMinutes);
  return (
    <div className="result-row">
      <button type="button" className="row-open result-open" onClick={onOpen}>
        <span className="result-time">
          <span className="result-day">{day}</span>
          <span className="result-clock tnum">{clock}</span>
        </span>
        <span className="result-x">
          <span className="result-t clamp2">{reminder.title}</span>
          <span className="result-m clip1">{[stationName, lead, reminder.weekly ? copy.reminderWeeklyShort : copy.reminderOnce].join(" · ")}</span>
        </span>
      </button>
      <RoundButton className="quiet" label={copy.reminderRemove} onClick={onRemove}>
        <XIcon size={13} />
      </RoundButton>
    </div>
  );
}

/** 最近听过的台：一格一个台标，点一下听直播，长按看在播什么。 */
function RecentCell({ station, on, actions }: { station: StationSummary; on: boolean; actions: MineActions }) {
  const press = useLongPress((element) => actions.onStationMenu(station, element, false));
  return (
    <button
      type="button"
      className={`recent-cell ${on ? "on" : ""}`}
      data-press="card"
      aria-label={station.name}
      title={station.name}
      onClick={() => actions.onPlayStation(station)}
      {...press}
    >
      <StationLogo station={station} size={{ maxW: 56, maxH: 16, area: 620 }} scale={1} />
    </button>
  );
}

/**
 * 收藏的电台：三列，每格和主页手机卡片左边那块一样——上面现在在播的节目图，下面台标，不写字（没有节目图时整格放台标）。
 * 点一下开始听；长按 / 右键看在播什么。编辑时左上角一个 ✕：点了格子 220ms 缩小淡出，后面的格子 320ms 滑到新位置。
 */
function StationGrid({
  copy,
  stations,
  playingStationId,
  editing,
  nowSlot,
  actions,
}: {
  copy: LibraryCopy;
  stations: StationSummary[];
  playingStationId: string | null;
  editing: boolean;
  nowSlot: (stationId: string) => StationProgramSlot | null;
  actions: MineActions;
}) {
  const gridRef = useRef<HTMLDivElement | null>(null);
  const [leaving, setLeaving] = useState<Set<string>>(() => new Set());
  const timers = useRef<number[]>([]);
  useEffect(() => () => timers.current.forEach((timer) => window.clearTimeout(timer)), []);
  useFlip(gridRef, stations.map((station) => station.id).join("|") + (editing ? "|e" : ""));
  const remove = (station: StationSummary) => {
    if (leaving.has(station.id)) return;
    setLeaving((previous) => new Set(previous).add(station.id));
    timers.current.push(
      window.setTimeout(() => {
        actions.onRemoveStation(station);
        setLeaving((previous) => {
          const next = new Set(previous);
          next.delete(station.id);
          return next;
        });
      }, 220),
    );
  };
  return (
    <div ref={gridRef} className={`logo-grid three now-grid ${editing ? "editing" : ""}`}>
      {stations.map((station) => (
        <ArtCell
          key={station.id}
          copy={copy}
          station={station}
          on={station.id === playingStationId}
          coverUrl={nowSlot(station.id)?.imageUrl ?? null}
          editing={editing}
          leaving={leaving.has(station.id)}
          onPlay={() => actions.onPlayStation(station)}
          onRemove={() => remove(station)}
          onMenu={(element) => actions.onStationMenu(station, element, true)}
        />
      ))}
      {editing ? null : (
        <button type="button" className="logo-cell add" data-flip="add" data-press="card" onClick={actions.onAddStation}>
          ＋ {copy.addAction}
        </button>
      )}
    </div>
  );
}

function ArtCell({
  copy,
  station,
  on,
  coverUrl,
  editing,
  leaving,
  onPlay,
  onRemove,
  onMenu,
}: {
  copy: LibraryCopy;
  station: StationSummary;
  on: boolean;
  coverUrl: string | null;
  editing: boolean;
  leaving: boolean;
  onPlay: () => void;
  onRemove: () => void;
  onMenu: (element: HTMLElement) => void;
}) {
  const press = useLongPress(onMenu);
  return (
    <button
      type="button"
      className={`logo-cell art-cell appear ${on ? "on" : ""} ${leaving ? "leaving" : ""}`}
      data-flip={station.id}
      data-press="card"
      aria-label={editing ? `${copy.removeFromFavorites} ${station.name}` : station.name}
      title={station.name}
      data-tour={editing ? undefined : "mineHold"}
      onClick={editing ? onRemove : onPlay}
      {...(editing ? {} : press)}
    >
      <StationArt station={station} coverUrl={coverUrl} scale={1.15} />
      <span className="now-cell-x" aria-hidden="true">
        <XIcon size={11} />
      </span>
    </button>
  );
}

/**
 * 格子的位置变了（前面的被移出、进出编辑）：每格从原来的位置 320ms 滑到新位置（FLIP）。
 * 位置按容器左上角算，页面滚动不影响。
 */
function useFlip(ref: RefObject<HTMLElement | null>, signature: string) {
  const positions = useRef(new Map<string, { x: number; y: number }>());
  useLayoutEffect(() => {
    const container = ref.current;
    if (container == null) return;
    const box = container.getBoundingClientRect();
    const next = new Map<string, { x: number; y: number }>();
    const reduce = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    container.querySelectorAll<HTMLElement>("[data-flip]").forEach((child) => {
      const key = child.dataset.flip ?? "";
      const r = child.getBoundingClientRect();
      const at = { x: r.left - box.left, y: r.top - box.top };
      next.set(key, at);
      const before = positions.current.get(key);
      if (before == null || reduce || (before.x === at.x && before.y === at.y)) return;
      child.style.transition = "none";
      child.style.translate = `${before.x - at.x}px ${before.y - at.y}px`;
      window.requestAnimationFrame(() => {
        child.style.transition = "translate 320ms var(--ease)";
        child.style.translate = "";
      });
    });
    positions.current = next;
  }, [signature]);
}

/**
 * 删掉一行时先 280ms 淡出、高度收起，下面的行平滑补上来，然后才真的删（canvas MotionRound5 第 8 条）；
 * 最后一条也删掉时，换成一句淡入的空状态。
 */
function RemovableList<T>({
  items,
  idOf,
  render,
  empty,
  onRemove,
}: {
  items: T[];
  idOf: (item: T) => string;
  render: (item: T, leave: () => void) => ReactNode;
  empty: ReactNode;
  onRemove: (item: T) => void;
}) {
  const [leaving, setLeaving] = useState<Set<string>>(() => new Set());
  const timers = useRef<number[]>([]);
  useEffect(() => () => timers.current.forEach((timer) => window.clearTimeout(timer)), []);
  const reduce = typeof window !== "undefined" && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  if (items.length === 0) return <>{empty}</>;
  return (
    <>
      {items.map((item) => {
        const id = idOf(item);
        const leave = () => {
          if (leaving.has(id)) return;
          if (reduce) {
            onRemove(item);
            return;
          }
          setLeaving((previous) => new Set(previous).add(id));
          timers.current.push(
            window.setTimeout(() => {
              onRemove(item);
              setLeaving((previous) => {
                const next = new Set(previous);
                next.delete(id);
                return next;
              });
            }, 280),
          );
        };
        return (
          <div key={id} className={`collapse-row ${leaving.has(id) ? "leaving" : ""}`}>
            <div>{render(item, leave)}</div>
          </div>
        );
      })}
    </>
  );
}
