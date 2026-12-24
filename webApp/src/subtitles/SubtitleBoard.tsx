import { useEffect, useMemo, useRef, useState, useSyncExternalStore } from "react";
import { tokyoCompactTimestamp } from "../broadcastDay";
import { heardIn, useMoments } from "../moments";
import { SongArt } from "../nowPlaying/RecentSongStrip";
import { HeartButton } from "../songs/HeartButton";
import type { LanguageCode, OnAirSong } from "../types";
import { subtitleCopy, type SubtitleCopy } from "./copy";
import type { Cue, EngineStatus, MusicSpan, ProblemKind } from "./engine/subtitleEngine";
import type { SubtitleFeed } from "./feed";
import { LyricFlow } from "./LyricFlow";
import { MusicScore } from "./score/MusicScore";
import { useSubtitleSettings, type SubtitleDisplay } from "./settings";
import { useScreenWake } from "./useScreenWake";
import type { SubtitleFeedState } from "./useSubtitleEngine";

/** 播放页上的字幕要用的东西，几种大小（播放页里、手机整页、桌面大字幕）都一样。 */
export interface SubtitleSource {
  language: LanguageCode;
  state: SubtitleFeedState;
  getPosition: () => number | null;
  /** 正在播放：这时字幕在屏幕上就保持常亮，动画也走。 */
  isPlaying: boolean;
  /** 正在接流：这时没出声不算暂停。 */
  isLoading: boolean;
  live: boolean;
  /** 这段音乐是哪首歌（播出日志里的），不知道时为 null。 */
  /** 正在听的那一档：收藏歌时记下是在哪一期听到的。 */
  program: { stationId: string; title: string; startAt: string; endAt: string } | null;
  songFor: (span: MusicSpan, position: number) => { song: OnAirSong; startAt: number } | null;
  /** 这一档的歌单：还在取、有、没有（谈话节目）。没有时方块占满，有时歌名那一行一直留着，歌名晚到也不会跳。 */
  songs: "loading" | "some" | "none";
  /** 跳到某一刻听；直播时为 null。 */
  onSeek: ((atMillis: number) => void) | null;
  onClose: () => void;
  onOpenSettings: () => void;
  /** 桌面大字幕每句左边的时间；不写时是几点几分。 */
  clockOf?: (atMillis: number) => string;
}

/** inline：播放页里的一小块；page：手机整页；wide：桌面右栏；column：窗口矮时桌面中间那一栏。 */
export type BoardSize = "inline" | "page" | "wide" | "column";

const noopSubscribe = () => () => undefined;
/** 歌快到时提前这么久换场，空心方块先从右边走来。 */
const MUSIC_AHEAD_MS = 1_800;
/** 一句说完这么久还没有下一句，就不再当它是「现在这一句」。 */
const STALE_MS = 15_000;
/** 换场的淡出要这么久，这段时间动画先留着。 */
const LEAVE_MS = 700;

/** 引擎有变化时重新渲染。 */
export function useEngineVersion(engine: SubtitleFeed | null): number {
  const subscribe = useMemo(() => (engine == null ? noopSubscribe : engine.subscribe.bind(engine)), [engine]);
  return useSyncExternalStore(subscribe, () => engine?.version ?? 0);
}

/** 大字显示什么：只看日文时是日文；否则有译文用译文，没有翻译服务、或者翻译出了问题时用日文顶上，不留空白。 */
function mainTextOf(engine: SubtitleFeed | null, display: SubtitleDisplay): (cue: Cue, current: boolean) => { text: string; japanese: boolean } {
  if (display === "ja") return (cue) => ({ text: cue.ja, japanese: true });
  const down = engine != null && (!engine.translating || engine.translateProblem != null);
  return (cue, current) => {
    if (cue.zh != null) return { text: cue.zh, japanese: false };
    return down || cue.zhState === "error" || cue.zhState === "off" ? { text: cue.ja, japanese: true } : { text: current ? "…" : "\u00a0", japanese: false };
  };
}

const clock = new Intl.DateTimeFormat("ja-JP", { timeZone: "Asia/Tokyo", hour: "2-digit", minute: "2-digit", second: "2-digit", hour12: false });

