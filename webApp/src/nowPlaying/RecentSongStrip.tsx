import type { OnAirSong } from "../types";
import type { PlayerCopy } from "./copy";
import { MusicIcon } from "./icons";
import { clockOf, songStamp } from "./time";

/** 舞台底部「最近一首歌」：只在这档节目有歌（音乐节目）时出现，写成「YOASOBI · 14:34 播出」。 */
export function RecentSongStrip({ song, copy }: { song: OnAirSong; copy: PlayerCopy }) {
  const stamp = songStamp(song);
  return (
    <div className="song-strip">
      <SongArt song={song} className="song-strip-art" />
      <div className="song-strip-copy">
        <div className="clip1 song-strip-title">{song.title}</div>
        <div className="clip1 tnum song-strip-sub">
          {song.artist}
          {stamp != null ? ` · ${copy.airedAt(clockOf(stamp))}` : ""}
        </div>
      </div>
      <span className="song-strip-icon">
        <MusicIcon />
      </span>
    </div>
  );
}

/** 歌的封面；没有封面时用一块淡色底加音符。 */
export function SongArt({ song, className }: { song: OnAirSong; className: string }) {
  return (
    <div className={`song-art ${className}`}>
      {song.imageUrl ? (
        <img src={song.imageUrl} alt="" loading="lazy" referrerPolicy="no-referrer" />
      ) : (
        <MusicIcon size={14} />
      )}
    </div>
  );
}
