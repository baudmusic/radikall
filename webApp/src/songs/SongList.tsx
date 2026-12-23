import { canListenFrom } from "../broadcastDay";
import { songKey, type HeardAt, type SavedSong } from "../library";
import type { LibraryCopy } from "../libraryCopy";
import { SongArt } from "../nowPlaying/RecentSongStrip";
import type { SavedCopy } from "../savedCopy";
import { RoundButton } from "../search/SearchView";
import { CopyIcon, SearchTabIcon, SmallPlayIcon, XIcon } from "../sections/icons";
import { RemovableList } from "../sections/RemovableList";
import type { LanguageCode } from "../types";
import { heardWhen } from "./SongCard";

/** 收藏的歌（canvas「③ 「我的」里的收藏的歌」）：还能回听的 ▶ 从那首歌开始放，过了回听期的换成搜索，去音乐平台找。 */
export function SongList({
  language,
  copy,
  lcopy,
  songs,
  stationName,
  now,
  editing,
  onOpen,
  onPlay,
  onCopyList,
  onRemove,
}: {
  language: LanguageCode;
  copy: SavedCopy;
  lcopy: LibraryCopy;
  songs: SavedSong[];
  stationName: (stationId: string) => string;
  now: number;
  editing: boolean;
  onOpen: (song: SavedSong) => void;
  onPlay: (heard: HeardAt) => void;
  onCopyList: () => void;
  onRemove: (song: SavedSong) => void;
}) {
  return (
    <div className="saved-list">
      <div className="saved-list-head">
        <span className="tnum">{copy.songCount(songs.length)}</span>
        <button type="button" className="pill" data-press="pill" onClick={onCopyList} disabled={songs.length === 0}>
          <CopyIcon size={15} />
          {copy.copyList}
        </button>
      </div>
      <RemovableList
        items={songs}
        idOf={songKey}
        empty={null}
        onRemove={onRemove}
        render={(song, leave) => {
          const playable = song.heard.find((item) => canListenFrom(item, item.at, now)) ?? null;
          const last = playable ?? song.heard[0] ?? null;
          return (
            <div className="song-row">
              <button type="button" className="row-open song-row-main" disabled={editing} aria-label={copy.openSong(song.title)} onClick={() => onOpen(song)}>
                <SongArt song={{ ...song, stampDate: "" }} className="song-row-art" />
                <span className="song-row-x">
                  <span className="song-row-t clip1">{song.title}</span>
                  <span className="song-row-m clip1">{song.artist}</span>
                  {last != null ? (
                    <span className={`song-row-m clip1 tnum ${playable != null ? "" : "dim"}`}>
                      {[heardWhen(last, language), stationName(last.stationId), playable != null ? null : copy.replayEnded].filter(Boolean).join(" · ")}
                    </span>
                  ) : null}
                </span>
              </button>
              {editing ? (
                <RoundButton className="quiet" label={lcopy.removeFromFavorites} onClick={leave}>
                  <XIcon size={13} />
                </RoundButton>
              ) : playable != null ? (
                <RoundButton label={copy.playFromSong(heardWhen(playable, language))} onClick={() => onPlay(playable)}>
                  <SmallPlayIcon />
                </RoundButton>
              ) : (
                <RoundButton label={copy.findFull(song.title)} onClick={() => onOpen(song)}>
                  <SearchTabIcon size={16} />
                </RoundButton>
              )}
            </div>
          );
        }}
      />
    </div>
  );
}
