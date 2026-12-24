import type { ReactNode } from "react";
import { broadcastClock, broadcastDayKey, canListenFrom, isReplayableAt, programStatusAt, replayExpiresAt, tokyoCompactTimestamp } from "../broadcastDay";
import { useImage } from "../images";
import { playerCopy } from "../nowPlaying/copy";
import { ChevronIcon, CloseIcon, PlayIcon } from "../nowPlaying/icons";
import { dayLabel, minutesUntil, monthDay } from "../nowPlaying/time";
import type { DayProgram } from "../radiko/areaDay";
import { savedCopy } from "../savedCopy";
import { ProgramDetail } from "../schedule/ProgramDetail";
import { BellIcon, LaterIcon } from "../sections/icons";
import { StationLogo } from "../StationCard";
import type { LanguageCode, StationSummary } from "../types";
import type { TimetableCopy } from "./copy";

export interface PickedActions {
  onLive: (station: StationSummary) => void;
  onReplay: (program: DayProgram) => void;
  onLater: (program: DayProgram) => void;
  isLater: (program: DayProgram) => boolean;
  onRemind: (program: DayProgram) => void;
  onDetail: (program: DayProgram) => void;
}

const LOGO = { maxW: 76, maxH: 40, area: 2_200 };

/** 点开的那一档：手机上是底下的卡片，桌面是右边一栏（多一段简介）。底边两个按钮是这个台的上一档、下一档，太短放不下字的节目靠它们看到。 */
export function PickedProgram({ language, copy, variant, closing, program, station, now, todayKey, previous, next, listening, reminded, actions, onPick, onClose }: {
  language: LanguageCode;
  copy: TimetableCopy;
  variant: "card" | "pane";
  /** 正在收起：放完退场再拿掉。 */
  closing: boolean;
  program: DayProgram;
  station: StationSummary;
  now: number;
  todayKey: string;
  previous: DayProgram | null;
  next: DayProgram | null;
  listening: boolean;
  reminded: boolean;
  actions: PickedActions;
  onPick: (program: DayProgram) => void;
  onClose: () => void;
}) {
  const pcopy = playerCopy(language);
  const scopy = savedCopy(language);
  const status = programStatusAt(program, now);
  const dayKey = broadcastDayKey(program.startAt);
  const note = (() => {
    if (status === "on-air") return `${pcopy.onAir} · ${pcopy.remaining(pcopy.duration(minutesUntil(now, program.endAt) ?? 0))}`;
    if (status === "upcoming") return pcopy.startsIn(pcopy.duration(minutesUntil(now, program.startAt) ?? 0));
    if (status === "not-replayable") return program.timefreeAvailable === false ? copy.noReplay : copy.expired;
    const expires = replayExpiresAt(program.startAt);
    return expires == null ? pcopy.replayable : copy.until(monthDay(tokyoCompactTimestamp(new Date(expires)).slice(0, 8)));
  })();
  const later = program.timefreeAvailable !== false && (status === "upcoming" || status === "on-air" || isReplayableAt(program, now)) ? (
    <button type="button" className="tt-pill" data-press="pill" aria-pressed={actions.isLater(program)} onClick={() => actions.onLater(program)}>
      <LaterIcon on={actions.isLater(program)} />
      {actions.isLater(program) ? scopy.laterAdded : scopy.laterAdd}
    </button>
  ) : null;
  const detail = <button type="button" className="tt-pill" data-press="pill" onClick={() => actions.onDetail(program)}>{copy.detail}</button>;
  let main: ReactNode = null;
  if (status === "on-air") {
    main = (
      <>
        <Main tone="live" label={listening ? copy.listeningLive : copy.listenLive} onClick={() => actions.onLive(station)}><PlayIcon size={20} /></Main>
        {canListenFrom(program, program.startAt, now) ? (
          <button type="button" className="tt-pill replay" data-press="pill" onClick={() => actions.onReplay(program)}><PlayIcon size={12} />{copy.fromStart}</button>
        ) : null}
      </>
    );
  } else if (status === "replayable") {
    main = <><Main tone="replay" label={copy.replay} onClick={() => actions.onReplay(program)}><PlayIcon size={20} /></Main>{later}</>;
  } else if (status === "upcoming") {
    main = <><Main tone="bell" label={reminded ? copy.reminded : copy.remind} on={reminded} onClick={() => actions.onRemind(program)}><BellIcon on={reminded} size={20} /></Main>{later}</>;
  }
  const buttons = <div className="tt-actions">{main ?? <span className="tt-gap" />}{detail}</div>;
  const neighbors = (
    <div className="tt-near">
      <button type="button" disabled={previous == null} aria-label={copy.previous} onClick={() => previous != null && onPick(previous)}>
        <ChevronIcon direction="left" size={16} />
        <span className="clip1 tnum" lang="ja">{previous == null ? "" : `${broadcastClock(previous.startAt, dayKey)} ${previous.title}`}</span>
      </button>
      <button type="button" disabled={next == null} aria-label={copy.next} onClick={() => next != null && onPick(next)}>
        <span className="clip1 tnum" lang="ja">{next == null ? "" : `${broadcastClock(next.startAt, dayKey)} ${next.title}`}</span>
        <ChevronIcon direction="right" size={16} />
      </button>
    </div>
  );

  if (variant === "pane") {
    return (
      <aside className={`tt-pane ${closing ? "closing" : "appear"}`}>
        <div className="tt-pane-scroll">
          <ProgramDetail
            key={program.startAt}
            copy={{ ...pcopy, detailTitle: station.name }}
            language={language}
            program={program}
            status={status}
            nowMillis={now}
            todayKey={todayKey}
            variant="pane"
            onClose={onClose}
          />
        </div>
        {buttons}
        {neighbors}
      </aside>
    );
  }
  return (
    <section className={`tt-card ${closing ? "closing" : ""}`} aria-hidden={closing || undefined} aria-label={program.title}>
      <button type="button" className="tt-close" aria-label={copy.close} onClick={onClose}><CloseIcon size={18} /></button>
      <div className="tt-card-top">
        <Art program={program} station={station} />
        <div className="tt-card-when tnum">
          <span className="clip1">{`${station.name} · ${dayLabel(dayKey, language)}`}</span>
          <strong>{`${broadcastClock(program.startAt, dayKey)} – ${broadcastClock(program.endAt, dayKey)}`}</strong>
          <span>{note}</span>
        </div>
      </div>
      <h2 className="tt-card-title" lang="ja">{program.title}</h2>
      <p className="tt-card-performer clip1" lang="ja">{program.performer ?? "\u00a0"}</p>
      {buttons}
      {neighbors}
    </section>
  );
}

function Main({ tone, label, on, onClick, children }: { tone: "live" | "replay" | "bell"; label: string; on?: boolean; onClick: () => void; children: ReactNode }) {
  return (
    <button type="button" className={`tt-main-action ${tone}`} data-press="round" aria-pressed={on} onClick={onClick}>
      <span className="tt-round">{children}</span>
      <span>{label}</span>
    </button>
  );
}

function Art({ program, station }: { program: DayProgram; station: StationSummary }) {
  const image = useImage(program.imageUrl);
  return (
    <span className="tt-art">
      {image.src != null
        ? <img key={image.src} className="tt-picture" src={image.src} alt="" referrerPolicy="no-referrer" onError={image.onError} />
        : <StationLogo station={station} size={LOGO} scale={1} />}
    </span>
  );
}
