/*
 * 歌曲卡里「去听完整版」：在网易云、QQ 音乐找到确切的这首歌，好直接打开它，而不是只打开 App 的首页或空的搜索框。
 * 它们不允许网页直接查，由这里转一次。只在用户打开一首歌的歌曲卡时查，每首歌查一次，结果记在用户的浏览器里。
 * 查的是它们网页自己用的搜索接口，没有公开承诺，哪家查不了就只少哪家。
 * 宁可没有也不配错：歌名和歌手都对得上才用（src/covers/matchSong.ts，和找封面同一套规则）。
 *
 * 12-23 从 Cloudflare 的机房实测：网易云的 search/get 对海外返回的是不相干的歌，cloudsearch 正常；
 * QQ 的 musicu 多半超时，smartbox 正常；YouTube Music 直接拒绝机房（403），所以它在页面上用搜索。
 */
import { artistNames, bareName, comparable, pickSong, type FoundSong } from "../../src/covers/matchSong";
import { HAN_FROM, HAN_TO } from "../../src/search/lexiconData";
import type { SongIds } from "../../src/types";

const TIMEOUT_MS = 5_000;
const AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36";

type Row = FoundSong & { id: string };

async function json(url: string, referer: string): Promise<unknown> {
  const response = await fetch(url, { headers: { "User-Agent": AGENT, Referer: referer }, signal: AbortSignal.timeout(TIMEOUT_MS) });
  if (!response.ok) throw new Error(`HTTP ${response.status}`);
  return response.json();
}

async function netease(query: string): Promise<Row[]> {
  const body = (await json(`https://music.163.com/api/cloudsearch/pc?type=1&limit=10&s=${encodeURIComponent(query)}`, "https://music.163.com/")) as {
    code?: number;
    result?: { songs?: { id: number; name: string; ar?: { name: string }[] }[] };
  };
  if (body.code !== 200) throw new Error(`code ${body.code}`);
  return (body.result?.songs ?? []).map((song) => ({ id: String(song.id), title: song.name, artist: (song.ar ?? []).map((artist) => artist.name).join("/") }));
}

async function qq(query: string): Promise<Row[]> {
  const body = (await json(`https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg?format=json&key=${encodeURIComponent(query)}`, "https://y.qq.com/")) as {
    code?: number;
    data?: { song?: { itemlist?: { mid: string; name: string; singer?: string }[] } };
  };
  if (body.code !== 0) throw new Error(`code ${body.code}`);
  return (body.data?.song?.itemlist ?? []).map((song) => ({ id: song.mid, title: song.name, artist: song.singer ?? "" }));
}

/** 日文汉字、繁体、简体当作同一个字：QQ 音乐把「藤井風」写成「藤井风」。 */
const han = new Map([...HAN_FROM].map((char, index) => [char, [...HAN_TO][index]]));
const foldHan = (text: string): string => [...text.normalize("NFKC")].map((char) => han.get(char) ?? char).join("");

/** 「地球儀 with Vaundy」：合作的人写在歌名里、没加括号，各家多半只写「地球儀」，人放在歌手里。那个人确实在歌手里才认。 */
function pick(title: string, artist: string, found: readonly Row[]): Row | null {
  const rows = found.map((row) => ({ ...row, title: foldHan(row.title), artist: foldHan(row.artist) }));
  const [name, singer] = [foldHan(title), foldHan(artist)];
  const together = /^(.+?)\s+with\s+(.+)$/iu.exec(name.trim());
  const partner = together == null ? "" : comparable(together[2]);
  return pickSong(name, singer, rows)
    ?? (together == null || partner === "" ? null : pickSong(together[1], singer, rows.filter((row) => ` ${comparable(row.artist)} `.includes(` ${partner} `))));
}

/** 每家的编号；null 是没找到这首歌，查失败的不在里面。 */
export async function findSongIds(title: string, artist: string): Promise<SongIds> {
  const names = artistNames(artist);
  const query = `${bareName(title).replace(/\s+with\s+\S.*$/iu, "")} ${names[1] ?? names[0] ?? ""}`.trim();
  const found = await Promise.all(Object.entries({ netease, qq }).map(async ([name, search]) => {
    try {
      return [name, pick(title, artist, await search(query))?.id ?? null] as const;
    } catch (error) {
      console.warn(`song-links ${name}: ${(error as Error).message}`);
      return null;
    }
  }));
  return Object.fromEntries(found.filter((entry) => entry != null)) as SongIds;
}
