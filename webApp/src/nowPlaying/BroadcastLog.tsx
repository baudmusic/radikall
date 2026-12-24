import { useLayoutEffect, useMemo, useRef, useState } from "react";
import type { ReactElement, ReactNode } from "react";
import { parseTokyoCompactTimestamp, programStatusAt, tokyoCompactTimestamp } from "../broadcastDay";
import { buildTimeline } from "../chapters/radikoContent";
import { useChapters, type ProgramChapters } from "../chapters/useChapters";
import { useElementHeight, useMediaQuery } from "../hooks";
import { heardIn, useMoments } from "../moments";
import { HeartIcon, ShareIcon, SmallPlayIcon } from "../sections/icons";
import { useLongPress } from "../sections/StationMenu";
import { HeartButton, useSongSaved } from "../songs/HeartButton";
import type { LanguageCode, OnAirSong, ProgramEntry } from "../types";
import type { PlayerCopy } from "./copy";
import { ChevronIcon, PlayIcon } from "./icons";
import { LogPart } from "./LogPart";
import { Reveal } from "../Reveal";
import { useReady } from "../useReady";
import { moveRows, RowList, useHeld, type RowPhoto } from "./rowMotion";
import { SongArt } from "./RecentSongStrip";
import { clockOf, dayLabel, songStamp } from "./time";
import { useSongsBetween } from "./useSongsBetween";
import { translateCopy } from "../translate/copy";
import { TranslateButton } from "../translate/TranslateButton";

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

/** 从这一档的某个时刻开始回听（时间轴里的一段谈话）。 */
export type PlayAtHandler = ((program: ProgramEntry, atMillis: number) => void) | null;

type TimelineFilter = "all" | "talk" | "songs";

/** 换了一档时，日志先留着原来的样子等歌和章节，最多这么久，齐了一次滑过去，不分几次跳。 */
const SWAP_WAIT_MS = 1_000;

/** 节目播完这么久以内还没有章节：多半只是还没生成，提一句。 */
const CHAPTERS_SOON_MS = 12 * 60 * 60_000;

/** 已经播完、可以回听的节目：点节目或它右边的 ▶，从这一档开头回听。 */
export type PlayProgramHandler = ((program: ProgramEntry) => void) | null;