/** 播到 position 这一刻该显示什么。 */
function sceneAt(engine: SubtitleFeed | null, position: number | null, songFor: SubtitleSource["songFor"]) {
  const cues = engine?.cues ?? [];
  let index = -1;
  if (position != null) {
    for (let i = 0; i < cues.length && cues[i].start <= position; i++) index = i;
    if (index >= 0 && position - cues[index].end > STALE_MS) index = -1;
  }
  const lookup = engine == null || position == null ? null : engine.lookup(position);
  const span = engine == null || position == null || lookup?.cue != null ? null : engine.musicAt(position, MUSIC_AHEAD_MS);
  const found = span == null || position == null ? null : songFor(span, position);
  // 还没轮到第一句（刚打开、前面是停顿）时，先把下一句放在位置上、淡着。
  const upcoming = index >= 0 ? index : position == null ? -1 : cues.findIndex((cue) => cue.start > position) - 1;
  const songKey = found == null ? "" : `${found.startAt}|${found.song.title}`;
  const covered = lookup?.covered === true;
  return { index, upcoming, covered, span, found, songKey, key: [position == null, index, upcoming, covered, span?.start, songKey].join("|") };
}

/** 字幕本身：说话时像歌词一样往上走，放歌时换成五音谱和歌名，还没好时是标志的五个方块。 */
export function SubtitleBoard({ source, size }: { source: SubtitleSource; size: BoardSize }) {
  const { language, state, getPosition, isPlaying, live, songFor, onSeek } = source;
  const copy = subtitleCopy(language);
  const settings = useSubtitleSettings();
  const { engine } = state;
  useScreenWake(engine != null && isPlaying, (text) => engine?.note("screen", text));
  const version = useEngineVersion(engine);
  const [position, setPosition] = useState<number | null>(() => getPosition());
  const cues = engine?.cues ?? [];
  const { index, upcoming, covered, span, found, songKey, key } = sceneAt(engine, position, songFor);
  const shownKey = useRef(key);
  shownKey.current = key;
  // 每 0.2 秒看一次；该显示的没变（还是这一句、还是这首歌）就不重新渲染，把时间留给动画。
  useEffect(() => {
    const check = () => {
      const now = getPosition();
      if (sceneAt(engine, now, songFor).key !== shownKey.current) setPosition(now);
    };
    check();
    const timer = window.setInterval(check, 200);
    return () => window.clearInterval(timer);
  }, [engine, getPosition, songFor]);
  const problem = subtitleProblem(copy, state, engine, settings.display);
  // 停着没播：字幕要播起来才准备，不要一直转着说「马上就来」。
  const idle = !isPlaying && !source.isLoading;
  // 处理过、但这里没人说话（片头的环境声）：空着，不要一直说「第一句马上就来」。
  const mode = span != null ? "music" : index >= 0 || covered ? "talk" : "wait";

  // 歌停了以后动画多留一会儿，等它淡出。
  const [lastSpan, setLastSpan] = useState<{ span: MusicSpan; found: ReturnType<SubtitleSource["songFor"]> } | null>(null);
  useEffect(() => {
    if (span != null) {
      setLastSpan({ span, found });
      return;
    }
    const timer = window.setTimeout(() => setLastSpan(null), LEAVE_MS);
    return () => window.clearTimeout(timer);
    // span 每次取到的是同一段的新对象，按开头和歌名比较。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [span?.start, songKey, span == null]);

  const song = lastSpan?.found ?? null;
  const moments = useMoments();
  const heard = song != null && source.program != null ? heardIn(source.program, tokyoCompactTimestamp(new Date(song.startAt))) : null;
  return (
    <div className="subtitle-board" data-size={size} data-mode={mode} data-text={settings.textSize}>
      <div className="subtitle-talk" aria-live="polite" aria-hidden={mode !== "talk"}>
        {engine != null && cues.length > 0 ? (
          <LyricFlow
            copy={copy}
            cues={cues}
            currentIndex={upcoming}
            version={version}
            mainText={mainTextOf(engine, settings.display)}
            showJapanese={settings.display === "both"}
            scrollable={size !== "inline"}
            offset={size === "inline" ? 0.16 : size === "wide" ? 0.34 : 0.28}
            clockOf={size === "wide" ? (cue) => source.clockOf?.(cue.start) ?? clock.format(cue.start) : undefined}
            onSeek={onSeek == null ? null : (cue) => onSeek(cue.start)}
          />
        ) : null}
      </div>
      {lastSpan != null && engine != null ? (
        <div className="subtitle-music">
          <MusicScore engine={engine} getPosition={getPosition} isPlaying={isPlaying} mode={live ? "live" : "replay"} rows={size === "inline" || size === "column" ? 5 : 10} />
          {song != null ? (
            <div key={song.song.title} className="subtitle-song appear">
              <button type="button" className="subtitle-song-open" disabled={moments == null} onClick={() => moments?.openSong(song.song, heard)}>
                <SongArt song={song.song} className="subtitle-song-art" />
                <span className="subtitle-song-copy">
                  <span className="clip1 subtitle-song-title">{song.song.title}</span>
                  <span className="clip1 subtitle-song-artist">{song.song.artist}</span>
                </span>
              </button>
              <HeartButton song={song.song} heard={heard} />
              {onSeek != null ? (
                <button type="button" className="subtitle-pill" onClick={() => onSeek(song.startAt)}>{copy.fromStart}</button>
              ) : null}
            </div>
          ) : source.songs !== "none" ? (
            <p key={source.songs} className="subtitle-song unknown appear">{source.songs === "some" ? copy.unknownSong : ""}</p>
          ) : null}
        </div>
      ) : null}
      {mode === "wait" ? (
        <div className="subtitle-wait appear">
          {idle || (problem != null && !problem.retrying) ? null : <LogoLoader label={copy.preparing} />}
          <p>{problem?.text ?? (idle ? copy.idle : waitText(copy, engine?.status ?? null))}</p>
        </div>
      ) : null}
      {mode !== "wait" && problem != null ? (
        <div className="subtitle-note appear">
          <span>{problem.text}</span>
          {engine != null && engine.translateProblem != null ? (
            <button type="button" className="subtitle-link" onClick={() => engine.retryTranslation()}>{copy.retry}</button>
          ) : null}
        </div>
      ) : null}
      {engine != null && !engine.translating && settings.display !== "ja" && problem == null && mode === "talk" ? (
        <button type="button" className="subtitle-link subtitle-addkey" onClick={source.onOpenSettings}>{copy.addKey} ›</button>
      ) : null}
    </div>
  );
}

/** 标志的五个方块（长、短、短、长、长）依次点亮。 */
function LogoLoader({ label }: { label: string }) {
  return (
    <div className="logo-loader" role="img" aria-label={label}>
      <i /><i /><i /><i /><i />
    </div>
  );
}

function waitText(copy: SubtitleCopy, status: EngineStatus | null): string {
  if (status?.phase === "model") return copy.status.model(Math.round((status.progress ?? 0) * 100));
  return copy.preparing;
}

/** 要告诉用户的问题；正常时为 null（正常时什么状态都不写）。retrying：会自己再试。 */
function subtitleProblem(copy: SubtitleCopy, state: SubtitleFeedState, engine: SubtitleFeed | null, display: SubtitleDisplay): { text: string; retrying: boolean } | null {
  if (state.loadError != null) return { text: state.loadError, retrying: false };
  if (engine == null) return null;
  const { status, translateProblem } = engine;
  if (status.phase === "error") {
    const kind = status.error ?? "other";
    return { text: describeProblem(copy, kind, status.detail), retrying: kind === "network" || kind === "limit" || kind === "other" };
  }
  if (translateProblem != null && display !== "ja") return { text: copy.translateProblem(describeProblem(copy, translateProblem.kind, translateProblem.detail)), retrying: false };
  return null;
}

/** 服务拒绝时把它的原话也带上（多半写着是模型名不对还是别的），其他几种一句话就说清了。 */
export function describeProblem(copy: SubtitleCopy, kind: ProblemKind, detail?: string): string {
  return kind === "rejected" && detail ? `${copy.errors.rejected}（${detail.replace(/^\w*Error: /, "")}）` : copy.errors[kind];
}
