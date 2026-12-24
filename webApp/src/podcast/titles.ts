/**
 * 单集标题的整理。各台的写法五花八门：「2026/12/15 サカナクション山口一郎のオールナイトニッポン(ゲスト:吉井和哉)」
 * 「#348 SixTONESのANNサタデースペシャル12月12日放送」。日期另外有一栏，节目名就写在上面，都去掉，只留这一集说了什么、谁来。
 */
export interface EpisodeTitle {
  /** 整理后的标题；日期和节目名以外什么都没写的是空的。 */
  text: string;
  /** 只写了嘉宾是谁。 */
  guest: string | null;
  /** 标题里写的播出日 yyyyMMdd（播客常常晚几天才发布）。 */
  day: string | null;
}

const D = "[0-9０-９]";
const WEEKDAY = "(?:\\s*[（(〈<][月火水木金土日](?:曜日?|[・･]祝)?[）)〉>])?";
/** 日期后面跟着的字；也有「OA」「放送分」写在前面括号里的。 */
const AIRED = "(?:\\s*(?:放送分|放送回|放送より|放送予定|放送|配信|OA|O\\.A\\.?|アフタートーク))?";
const DATE = new RegExp(
  `[【\\[［（(]?\\s*(?:(${D}{4}|${D}{2})\\s*[年/.\\-／．]\\s*)?(${D}{1,2})\\s*[月/.\\-／．]\\s*(${D}{1,2})\\s*日?${WEEKDAY}\\s*[】\\]］）)]?${AIRED}\\s*[】\\]］）)]?`,
  "gu",
);
const COMPACT_DATE = /^(20\d{2})(\d{2})(\d{2})(?:_[A-Za-z]{3})?[_\s]+/u;
/** 开头的集数：#46、ep.304、Vol.86、第112回、◆293。 */
const NUMBER = new RegExp(`^(?:[#＃◆◇■●]\\s*${D}+(?:_${D}+)?|(?:ep|vol|episode|page)[.．\\s\\-]*${D}+|第\\s*${D}+\\s*(?:回|話|杯目|夜|集))[\\s　:：.．\\-–]*`, "iu");
const EDGE = /^[\s　:：、,，・･\-–—~〜～_/／|｜＋+]+|[\s　:：、,，・･\-–—~〜_/／|｜＋+]+$/gu;
const EMPTY_PAIR = /[【［\[（(「『《〈][\s　]*[】］\]）)」』》〉]/gu;

const half = (value: string): string => value.normalize("NFKC");

/** 比较用：全角半角、大小写、空格、标点都不算。连着每个字原来在哪里。 */
function fold(value: string): { text: string; at: number[] } {
  let text = "";
  const at: number[] = [];
  let index = 0;
  for (const char of value) {
    for (const plain of half(char).toLowerCase()) {
      if (/[\p{L}\p{N}]/u.test(plain)) {
        text += plain;
        at.push(index);
      }
    }
    index += char.length;
  }
  return { text, at };
}

/** 频道名去掉【オールナイトニッポンPODCAST】、Podcast 这些后缀；再给几个更短的写法，标题里常常只写一半。 */
function channelNames(channel: string): string[] {
  const plain = channel.replace(/[【［\[][^】］\]]*[】］\]]/gu, " ").replace(/\b(?:the\s+)?podcast\b|ポッドキャスト/giu, " ").trim();
  const unwrapped = plain.replace(/[（(][^）)]*[）)]/gu, " ").trim();
  // 「大竹メインディッシュ - 大竹まことゴールデンラジオ！」「ベルク presents 乃木坂46の…」：一半也算。
  const parts = [...plain.split(/\s*[-–—]\s*(?=\S{4})/u), ...plain.split(/\s+presents\s+/iu).slice(1)].map((part) => part.trim()).filter((part) => fold(part).text.length >= 6);
  const names = [channel, plain, unwrapped, ...parts];
  return [...new Set([...names, ...names.map((name) => name.replace("オールナイトニッポン", "ANN"))].map((name) => fold(name).text))]
    .filter((name) => name.length >= 4)
    .sort((a, b) => b.length - a.length);
}

function cutName(title: string, names: readonly string[]): string {
  for (const name of names) {
    const { text, at } = fold(title);
    const found = text.indexOf(name);
    if (found < 0) continue;
    const from = at[found];
    const last = at[found + name.length - 1];
    let to = last + (title.codePointAt(last)! > 0xffff ? 2 : 1);
    // 名字后面紧跟着的「！」「。」是名字的一部分。
    while (to < title.length && /[！!。?？]/u.test(title[to])) to += 1;
    return `${title.slice(0, from)} ${title.slice(to)}`;
  }
  return title;
}

