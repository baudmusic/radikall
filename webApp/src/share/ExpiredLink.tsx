import { useEffect, useState } from "react";
import { broadcastClock, broadcastDayKey, isReplayableAt, programStatusAt, replayExpiresAt, tokyoCompactTimestamp } from "../broadcastDay";
import { reminderId } from "../library";
import type { LibraryCopy } from "../libraryCopy";
import { heardIn, type SongRef } from "../moments";
import { songsBetween } from "../nowPlaying/songsBetween";
import { SongArt } from "../nowPlaying/RecentSongStrip";
import { dayLabel, monthDay, songStamp } from "../nowPlaying/time";
import type { SavedCopy } from "../savedCopy";
import { BellButton, RoundButton } from "../search/SearchView";
import { seriesKey } from "../search/understand";
import { SmallPlayIcon } from "../sections/icons";
import { SectionHead } from "../sections/MainTabs";
import { useStationWeek } from "../program/week";
import { HeartButton } from "../songs/HeartButton";
import type { LanguageCode, OnAirSong, ProgramEntry } from "../types";

/** 分享的那一期已经听不到了（canvas「④ 链接过了回听期」）：写清是哪一期、在放哪首歌，再给出这档节目还能听的。 */
export function ExpiredLink({
  language,
  copy,
  lcopy,
  program,
  at,
  stationName,
  reminderIds,
  now,
  onOpenSong,
  onReplay,
  onRemind,
}: {
  language: LanguageCode;
  copy: SavedCopy;
  lcopy: LibraryCopy;
  program: ProgramEntry;
  /** 分享的那一刻，yyyyMMddHHmmss。 */
  at: string;
  stationName: string;
  reminderIds: Set<string>;
  now: number;
  onOpenSong: (song: SongRef, at: string) => void;
  onReplay: (program: ProgramEntry) => void;
  onRemind: (program: ProgramEntry) => void;
}) {
  const [song, setSong] = useState<OnAirSong | null>(null);
  useEffect(() => {
    let cancelled = false;
    songsBetween(program.stationId, program.startAt, program.endAt).catch(() => []).then((songs: OnAirSong[]) => {
      const playing = songs.filter((item) => (songStamp(item) ?? "") <= at);
      if (!cancelled) setSong(playing[playing.length - 1] ?? null);
    });
    return () => {
      cancelled = true;
    };
  }, [at, program]);
  const week = useStationWeek(program.stationId);
  const key = seriesKey(program.title);
  const airings = (week.programs ?? []).filter((item) => seriesKey(item.title) === key && (isReplayableAt(item, now) || programStatusAt(item, now) === "upcoming"));
  const day = broadcastDayKey(at);
  const expires = replayExpiresAt(program.startAt);
  const over = expires != null && expires <= now;
  return (
    <div className="expired-link">
      {program.imageUrl != null ? <img className="detail-art" src={program.imageUrl} alt="" referrerPolicy="no-referrer" /> : null}
      <p className="detail-meta tnum">{`${stationName} · ${dayLabel(day, language)} ${broadcastClock(at, day)}`}</p>
      <h2 className="detail-title">{program.title}</h2>
      <p className="expired-line">
        {over ? copy.expiredLine(copy.until(monthDay(broadcastDayKey(tokyoCompactTimestamp(new Date(expires)))))) : copy.unavailableLine}
      </p>
      {song != null ? (
        <div className="shared-song appear">
          <SongArt song={song} className="shared-song-art" />
          <span className="shared-song-x">
            <strong className="clip1">{song.title}</strong>
            <span className="clip1">{song.artist}</span>
          </span>
          <HeartButton song={song} heard={heardIn(program, songStamp(song))} />
          <button type="button" className="pill" data-press="pill" onClick={() => onOpenSong(song, songStamp(song) ?? at)}>{copy.fullVersion}</button>
        </div>
      ) : null}
      {airings.length > 0 ? (
        <section className="detail-section appear">
          <SectionHead title={copy.stillAvailable} />
          {airings.map((item) => {
            const itemDay = broadcastDayKey(item.startAt);
            const upcoming = programStatusAt(item, now) === "upcoming";
            return (
              <div key={item.startAt} className="detail-airing">
                <span className="detail-airing-x">
                  <span className="detail-airing-when tnum">{`${dayLabel(itemDay, language)} ${broadcastClock(item.startAt, itemDay)}`}</span>
                  <span className="detail-airing-m clip1">{upcoming ? copy.notAiredYet : item.performer ?? ""}</span>
                </span>
                {upcoming ? (
                  <BellButton on={reminderIds.has(reminderId(item))} label={lcopy.remindAction} onClick={() => onRemind(item)} />
                ) : (
                  <RoundButton label={lcopy.playAction} onClick={() => onReplay(item)}>
                    <SmallPlayIcon />
                  </RoundButton>
                )}
              </div>
            );
          })}
        </section>
      ) : null}
    </div>
  );
}
