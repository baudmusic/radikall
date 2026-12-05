import { useLayoutEffect, useRef, useState } from "react";
import type { ReactNode } from "react";
import { programStatusAt, tokyoCompactTimestamp } from "../broadcastDay";
import { useElementHeight, useMediaQuery } from "../hooks";
import type { LanguageCode, OnAirSong, ProgramEntry } from "../types";
import type { PlayerCopy } from "./copy";
import { ChevronIcon, PlayIcon } from "./icons";
import { SongArt } from "./RecentSongStrip";
import { clockOf, dayLabel, songStamp } from "./time";
import { useSongsBetween } from "./useSongsBetween";

type ProgramState = "past" | "current" | "future";

/**
 * 桌面宽屏（和 styles.css 里播放页的断点一致）时日志占满中间一栏。栏越高，往后多列几档把它填满，
 * 多出来的在里面滚动；手机上照旧只列往后两档。
 */
const FILL_LAYOUT = "(min-width: 980px)";
/** 一档节目（标题加主持人）大约多高，用来估计要列几档。估多了只是多滚一点。 */
const PROGRAM_ROW_ESTIMATE = 56;
const MIN_FOLLOWING = 2;
/** 上限：回听时往后几档如果已经播完，每档都要去取歌，不能无限多。 */
const MAX_FOLLOWING = 20;

/** 点歌旁边的 ▶：从这首歌开始回听这一档。为 null 时按钮画出来但不能点。 */
export type PlaySongHandler = ((program: ProgramEntry, song: OnAirSong) => void) | null;

/** 已经播完、可以回听的节目：点节目或它右边的 ▶，从这一档开头回听。 */
export type PlayProgramHandler = ((program: ProgramEntry) => void) | null;

