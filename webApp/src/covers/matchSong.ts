/*
 * 歌名和歌手的比较：拿歌单里的写法去对音乐平台的搜索结果。
 * 宁可没有也不配错：歌名和歌手都对得上才算。
 */

const JAPANESE = /[\u3040-\u30ff\u3400-\u9fff]/u;
const BRACKETS = /[（(［\[【][^（）()［］\[\]【】]*[）)］\]】]/gu;
const FEATURING = /[\s,]+(?:feat|ft|featuring)\b.*$/iu;
const FOLD: Record<string, string> = Object.fromEntries(
  [["a", "áàâäãåā"], ["c", "çćč"], ["e", "éèêëēě"], ["i", "íìîïī"], ["n", "ñń"], ["o", "óòôöõøō"], ["s", "śš$"], ["u", "úùûüū"], ["y", "ýÿ"], ["z", "žźż"]]
    .flatMap(([plain, accented]) => [...accented].map((char) => [char, plain])),
);

/** 比较用：全角转半角、小写、去掉重音和标点、& 当作 and、去掉头尾的 the。 */
export function comparable(text: string): string {
  let out = "";
  for (const char of text.normalize("NFKC").toLowerCase().replace(/&/gu, " and ").replace(/['’‘`´]/gu, "")) {
    const plain = FOLD[char] ?? char;
    out += /[\p{L}\p{N}]/u.test(plain) ? plain : " ";
  }
  return out.replace(/ +/gu, " ").trim().replace(/^the /u, "").replace(/ the$/u, "");
}

/** 只差空格的算同一个（「藤井風」和「藤井 風」、「RUN D.M.C.」和「Run-DMC」）。 */
function same(left: string, right: string): boolean {
  const squeezed = left.replace(/ /gu, "");
  return squeezed !== "" && squeezed === right.replace(/ /gu, "");
}

export function hasJapanese(text: string): boolean {
  return JAPANESE.test(text);
}

/** 去掉括号里的说明、没写完的半个括号和 feat.。全去掉就没了的话，原样返回。 */
export function bareName(text: string): string {
  const out = text.normalize("NFKC").replace(BRACKETS, " ").replace(/[(\[【].*$/u, "").replace(FEATURING, "").trim();
  return out === "" ? text.trim() : out;
}

/** 几个人合作的只留各自的名字；整串也留着（「AC/DC」「KC & THE SUNSHINE BAND」本来就是一个名字）。 */
export function artistNames(raw: string): string[] {
  const whole = bareName(raw);
  const parts = whole.split(/\s*(?:&|\/|,|、|×|\s[x×+]\s|\swith\s|\sand\s)\s*/iu);
  return [...new Set([whole, ...parts].map((name) => name.trim()).filter((name) => comparable(name) !== ""))];
}

/** 一样，或者长的那个只是在后面多写了几个字（短的那个至少要有两个词，不然「Stay」会对上「Stay Ready」）。 */
function titleMatches(wanted: string, found: string): boolean {
  const left = comparable(bareName(wanted));
  const right = comparable(bareName(found));
  if (same(left, right)) return true;
  const [short, long] = left.length < right.length ? [left, right] : [right, left];
  return short.includes(" ") && long.startsWith(`${short} `);
}

/** 翻唱、致敬、卡拉 OK 版不是同一首。 */
const IMITATION = /tribute|karaoke|カラオケ|made famous|オルゴール|music box/iu;

function artistMatches(names: readonly string[], found: string): boolean {
  const theirs = artistNames(found).map(comparable);
  return names.map(comparable).some((name) => theirs.some((other) => {
    if (same(name, other)) return true;
    const [short, long] = name.length < other.length ? [name, other] : [other, name];
    // 几个人连着写、没有分隔时（「Snoop Dogg Tori Kelly 藤原聡 Ado」）认其中一个完整的名字；太短的容易撞，不认。
    return short.length >= (hasJapanese(short) ? 3 : 4) && ` ${long} `.includes(` ${short} `);
  }));
}

export interface FoundSong {
  title: string;
  artist: string;
}

/** 搜索结果里是这首歌的那条：歌名一字不差的优先，再是排在前面的；都对不上返回 null。 */
export function pickSong<T extends FoundSong>(title: string, artist: string, found: readonly T[]): T | null {
  const names = artistNames(artist);
  const matches = found.filter((song) => !IMITATION.test(`${song.title} ${song.artist}`) && artistMatches(names, song.artist) && titleMatches(title, song.title));
  return matches.find((song) => same(comparable(bareName(title)), comparable(bareName(song.title)))) ?? matches[0] ?? null;
}
