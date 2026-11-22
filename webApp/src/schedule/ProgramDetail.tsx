import { broadcastClock, broadcastDayKey } from "../broadcastDay";
import type { ProgramStatus } from "../broadcastDay";
import type { PlayerCopy } from "../nowPlaying/copy";
import { CloseIcon, ExternalIcon, ImageIcon } from "../nowPlaying/icons";
import { programDescriptionBlocks } from "../nowPlaying/programText";
import { dayLabel, minutesUntil } from "../nowPlaying/time";
import type { LanguageCode, ProgramEntry } from "../types";

/**
 * 节目详情：节目图、日期时段、状态（多久后开始 / 还剩多久 / 能不能回听）、简介、网站。
 * 手机上在节目表里就地展开（inline，不重复标题）；桌面上是右边的详情面板（pane）。
 */
export function ProgramDetail({
  copy,
  language,
  program,
  status,
  nowMillis,
  todayKey,
  variant,
  onClose,
}: {
  copy: PlayerCopy;
  language: LanguageCode;
  program: ProgramEntry;
  status: ProgramStatus;
  nowMillis: number;
  todayKey: string;
  variant: "inline" | "pane";
  onClose?: () => void;
}) {
  const dayKey = broadcastDayKey(program.startAt);
  const description = programDescriptionBlocks(program).join("\n");
  const statusText = (() => {
    switch (status) {
      case "upcoming": {
        const minutes = minutesUntil(nowMillis, program.startAt);
        return minutes == null ? copy.upcoming : copy.startsIn(copy.duration(minutes));
      }
      case "on-air": {
        const minutes = minutesUntil(nowMillis, program.endAt);
        return minutes == null ? copy.onAir : `${copy.onAir} · ${copy.remaining(copy.duration(minutes))}`;
      }
      case "replayable":
        return `${copy.ended} · ${copy.replayable}`;
      case "not-replayable":
        return `${copy.ended} · ${copy.notReplayable}`;
    }
  })();
  const when = `${dayKey === todayKey ? `${copy.today} ` : ""}${dayLabel(dayKey, language)} · ${broadcastClock(program.startAt, dayKey)} – ${broadcastClock(program.endAt, dayKey)}`;

  return (
    <div className={`program-detail ${variant}`}>
      {variant === "pane" ? (
        <div className="program-detail-head">
          <span>{copy.detailTitle}</span>
          {onClose != null ? (
            <button type="button" className="program-detail-close" aria-label={copy.closeDetail} onClick={onClose}>
              <CloseIcon />
            </button>
          ) : null}
        </div>
      ) : null}
      {program.imageUrl ? (
        <img className="program-detail-image" src={program.imageUrl} alt="" loading="lazy" referrerPolicy="no-referrer" />
      ) : (
        <div className="program-detail-image placeholder">
          <ImageIcon size={16} />
        </div>
      )}
      {variant === "pane" ? (
        <>
          <div className="program-detail-when tnum">{when}</div>
          <h2 className="program-detail-title">{program.title}</h2>
          {program.performer ? <div className="program-detail-performer">{program.performer}</div> : null}
          <div className="program-detail-status tnum">{statusText}</div>
        </>
      ) : (
        <div className="program-detail-when tnum">{statusText}</div>
      )}
      {description ? <p className="program-detail-text">{description}</p> : null}
      {program.url ? (
        <a className="link-button" href={program.url} target="_blank" rel="noreferrer">
          {copy.website}
          <ExternalIcon size={15} />
        </a>
      ) : null}
    </div>
  );
}
