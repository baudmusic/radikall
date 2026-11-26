import { useEffect, useRef, useState } from "react";
import type { ReactNode } from "react";
import { broadcastDayKey, broadcastDayKeyAt, parseTokyoCompactTimestamp, tokyoCompactTimestamp } from "../broadcastDay";
import { favoriteKey, historyKey, nextStart, reminderId, type FavoriteProgram, type HistoryEntry, type LibraryState, type Reminder } from "../library";
import type { LibraryCopy } from "../libraryCopy";
import { monthDay, weekdayOf } from "../nowPlaying/time";
import { BellButton, dayAndClock, RoundButton } from "../search/SearchView";
import { StationLogo } from "../StationCard";
import type { LanguageCode, StationSummary } from "../types";
import { SectionHead } from "./MainTabs";
import { SmallPlayIcon, XIcon } from "./icons";

export interface MineActions {
  onResume: (entry: HistoryEntry) => void;
  onPlayStation: (station: StationSummary) => void;
  /** 收藏的节目旁的铃铛：打开开播提醒卡片（默认每周）。 */
  onBell: (program: FavoriteProgram) => void;
  onRemoveReminder: (id: string) => void;
  onAddStation: () => void;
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
  actions,
}: {
  language: LanguageCode;
  copy: LibraryCopy;
  library: LibraryState;
  stationsById: Map<string, StationSummary>;
  playingStationId: string | null;
  wide: boolean;
  now: number;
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
      {replays.length === 0 ? <p className="empty-line">{copy.continueListeningEmpty}</p> : null}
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
          <button
            key={station.id}
            type="button"
            className={`recent-cell ${station.id === playingStationId ? "on" : ""}`}
            data-press="card"
            aria-label={station.name}
            title={station.name}
            onClick={() => actions.onPlayStation(station)}
          >
            <StationLogo station={station} size={{ maxW: 56, maxH: 16, area: 620 }} scale={1} />
          </button>
        ))}
      </div>
    </section>
  );
  const stations = (
    <section className="mine-section">
      <SectionHead title={copy.favoriteStationsTitle}>
        <span className="section-sub">{copy.favoriteStationsHint}</span>
      </SectionHead>
      {favoriteStations.length === 0 ? <p className="empty-line">{copy.noFavoriteStationsYet}</p> : null}
      <div className={`logo-grid ${wide ? "three" : ""}`}>
        {favoriteStations.map((station) => (
          <button
            key={station.id}
            type="button"
            className={`logo-cell appear ${station.id === playingStationId ? "on" : ""}`}
            data-press="card"
            aria-label={station.name}
            onClick={() => actions.onPlayStation(station)}
          >
            <StationLogo station={station} size={{ maxW: 64, maxH: 20, area: 900 }} scale={1} />
          </button>
        ))}
        <button type="button" className="logo-cell add" data-press="card" onClick={actions.onAddStation}>
          ＋ {copy.addAction}
        </button>
      </div>
    </section>
  );
  const programs = (
    <section className="mine-section">
      <SectionHead title={copy.favoriteProgramsTitle}>
        <span className="section-sub">{copy.favoriteProgramsHint}</span>
      </SectionHead>
      {library.favoritePrograms.length === 0 ? <p className="empty-line">{copy.noFavoriteProgramsYet}</p> : null}
      {library.favoritePrograms.map((program) => (
        <FavoriteRow
          key={favoriteKey(program)}
          language={language}
          copy={copy}
          program={program}
          stationName={stationName(program.stationId)}
          weekly={weeklyKeys.has(favoriteKey(program))}
          now={now}
          onBell={() => actions.onBell(program)}
        />
      ))}
    </section>
  );
  const reminders = (
    <section className="mine-section">
      <SectionHead title={copy.upcomingRemindersTitle} />
      <RemovableList
        items={library.reminders}
        idOf={reminderId}
        empty={<p className="empty-line appear">{copy.noRemindersYet}</p>}
        render={(reminder, leave) => (
          <ReminderRow language={language} copy={copy} reminder={reminder} stationName={stationName(reminder.stationId)} onRemove={leave} />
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
  onBell,
}: {
  language: LanguageCode;
  copy: LibraryCopy;
  program: FavoriteProgram;
  stationName: string;
  weekly: boolean;
  now: number;
  onBell: () => void;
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
      <span className="fav-x">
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
      </span>
      <BellButton on={weekly} label={copy.reminderWeekly} onClick={onBell} />
    </div>
  );
}

function ReminderRow({
  language,
  copy,
  reminder,
  stationName,
  onRemove,
}: {
  language: LanguageCode;
  copy: LibraryCopy;
  reminder: Reminder;
  stationName: string;
  onRemove: () => void;
}) {
  const [day, clock] = dayAndClock(reminder.startAt, language);
  const lead = reminder.leadMinutes === 0 ? copy.reminderAtStart : copy.reminderMinutesBefore(reminder.leadMinutes);
  return (
    <div className="result-row">
      <span className="result-time">
        <span className="result-day">{day}</span>
        <span className="result-clock tnum">{clock}</span>
      </span>
      <span className="result-x">
        <span className="result-t clamp2">{reminder.title}</span>
        <span className="result-m clip1">{[stationName, lead, reminder.weekly ? copy.reminderWeeklyShort : copy.reminderOnce].join(" · ")}</span>
      </span>
      <RoundButton className="quiet" label={copy.reminderRemove} onClick={onRemove}>
        <XIcon size={13} />
      </RoundButton>
    </div>
  );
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
