/*
 * 湘南ビーチFM 的歌单没有封面：按「歌名 + 歌手」到 Deezer 的公开搜索接口找专辑封面，找不到再用歌手照片。
 * 宁可没有也不配错：歌名和歌手都对得上才用。原生端的 SongCoverFinder.kt 是同一套规则，改的时候两边一起改。
 *
 * 官网的歌名写法很杂：歌手中英文并写（夏木マリ Mari Natsuki）、多人用 & 连、「(BGM2)」「(op theme)」之类的前缀、
 * 歌手写在歌名里（Horace Silver 「Satisfaction Guaranteed」、Ratatat /Wildcat）、太长被截断（[raw ins）。
 */

const API = "https://api.deezer.com/search";
const JAPANESE = /[\u3040-\u30ff\u3400-\u9fff]/u;
const BRACKETS = /[（(［\[【][^（）()［］\[\]【】]*[）)］\]】]/gu;
const LEADING_NOTE = /^\s*[（(［\[【]([^（）()［］\[\]【】]*)[）)］\]】]\s*/u;
const NOTE_WORDS = /BGM|theme|\bop\b|\bed\b|\bend\b/iu;
const FOLD: Record<string, string> = Object.fromEntries(
  [["a", "áàâäãåā"], ["c", "çćč"], ["e", "éèêëēě"], ["i", "íìîïī"], ["n", "ñń"], ["o", "óòôöõøō"], ["s", "śš"], ["u", "úùûüū"], ["y", "ýÿ"], ["z", "žźż"]]
    .flatMap(([plain, accented]) => [...accented].map((char) => [char, plain])),
);

interface Candidate {
  titles: string[];
  artists: string[];
}

interface DeezerTrack {
  title: string;
  artist: string;
  cover: string;
}

interface DeezerArtist {
  name: string;
  picture: string;
  fans: number;
}

