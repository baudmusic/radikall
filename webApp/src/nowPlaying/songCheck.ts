import type { OnAirSong } from "../types";

const MINUTE = 60_000;
/** 一天没有歌单的台（谈话台、NHK）：109 个里有四十个左右，每分钟问也问不出来。 */
const SILENT_MS = 24 * 60 * MINUTE;

/**
 * 「正在放的歌」下次什么时候再问（毫秒）。歌单只能经 Worker 取，按有没有歌来定，不死板地每分钟问：
 * 刚换歌的两分钟里不会再换；之后每分钟问；十分钟没有新歌（多半在聊天）改成两分钟一次；
 * 从来没有歌单的台不问，换节目时顺带看一眼。
 * 用全部电台一天的真实歌单算过（12-24）：平均每小时从 60 次降到 25 次，新歌九成在 79 秒内看到。
 */
export function nextSongCheck(songs: readonly OnAirSong[], now: number): number {
  const latest = songs.reduce((newest, song) => Math.max(newest, Date.parse(song.stampDate) || 0), 0);
  const age = now - latest;
  if (latest === 0 || age > SILENT_MS) return Infinity;
  if (age < 2 * MINUTE) return now + Math.max(MINUTE / 2, 2 * MINUTE - age);
  return now + (age < 10 * MINUTE ? MINUTE : 2 * MINUTE);
}
