import { artistNames, bareName } from "../covers/matchSong";

/** 几个音乐平台的网页搜索；装了 App 的手机会直接打开 App。不需要授权，也不带走任何用户信息。 */
const SERVICES: ReadonlyArray<{ name: string; url: (query: string) => string }> = [
  { name: "Apple Music", url: (query) => `https://music.apple.com/search?term=${query}` },
  { name: "Spotify", url: (query) => `https://open.spotify.com/search/${query}` },
  { name: "YouTube Music", url: (query) => `https://music.youtube.com/search?q=${query}` },
  { name: "网易云音乐", url: (query) => `https://music.163.com/#/search/m/?s=${query}&type=1` },
  { name: "QQ 音乐", url: (query) => `https://y.qq.com/n/ryqq/search?w=${query}` },
];

export function songLinks(song: { title: string; artist: string }): Array<{ name: string; href: string }> {
  // 括号里的说明和合作的人去掉，各家都更容易搜到。
  const names = artistNames(song.artist);
  const query = encodeURIComponent(`${bareName(song.title)} ${names[1] ?? names[0] ?? ""}`.trim());
  return SERVICES.map((service) => ({ name: service.name, href: service.url(query) }));
}
