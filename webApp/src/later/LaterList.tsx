import { broadcastClock, broadcastDayKey, broadcastDayKeyAt, parseTokyoCompactTimestamp, programStatusAt, replayExpiresAt } from "../broadcastDay";
import { laterResumeAt, useLibrary, type LaterItem } from "../library";
import type { LibraryCopy } from "../libraryCopy";
import { dayLabel, monthDay } from "../nowPlaying/time";
import { wholeMinutes } from "../podcast/format";
import { entryKey, isReady, type LaterEntry } from "../podcast/later";
import { usePodcastMemory } from "../podcast/memory";
import { LaterEntryRow } from "../podcast/Mine";
import type { SavedCopy } from "../savedCopy";
import { RoundButton } from "../search/SearchView";
import { SmallPlayIcon, XIcon } from "../sections/icons";
import { RemovableList } from "../sections/RemovableList";
import { haptic } from "../touchMotion";
import type { LanguageCode } from "../types";

const DAY_MS = 86_400_000;
/** 从播出那天算起，最多有 8 个播出日能听。 */
const MAX_DAYS = 8;

/** 多长（分钟）：整档按节目，一段按那一段。 */
export function laterMinutes(item: LaterItem): number {
  const from = parseTokyoCompactTimestamp(item.part?.from ?? item.startAt);
  const to = parseTokyoCompactTimestamp(item.part?.to ?? item.endAt);
  return from == null || to == null ? 0 : Math.max(1, Math.round((to - from) / 60_000));
}

/** 还要听多久（分钟）：听到一半的只算剩下的。 */
function minutesToGo(library: Parameters<typeof laterResumeAt>[0], item: LaterItem, now: number): number {
  const resume = parseTokyoCompactTimestamp(laterResumeAt(library, item, now) ?? "");
  const end = parseTokyoCompactTimestamp(item.endAt);
  return resume != null && end != null ? Math.max(1, Math.round((end - resume) / 60_000)) : laterMinutes(item);
}

/** 还能听几个播出日（今天算一天）。 */
export function daysLeft(item: { startAt: string }, now: number): number {
  const expires = replayExpiresAt(item.startAt);
  const today = parseTokyoCompactTimestamp(`${broadcastDayKeyAt(now)}050000`);
  return expires == null || today == null ? 0 : Math.min(MAX_DAYS, Math.max(1, Math.round((expires - today) / DAY_MS)));
}

/** 一格是一个还能听的播出日，过一天空一格。 */
export function DayBlocks({ days = MAX_DAYS }: { days?: number }) {
  return (
    <span className="day-blocks" aria-hidden="true">
      {Array.from({ length: MAX_DAYS }, (_, index) => <i key={index} className={index < days ? "on" : ""} />)}
    </span>
  );
}

