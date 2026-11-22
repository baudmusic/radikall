import { useState } from "react";
import type { ReactNode } from "react";
import { programStatusAt, tokyoCompactTimestamp } from "../broadcastDay";
import type { LanguageCode, OnAirSong, ProgramEntry } from "../types";
import type { PlayerCopy } from "./copy";
import { ChevronIcon, PlayIcon } from "./icons";
import { SongArt } from "./RecentSongStrip";
import { clockOf, dayLabel, songStamp } from "./time";
import { useSongsBetween } from "./useSongsBetween";

type ProgramState = "past" | "current" | "future";

/** 点歌旁边的 ▶：从这首歌开始回听这一档。为 null 时按钮画出来但不能点。 */
export type PlaySongHandler = ((program: ProgramEntry, song: OnAirSong) => void) | null;

/**
 * 播出日志。按日历日期写时间（深夜是 00:00），跨过午夜时插一行日期。
 *
 * - 直播：上一档（歌收起来，写「9 首歌」）、正在播的这一档和它播过的歌、「现在」红线、之后两档。
 * - 回听：正在回听的这一档（「回听中」，歌全部展开，正在放的那首加粗）和之后两档；
 *   之后的节目已经播完的，歌收起来；轮到正在播的那一档时画「现在」红线。
 *
 * 每首歌右边的 ▶ 跳到那首开始回听。
 */
