import { useMemo, useRef, useState } from "react";
import { isGreyCover } from "../covers/greyCover";
import { forgetCover, useSongCover } from "../covers/songCovers";
import { givenUp, useImage } from "../images";
import type { HeardAt } from "../library";
import { useMoments } from "../moments";
import { HeartButton } from "../songs/HeartButton";
import type { OnAirSong } from "../types";
import { colorBlocks } from "./colorBlocks";

/**
 * 舞台底部的那首歌：只在这档节目有歌（音乐节目）时出现。
 * 直播时是最近播出的一首（「YOASOBI · 14:34 播出」），回听时是回听位置正在放的那首（「luv · 14:14 起」）。
 */
export function RecentSongStrip({ song, note, heard }: { song: OnAirSong; note: string | null; heard: HeardAt | null }) {
  const moments = useMoments();
  return (
    <div key={`${song.title}-${song.artist}`} className="song-strip arrive">
      <button type="button" className="song-strip-open" disabled={moments == null} onClick={() => moments?.openSong(song, heard)}>
        <SongArt song={song} className="song-strip-art" />
        <span className="song-strip-copy">
          <span className="clip1 song-strip-title">{song.title}</span>
          <span className="clip1 tnum song-strip-sub">
            {song.artist}
            {note != null ? ` · ${note}` : ""}
          </span>
        </span>
      </button>
      <HeartButton song={song} heard={heard} />
    </div>
  );
}

/** 歌单没有封面的台（特供版的湘南ビーチFM），封面地址指到 Worker 的这个接口，由它去找。 */
const LOOKED_UP_COVER = "/api/shonan/cover?";

/** 歌的封面。radiko 没给的（灰图）到 iTunes 找，找不到就是这首歌自己的彩色色块。 */
export function SongArt({ song, className }: { song: OnAirSong; className: string }) {
  const { imageUrl } = song;
  if (imageUrl == null || isGreyCover(imageUrl)) {
    return <MissingCover key={`${song.title}\n${song.artist}`} song={song} given={null} className={className} />;
  }
  if (imageUrl.startsWith(LOOKED_UP_COVER)) {
    return <MissingCover key={imageUrl} song={song} given={imageUrl} className={className} />;
  }
  return (
    <div className={`song-art ${className}`}>
      <img src={imageUrl} alt="" loading="lazy" referrerPolicy="no-referrer" />
    </div>
  );
}

/** 先放色块，封面到了再淡入盖住；找不到就一直是色块。 */
function MissingCover({ song, given, className }: { song: OnAirSong; given: string | null; className: string }) {
  const box = useRef<HTMLDivElement>(null);
  const found = useSongCover(given == null ? song : null, box);
  const { src: url, onError } = useImage(given ?? found);
  const [loaded, setLoaded] = useState(false);
  const { colors, shapes, turns } = useMemo(() => colorBlocks(song.title, song.artist), [song.title, song.artist]);
  const image = url == null ? null : (
    <img
      src={url}
      alt=""
      loading="lazy"
      referrerPolicy="no-referrer"
      data-loaded={loaded ? "" : undefined}
      onLoad={() => setLoaded(true)}
      onError={() => {
        onError();
        // 一次没下载下来可能只是断网；好几次都不行才当作这个地址没用了。
        if (given == null && givenUp(url)) forgetCover(song);
      }}
    />
  );
  return (
    <div ref={box} className={`song-art blocks ${className}`}>
      <svg viewBox="0 0 1 1" aria-hidden="true">
        <g transform={`rotate(${turns * 90} 0.5 0.5)`}>
          <rect width="1" height="1" fill={colors[0]} />
          {shapes.map((shape, index) =>
            shape.kind === "rect" ? (
              <rect key={index} x={shape.x} y={shape.y} width={shape.width} height={shape.height} fill={colors[shape.color]} />
            ) : shape.kind === "circle" ? (
              <circle key={index} cx={shape.x} cy={shape.y} r={shape.radius} fill={colors[shape.color]} />
            ) : (
              <polygon key={index} points={shape.points.join(" ")} fill={colors[shape.color]} />
            ),
          )}
        </g>
      </svg>
      {image}
    </div>
  );
}
