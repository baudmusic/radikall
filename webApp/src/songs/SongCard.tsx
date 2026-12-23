import { broadcastClock, broadcastDayKey, canListenFrom } from "../broadcastDay";
import { songKey, useLibrary, type HeardAt } from "../library";
import type { SongRef } from "../moments";
import { ExternalIcon } from "../nowPlaying/icons";
import { SongArt } from "../nowPlaying/RecentSongStrip";
import { dayLabel } from "../nowPlaying/time";
import type { SavedCopy } from "../savedCopy";
import { RoundButton } from "../search/SearchView";
import { ChevronRightIcon, CopyIcon, HeartIcon, ShareIcon, SmallPlayIcon } from "../sections/icons";
import { SectionHead } from "../sections/MainTabs";
import type { LanguageCode } from "../types";
import { useSongLinks } from "./services";

/** 「12/20 周日 14:46」 */
export function heardWhen(heard: HeardAt, language: LanguageCode): string {
  const day = broadcastDayKey(heard.at);
  return `${dayLabel(day, language)} ${broadcastClock(heard.at, day)}`;
}

/** 歌曲卡（canvas「② 点一首歌，打开歌曲卡」）：收藏、复制歌名、分享；在哪几期听到过，能回听的从那首歌开始放；去音乐平台听完整版。 */
export function SongCard({
  language,
  copy,
  song,
  heard,
  stationName,
  now,
  onToggle,
  onCopy,
  onShare,
  onPlay,
  onOpenArtist,
}: {
  language: LanguageCode;
  copy: SavedCopy;
  song: SongRef;
  /** 从哪一次播出点进来的；已经收藏的还会列出以前听到的。 */
  heard: HeardAt | null;
  stationName: (stationId: string) => string;
  now: number;
  onToggle: () => void;
  onCopy: () => void;
  onShare: ((heard: HeardAt) => void) | null;
  onPlay: (heard: HeardAt) => void;
  onOpenArtist: () => void;
}) {
  const saved = useLibrary().songs.find((item) => songKey(item) === songKey(song)) ?? null;
  const times = [...(heard != null ? [heard] : []), ...(saved?.heard ?? [])]
    .filter((item, index, all) => all.findIndex((other) => other.stationId === item.stationId && other.at === item.at) === index)
    .sort((a, b) => b.at.localeCompare(a.at));
  const shareable = onShare == null ? null : times.find((item) => canListenFrom(item, item.at, now)) ?? null;
  const links = useSongLinks(song);
  return (
    <div className="song-card">
      <div className="song-card-top">
        <SongArt song={{ ...song, stampDate: "" }} className="song-card-art" />
        <div className="song-card-x">
          <h2>{song.title}</h2>
          {song.artist !== "" ? (
            <button type="button" className="song-card-artist" onClick={onOpenArtist}>
              <span>{song.artist}</span>
              <ChevronRightIcon size={14} />
            </button>
          ) : null}
        </div>
      </div>
      <div className="detail-actions">
        <button type="button" className={`pill fav ${saved != null ? "on" : ""}`} data-press="pill" aria-pressed={saved != null} onClick={onToggle}>
          <HeartIcon on={saved != null} size={16} />
          {saved != null ? copy.savedLabel : copy.saveLabel}
        </button>
        <button type="button" className="pill" data-press="pill" onClick={onCopy}>
          <CopyIcon size={15} />
          {copy.copySong}
        </button>
        {onShare != null && shareable != null ? (
          <button type="button" className="pill" data-press="pill" onClick={() => onShare(shareable)}>
            <ShareIcon size={15} />
            {copy.share}
          </button>
        ) : null}
      </div>
      {times.length > 0 ? (
        <section className="detail-section">
          <SectionHead title={copy.heardTitle}>
            <span className="section-sub">{copy.heardHint}</span>
          </SectionHead>
          {times.map((item) => {
            const playable = canListenFrom(item, item.at, now);
            const when = heardWhen(item, language);
            return (
              <div key={`${item.stationId}@${item.at}`} className="detail-airing">
                <span className="detail-airing-x">
                  <span className={`detail-airing-when tnum ${playable ? "" : "dim"}`}>{when}</span>
                  <span className="detail-airing-m clip1">{[stationName(item.stationId), item.programTitle].join(" · ")}</span>
                </span>
                {playable ? (
                  <RoundButton label={copy.playFromSong(when)} onClick={() => onPlay(item)}>
                    <SmallPlayIcon />
                  </RoundButton>
                ) : (
                  <span className="row-note">{copy.replayEnded}</span>
                )}
              </div>
            );
          })}
        </section>
      ) : null}
      <section className="detail-section">
        <SectionHead title={copy.fullVersion}>
          <span className="section-sub">{copy.fullVersionHint}</span>
        </SectionHead>
        {links.map((link) => (link.href != null ? (
          <a key={link.name} className="song-service" href={link.href} target="_blank" rel="noreferrer">
            <span>{link.name}</span>
            {link.state === "search" ? <em>{copy.serviceSearch}</em> : null}
            <ExternalIcon />
          </a>
        ) : (
          <div key={link.name} className="song-service off">
            <span>{link.name}</span>
            <em>{link.state === "none" ? copy.serviceNone : copy.serviceFinding}</em>
          </div>
        )))}
      </section>
    </div>
  );
}