export function BroadcastLog({
  copy,
  language,
  stationId,
  programs,
  anchor,
  replaying,
  anchorSongs,
  liveSongs,
  activeSongStamp,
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
  /** 日志围绕的那一档：直播时是正在播的，回听时是正在回听的。 */
  anchor: ProgramEntry;
  replaying: boolean;
  /** anchor 这一档的歌，从早到晚，全部展开。 */
  anchorSongs: readonly OnAirSong[];
  /** 正在播的那一档已经播过的歌（来自 now-playing），日志里出现这一档时用。 */
  liveSongs: readonly OnAirSong[];
  /** 回听时正在放的那首歌的开始时刻（yyyyMMddHHmmss）。 */
  activeSongStamp: string | null;
  nowMillis: number;
  todayProgramCount: number;
  onPlaySong: PlaySongHandler;
  onOpenSchedule: () => void;
}) {
  const index = programs.findIndex((program) => program.startAt === anchor.startAt);
  const before = !replaying && index > 0 ? [programs[index - 1]] : [];
  const after = index >= 0 ? programs.slice(index + 1, index + 3) : [];
  const nowStamp = tokyoCompactTimestamp(new Date(nowMillis));
  const today = nowStamp.slice(0, 8);
  const stateOf = (program: ProgramEntry): ProgramState => {
    const status = programStatusAt(program, nowMillis);
    return status === "on-air" ? "current" : status === "upcoming" ? "future" : "past";
  };

  const rows: ReactNode[] = [];
  let lastDay = today;
  let nowDrawn = false;
  const dateDivider = (stamp: string) => {
    const day = stamp.slice(0, 8);
    if (day !== "" && day !== lastDay) {
      lastDay = day;
      rows.push(
        <div key={`date-${day}-${rows.length}`} className="log-row log-date">
          <div className="log-time" />
          <div className="log-rail" />
          <div className="log-body">{dayLabel(day, language)}</div>
        </div>,
      );
    }
  };
  const nowLine = () => {
    if (nowDrawn) {
      return;
    }
    nowDrawn = true;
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
  };

  for (const program of before) {
    // 上一档在昨天时，日期写在最上面；回到今天时再插一行今天的日期。
    dateDivider(program.startAt);
    rows.push(
      <CollapsibleProgram key={`program-${program.startAt}`} copy={copy} stationId={stationId} program={program} state="past" songs={null} onPlaySong={onPlaySong} />,
    );
  }

  const anchorState = stateOf(anchor);
  dateDivider(anchor.startAt);
  rows.push(
    <LogProgram
      key={`program-${anchor.startAt}`}
      program={anchor}
      state={anchorState}
      badge={replaying ? copy.replaying : null}
    />,
  );
  for (const song of anchorSongs) {
    const stamp = songStamp(song) ?? "";
    dateDivider(stamp);
    rows.push(
      <LogSong
        key={`song-${stamp}-${song.title}`}
        copy={copy}
        program={anchor}
        song={song}
        stamp={stamp}
        active={replaying && stamp === activeSongStamp}
        onPlay={onPlaySong}
      />,
    );
  }
  if (anchorState === "current") {
    nowLine();
  }

  for (const program of after) {
    const state = stateOf(program);
    if (state === "future") {
      nowLine();
    }
    dateDivider(program.startAt);
    rows.push(
      <CollapsibleProgram
        key={`program-${program.startAt}`}
        copy={copy}
        stationId={stationId}
        program={program}
        state={state}
        songs={state === "current" ? liveSongs : null}
        onPlaySong={onPlaySong}
        future={nowDrawn}
      />,
    );
    if (state === "current") {
      nowLine();
    }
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

/**
 * 一档节目，歌收起来，写「N 首歌」，点了展开。已经播完的节目自己去取那段时间的歌；
 * 正在播的那一档直接用 now-playing 给的歌（songs 不为 null）。未播出的节目没有歌。
 */
function CollapsibleProgram({
  copy,
  stationId,
  program,
  state,
  songs,
  onPlaySong,
  future = false,
}: {
  copy: PlayerCopy;
  stationId: string;
  program: ProgramEntry;
  state: ProgramState;
  songs: readonly OnAirSong[] | null;
  onPlaySong: PlaySongHandler;
  future?: boolean;
}) {
  const [expanded, setExpanded] = useState(false);
  const fetched = useSongsBetween(state === "past" && songs == null ? stationId : null, program.startAt, program.endAt);
  const list = songs ?? fetched ?? [];
  return (
    <>
      <LogProgram
        program={program}
        state={state}
        future={future}
        count={list.length > 0 ? copy.songCount(list.length) : null}
        expanded={expanded}
        onToggle={() => setExpanded((value) => !value)}
      />
      {expanded
        ? list.map((song) => {
            const stamp = songStamp(song) ?? "";
            return (
              <LogSong
                key={`song-${stamp}-${song.title}`}
                copy={copy}
                program={program}
                song={song}
                stamp={stamp}
                active={false}
                future={future}
                onPlay={onPlaySong}
              />
            );
          })
        : null}
    </>
  );
}

function LogProgram({
  program,
  state,
  future = state === "future",
  badge = null,
  count = null,
  expanded = false,
  onToggle,
}: {
  program: ProgramEntry;
  state: ProgramState;
  future?: boolean;
  badge?: string | null;
  count?: string | null;
  expanded?: boolean;
  onToggle?: () => void;
}) {
  return (
    <div className={`log-row log-program ${state} ${future ? "future" : ""}`}>
      <div className="log-time tnum">{clockOf(program.startAt)}</div>
      <div className="log-rail">
        <span className="log-dot" />
      </div>
      <div className="log-body">
        <div className="log-program-copy">
          <div className="clip1 log-program-title">{program.title}</div>
          {program.performer ? <div className="clip1 log-program-performer">{program.performer}</div> : null}
          {badge ? <span className="log-badge">{badge}</span> : null}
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
  program,
  song,
  stamp,
  active,
  future = false,
  onPlay,
}: {
  copy: PlayerCopy;
  program: ProgramEntry;
  song: OnAirSong;
  stamp: string;
  active: boolean;
  future?: boolean;
  onPlay: PlaySongHandler;
}) {
  const time = clockOf(stamp);
  return (
    <div className={`log-row log-song ${active ? "active" : ""} ${future ? "future" : ""}`}>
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
          onClick={() => onPlay?.(program, song)}
        >
          <PlayIcon size={11} />
        </button>
      </div>
    </div>
  );
}
