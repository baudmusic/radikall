import type { Chapter } from "../chapters/radikoContent";
import type { ChapterText } from "../chapters/translateChapters";
import type { PlayerCopy } from "./copy";
import { PlayIcon } from "./icons";
import { clockOf } from "./time";

/** 新闻、路况每次标题都一样，用界面自己的说法。 */
export function chapterTitle(copy: PlayerCopy, chapter: Chapter, text: ChapterText | undefined): string {
  if (chapter.kind === "news" || chapter.kind === "traffic") return copy.partKind[chapter.kind];
  return text?.title ?? chapter.title;
}

/** 「嘉宾 竹内まりや」「谈话」。 */
export function chapterWho(copy: PlayerCopy, chapter: Chapter): string {
  if (chapter.kind === "music") return "";
  return chapter.guest != null ? `${copy.partKind.guest} ${chapter.guest}` : copy.partKind[chapter.kind];
}

/**
 * 时间轴里的一段谈话（嘉宾、栏目、新闻……）。正在听的那段展开全文，圆点往下的红线是这一段听到哪里；
 * 别的只露一行摘要，点一下展开。右边的 ▶ 从这一段开头听。
 */
export function LogPart({
  copy,
  chapter,
  text,
  stamp,
  progress,
  expanded,
  onToggle,
  onPlay,
  columns,
}: {
  copy: PlayerCopy;
  chapter: Chapter;
  text: ChapterText | undefined;
  /** 这一段的开始时刻 yyyyMMddHHmmss。 */
  stamp: string;
  /** 正在听的那段听到了哪里（0–1）；不是正在听的为 null。 */
  progress: number | null;
  expanded: boolean;
  onToggle: () => void;
  onPlay: (() => void) | null;
  columns: boolean;
}) {
  const time = clockOf(stamp);
  const title = chapterTitle(copy, chapter, text);
  const brief = chapter.kind === "news" || chapter.kind === "traffic";
  const summary = brief ? "" : text?.summary ?? chapter.summary;
  const length = copy.duration(Math.max(1, Math.round((chapter.end - chapter.start) / 60_000)));
  const face = chapter.guestImageUrl != null ? <span className="log-face"><img src={chapter.guestImageUrl} alt="" loading="lazy" referrerPolicy="no-referrer" /></span> : null;
  const main = (
    <>
      <span className="log-part-title">{title}</span>
      {/* 译文到了整块淡入，不突然换字。 */}
      {summary !== "" ? (
        <span key={text != null ? "translated" : "original"} className={`log-part-summary ${expanded ? "" : "clip1"} ${text != null ? "appear" : ""}`} lang={text != null ? undefined : "ja"}>
          {summary}
        </span>
      ) : null}
    </>
  );
  const body = summary !== "" ? (
    <button type="button" className="log-part-open" aria-expanded={expanded} onClick={onToggle}>{main}</button>
  ) : (
    <div className="log-part-open">{main}</div>
  );
  const playButton = (
    <button type="button" className="log-play" aria-label={copy.playFromPart(time)} disabled={onPlay == null} onClick={() => onPlay?.()}>
      <PlayIcon size={11} />
    </button>
  );
  return (
    <div className={`log-row log-part ${progress != null ? "active" : ""} ${brief ? "brief" : ""}`} aria-current={progress != null ? "true" : undefined}>
      <div className="log-time tnum">{time}</div>
      <div className="log-rail">
        {progress != null ? <span className="log-part-progress" style={{ height: `calc((100% - 20px) * ${progress.toFixed(3)})` }} /> : null}
        <span className="log-dot" />
      </div>
      {columns ? (
        <div className="log-body log-grid">
          {body}
          <div className="log-part-who">
            {face}
            <span className="clip1">{chapter.guest ?? (brief ? "" : copy.partKind[chapter.kind === "music" ? "talk" : chapter.kind])}</span>
          </div>
          <div className="log-cell-count log-part-length tnum">{length}</div>
          {playButton}
        </div>
      ) : (
        <div className="log-body">
          <div className="log-part-copy">
            {body}
            {brief ? null : (
              <div className="log-part-meta tnum">
                {face}
                <span className="clip1">{chapterWho(copy, chapter)} · {length}</span>
              </div>
            )}
          </div>
          {playButton}
        </div>
      )}
    </div>
  );
}
