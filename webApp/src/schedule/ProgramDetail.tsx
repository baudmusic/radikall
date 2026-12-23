import { broadcastClock, broadcastDayKey } from "../broadcastDay";
import type { ProgramStatus } from "../broadcastDay";
import { Reveal } from "../Reveal";
import type { PlayerCopy } from "../nowPlaying/copy";
import { CloseIcon, ExternalIcon, ImageIcon } from "../nowPlaying/icons";
import { useMoments } from "../moments";
import { programLinks } from "../nowPlaying/programLinks";
import { programParagraphs, type ProgramText } from "../nowPlaying/programText";
import { dayLabel, minutesUntil } from "../nowPlaying/time";
import { useProgramDetail } from "../nowPlaying/useProgramDetail";
import { translateCopy } from "../translate/copy";
import { Excerpt } from "../translate/Excerpt";
import { TranslateButton } from "../translate/TranslateButton";
import { useTranslate } from "../translate/useTranslate";
import type { LanguageCode, ProgramEntry } from "../types";

/**
 * 节目详情：节目图、日期时段、状态（多久后开始 / 还剩多久 / 能不能回听）、简介、网站。
 * 手机上在节目表里就地展开（inline，不重复标题）；桌面上是右边的详情面板（pane）。
 * 节目表接口为了小，没带简介（多数台的文字都在 info 里）：打开详情时单独取这一档的完整信息，取到了淡入。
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
  const detail = useProgramDetail(program.stationId, program.startAt);
  const full: ProgramText = detail.program ?? program;
  // 还在取的时候先空着：节目表里那一小段和完整的不一样，先显示它再换掉会跳一下。
  const lines = detail.loading ? [] : programParagraphs(full);
  const url = full.url ?? program.url;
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
      {/* 简介晚一点到：平滑地撑开，下面几档不猛地往下跳。 */}
      <Reveal key={program.startAt} show={!detail.loading}>
        <DetailText copy={copy} language={language} program={program} full={full} when={when} lines={lines} url={url} />
      </Reveal>
    </div>
  );
}

/** 简介折叠成三行，开着「译」时是译文，旁边「译」、下面「读全文」和「节目网站」：和播放页的「关于本节目」一样。 */
function DetailText({ copy, language, program, full, when, lines, url }: { copy: PlayerCopy; language: LanguageCode; program: ProgramEntry; full: ProgramText; when: string; lines: readonly string[]; url: string | null }) {
  const translate = useTranslate(language);
  const moments = useMoments();
  const tcopy = translateCopy(language);
  const source = lines.join("\n");
  return (
    <>
      {source !== "" ? (
        <div className="program-detail-gist">
          <Excerpt translate={translate} kind="about" context={program.title} lines={lines} className="program-detail-text" />
          <TranslateButton translate={translate} kind="about" />
        </div>
      ) : null}
      {source !== "" || url ? (
        <div className="program-detail-actions">
          {source !== "" && moments != null ? (
            <button
              type="button"
              className="link-button"
              onClick={() => moments.openReader({ kind: "about", title: program.title, meta: when, lines, links: programLinks(full, { website: copy.website, contact: tcopy.contact }) })}
            >
              {tcopy.readFull}
            </button>
          ) : null}
          {url ? (
            <a className="link-button" href={url} target="_blank" rel="noreferrer">
              {copy.website}
              <ExternalIcon size={15} />
            </a>
          ) : null}
        </div>
      ) : null}
    </>
  );
}