/**
 * 播出日志。按日历日期写时间（深夜是 00:00），跨过午夜时插一行日期。
 *
 * - 直播：上一档（歌收起来，写「9 首歌」）、正在播的这一档和它播过的歌、「现在」红线、之后两档
 *   （桌面宽屏时按中间一栏的高度多列几档，见 FILL_LAYOUT）。
 * - 回听：正在回听的这一档（「回听中」，歌全部展开，正在放的那首加粗）和之后几档；
 *   之后的节目已经播完的，歌收起来；轮到正在播的那一档时画「现在」红线。
 *
 * 每首歌右边的 ▶ 跳到那首开始回听；已经播完、还能回听的节目右边也有 ▶，点节目本身也一样，从这一档开头回听。
 * 不能回听的节目（radiko 标了不能回听，或者过了回听期限）没有 ▶，它的歌的 ▶ 置灰。
 *
 * columns：宽栏（播放页方案 C）里每行排成对齐的几列——节目名 / 歌名、主持人 / 歌手、「N 首歌」、▶，
 * 把横向空间用上；窄栏里还是「名字，下面一行主持人 / 歌手」。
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
  onPlayProgram,
  onOpenSchedule,
  columns = false,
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
  onPlayProgram: PlayProgramHandler;
  onOpenSchedule: () => void;
  columns?: boolean;
}) {
  const rowsRef = useRef<HTMLDivElement | null>(null);
  const fill = useMediaQuery(FILL_LAYOUT);
  const [logHeight, logRef] = useElementHeight<HTMLElement>();
  const following = fill && logHeight > 0
    ? Math.min(MAX_FOLLOWING, Math.max(MIN_FOLLOWING, Math.ceil(logHeight / PROGRAM_ROW_ESTIMATE)))
    : MIN_FOLLOWING;
  // 桌面宽屏里日志占满中间一栏、在里面滚动：直播时打开就滚到「现在」那条线（放在可见区域靠下，前面的歌也看得到）。
  useLayoutEffect(() => {
    const rows = rowsRef.current;
    const now = rows?.querySelector<HTMLElement>(".log-now");
    if (rows == null || now == null || replaying || rows.scrollHeight <= rows.clientHeight) {
      return;
    }
    rows.scrollTop = Math.max(0, now.offsetTop - rows.offsetTop - (rows.clientHeight * 2) / 3);
  }, [anchor.startAt, replaying, following]);
  const index = programs.findIndex((program) => program.startAt === anchor.startAt);
  const before = !replaying && index > 0 ? [programs[index - 1]] : [];
  const after = index >= 0 ? programs.slice(index + 1, index + 1 + following) : [];
  const nowStamp = tokyoCompactTimestamp(new Date(nowMillis));
  const today = nowStamp.slice(0, 8);
  const stateOf = (program: ProgramEntry): ProgramState => {
    const status = programStatusAt(program, nowMillis);
    return status === "on-air" ? "current" : status === "upcoming" ? "future" : "past";
  };
  // 从某首歌开始听：播完且能回听的，或者正在播、radiko 允许追着回听的。
  const songHandlerFor = (program: ProgramEntry): PlaySongHandler => {
    const status = programStatusAt(program, nowMillis);
    const playable = status === "replayable" || (status === "on-air" && program.timefreeAvailable !== false);
    return playable ? onPlaySong : null;
  };
  // 整档从头回听：只给已经播完、还能回听的节目。
  const programHandlerFor = (program: ProgramEntry): (() => void) | null =>
    onPlayProgram != null && programStatusAt(program, nowMillis) === "replayable" ? () => onPlayProgram(program) : null;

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
      <CollapsibleProgram
        key={`program-${program.startAt}`}
        copy={copy}
        stationId={stationId}
        program={program}
        state="past"
        songs={null}
        onPlaySong={songHandlerFor(program)}
        onPlayProgram={programHandlerFor(program)}
        columns={columns}
      />,
    );
  }

  const anchorState = stateOf(anchor);
  dateDivider(anchor.startAt);
  rows.push(
    <LogProgram
      key={`program-${anchor.startAt}`}
      copy={copy}
      columns={columns}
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
        onPlay={songHandlerFor(anchor)}
        columns={columns}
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
        onPlaySong={songHandlerFor(program)}
        onPlayProgram={programHandlerFor(program)}
        columns={columns}
        future={nowDrawn}
      />,
    );
    if (state === "current") {
      nowLine();
    }
  }

  return (
    <section ref={logRef} className={`log ${columns ? "columns" : ""}`}>
      <div className="log-head">
        <h2 className="section-title">{copy.logTitle}</h2>
        <span className="tnum log-head-day">
          {copy.today} {dayLabel(today, language)}
        </span>
      </div>
      {/* 节目表取到时整块淡入（只在「没有」和「有」之间切换时，平时更新不动）。 */}
      <div key={programs.length > 0 ? "loaded" : "empty"} ref={rowsRef} className="log-rows appear">{rows}</div>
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
  onPlayProgram,
  columns,
  future = false,
}: {
  copy: PlayerCopy;
  stationId: string;
  program: ProgramEntry;
  state: ProgramState;
  songs: readonly OnAirSong[] | null;
  onPlaySong: PlaySongHandler;
  onPlayProgram: (() => void) | null;
  columns: boolean;
  future?: boolean;
}) {
  const [expanded, setExpanded] = useState(false);
  const fetched = useSongsBetween(state === "past" && songs == null ? stationId : null, program.startAt, program.endAt);
  const list = songs ?? fetched ?? [];
  return (
    <>
      <LogProgram
        copy={copy}
        columns={columns}
        program={program}
        state={state}
        future={future}
        count={list.length > 0 ? copy.songCount(list.length) : null}
        expanded={expanded}
        onToggle={() => setExpanded((value) => !value)}
        onPlay={onPlayProgram}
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
                columns={columns}
              />
            );
          })
        : null}
    </>
  );
}