/**
 * 播出日志。按日历日期写时间（深夜是 00:00），跨过午夜时插一行日期。
 *
 * - 直播：上一档（歌收起来，写「9 首歌」）、正在播的这一档和它播过的歌、「现在」红线、之后两档
 *   （桌面宽屏时按中间一栏的高度多列几档，见 FILL_LAYOUT）。
 * - 回听正在播的那一档：和直播一样，往回拖一下再回到直播，日志不变。
 * - 回听播完的：正在回听的这一档（「回听中」，歌全部展开，正在放的那首加粗）和之后几档；
 *   之后的节目已经播完的，歌收起来；轮到正在播的那一档时画「现在」红线。
 *
 * 每首歌右边的 ▶ 跳到那首开始回听；已经播完、还能回听的节目右边也有 ▶，点节目本身也一样，从这一档开头回听。
 * 不能回听的节目（radiko 标了不能回听，或者过了回听期限）没有 ▶，它的歌的 ▶ 置灰。
 *
 * 回听的这一档有官方章节时，日志升级成「节目时间轴」：谈话、嘉宾、栏目和歌按时间排在一起，可以只看谈话或只看歌。
 * 刚播完的节目还没有章节，照旧是播出日志。（NHK 没有章节，也不能回听。）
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
  onPlayAt,
  onOpenSchedule,
  content = null,
  positionMillis = null,
  loading = false,
  songsLoading = false,
  head = null,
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
  onPlayAt: PlayAtHandler;
  onOpenSchedule: () => void;
  /** 正在回听的这一档的章节。 */
  content?: ProgramChapters | null;
  /** 回听的位置（毫秒），时间轴用它标出正在听的那段。 */
  positionMillis?: number | null;
  /** 节目表还在取：先只有标题，到了整块进来，不先放一行再重来。 */
  loading?: boolean;
  /** 回听的这一档的歌还在取。 */
  songsLoading?: boolean;
  /** 桌面上代替标题的「时间轴 / 字幕」切换。 */
  head?: ReactNode;
  columns?: boolean;
}) {
  const moments = useMoments();
  const tcopy = translateCopy(language);
  const rowsRef = useRef<HTMLDivElement | null>(null);
  const fill = useMediaQuery(FILL_LAYOUT);
  const [logHeight, logRef] = useElementHeight<HTMLElement>();
  const following = fill && logHeight > 0
    ? Math.min(MAX_FOLLOWING, Math.max(MIN_FOLLOWING, Math.ceil(logHeight / PROGRAM_ROW_ESTIMATE)))
    : MIN_FOLLOWING;
  const [filter, setFilter] = useState<TimelineFilter>("all");
  /** 手动展开、收起过的段；没动过的，正在听的那段展开。 */
  const [toggled, setToggled] = useState<ReadonlyMap<string, boolean>>(() => new Map());
  const chapters = replaying ? content?.chapters ?? null : null;
  const timeline = useMemo(() => (chapters == null ? null : buildTimeline(anchorSongs, chapters)), [anchorSongs, chapters]);
  let activeIndex = -1;
  if (timeline != null && positionMillis != null) {
    timeline.forEach((item, i) => {
      if (item.start <= positionMillis) activeIndex = i;
    });
  }
  const activeItem = timeline?.[activeIndex] ?? null;
  const index = programs.findIndex((program) => program.startAt === anchor.startAt);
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

  const anchorState = stateOf(anchor);
  const before = (!replaying || anchorState === "current") && index > 0 ? [programs[index - 1]] : [];

  /** 展开别的节目时，也按上面选的「全部 / 谈话 / 歌曲」来。 */
  const others = (program: ProgramEntry) => ({
    language,
    filter: timeline == null ? "all" as const : filter,
    // 正在看的这一档有章节，说明这个台有：别的节目就算没有歌单也能展开看谈话。
    hasTalk: timeline != null,
    onPlayAt: programStatusAt(program, nowMillis) === "replayable" ? onPlayAt : null,
  });

  const rows: ReactNode[] = [];
  let lastDay = today;
  let nowDrawn = false;
  const dateDivider = (stamp: string) => {
    const day = stamp.slice(0, 8);
    if (day !== "" && day !== lastDay) {
      lastDay = day;
      rows.push(
        <div key={`date-${day}`} className="log-row log-date" data-row={`d:${day}`}>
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
      <div key="now" className="log-row log-now future" data-row="now">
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
        {...others(program)}
      />,
    );
  }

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
  const songRow = (song: OnAirSong, active: boolean) => {
    const stamp = songStamp(song) ?? "";
    dateDivider(stamp);
    rows.push(
      <LogSong
        key={`song-${stamp}-${song.title}`}
        copy={copy}
        program={anchor}
        song={song}
        stamp={stamp}
        active={active}
        onPlay={songHandlerFor(anchor)}
        columns={columns}
      />,
    );
  };
  if (timeline == null) {
    for (const song of anchorSongs) {
      songRow(song, replaying && songStamp(song) === activeSongStamp);
    }
  } else {
    const playable = songHandlerFor(anchor) != null;
    for (const item of timeline) {
      if (item.kind === "song") {
        if (filter !== "talk") songRow(item.song, item === activeItem);
        continue;
      }
      if (filter === "songs") continue;
      const { chapter } = item;
      const stamp = tokyoCompactTimestamp(new Date(item.start));
      const active = item === activeItem;
      const expanded = toggled.get(chapter.id) ?? active;
      dateDivider(stamp);
      rows.push(
        <LogPart
          key={`part-${chapter.id}`}
          copy={copy}
          chapter={chapter}
          text={content?.texts.get(chapter.id)}
          tcopy={tcopy}
          waiting={content?.waiting(chapter) ?? false}
          onAsk={content == null || !content.translate.needed ? null : () => {
            // 还没填 key：带用户去填。
            if (content.translate.provider == null) moments?.openTranslateSettings();
            else content.ask(chapter);
          }}
          stamp={stamp}
          progress={active && positionMillis != null ? Math.min(1, (positionMillis - item.start) / (item.end - item.start)) : null}
          expanded={expanded}
          onToggle={() => setToggled((previous) => new Map(previous).set(chapter.id, !expanded))}
          onPlay={playable && onPlayAt != null ? () => onPlayAt(anchor, item.start) : null}
          program={anchor}
          columns={columns}
        />,
      );
    }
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
        {...others(program)}
      />,
    );
    if (state === "current") {
      nowLine();
    }
  }

  const anchorEnd = parseTokyoCompactTimestamp(anchor.endAt);
  const chaptersSoon = replaying && content != null && !content.loading && chapters == null && anchorEnd != null
    && nowMillis >= anchorEnd && nowMillis - anchorEnd < CHAPTERS_SOON_MS;

  // 换了一档：先留着原来的样子，歌和章节齐了一次滑过去。
  const view = useHeld(`${anchor.startAt}|${replaying}`, !songsLoading && content?.loading !== true, SWAP_WAIT_MS, {
    rows, timeline: timeline != null, anchor: anchor.startAt, replaying, first: before.length === 0,
  });
  const signature = view.rows.map((row) => (row as ReactElement).key).join("\n");
  const photoRef = useRef<RowPhoto | null>(null);
  // 桌面宽屏里日志占满中间一栏、在里面滚动：直播时打开就滚到「现在」那条线（放在可见区域靠下，前面的歌也看得到）；
  // 章节取到、换了一档时，滚到正在听的那段（放在靠上三分之一）；没有章节就停在回听的那一档（最上面）。
  // 往回拖正在播的这一档时日志不变，也就不滚。
  const place = view.timeline || (view.replaying && view.first) ? `replay|${view.anchor}|${view.timeline}` : view.replaying ? null : `live|${view.anchor}|${following}`;
  useLayoutEffect(() => {
    const list = rowsRef.current;
    if (list == null || place == null || list.scrollHeight <= list.clientHeight) {
      return;
    }
    const row = view.timeline
      ? list.querySelector<HTMLElement>("[aria-current=true], .log-song.active")
      : view.replaying ? null : list.querySelector<HTMLElement>(".log-now");
    if (row != null) list.scrollTop = Math.max(0, row.offsetTop - list.offsetTop - (list.clientHeight * (view.timeline ? 1 : 2)) / 3);
    else if (view.replaying && !view.timeline) list.scrollTop = 0;
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [place]);
  // 滚动位置定了以后再量：每一行从原来的位置滑过去。
  useLayoutEffect(() => {
    const photo = photoRef.current;
    photoRef.current = null;
    if (photo != null && rowsRef.current != null) moveRows(rowsRef.current, photo);
  }, [signature]);

  return (
    <section ref={logRef} className={`log ${columns ? "columns" : ""}`}>
      <div className="log-head">
        {head ?? <h2 key={String(view.timeline)} className="section-title appear">{view.timeline ? copy.timelineTitle : copy.logTitle}</h2>}
        {view.timeline ? (
          <div className="log-head-tools appear">
          {content != null ? <TranslateButton translate={content.translate} kind="timeline" /> : null}
          <div className="log-filter" role="group" aria-label={copy.timelineFilter}>
            {(["all", "talk", "songs"] as const).map((value) => (
              <button key={value} type="button" aria-pressed={filter === value} onClick={() => setFilter(value)}>
                {value === "all" ? copy.filterAll : value === "talk" ? copy.filterTalk : copy.filterSongs}
              </button>
            ))}
          </div>
          </div>
        ) : (
          <span className="tnum log-head-day appear">
            {copy.today} {dayLabel(today, language)}
          </span>
        )}
      </div>
      <Reveal show={chaptersSoon}><p className="log-note">{copy.chaptersSoon}</p></Reveal>
      {/* 第一次有内容时整块浮上来；以后换了一档、章节到了、换了筛选，每一行滑到新的位置。 */}
      {loading && programs.length === 0 && timeline == null ? <div className="log-rows" /> : (
        <RowList signature={signature} list={rowsRef} photo={photoRef} className="log-rows arrive">{view.rows}</RowList>
      )}
      <button type="button" className="log-schedule-link" onClick={onOpenSchedule}>
        <span>{copy.fullSchedule(todayProgramCount)}</span>
        <ChevronIcon direction="right" size={18} />
      </button>
    </section>
  );
}

/** 等章节最多这么久，到时有什么先展开什么。 */
const TALK_WAIT_MS = 1_500;

/**
 * 一档节目，里面收起来，写「N 首歌」，点了展开。已经播完的节目自己去取那段时间的歌；
 * 正在播的那一档直接用 now-playing 给的歌（songs 不为 null）。未播出的节目没有歌。
 *
 * 播完的节目展开以后和正在听的那一档一样：谈话和歌按时间排在一起，跟着上面的「全部 / 谈话 / 歌曲」走。
 * 谈话章节点开了才取（直接问 radiko，不经过 Worker），取过的记着。
 */
function CollapsibleProgram({
  copy,
  language,
  stationId,
  program,
  state,
  songs,
  filter,
  hasTalk,
  onPlaySong,
  onPlayProgram,
  onPlayAt,
  columns,
  future = false,
}: {
  copy: PlayerCopy;
  language: LanguageCode;
  stationId: string;
  program: ProgramEntry;
  state: ProgramState;
  songs: readonly OnAirSong[] | null;
  filter: TimelineFilter;
  hasTalk: boolean;
  onPlaySong: PlaySongHandler;
  onPlayProgram: (() => void) | null;
  onPlayAt: PlayAtHandler;
  columns: boolean;
  future?: boolean;
}) {
  const moments = useMoments();
  const [expanded, setExpanded] = useState(false);
  const [toggled, setToggled] = useState<ReadonlySet<string>>(() => new Set());
  const fetched = useSongsBetween(state === "past" && songs == null ? stationId : null, program.startAt, program.endAt);
  const list = songs ?? fetched ?? [];
  const wantsTalk = expanded && state === "past" && filter !== "songs";
  const content = useChapters(wantsTalk ? program : null, language, null);
  const { chapters } = content;
  const items = useMemo(() => buildTimeline(list, chapters ?? []), [list, chapters]);
  const shown = items.filter((item) => filter === "all" || (item.kind === "song") === (filter === "songs"));
  const talks = items.filter((item) => item.kind === "part").length;
  // 歌和谈话一起展开，不先出来一批、再往中间插一批。
  const settled = useReady(!content.loading, TALK_WAIT_MS, wantsTalk);
  const open = expanded && (!wantsTalk || settled);
  const canTalk = state === "past" && (hasTalk || list.length > 0);
  const label = filter === "talk"
    ? canTalk ? talks > 0 ? copy.talkCount(talks) : copy.filterTalk : null
    : list.length > 0 ? copy.songCount(list.length) : filter === "all" && canTalk ? copy.filterTalk : null;
  return (
    <>
      <LogProgram
        copy={copy}
        columns={columns}
        program={program}
        state={state}
        future={future}
        count={label}
        expanded={expanded}
        onToggle={() => setExpanded((value) => !value)}
        onPlay={onPlayProgram}
      />
      <Reveal show={open && label != null}>
        {shown.length === 0 ? (
          <div className="log-row log-empty">
            <div className="log-time" />
            <div className="log-rail" />
            <div className="log-body">{copy.noTalk}</div>
          </div>
        ) : shown.map((item) => {
          if (item.kind === "song") {
            const stamp = songStamp(item.song) ?? "";
            return (
              <LogSong
                key={`song-${stamp}-${item.song.title}`}
                copy={copy}
                program={program}
                song={item.song}
                stamp={stamp}
                active={false}
                future={future}
                onPlay={onPlaySong}
                columns={columns}
              />
            );
          }
          const { chapter } = item;
          return (
            <LogPart
              key={`part-${chapter.id}`}
              copy={copy}
              chapter={chapter}
              text={content.texts.get(chapter.id)}
              tcopy={translateCopy(language)}
              waiting={content.waiting(chapter)}
              onAsk={!content.translate.needed ? null : () => {
                if (content.translate.provider == null) moments?.openTranslateSettings();
                else content.ask(chapter);
              }}
              stamp={tokyoCompactTimestamp(new Date(item.start))}
              progress={null}
              expanded={toggled.has(chapter.id)}
              onToggle={() => setToggled((previous) => {
                const next = new Set(previous);
                if (!next.delete(chapter.id)) next.add(chapter.id);
                return next;
              })}
              onPlay={onPlayAt == null ? null : () => onPlayAt(program, item.start)}
              program={program}
              columns={columns}
            />
          );
        })}
      </Reveal>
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
      <div className={`log-row log-program ${state} ${future ? "future" : ""} ${onPlay != null ? "replayable" : ""}`} data-row={`p:${program.startAt}`}>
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
      <Reveal show={badge != null}><span className="log-badge">{badge}</span></Reveal>
    </>
  );
  return (
    <div className={`log-row log-program ${state} ${future ? "future" : ""} ${onPlay != null ? "replayable" : ""}`} data-row={`p:${program.startAt}`}>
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

/**
 * 日志里的一首歌。点封面、歌名打开歌曲卡；爱心收藏；▶ 从这首歌开始放；长按（电脑上右键）还能分享。
 */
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
  const moments = useMoments();
  const saved = useSongSaved(song);
  const time = clockOf(stamp);
  const heard = heardIn(program, stamp);
  const start = parseTokyoCompactTimestamp(stamp);
  const press = useLongPress((element) => {
    if (moments == null) return;
    const { copy: scopy } = moments;
    moments.openMenu(element, song.title, [
      ...(onPlay != null ? [{ icon: <SmallPlayIcon size={15} />, label: scopy.fromThisSong, note: time, run: () => onPlay(program, song) }] : []),
      { icon: <HeartIcon on={saved} size={18} />, label: saved ? scopy.savedLabel : scopy.saveLabel, red: saved, run: () => moments.toggleSong(song, heard) },
      ...(onPlay != null && start != null
        ? [{ icon: <ShareIcon size={18} />, label: scopy.shareSong, run: () => moments.share({ program, at: start, about: { kind: "song", song, start } }) }]
        : []),
    ]);
  });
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
  const open = (children: ReactNode, className: string) => (moments == null ? (
    <div className={className}>{children}</div>
  ) : (
    <button type="button" className={`${className} log-song-open`} aria-label={moments.copy.openSong(song.title)} onClick={() => moments.openSong(song, heard)}>
      {children}
    </button>
  ));
  return (
    <div className={`log-row log-song ${active ? "active" : ""} ${future ? "future" : ""}`} data-row={`s:${stamp}:${song.title}`} {...(moments == null ? {} : press)}>
      <div className="log-time tnum">{time}</div>
      <div className="log-rail">
        <span className="log-dot" />
      </div>
      {columns ? (
        // 宽栏：封面 + 歌名 | 歌手 | 爱心（对齐节目的「N 首歌」）| ▶。
        <div className="log-body log-grid">
          {open(
            <>
              <SongArt song={song} className="log-song-art" />
              <span className="clip1 log-song-title">{song.title}</span>
            </>,
            "log-title-cell",
          )}
          <div className="clip1 log-song-artist">{song.artist}</div>
          <HeartButton song={song} heard={heard} />
          {playButton}
        </div>
      ) : (
        <div className="log-body">
          {open(
            <>
              <SongArt song={song} className="log-song-art" />
              <span className="log-song-copy">
                <span className="clip1 log-song-title">{song.title}</span>
                <span className="clip1 log-song-artist">{song.artist}</span>
              </span>
            </>,
            "log-song-main",
          )}
          <HeartButton song={song} heard={heard} />
          {playButton}
        </div>
      )}
    </div>
  );
}
