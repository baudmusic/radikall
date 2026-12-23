import { songKey, useLibrary, type HeardAt, type SavedSong } from "../library";
import { useMoments, type SongRef } from "../moments";
import { HeartIcon } from "../sections/icons";
import { haptic } from "../touchMotion";

const keySets = new WeakMap<readonly SavedSong[], Set<string>>();

/** 收藏了的歌的键；同一份列表只算一次（时间轴里每一行都要查）。 */
function savedKeys(songs: readonly SavedSong[]): Set<string> {
  let keys = keySets.get(songs);
  if (keys == null) {
    keys = new Set(songs.map(songKey));
    keySets.set(songs, keys);
  }
  return keys;
}

export function useSongSaved(song: SongRef): boolean {
  return savedKeys(useLibrary().songs).has(songKey(song));
}

/** 歌旁边的爱心：点一下马上填满。[heard] 是这首歌在哪一期、几点播的，收藏时一起记下。 */
export function HeartButton({ song, heard, className = "" }: { song: SongRef; heard: HeardAt | null; className?: string }) {
  const moments = useMoments();
  const saved = useSongSaved(song);
  if (moments == null) return null;
  return (
    <button
      type="button"
      className={`heart-button ${saved ? "on" : ""} ${className}`.trim()}
      data-press="round"
      aria-pressed={saved}
      aria-label={moments.copy.saveSong(song.title)}
      onClick={() => {
        haptic();
        moments.toggleSong(song, heard);
      }}
    >
      <HeartIcon on={saved} />
    </button>
  );
}