/** 稍后听的一行：图、名字、哪个台哪天多长；下面是还能听几天的小方块（最后一天变红），还没播的写什么时候能听。 */
export function LaterRow({
  language,
  copy,
  lcopy,
  item,
  stationName,
  now,
  editing,
  onPlay,
  onOpen,
  onRemove,
}: {
  language: LanguageCode;
  copy: SavedCopy;
  lcopy: LibraryCopy;
  item: LaterItem;
  stationName: string;
  now: number;
  editing: boolean;
  onPlay: () => void;
  onOpen: () => void;
  onRemove: () => void;
}) {
  const library = useLibrary();
  const ready = programStatusAt(item, now) === "replayable";
  const day = broadcastDayKey(item.startAt);
  // 听到一半的写还剩多久，▶ 从那里接着放。
  const length = laterResumeAt(library, item, now) != null ? lcopy.remainingShort(minutesToGo(library, item, now)) : copy.hoursMinutes(laterMinutes(item));
  const title = item.part?.title ?? item.title;
  const days = daysLeft(item, now);
  const last = ready && days <= 1;
  // 0 点到 5 点之间，「明早 5 点」其实是今早。
  const lateNight = Number(new Intl.DateTimeFormat("en-GB", { timeZone: "Asia/Tokyo", hour: "2-digit", hourCycle: "h23" }).format(now)) < 5;
  return (
    <div className="later-row">
      <button type="button" className="row-open later-main" disabled={editing} onClick={onOpen}>
        <span className="later-art">{item.imageUrl != null ? <img src={item.imageUrl} alt="" loading="lazy" referrerPolicy="no-referrer" /> : null}</span>
        <span className="later-x">
          <span className="later-t clip1">{title}</span>
          <span className="later-m clip1 tnum">
            {item.part != null ? `${copy.partOf(length, item.title)} ${monthDay(day)}` : [stationName, monthDay(day), length].join(" · ")}
          </span>
          {ready ? (
            <span className={`later-days tnum ${last ? "last" : ""}`}>
              <DayBlocks days={days} />
              {last ? (lateNight ? copy.expiresToday : copy.expiresTomorrow) : copy.daysLeft(days)}
            </span>
          ) : (
            <span className="later-m clip1 tnum">{copy.readyWhen(`${dayLabel(day, language)} ${broadcastClock(item.endAt, day)}`)}</span>
          )}
        </span>
      </button>
      {editing ? (
        <RoundButton className="quiet" label={copy.laterRemove} onClick={onRemove}>
          <XIcon size={13} />
        </RoundButton>
      ) : ready ? (
        <RoundButton label={`${lcopy.playAction} ${title}`} onClick={onPlay}>
          <SmallPlayIcon />
        </RoundButton>
      ) : null}
    </div>
  );
}

/** 稍后听（canvas「② 稍后听：快到期的排前面」）。 */
export function LaterList({
  language,
  copy,
  lcopy,
  items,
  autoNext,
  stationName,
  now,
  editing,
  onPlay,
  onOpen,
  onRemove,
  onAutoNext,
}: {
  language: LanguageCode;
  copy: SavedCopy;
  lcopy: LibraryCopy;
  /** 已经排好的（podcast/later.ts 的 laterEntries）。 */
  items: readonly LaterEntry[];
  autoNext: boolean;
  stationName: (stationId: string) => string;
  now: number;
  editing: boolean;
  onPlay: (entry: LaterEntry) => void;
  onOpen: (entry: LaterEntry) => void;
  onRemove: (entry: LaterEntry) => void;
  onAutoNext: (on: boolean) => void;
}) {
  const library = useLibrary();
  const { heard } = usePodcastMemory();
  const ready = items.filter((entry) => isReady(entry, now));
  const waiting = items.filter((entry) => !isReady(entry, now));
  const minutes = (entry: LaterEntry) => (entry.kind === "radio" ? minutesToGo(library, entry.item, now) : wholeMinutes(entry.episode.durationSec - (heard[entry.episode.id]?.at ?? 0)));
  const row = (entry: LaterEntry, leave: () => void) => (
    <LaterEntryRow
      language={language}
      copy={copy}
      lcopy={lcopy}
      entry={entry}
      stationName={stationName}
      now={now}
      editing={editing}
      onPlay={() => onPlay(entry)}
      onOpen={() => onOpen(entry)}
      onRemove={leave}
    />
  );
  return (
    <div className="saved-list">
      <div className="saved-list-head">
        <span className="tnum">{copy.laterSummary(items.length, copy.hoursMinutes(items.reduce((sum, entry) => sum + minutes(entry), 0)))}</span>
        <label className="later-auto">
          <span>{copy.autoNext}</span>
          <button
            type="button"
            className={`mini-switch ${autoNext ? "on" : ""}`}
            role="switch"
            aria-checked={autoNext}
            aria-label={copy.autoNext}
            onClick={() => {
              haptic();
              onAutoNext(!autoNext);
            }}
          >
            <span />
          </button>
        </label>
      </div>
      <RemovableList items={ready} idOf={entryKey} empty={null} render={row} onRemove={onRemove} />
      {waiting.length > 0 ? <h3 className="later-group">{copy.notAiredYet}</h3> : null}
      <RemovableList items={waiting} idOf={entryKey} empty={null} render={row} onRemove={onRemove} />
      <p className="mine-note">{copy.laterFoot}</p>
    </div>
  );
}
