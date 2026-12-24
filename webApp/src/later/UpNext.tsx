import { useEffect, useRef, useState } from "react";
import type { LibraryCopy } from "../libraryCopy";
import type { SavedCopy } from "../savedCopy";
import { SectionHead } from "../sections/MainTabs";
import { SmallPlayIcon } from "../sections/icons";
import type { LanguageCode } from "../types";
import type { LaterEntry } from "../podcast/later";
import { LaterEntryRow } from "../podcast/Mine";

const COUNTDOWN_MS = 8_000;

/**
 * 听完一档，接着播稍后听里的下一档（canvas「③ 听完一档，接着播下一档」）：倒数 8 秒，可以现在就播，也可以先停在这。
 * 页面在后台、锁屏时不倒数，直接播：声音一停，系统很快会把页面冻住，等不到倒数结束。
 */
export function UpNext({
  language,
  copy,
  lcopy,
  entry,
  remaining,
  stationName,
  now,
  onPlay,
  onStay,
  onPutBack,
}: {
  language: LanguageCode;
  copy: SavedCopy;
  lcopy: LibraryCopy;
  entry: LaterEntry;
  remaining: number;
  stationName: (stationId: string) => string;
  now: number;
  onPlay: () => void;
  onStay: () => void;
  /** 刚听完的那一档放回稍后听。 */
  onPutBack: () => void;
}) {
  const [putBack, setPutBack] = useState(false);
  const [left, setLeft] = useState(COUNTDOWN_MS);
  const playRef = useRef(onPlay);
  playRef.current = onPlay;
  useEffect(() => {
    const until = Date.now() + COUNTDOWN_MS;
    let played = false;
    const tick = () => {
      const rest = document.hidden ? 0 : until - Date.now();
      setLeft(Math.max(0, rest));
      if (rest <= 0 && !played) {
        played = true;
        window.clearInterval(timer);
        playRef.current();
      }
    };
    const timer = window.setInterval(tick, 200);
    document.addEventListener("visibilitychange", tick);
    tick();
    return () => {
      window.clearInterval(timer);
      document.removeEventListener("visibilitychange", tick);
    };
  }, []);
  return (
    <section className="up-next appear" aria-label={copy.upNext}>
      <SectionHead title={copy.upNext}>
        <span className="section-sub tnum">{copy.laterRemaining(remaining)}</span>
      </SectionHead>
      <LaterEntryRow language={language} copy={copy} lcopy={lcopy} entry={entry} stationName={stationName} now={now} editing={false} onPlay={onPlay} onOpen={onPlay} onRemove={onStay} />
      <div className="up-next-bar" aria-hidden="true"><i style={{ transform: `scaleX(${(1 - left / COUNTDOWN_MS).toFixed(3)})` }} /></div>
      <div className="up-next-actions">
        <span className="tnum" aria-live="off">{copy.startsIn(Math.ceil(left / 1000))}</span>
        <button type="button" className="pill" data-press="pill" onClick={onStay}>{copy.stayHere}</button>
        <button type="button" className="pill" data-press="pill" onClick={onPlay}>
          <SmallPlayIcon size={12} />
          {copy.playNow}
        </button>
      </div>
      <p className="up-next-finished">
        <span>{putBack ? copy.addedToLater : copy.finished}</span>
        {putBack ? null : (
          <button
            type="button"
            className="text-link"
            onClick={() => {
              setPutBack(true);
              onPutBack();
            }}
          >
            {copy.putBack}
          </button>
        )}
      </p>
    </section>
  );
}
