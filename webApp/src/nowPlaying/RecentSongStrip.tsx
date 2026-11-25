import type { OnAirSong } from "../types";
import { MusicIcon } from "./icons";

/**
 * 舞台底部的那首歌：只在这档节目有歌（音乐节目）时出现。
 * 直播时是最近播出的一首（「YOASOBI · 14:34 播出」），回听时是回听位置正在放的那首（「luv · 14:14 起」）。
 */
export function RecentSongStrip({ song, note }: { song: OnAirSong; note: string | null }) {
  return (
    <div key={`${song.title}-${song.artist}`} className="song-strip appear">
      <SongArt song={song} className="song-strip-art" />
      <div className="song-strip-copy">
        <div className="clip1 song-strip-title">{song.title}</div>
        <div className="clip1 tnum song-strip-sub">
          {song.artist}
          {note != null ? ` · ${note}` : ""}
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
