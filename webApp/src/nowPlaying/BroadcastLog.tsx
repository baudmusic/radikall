import { useState } from "react";
import type { ReactNode } from "react";
import { tokyoCompactTimestamp } from "../broadcastDay";
import type { LanguageCode, OnAirSong, ProgramEntry } from "../types";
import type { PlayerCopy } from "./copy";
import { ChevronIcon, PlayIcon } from "./icons";
import { SongArt } from "./RecentSongStrip";
import { clockOf, dayLabel, songStamp } from "./time";
import { useSongsBetween } from "./useSongsBetween";

type ProgramState = "past" | "current" | "future";

/**
 * 播出日志：上一档（歌收起来，写「9 首歌」）、正在播的这一档和它播过的歌、「现在」红线、之后两档。
 * 按日历日期写时间（深夜是 00:00），跨过午夜时插一行日期。每首歌右边的 ▶ 跳到那首开始回听。
 */
export function BroadcastLog({
  copy,
  language,
  stationId,
  programs,
  liveProgram,
  liveSongs,
  nowMillis,
  todayProgramCount,
  onPlaySong,
  onOpenSchedule,
}: {
  copy: PlayerCopy;
  language: LanguageCode;
  stationId: string;
  /** 整份节目表，按开始时间排好。 */
  programs: readonly ProgramEntry[];
  liveProgram: ProgramEntry;
  /** 正在播的这一档已经播过的歌，从早到晚。 */
  liveSongs: readonly OnAirSong[];
  nowMillis: number;
  todayProgramCount: number;
  /** 点歌旁边的 ▶；为 null 时按钮画出来但不能点（回听没接好之前）。 */
  onPlaySong: ((song: OnAirSong) => void) | null;
  onOpenSchedule: () => void;
}) {
  const [previousExpanded, setPreviousExpanded] = useState(false);
  const index = programs.findIndex((program) => program.startAt === liveProgram.startAt);
  const previous = index > 0 ? programs[index - 1] : null;
  const upcoming = index >= 0 ? programs.slice(index + 1, index + 3) : [];
  const previousSongs = useSongsBetween(previous != null ? stationId : null, previous?.startAt ?? null, previous?.endAt ?? null);
  const nowStamp = tokyoCompactTimestamp(new Date(nowMillis));
  const today = nowStamp.slice(0, 8);

  const rows: ReactNode[] = [];
  let lastDay = today;
  const dateDivider = (stamp: string) => {
    const day = stamp.slice(0, 8);
    if (day !== lastDay) {
      lastDay = day;
      rows.push(
        <div key={`date-${day}`} className="log-row log-date">
          <div className="log-time" />
          <div className="log-rail" />
          <div className="log-body">{dayLabel(day, language)}</div>
        </div>,
      );
    }
  };
  const songRows = (songs: readonly OnAirSong[], future: boolean) => {
    for (const song of songs) {
      const stamp = songStamp(song) ?? "";
      dateDivider(stamp);
      rows.push(
        <LogSong key={`song-${stamp}-${song.title}`} copy={copy} song={song} stamp={stamp} future={future} onPlay={onPlaySong} />,
      );
    }
  };

  if (previous != null) {
    // 上一档在昨天时，日期写在最上面；回到今天时再插一行今天的日期。
    dateDivider(previous.startAt);
    rows.push(
      <LogProgram
        key={`program-${previous.startAt}`}
        program={previous}
        state="past"
        count={previousSongs != null && previousSongs.length > 0 ? copy.songCount(previousSongs.length) : null}
        expanded={previousExpanded}
        onToggle={() => setPreviousExpanded((value) => !value)}
      />,
    );
    if (previousExpanded && previousSongs != null) {
      songRows(previousSongs, false);
    }
  }

  dateDivider(liveProgram.startAt);
  rows.push(<LogProgram key={`program-${liveProgram.startAt}`} program={liveProgram} state="current" />);
  songRows(liveSongs, false);

  dateDivider(nowStamp);
  rows.push(
    <div key="now" className="log-row log-now future">
      <div className="log-time tnum">
        <span className="log-now-pill">{clockOf(nowStamp)}</span>
      </div>
      <div className="log-rail">
        <span className="log-dot" />
      </div>
      <div className="log-body">
        <div className="log-now-line" />
      </div>
    </div>,
  );

  for (const program of upcoming) {
    dateDivider(program.startAt);
    rows.push(<LogProgram key={`program-${program.startAt}`} program={program} state="future" />);
  }

  return (
    <section className="log">
      <div className="log-head">
        <h2 className="section-title">{copy.logTitle}</h2>
        <span className="tnum log-head-day">
          {copy.today} {dayLabel(today, language)}
        </span>
      </div>
      <div className="log-rows">{rows}</div>
      <button type="button" className="log-schedule-link" onClick={onOpenSchedule}>
        <span>{copy.fullSchedule(todayProgramCount)}</span>
        <ChevronIcon direction="right" size={18} />
      </button>
    </section>
  );
}

function LogProgram({
  program,
  state,
  count = null,
  expanded = false,
  onToggle,
}: {
  program: ProgramEntry;
  state: ProgramState;
  count?: string | null;
  expanded?: boolean;
  onToggle?: () => void;
}) {
  return (
    <div className={`log-row log-program ${state} ${state === "future" ? "future" : ""}`}>
      <div className="log-time tnum">{clockOf(program.startAt)}</div>
      <div className="log-rail">
        <span className="log-dot" />
      </div>
      <div className="log-body">
        <div className="log-program-copy">
          <div className="clip1 log-program-title">{program.title}</div>
          {program.performer ? <div className="clip1 log-program-performer">{program.performer}</div> : null}
        </div>
        {count != null && onToggle != null ? (
          <button type="button" className="log-count" aria-expanded={expanded} onClick={onToggle}>
            {count}
            <ChevronIcon direction={expanded ? "up" : "down"} size={14} />
          </button>
        ) : null}
      </div>
    </div>
  );
}

function LogSong({
  copy,
  song,
  stamp,
  future,
  onPlay,
}: {
  copy: PlayerCopy;
  song: OnAirSong;
  stamp: string;
  future: boolean;
  onPlay: ((song: OnAirSong) => void) | null;
}) {
  const time = clockOf(stamp);
  return (
    <div className={`log-row log-song ${future ? "future" : ""}`}>
      <div className="log-time tnum">{time}</div>
      <div className="log-rail">
        <span className="log-dot" />
      </div>
      <div className="log-body">
        <SongArt song={song} className="log-song-art" />
        <div className="log-song-copy">
          <div className="clip1 log-song-title">{song.title}</div>
          <div className="clip1 log-song-artist">{song.artist}</div>
        </div>
        <button
          type="button"
          className="log-play"
          aria-label={copy.playFromSong(time)}
          disabled={onPlay == null}
          onClick={() => onPlay?.(song)}
        >
          <PlayIcon size={11} />
        </button>
      </div>
    </div>
  );
}
