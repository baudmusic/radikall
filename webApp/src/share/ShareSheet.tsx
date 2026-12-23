import { useEffect, useRef, useState } from "react";
import { broadcastDayKey, parseTokyoCompactTimestamp, programStatusAt, replayExpiresAt, tokyoCompactTimestamp } from "../broadcastDay";
import { useChapters } from "../chapters/useChapters";
import type { Moment } from "../moments";
import { clockOf, monthDay, weekdayOf } from "../nowPlaying/time";
import type { SavedCopy } from "../savedCopy";
import { ImageIcon, LinkIcon } from "../sections/icons";
import { haptic, isTouchDevice } from "../touchMotion";
import type { LanguageCode } from "../types";
import { copyText, officialLink, shareLink } from "./link";
import { drawShareCard } from "./shareCard";

type From = "now" | "about" | "program";

/** 分享面板（canvas「① 点播放页右上角的分享」）：先看到要发出去的那张图，选从哪里开始，复制链接或保存图片。 */
export function ShareSheet({
  language,
  copy,
  moment,
  stationName,
  now,
}: {
  language: LanguageCode;
  copy: SavedCopy;
  moment: Moment;
  stationName: string;
  now: number;
}) {
  const { program, about } = moment;
  const start = parseTokyoCompactTimestamp(program.startAt) ?? moment.at;
  const end = parseTokyoCompactTimestamp(program.endAt) ?? moment.at + 1;
  const options: From[] = [
    ...(about == null || Math.abs(moment.at - about.start) > 1_000 ? (["now"] as const) : []),
    ...(about != null ? (["about"] as const) : []),
    ...(Math.abs(moment.at - start) > 1_000 ? (["program"] as const) : []),
  ];
  const [from, setFrom] = useState<From>(about?.kind === "song" ? "about" : options[0]);
  const at = from === "program" ? start : from === "about" && about != null ? Math.max(start, about.start) : moment.at;
  const stamp = tokyoCompactTimestamp(new Date(at));
  const link = shareLink(program.stationId, at);
  const live = programStatusAt(program, now) === "on-air";
  // 分段只用来画图上那一条；标题的译文不需要。
  const content = useChapters(live ? null : program, language, null);

  const [image, setImage] = useState<{ url: string; blob: Blob } | null>(null);
  const [failed, setFailed] = useState(false);
  const chapters = content.chapters;
  useEffect(() => {
    if (content.loading) return;
    let cancelled = false;
    const day = stamp.slice(0, 8);
    const subject = from === "program" ? null : about;
    void drawShareCard({
      link,
      imageUrl: program.imageUrl,
      time: clockOf(stamp),
      date: `${day.slice(0, 4)}/${monthDay(day)} ${weekdayOf(day, language)}`,
      stationName,
      breaks: (chapters ?? []).map((chapter) => (chapter.start - start) / (end - start)).filter((value) => value > 0.004 && value < 0.996),
      at: (at - start) / (end - start),
      title: subject == null ? program.title : subject.kind === "song" ? subject.song.title : subject.title,
      subtitle: subject == null ? program.performer ?? "" : subject.kind === "song" ? subject.song.artist : subject.who,
      art: subject?.kind === "song"
        ? { kind: "song", song: subject.song }
        : subject?.kind === "part" && subject.imageUrl != null ? { kind: "person", imageUrl: subject.imageUrl } : null,
      scanText: copy.scanToListen,
    }).catch(() => null).then((blob) => {
      if (cancelled) return;
      setFailed(blob == null);
      if (blob != null) setImage({ blob, url: URL.createObjectURL(blob) });
    });
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [link, content.loading, chapters, language, program.imageUrl, program.title, program.performer]);
  // 换了一张、关掉面板时，把上一张占的内存放掉。
  useEffect(() => () => {
    if (image != null) URL.revokeObjectURL(image.url);
  }, [image]);

  const [done, setDone] = useState<"link" | "official" | "failed" | null>(null);
  const timer = useRef(0);
  useEffect(() => () => window.clearTimeout(timer.current), []);
  const copyLink = async (which: "link" | "official") => {
    haptic();
    const ok = await copyText(which === "link" ? link : officialLink(program.stationId, at));
    setDone(ok ? which : "failed");
    window.clearTimeout(timer.current);
    timer.current = window.setTimeout(() => setDone(null), 1_800);
  };
  const saveImage = async () => {
    if (image == null) return;
    haptic();
    const file = new File([image.blob], `radikall-${program.stationId}-${stamp}.png`, { type: "image/png" });
    // 手机上走系统的分享面板：能存进相册，也能直接发给朋友。
    if (isTouchDevice() && navigator.canShare?.({ files: [file] })) {
      await navigator.share({ files: [file] }).catch(() => undefined);
      return;
    }
    const anchor = document.createElement("a");
    anchor.href = image.url;
    anchor.download = file.name;
    anchor.click();
  };

  const expires = replayExpiresAt(program.startAt);
  const label: Record<From, string> = {
    now: copy.startNow,
    about: about?.kind === "song" ? copy.startSong : copy.startPart,
    program: copy.startProgram,
  };
  return (
    <div className="share">
      <div className="share-preview">
        {image != null ? <img key={image.url} className="appear" src={image.url} alt={[clockOf(stamp), program.title].join(" ")} /> : null}
        {failed && image == null ? <p>{copy.imageFailed}</p> : null}
      </div>
      {options.length > 1 ? (
        <div className="log-filter share-from" role="group" aria-label={copy.startFrom}>
          {options.map((value) => (
            <button
              key={value}
              type="button"
              aria-pressed={from === value}
              onClick={() => {
                haptic();
                setFrom(value);
              }}
            >
              {label[value]}
            </button>
          ))}
        </div>
      ) : null}
      <p className="share-note tnum">
        {program.timefreeAvailable === false ? copy.shareLiveNote : copy.shareNote(`${clockOf(stamp)}:${stamp.slice(12, 14)}`, copy.until(expires == null ? "" : monthDay(broadcastDayKey(tokyoCompactTimestamp(new Date(expires))))))}
      </p>
      <div className="reminder-buttons">
        <button type="button" className="sheet-button primary" data-press="pill" onClick={() => void copyLink("link")}>
          <LinkIcon />
          {done === "link" ? copy.copied : copy.copyLink}
        </button>
        <button type="button" className="sheet-button" data-press="pill" disabled={image == null} onClick={() => void saveImage()}>
          <ImageIcon />
          {copy.saveImage}
        </button>
      </div>
      <button type="button" className="text-link share-official" onClick={() => void copyLink("official")}>
        {done === "official" ? copy.copied : done === "failed" ? copy.copyFailed : copy.officialLink}
      </button>
    </div>
  );
}