const PAIRS: Record<string, string> = { "（": "）", "(": ")", "【": "】", "[": "]", "［": "］", "「": "」", "『": "』", "《": "》" };
const CLOSES = new Set(Object.values(PAIRS));

/** 去掉日期、节目名以后会剩下半边括号：没有配对的去掉。全角半角混着配的也算一对。 */
function balance(value: string): string {
  const open: { index: number; close: string }[] = [];
  const drop = new Set<number>();
  for (let i = 0; i < value.length; i += 1) {
    const close = PAIRS[value[i]];
    if (close != null) open.push({ index: i, close: half(close) });
    else if (CLOSES.has(value[i])) {
      let at = open.length - 1;
      while (at >= 0 && open[at].close !== half(value[i])) at -= 1;
      if (at < 0) drop.add(i);
      else for (const lost of open.splice(at).slice(1)) drop.add(lost.index);
    }
  }
  for (const lost of open) drop.add(lost.index);
  return drop.size === 0 ? value : [...value].length === value.length ? [...value].filter((_, i) => !drop.has(i)).join("") : value.split("").filter((_, i) => !drop.has(i)).join("");
}

/** 去掉空括号、首尾的标点；整个写在一对圆括号、方括号里的，括号也去掉。 */
function tidy(value: string): string {
  const text = balance(value).replace(EMPTY_PAIR, " ").replace(/[\s　]+/gu, " ").replace(EDGE, "");
  if (!/^[（(【[［]/u.test(text)) return text;
  const close = half(PAIRS[text[0]]);
  let depth = 0;
  for (let i = 0; i < text.length; i += 1) {
    if (half(text[i]) === half(text[0])) depth += 1;
    else if (half(text[i]) === close) depth -= 1;
    if (depth === 0) return i === text.length - 1 ? text.slice(1, -1).replace(EDGE, "") : text;
  }
  return text;
}

/** [published]：发布的那天 yyyyMMdd，标题里没写年份时用它来定。 */
export function episodeTitle(title: string, channel: string, published: string): EpisodeTitle {
  let text = title.trim();
  let day: string | null = null;
  const keepDay = (year: string | undefined, month: string, date: string): boolean => {
    const m = Number(half(month));
    const d = Number(half(date));
    if (m < 1 || m > 12 || d < 1 || d > 31) return false;
    const md = `${String(m).padStart(2, "0")}${String(d).padStart(2, "0")}`;
    const y = year == null ? "" : half(year);
    // 没写年份：发布以前最近的那一次。
    const full = y.length === 4 ? y : y.length === 2 ? `20${y}` : `${Number(published.slice(0, 4)) - (md > published.slice(4) ? 1 : 0)}`;
    // 差得太远的是在说别的日子（「1月9日横須賀芸術劇場」），留着。
    const gap = (Date.UTC(+published.slice(0, 4), +published.slice(4, 6) - 1, +published.slice(6)) - Date.UTC(+full, m - 1, d)) / 86_400_000;
    if (gap < -1 || gap > 60) return false;
    day ??= `${full}${md}`;
    return true;
  };
  const compact = text.match(COMPACT_DATE);
  if (compact != null && keepDay(compact[1], compact[2], compact[3])) text = text.slice(compact[0].length);
  text = text.replace(DATE, (whole, year: string | undefined, month: string, date: string, offset: number) => {
    // 数字中间的（「259_1」「2.5次元」）、没写年份也没写「月」「放送」的（「1-2」）不是日期。
    if (/^[0-9０-９]/u.test(whole) && /[0-9０-９.#＃]/u.test(text[offset - 1] ?? "")) return whole;
    if (year == null && !/月|OA|放送|配信/u.test(whole)) return whole;
    return keepDay(year, month, date) ? " " : whole;
  });
  const cut = cutName(text, channelNames(channel));
  // 「峯村健司と松本秀夫のジェントル！ジェントル？」去掉节目名以后剩一个「の」。
  text = tidy(cut === text ? text : cut.replace(/の\s*$/u, ""));
  const bare = tidy(text.replace(NUMBER, ""));
  // 除了集数什么都没写的，集数留着。
  if (fold(bare).text.length >= 2) text = bare;
  const guest = text.match(/^(?:本日の)?ゲスト\s*(?:[:：]|は|\s)\s*(.+)$/u)?.[1] ?? null;
  return { text: fold(text).text.length >= 2 ? text : "", guest: guest == null ? null : tidy(guest), day };
}