/** 比较用：小写、去掉重音和标点、& 当作 and、去掉头尾的 the。 */
export function comparable(text: string): string {
  let out = "";
  for (const char of text.toLowerCase().replace(/&/gu, " and ").replace(/['’‘`´]/gu, "")) {
    const plain = FOLD[char] ?? char;
    out += /[\p{L}\p{N}]/u.test(plain) ? plain : " ";
  }
  return out.replace(/ +/gu, " ").trim().replace(/^the /u, "").replace(/ the$/u, "");
}

/** 「夏木マリ Mari Natsuki」拆成拉丁字母、日文两种写法。 */
function forms(text: string): string[] {
  const words = text.trim().split(/\s+/u);
  const latin = words.filter((word) => !JAPANESE.test(word)).join(" ");
  const japanese = words.filter((word) => JAPANESE.test(word)).join(" ");
  return [latin, japanese].filter((form) => comparable(form) !== "");
}

/** 去掉括号里的说明、没写完的半个括号和 feat.。全去掉就没了的话，原样返回。 */
function bare(text: string): string {
  const out = text.replace(BRACKETS, " ").replace(/[（(［\[【].*$/u, "").replace(/\s(?:feat|ft|featuring)\b.*$/iu, "").trim();
  return out === "" ? text.trim() : out;
}

export function coverCandidates(rawTitle: string, rawArtist: string): Candidate[] {
  let title = rawTitle.trim();
  let noted = false;
  for (let match = LEADING_NOTE.exec(title); match != null && NOTE_WORDS.test(match[1]); match = LEADING_NOTE.exec(title)) {
    title = title.slice(match[0].length);
    noted = true;
  }
  let artist = rawArtist.trim();
  const inline = /^(.+?)\s*[「『](.+?)[」』]?$/u.exec(title) ?? /^(.+?)\s*[/／]\s*(.+)$/u.exec(title);
  if (inline != null && (artist === "" || comparable(inline[1]) === comparable(artist))) {
    [, artist, title] = inline;
  }
  const out: Candidate[] = [];
  const add = (song: string, by: string) => {
    const first = by.split(/\s*(?:&|\[\+\]|,(?!\s*The\b)|\sfeat\b|\sfeaturing\b|\swith\b|\spresents\b)\s*/iu)[0];
    const artists = [...new Set([...forms(bare(first)), ...forms(bare(by))])];
    const titles = forms(bare(song));
    if (titles.length > 0 && artists.length > 0) out.push({ titles, artists });
  };
  if (artist !== "") add(title, artist);
  // 垫乐那几行有时把歌名和歌手写反。
  if (noted && rawArtist.trim() !== "" && inline == null) add(artist, title);
  return out;
}

function titleMatches(wanted: string, found: string): boolean {
  const left = comparable(wanted);
  const right = comparable(bare(found));
  if (left === right) return left !== "";
  const [short, long] = left.length < right.length ? [left, right] : [right, left];
  return short.includes(" ") && long.startsWith(`${short} `);
}

function artistMatches(wanted: string, found: string): boolean {
  const left = comparable(wanted);
  const right = comparable(found);
  if (left === right) return left !== "";
  const [short, long] = left.length < right.length ? [left, right] : [right, left];
  return short.length >= 4 && ` ${long} `.includes(` ${short} `);
}

export function pickTrack(candidate: Candidate, tracks: DeezerTrack[]): string | null {
  const matches = tracks.filter((track) =>
    candidate.artists.some((artist) => artistMatches(artist, track.artist)) && candidate.titles.some((title) => titleMatches(title, track.title)));
  const exact = matches.find((track) => candidate.titles.some((title) => comparable(title) === comparable(bare(track.title))));
  return (exact ?? matches[0])?.cover ?? null;
}

/** 歌手照片要名字完全一样；只有一个词的名字容易重名（Hiroshima、RINA），很有名的才用。 */
export function pickArtists(candidate: Candidate, artists: DeezerArtist[]): string[] {
  return artists.filter((artist) => {
    const name = comparable(artist.name);
    // 没有照片的歌手，地址里那一段是空的。
    return !artist.picture.includes("/artist//") && candidate.artists.some((wanted) => comparable(wanted) === name) && (name.includes(" ") || artist.fans >= 100_000);
  }).map((artist) => artist.picture);
}

/** 限流或网络错误时抛异常（不能当成「没有封面」记下来）；确实没有时返回 null。 */
export async function findSongCover(title: string, artist: string): Promise<string | null> {
  const candidates = coverCandidates(title, artist);
  for (const candidate of candidates) {
    for (const by of candidate.artists.slice(0, 2)) {
      const cover = pickTrack(candidate, await searchTracks(`${candidate.titles[0]} ${by}`));
      if (cover != null) return cover;
    }
  }
  if (candidates.length === 0) return null;
  for (const picture of pickArtists(candidates[0], await searchArtists(candidates[0].artists[0])).slice(0, 2)) {
    if (await isPhoto(picture)) return picture;
  }
  return null;
}

/** 没有照片的歌手，Deezer 给的是一张 3536 字节的灰色人像。 */
async function isPhoto(url: string): Promise<boolean> {
  const response = await fetch(url, { method: "HEAD", headers: { "User-Agent": "radio-app/1.0" }, signal: AbortSignal.timeout(8_000) });
  return response.ok && Number(response.headers.get("content-length") ?? 0) > 3600;
}

async function searchTracks(query: string): Promise<DeezerTrack[]> {
  const rows = await search("", query);
  return rows.flatMap((row) => {
    const cover = row.album?.cover_medium;
    return typeof cover === "string" && row.title != null && row.artist?.name != null ? [{ title: row.title, artist: row.artist.name, cover }] : [];
  });
}

async function searchArtists(query: string): Promise<DeezerArtist[]> {
  const rows = await search("/artist", query);
  return rows.flatMap((row) => (typeof row.picture_medium === "string" && row.name != null ? [{ name: row.name, picture: row.picture_medium, fans: row.nb_fan ?? 0 }] : []));
}

interface DeezerRow {
  title?: string;
  artist?: { name?: string };
  album?: { cover_medium?: string };
  name?: string;
  picture_medium?: string;
  nb_fan?: number;
}

async function search(kind: "" | "/artist", query: string): Promise<DeezerRow[]> {
  const init: RequestInit = {
    // 不写 en 的话，日本出口会把歌手名翻成片假名，对不上。
    headers: { "User-Agent": "radio-app/1.0", "Accept-Language": "en" },
    signal: AbortSignal.timeout(8_000),
  };
  const response = await fetch(`${API}${kind}?${new URLSearchParams({ q: query, limit: "10" })}`, init);
  if (!response.ok) throw new Error(`Deezer: HTTP ${response.status}`);
  // 超过频率时也是 200，正文里带 error。
  const body = (await response.json()) as { data?: DeezerRow[]; error?: { code?: number } };
  if (body.error != null) throw new Error(`Deezer: error ${body.error.code}`);
  return body.data ?? [];
}
