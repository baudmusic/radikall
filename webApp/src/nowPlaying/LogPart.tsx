import { useState, type ReactNode } from "react";
import type { Chapter } from "../chapters/radikoContent";
import type { ChapterText } from "../chapters/useChapters";
import { tokyoCompactTimestamp } from "../broadcastDay";
import { laterKey, useLibrary, type LaterItem } from "../library";
import { useMoments } from "../moments";
import { LaterIcon, ShareIcon, SmallPlayIcon } from "../sections/icons";
import { useLongPress } from "../sections/StationMenu";
import type { TranslateCopy } from "../translate/copy";
import { useSmoothHeight } from "../translate/useSmoothHeight";
import type { ProgramEntry } from "../types";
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
 * 时间轴里的一段谈话（嘉宾、栏目、新闻……）。平时只有标题和谁在说；点一下、或者正在听，才有摘要。
 * 译文占日文的位置：标题一行、摘要两行，末尾「原文」就地换过去。没开自动翻译时那里是「翻译」，只翻这一段。
 * 圆点往下的红线是这一段听到哪里。右边的 ▶ 从这一段开头听；长按（电脑上右键）可以把这一段加到稍后听、分享。点嘉宾看这个人。
 */
export function LogPart({
  copy,
  tcopy,
  chapter,
  text,
  waiting,
  onAsk,
  stamp,
  progress,
  expanded,
  onToggle,
  onPlay,
  program,
  columns,
}: {
  copy: PlayerCopy;
  tcopy: TranslateCopy;
  chapter: Chapter;
  text: ChapterText | undefined;
  /** 译文在路上：日文先收成译文的行数，到了不跳。 */
  waiting: boolean;
  /** 只翻这一段；界面是日文时为 null。 */
  onAsk: (() => void) | null;
  /** 这一段的开始时刻 yyyyMMddHHmmss。 */
  stamp: string;
  /** 正在听的那段听到了哪里（0–1）；不是正在听的为 null。 */
  progress: number | null;
  expanded: boolean;
  onToggle: () => void;
  onPlay: (() => void) | null;
  program: ProgramEntry;
  columns: boolean;
}) {
  const moments = useMoments();
  const { later } = useLibrary();
  const [original, setOriginal] = useState(false);
  const time = clockOf(stamp);
  const brief = chapter.kind === "news" || chapter.kind === "traffic";
  const translated = text != null && !original;
  const title = chapterTitle(copy, chapter, translated ? text : undefined);
  const summary = brief ? "" : translated ? text.summary : chapter.summary;
  const length = copy.duration(Math.max(1, Math.round((chapter.end - chapter.start) / 60_000)));
  const openable = !brief && (chapter.summary !== "" || text != null);
  const open = expanded && openable;
  const copyRef = useSmoothHeight<HTMLDivElement>(`${text == null ? "ja" : "to"}`);
  const item: LaterItem = {
    stationId: program.stationId,
    title: program.title,
    performer: program.performer ?? "",
    imageUrl: program.imageUrl,
    startAt: program.startAt,
    endAt: program.endAt,
    part: { title, from: stamp, to: tokyoCompactTimestamp(new Date(chapter.end)) },
  };
  const press = useLongPress((element) => {
    if (moments == null || onPlay == null) return;
    const added = later.some((it) => laterKey(it) === laterKey(item));
    moments.openMenu(element, title, [
      { icon: <SmallPlayIcon size={15} />, label: moments.copy.playFromHere, note: time, run: onPlay },
      { icon: <LaterIcon on={added} />, label: added ? moments.copy.laterRemove : moments.copy.laterPart, note: length, run: () => moments.toggleLater(item) },
      {
        icon: <ShareIcon size={18} />,
        label: moments.copy.sharePart,
        run: () => moments.share({ program, at: chapter.start, about: { kind: "part", title, who: chapterWho(copy, chapter), imageUrl: chapter.guestImageUrl, start: chapter.start } }),
      },
    ]);
  });
  const { guest } = chapter;
  /** 嘉宾的名字和照片：点了看这个人还上了哪些节目。 */
  const who = (children: ReactNode, className: string) => (guest != null && moments != null ? (
    <button type="button" className={`${className} log-who-open`} onClick={() => moments.openPerson({ id: null, name: guest })}>{children}</button>
  ) : (
    <div className={className}>{children}</div>
  ));
  const face = chapter.guestImageUrl != null ? <span className="log-face"><img src={chapter.guestImageUrl} alt="" loading="lazy" referrerPolicy="no-referrer" /></span> : null;
  const oneLine = translated || waiting;
  const main = (
    <>
      <span key={translated ? "to" : "ja"} className={`log-part-title ${oneLine && !open ? "clip1" : ""} ${translated ? "appear" : ""}`} lang={translated || brief ? undefined : "ja"}>{title}</span>
      {open && summary !== "" ? (
        <span key={translated ? "summary-to" : "summary-ja"} className={`log-part-summary ${waiting ? "clamp2" : ""} appear`} lang={translated ? undefined : "ja"}>{summary}</span>
      ) : null}
    </>
  );
  const body = openable ? (
    <button type="button" className="log-part-open" aria-expanded={open} onClick={onToggle}>{main}</button>
  ) : (
    <div className="log-part-open">{main}</div>
  );
  // 和「谁在说 · 几分钟」同一行，不多占地方。
  const swap = !open ? null : text != null ? (
    <button type="button" className="log-part-swap" onClick={() => setOriginal((value) => !value)}>{original ? tcopy.translated : tcopy.original}</button>
  ) : waiting ? (
    <span className="log-part-swap idle" role="status">{tcopy.translating}</span>
  ) : onAsk != null ? (
    <button type="button" className="log-part-swap" onClick={onAsk}>{tcopy.translate}</button>
  ) : null;
  const playButton = (
    <button type="button" className="log-play" aria-label={copy.playFromPart(time)} disabled={onPlay == null} onClick={() => onPlay?.()}>
      <PlayIcon size={11} />
    </button>
  );
  return (
    <div className={`log-row log-part ${progress != null ? "active" : ""} ${brief ? "brief" : ""}`} aria-current={progress != null ? "true" : undefined} {...(moments == null ? {} : press)}>
      <div className="log-time tnum">{time}</div>
      <div className="log-rail">
        {progress != null ? <span className="log-part-progress" style={{ height: `calc((100% - 20px) * ${progress.toFixed(3)})` }} /> : null}
        <span className="log-dot" />
      </div>
      {columns ? (
        <div className="log-body log-grid">
          <div ref={copyRef} className="log-part-copy">
            {body}
            {swap != null ? <div className="log-part-meta">{swap}</div> : null}
          </div>
          {who(
            <>
              {face}
              <span className="clip1">{guest ?? (brief ? "" : copy.partKind[chapter.kind === "music" ? "talk" : chapter.kind])}</span>
            </>,
            "log-part-who",
          )}
          <div className="log-cell-count log-part-length tnum">{length}</div>
          {playButton}
        </div>
      ) : (
        <div className="log-body">
          <div ref={copyRef} className="log-part-copy">
            {body}
            {brief ? null : (
              <div className="log-part-foot">
                {who(
                  <>
                    {face}
                    <span className="clip1">{chapterWho(copy, chapter)} · {length}</span>
                  </>,
                  "log-part-meta tnum",
                )}
                {swap}
              </div>
            )}
          </div>
          {playButton}
        </div>
      )}
    </div>
  );
}