function LogProgram({
  copy,
  columns,
  program,
  state,
  future = state === "future",
  badge = null,
  count = null,
  expanded = false,
  onToggle,
  onPlay = null,
}: {
  copy: PlayerCopy;
  columns: boolean;
  program: ProgramEntry;
  state: ProgramState;
  future?: boolean;
  badge?: string | null;
  count?: string | null;
  expanded?: boolean;
  onToggle?: () => void;
  /** 可以回听时：点节目名或 ▶ 从这一档开头回听。 */
  onPlay?: (() => void) | null;
}) {
  const countButton = count != null && onToggle != null ? (
    <button type="button" className="log-count" aria-expanded={expanded} onClick={onToggle}>
      {count}
      <span className="log-count-chevron">
        <ChevronIcon direction="down" size={14} />
      </span>
    </button>
  ) : null;
  const playButton = onPlay != null ? (
    // 新版导览：还没放过歌时，「从这首歌开始听」挂在节目旁的 ▶ 上（备用目标）。
    <button type="button" className="log-play log-program-play" aria-label={copy.playProgram(program.title)} onClick={onPlay} data-tour="log" data-tour-variant="program">
      <PlayIcon size={11} />
    </button>
  ) : null;
  if (columns) {
    // 宽栏：节目名（回听中的标在后面）| 主持人 | N 首歌 | ▶，各占一列对齐。
    const title = (
      <>
        <span className="clip1 log-program-title">{program.title}</span>
        {badge ? <span className="log-badge">{badge}</span> : null}
      </>
    );
    return (
      <div className={`log-row log-program ${state} ${future ? "future" : ""} ${onPlay != null ? "replayable" : ""}`}>
        <div className="log-time tnum">{clockOf(program.startAt)}</div>
        <div className="log-rail">
          <span className="log-dot" />
        </div>
        <div className="log-body log-grid">
          {onPlay != null ? (
            <button type="button" className="log-program-open log-title-cell" onClick={onPlay}>{title}</button>
          ) : (
            <div className="log-title-cell">{title}</div>
          )}
          <div className="clip1 log-program-performer">{program.performer ?? ""}</div>
          <div className="log-cell-count">{countButton}</div>
          <div>{playButton}</div>
        </div>
      </div>
    );
  }
  const copyBlock = (
    <>
      <div className="clip1 log-program-title">{program.title}</div>
      {program.performer ? <div className="clip1 log-program-performer">{program.performer}</div> : null}
      {badge ? <span className="log-badge">{badge}</span> : null}
    </>
  );
  return (
    <div className={`log-row log-program ${state} ${future ? "future" : ""} ${onPlay != null ? "replayable" : ""}`}>
      <div className="log-time tnum">{clockOf(program.startAt)}</div>
      <div className="log-rail">
        <span className="log-dot" />
      </div>
      <div className="log-body">
        {onPlay != null ? (
          <button type="button" className="log-program-copy log-program-open" onClick={onPlay}>
            {copyBlock}
          </button>
        ) : (
          <div className="log-program-copy">{copyBlock}</div>
        )}
        {countButton}
        {playButton}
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
  columns,
}: {
  copy: PlayerCopy;
  program: ProgramEntry;
  song: OnAirSong;
  stamp: string;
  active: boolean;
  future?: boolean;
  onPlay: PlaySongHandler;
  columns: boolean;
}) {
  const time = clockOf(stamp);
  const playButton = (
    <button
      type="button"
      className="log-play"
      aria-label={copy.playFromSong(time)}
      disabled={onPlay == null}
      data-tour={onPlay != null && !future ? "log" : undefined}
      onClick={() => onPlay?.(program, song)}
    >
      <PlayIcon size={11} />
    </button>
  );
  if (columns) {
    // 宽栏：封面 + 歌名 | 歌手 | （空，对齐节目的「N 首歌」）| ▶。
    return (
      <div className={`log-row log-song ${active ? "active" : ""} ${future ? "future" : ""}`}>
        <div className="log-time tnum">{time}</div>
        <div className="log-rail">
          <span className="log-dot" />
        </div>
        <div className="log-body log-grid">
          <div className="log-title-cell">
            <SongArt song={song} className="log-song-art" />
            <span className="clip1 log-song-title">{song.title}</span>
          </div>
          <div className="clip1 log-song-artist">{song.artist}</div>
          <div />
          {playButton}
        </div>
      </div>
    );
  }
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
        {playButton}
      </div>
    </div>
  );
}
