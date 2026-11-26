import { useEffect, useState } from "react";
import type { Reminder } from "../library";
import type { LibraryCopy } from "../libraryCopy";
import { dayAndClock } from "../search/SearchView";
import { haptic } from "../touchMotion";
import type { LanguageCode } from "../types";
import { CheckIcon } from "./icons";

/** 要设提醒的那一档；existing 是已经设过的提醒（再点铃铛时可以改或取消）。 */
export interface ReminderDraft {
  stationId: string;
  stationName: string;
  title: string;
  performer: string;
  startAt: string;
  endAt: string;
  existing: Reminder | null;
  /** 没设过提醒时「每周都提醒」默认开着（从收藏的节目点铃铛）。 */
  defaultWeekly?: boolean;
}

const OPEN_MS = 460;
const CLOSE_MS = 380;

/**
 * 开播提醒设置（canvas「开播提醒」）：从下面 460ms 推上来一张卡片，没有灰色遮罩；点卡片外面关掉，380ms 收下。
 * 开播时 / 提前 5 分钟 / 提前 15 分钟；「每周都提醒」打开时同时加入收藏的节目（由调用方处理）。
 * 网页只在页面开着时能提醒，卡片底下写明。
 */
export function ReminderSheet({
  language,
  copy,
  draft,
  onDismiss,
  onSave,
  onRemove,
}: {
  language: LanguageCode;
  copy: LibraryCopy;
  draft: ReminderDraft | null;
  onDismiss: () => void;
  onSave: (reminder: Reminder) => void;
  onRemove: (reminder: Reminder) => void;
}) {
  // 关的时候还要把卡片画完收下去的动画，所以留着上一份内容。
  const [shown, setShown] = useState<ReminderDraft | null>(draft);
  const [stage, setStage] = useState<"opening" | "open" | "closing">("opening");
  const [lead, setLead] = useState(5);
  const [weekly, setWeekly] = useState(false);

  useEffect(() => {
    if (draft != null) {
      setShown(draft);
      setLead(draft.existing?.leadMinutes ?? 5);
      setWeekly(draft.existing?.weekly ?? draft.defaultWeekly ?? false);
      setStage("opening");
      // 先按收着的位置摆好，下一帧再推上来。
      const frame = window.requestAnimationFrame(() => window.requestAnimationFrame(() => setStage("open")));
      return () => window.cancelAnimationFrame(frame);
    }
    if (shown == null) return;
    setStage("closing");
    const timer = window.setTimeout(() => setShown(null), CLOSE_MS);
    return () => window.clearTimeout(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [draft]);

  useEffect(() => {
    if (draft == null) return;
    const handleKey = (event: KeyboardEvent) => {
      if (event.key === "Escape") onDismiss();
    };
    window.addEventListener("keydown", handleKey);
    return () => window.removeEventListener("keydown", handleKey);
  }, [draft, onDismiss]);

  if (shown == null) return null;
  const [day, clock] = dayAndClock(shown.startAt, language);
  const options = [0, 5, 15];
  return (
    <div className="reminder-layer" data-stage={stage} style={{ ["--open-ms" as string]: `${OPEN_MS}ms`, ["--close-ms" as string]: `${CLOSE_MS}ms` }}>
      <div className="reminder-catcher" onClick={onDismiss} />
      <section className="reminder-sheet" role="dialog" aria-modal="true" aria-label={copy.reminderSheetTitle}>
        <span className="reminder-grab" aria-hidden="true" />
        <h2 className="reminder-title">{copy.reminderSheetTitle}</h2>
        <div className="reminder-program">
          <span className="reminder-program-t clamp2">{shown.title}</span>
          <span className="reminder-program-m">{`${shown.stationName} · ${day} ${clock}`}</span>
        </div>
        <div className="reminder-options" role="radiogroup" aria-label={copy.reminderSheetTitle}>
          {options.map((minutes) => (
            <button
              key={minutes}
              type="button"
              role="radio"
              aria-checked={lead === minutes}
              className={`reminder-option ${lead === minutes ? "sel" : ""}`}
              onClick={() => {
                if (lead !== minutes) haptic();
                setLead(minutes);
              }}
            >
              <span>{minutes === 0 ? copy.reminderAtStart : copy.reminderMinutesBefore(minutes)}</span>
              <span className="reminder-check">
                <CheckIcon />
              </span>
            </button>
          ))}
          <button
            type="button"
            role="switch"
            aria-checked={weekly}
            className="reminder-option weekly"
            onClick={() => {
              haptic();
              setWeekly((value) => !value);
            }}
          >
            <span className="reminder-weekly-x">
              <span>{copy.reminderWeekly}</span>
              <span className="reminder-weekly-hint">{copy.reminderWeeklyHint}</span>
            </span>
            <span className={`mini-switch ${weekly ? "on" : ""}`} aria-hidden="true">
              <span />
            </span>
          </button>
        </div>
        <div className="reminder-buttons">
          {shown.existing ? (
            <button type="button" className="sheet-button" data-press="pill" onClick={() => shown.existing && onRemove(shown.existing)}>
              {copy.reminderRemove}
            </button>
          ) : null}
          <button
            type="button"
            className="sheet-button primary"
            data-press="pill"
            onClick={() =>
              onSave({
                stationId: shown.stationId,
                title: shown.title,
                startAt: shown.startAt,
                endAt: shown.endAt,
                leadMinutes: lead,
                weekly,
                performer: shown.performer,
              })
            }
          >
            {copy.doneAction}
          </button>
        </div>
        <p className="reminder-note">{copy.reminderWebNote}</p>
      </section>
    </div>
  );
}
