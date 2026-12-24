import { useEffect, useState } from "react";
import { tokyoCompactTimestamp } from "../broadcastDay";
import { fetchHighlights, peekHighlights, type Chapter } from "../chapters/radikoContent";
import { chapterSource, chapterText, needsTranslation } from "../chapters/useChapters";
import { playerCopy } from "../nowPlaying/copy";
import { clockOf } from "../nowPlaying/time";
import { useArrived } from "../sections/sheetMotion";
import { haptic } from "../touchMotion";
import { translateCopy } from "../translate/copy";
import { useWantTexts, type Translate } from "../translate/useTranslate";

/** 这一期的三段看点：时刻和标题，点了从那里听。译文和播放页的时间轴共用。 */
export function Highlights({ translate, auto, title, program, onPlayAt }: { translate: Translate; auto: boolean; title: string; program: { stationId: string; startAt: string }; onPlayAt: (atMillis: number) => void }) {
  // 取之前先占着三行的地方；没有看点的再收起来。
  const [parts, setParts] = useState<Chapter[] | null>(() => peekHighlights(program.stationId, program.startAt)?.slice(0, 3) ?? null);
  const tcopy = translateCopy(translate.language);
  useEffect(() => {
    let cancelled = false;
    fetchHighlights(program.stationId, program.startAt).catch(() => []).then((found: Chapter[]) => {
      if (!cancelled) setParts(found.slice(0, 3));
    });
    return () => {
      cancelled = true;
    };
  }, [program.stationId, program.startAt]);
  const arrived = useArrived(parts != null);
  useWantTexts(translate, auto, "part", title, (parts ?? []).filter(needsTranslation).map(chapterSource));
  const labels = playerCopy(translate.language).partKind;
  if (parts?.length === 0) return null;
  return (
    <div className="episode-highlights">
      {(arrived ? parts : null)?.map((part) => {
        const translated = auto && needsTranslation(part) ? chapterText(translate.text("part", chapterSource(part))) : null;
        const label = part.song != null
          ? `♪ ${part.song.title}`
          : part.kind === "news" || part.kind === "traffic" ? labels[part.kind] : translated?.title ?? part.title;
        const time = clockOf(tokyoCompactTimestamp(new Date(part.start)));
        return (
          <button key={part.id} type="button" className="appear" aria-label={tcopy.playFrom(time, label)} onClick={() => { haptic(); onPlayAt(part.start); }}>
            <span className="tnum">{time}</span>
            <span key={translated == null ? "ja" : "to"} className={`clip1 ${translated == null ? "" : "swap"}`} lang={translated == null ? "ja" : undefined}>{label}</span>
          </button>
        );
      })}
    </div>
  );
}
