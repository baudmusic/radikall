import { ALIASES, GLOSSARY, HAN_FROM, HAN_TO, LOANWORDS } from "./lexiconData";

/**
 * 用户搜的是什么、实际拿哪些日文写法去 radiko 搜（canvas「多语言搜索」）。
 * 和 Kotlin 的 shared/.../search/QueryUnderstanding.kt、ProgramSearch.kt（SearchResults）是同一套规则，改的时候两边一起改。
 *
 * radiko 自己只认日文：汉字、假名读音（读音要一字不差）。交给它之前先换写，最多 4 个词一起搜：
 * 简称 / 通称 → 最佳匹配；中英韩常用词；简繁汉字 → 日文字形；英文常用词 ⇄ 片假名；平假名 ↔ 片假名；罗马字、韩文 → 片假名。
 * 不猜错别字、不做模糊匹配。
 */
export interface SearchPlan {
  /** 整理过的原文。 */
  original: string;
  /** 依次去搜的词，第一个是原文。 */
  keys: string[];
  /** 简称 / 通称命中时的日文搜索词。 */
  aliasKey: string | null;
  /** 按发音换写得到的词（罗马字、韩文、假名互换）。 */
  readingKeys: Set<string>;
}

const MAX_KEYS = 4;

/** 词典是普通对象：只认它自己的键（不然「constructor」之类会查到对象原型上的东西）。 */
const own = (record: Record<string, string>, key: string): string | undefined =>
  Object.prototype.hasOwnProperty.call(record, key) ? record[key] : undefined;

export function planSearch(raw: string): SearchPlan | null {
  const original = cleanQuery(raw);
  if (!original) return null;
  const folded = foldText(original);
  const rewrites: string[] = [];
  const reading: string[] = [];
  const add = (value: string | null | undefined, isReading = false) => {
    if (!value) return;
    if (!rewrites.includes(value)) rewrites.push(value);
    if (isReading && !reading.includes(value)) reading.push(value);
  };

  const alias = own(ALIASES, folded) ?? null;
  add(alias);
  add(own(GLOSSARY, folded));
  const han = toJapaneseHan(original);
  if (han !== original) add(han);
  add(englishToKatakana(original));
  add(katakanaToEnglish(original));
  if (isKanaOnly(original)) {
    const kata = toKatakana(original);
    if (kata !== original) add(kata, true);
    const hira = toHiragana(original);
    if (hira !== original) add(hira, true);
  }
  romajiReadings(original).forEach((it) => add(it, true));
  add(hangulToKatakana(original), true);

  const keys = [original, ...rewrites.filter((it) => it !== original)].slice(0, MAX_KEYS);
  return {
    original,
    keys,
    aliasKey: alias && keys.includes(alias) ? alias : null,
    readingKeys: new Set(reading.filter((it) => keys.includes(it))),
  };
}

/** 全角英数、全角空格 → 半角，空白合并，去掉首尾空白。 */
export function cleanQuery(text: string): string {
  let out = "";
  for (const c of text.trim()) {
    const code = c.charCodeAt(0);
    if (code >= 0xff01 && code <= 0xff5e) out += String.fromCharCode(code - 0xfee0);
    else if (c === "　") out += " ";
    else out += c;
  }
  return out.replace(/\s+/gu, " ").trim();
}

/** 比较用的折叠形式：小写、平假名 → 片假名、去掉空白和「・」（radiko 搜索也不看「・」）。 */
export function foldText(text: string): string {
  return toKatakana(cleanQuery(text).toLowerCase()).replace(/[\s・･·]+/gu, "");
}

/** 搜索词拆成几个词（radiko 把空格当「而且」）：每个词都折叠过。 */
export function queryWords(text: string): string[] {
  return cleanQuery(text).split(/[\s・･·]+/u).map(foldText).filter(Boolean);
}

/**
 * 英文的词逐个换成片假名（认不出的词照留，radiko 会按英文去对），至少换了一个才算；用空格连起来。
 * 认不出的长词试着拆成两个认得的词（songbook → song + book）。
 */
export function englishToKatakana(text: string): string | null {
  if (!/^[A-Za-z' -]+$/u.test(text)) return null;
  const words = text.toLowerCase().split(/[\s-]+/u).filter((word) => word.trim());
  let changed = false;
  const out = words.map((word) => {
    const kana = loanword(word);
    if (kana) changed = true;
    return kana ?? word;
  });
  return changed ? out.join(" ") : null;
}

function loanword(word: string): string | null {
  const whole = own(LOANWORDS, word);
  if (whole) return whole;
  for (let i = 2; i <= word.length - 2; i += 1) {
    const head = own(LOANWORDS, word.slice(0, i));
    const tail = own(LOANWORDS, word.slice(i));
    if (head && tail) return head + tail;
  }
  return null;
}

let reverseLoanwords: Map<string, string> | null = null;

function englishFor(katakana: string): string | undefined {
  if (!reverseLoanwords) {
    reverseLoanwords = new Map();
    for (const [english, kana] of Object.entries(LOANWORDS)) {
      if (!reverseLoanwords.has(kana)) reverseLoanwords.set(kana, english);
    }
  }
  return reverseLoanwords.get(katakana);
}

/**
 * 片假名写的英文名（マイ・ブルース・ライフ）→ 英文（my blues life）：用「・」或空格分开的词逐个换；
 * 连在一起写的，整段能拆成认得的词（每段至少两个字）才换。有一个词换不了就不换。
 */
export function katakanaToEnglish(text: string): string | null {
  if (!isKanaOnly(text)) return null;
  const words = toKatakana(text).split(/[\s・･·]+/u).filter(Boolean);
  if (words.length === 0) return null;
  const english: string[] = [];
  for (const word of words) {
    const converted = englishFor(word) ?? segmentKatakana(word);
    if (!converted) return null;
    english.push(converted);
  }
  return english.join(" ");
}

/** 把连写的片假名拆成认得的词（动态规划，每段至少两个字）。拆不开时为 null。 */
function segmentKatakana(word: string): string | null {
  const best: Array<string[] | null> = new Array(word.length + 1).fill(null);
  best[0] = [];
  for (let end = 2; end <= word.length; end += 1) {
    for (let start = 0; start <= end - 2; start += 1) {
      const before = best[start];
      if (!before) continue;
      const english = englishFor(word.slice(start, end));
      if (!english) continue;
      const candidate = [...before, english];
      const current = best[end];
      if (!current || candidate.length < current.length) best[end] = candidate;
    }
  }
  const result = best[word.length];
  return result && result.length >= 2 ? result.join(" ") : null;
}

let hanMap: Map<string, string> | null = null;

export function toJapaneseHan(text: string): string {
  if (!hanMap) {
    hanMap = new Map();
    for (let i = 0; i < HAN_FROM.length; i += 1) hanMap.set(HAN_FROM[i], HAN_TO[i]);
  }
  const map = hanMap;
  let out = "";
  for (const c of text) out += map.get(c) ?? c;
  return out;
}

export function toKatakana(text: string): string {
  return text.replace(/[ぁ-ゖ]/gu, (c) => String.fromCharCode(c.charCodeAt(0) + 0x60));
}

export function toHiragana(text: string): string {
  return text.replace(/[ァ-ヶ]/gu, (c) => String.fromCharCode(c.charCodeAt(0) - 0x60));
}

function isKanaOnly(text: string): boolean {
  return /[ぁ-ヿ]/u.test(text) && /^[ぁ-ヿー ・]+$/u.test(text);
}

/** 罗马字 → 片假名。只在整段都能拼出来、至少 3 个字母时才换；两个词时再试一次调换顺序（名在前姓在后）。 */
export function romajiReadings(text: string): string[] {
  const normalized = text
    .toLowerCase()
    .replace(/ā/gu, "aa")
    .replace(/ī/gu, "ii")
    .replace(/ū/gu, "uu")
    .replace(/ē/gu, "ee")
    .replace(/ō/gu, "ou")
    .replace(/ction/gu, "kushon")
    .replace(/tion/gu, "shon");
  if (!/^[a-z' -]+$/u.test(normalized) || normalized.replace(/[^a-z]/gu, "").length < 3) return [];
  const words = normalized.split(/[ -]/u).filter((it) => it.trim());
  const orders = words.length === 2 ? [words, [...words].reverse()] : [words];
  const out: string[] = [];
  for (const order of orders) {
    const kana = romajiToKatakana(order.join(""));
    if (kana && !out.includes(kana)) out.push(kana);
  }
  return out;
}

export function romajiToKatakana(romaji: string): string | null {
  const s = romaji.toLowerCase();
  let out = "";
  let i = 0;
  while (i < s.length) {
    const c = s[i];
    if (c === "'") {
      i += 1;
      continue;
    }
    // 促音：同一个辅音连写（kk、tt、tch）
    if (i + 1 < s.length && c === s[i + 1] && !"aeioun".includes(c)) {
      out += "ッ";
      i += 1;
      continue;
    }
    if (c === "t" && s.startsWith("tch", i)) {
      out += "ッ";
      i += 1;
      continue;
    }
    // 拨音
    if (c === "n") {
      const next = s[i + 1];
      if (next === undefined || next === "'" || (!"aeiouy".includes(next) && next !== "n")) {
        out += "ン";
        i += 1;
        continue;
      }
      const after = s[i + 2];
      if (next === "n" && (after === undefined || !"aeiouy".includes(after))) {
        out += "ン";
        i += 2;
        continue;
      }
    }
    let matched: [string, number] | null = null;
    for (let len = 4; len >= 1; len -= 1) {
      if (i + len > s.length) continue;
      const kana = ROMAJI.get(s.slice(i, i + len));
      if (kana) {
        matched = [kana, len];
        break;
      }
    }
    if (!matched) return null;
    out += matched[0];
    i += matched[1];
  }
  return out || null;
}

const HANGUL_LEAD = ["k", "k", "n", "t", "t", "r", "m", "b", "p", "s", "ss", "", "j", "jj", "ch", "k", "t", "p", "h"];
const HANGUL_VOWEL = ["a", "e", "ya", "ye", "o", "e", "yo", "ye", "o", "wa", "we", "we", "yo", "u", "wo", "we", "wi", "yu", "u", "i", "i"];

/** 韩文写的日文名字、词 → 片假名（按发音；长音会丢，所以只是多试一种写法）。 */
export function hangulToKatakana(text: string): string | null {
  if (!/[가-힣]/u.test(text) || !/^[가-힣 ]+$/u.test(text)) return null;
  let out = "";
  for (const c of text) {
    if (c === " ") continue;
    const s = c.charCodeAt(0) - 0xac00;
    const lead = Math.floor(s / 588);
    const vowel = Math.floor((s % 588) / 28);
    const tail = s % 28;
    const initial = HANGUL_LEAD[lead];
    let syllable: string;
    if (vowel === 18 && (initial === "s" || initial === "ss")) syllable = "su";
    else if (vowel === 18 && (initial === "ch" || initial === "jj")) syllable = "tsu";
    else if (vowel === 18 && initial === "j") syllable = "zu";
    else if (vowel === 18 && initial === "p") syllable = "fu";
    else if (vowel === 18) syllable = `${initial}u`;
    else syllable = initial + HANGUL_VOWEL[vowel];
    const kana = romajiToKatakana(syllable.replace("ss", "s").replace("jj", "ts"));
    if (!kana) return null;
    out += kana;
    if (tail === 4 || tail === 21 || tail === 16) out += "ン";
    else if ([1, 7, 17, 19, 20].includes(tail)) out += "ッ";
    else if (tail === 8) out += "ル";
  }
  return out;
}

const ROMAJI: Map<string, string> = (() => {
  const map = new Map<string, string>();
  const rows: Record<string, string[]> = {
    "": ["ア", "イ", "ウ", "エ", "オ"],
    k: ["カ", "キ", "ク", "ケ", "コ"],
    g: ["ガ", "ギ", "グ", "ゲ", "ゴ"],
    s: ["サ", "シ", "ス", "セ", "ソ"],
    z: ["ザ", "ジ", "ズ", "ゼ", "ゾ"],
    t: ["タ", "チ", "ツ", "テ", "ト"],
    d: ["ダ", "ヂ", "ヅ", "デ", "ド"],
    n: ["ナ", "ニ", "ヌ", "ネ", "ノ"],
    h: ["ハ", "ヒ", "フ", "ヘ", "ホ"],
    b: ["バ", "ビ", "ブ", "ベ", "ボ"],
    p: ["パ", "ピ", "プ", "ペ", "ポ"],
    m: ["マ", "ミ", "ム", "メ", "モ"],
    r: ["ラ", "リ", "ル", "レ", "ロ"],
    l: ["ラ", "リ", "ル", "レ", "ロ"],
  };
  for (const [consonant, kana] of Object.entries(rows)) {
    [..."aiueo"].forEach((v, index) => map.set(consonant + v, kana[index]));
  }
  const yoon: Record<string, string> = {
    ky: "キ", gy: "ギ", sh: "シ", sy: "シ", j: "ジ", jy: "ジ", zy: "ジ", ch: "チ", ty: "チ", cy: "チ",
    ny: "ニ", hy: "ヒ", by: "ビ", py: "ピ", my: "ミ", ry: "リ", ly: "リ", dy: "ヂ",
  };
  for (const [head, base] of Object.entries(yoon)) {
    map.set(`${head}a`, `${base}ャ`);
    map.set(`${head}u`, `${base}ュ`);
    map.set(`${head}o`, `${base}ョ`);
    if (head === "sh" || head === "j" || head === "ch") map.set(`${head}e`, `${base}ェ`);
  }
  const extra: Record<string, string> = {
    shi: "シ", chi: "チ", tsu: "ツ", ji: "ジ", fu: "フ", ya: "ヤ", yu: "ユ", yo: "ヨ", wa: "ワ", wo: "ヲ",
    we: "ウェ", wi: "ウィ", fa: "ファ", fi: "フィ", fe: "フェ", fo: "フォ", va: "ヴァ", vi: "ヴィ", vu: "ヴ",
    ve: "ヴェ", vo: "ヴォ", ti: "チ", tu: "ツ", si: "シ", zi: "ジ", hu: "フ", di: "ディ", du: "ドゥ",
    ye: "イェ", "-": "ー", c: "ク", x: "クス", q: "ク", v: "ヴ",
  };
  for (const [key, value] of Object.entries(extra)) map.set(key, value);
  return map;
})();

// ───────────────────────── radiko 的搜索结果 ─────────────────────────

export type HitStatus = "past" | "now" | "future";

/** radiko 节目搜索的一条结果。时间是东京时间的 yyyyMMddHHmmss。 */
export interface SearchHit {
  stationId: string;
  title: string;
  performer: string;
  startAt: string;
  endAt: string;
  status: HitStatus;
  imageUrl: string | null;
  /** radiko 允许回听（ts_in_ng = 0）。 */
  timefreeAvailable: boolean;
}

/** 回听人气排行的一档。 */
export interface PopularProgram {
  stationId: string;
  title: string;
  performer: string;
  startAt: string;
  endAt: string;
  imageUrl: string | null;
}

export const hitKey = (hit: { stationId: string; startAt: string }) => `${hit.stationId}@${hit.startAt}`;

const str = (value: unknown) => (typeof value === "string" ? value : value == null ? "" : String(value));
/** 「2026-11-25 03:00:00」→「20261125030000」。 */
const compact = (value: unknown) => {
  const digits = str(value).replace(/\D/gu, "");
  return digits.length === 14 ? digits : null;
};

export function parseSearchHits(json: unknown): SearchHit[] {
  const data = (json as { data?: unknown } | null)?.data;
  if (!Array.isArray(data)) return [];
  const out: SearchHit[] = [];
  for (const item of data as Record<string, unknown>[]) {
    if (!item || typeof item !== "object") continue;
    const startAt = compact(item.start_time);
    const endAt = compact(item.end_time);
    const stationId = str(item.station_id);
    if (!startAt || !endAt || !stationId) continue;
    const status = str(item.status);
    out.push({
      stationId,
      title: str(item.title).trim(),
      performer: str(item.performer).trim(),
      startAt,
      endAt,
      status: status === "now" ? "now" : status === "future" ? "future" : "past",
      imageUrl: str(item.img).trim() || null,
      timefreeAvailable: Number(item.ts_in_ng ?? 0) === 0,
    });
  }
  return out;
}

export function parsePopular(json: unknown): PopularProgram[] {
  const root = json as Record<string, unknown> | null;
  if (!root || typeof root !== "object") return [];
  const seen = new Set<string>();
  const out: PopularProgram[] = [];
  for (const name of ["popular_program_card", "popular_program_list_inside"]) {
    const list = root[name];
    if (!Array.isArray(list)) continue;
    for (const item of list as Record<string, unknown>[]) {
      const stationId = str(item?.station_id);
      const ft = str(item?.ft);
      if (!stationId || !ft || seen.has(`${stationId}@${ft}`)) continue;
      seen.add(`${stationId}@${ft}`);
      out.push({
        stationId,
        title: str(item.title).trim(),
        performer: str(item.pfm).trim(),
        startAt: ft,
        endAt: str(item.to),
        imageUrl: str(item.img).trim() || null,
      });
    }
  }
  return out;
}

/** 搜索结果里的一档节目；几个台同时播的同一档（网络联播）合在一起。 */
/**
 * 搜索结果里的一档节目；几个台同时播的同一档（网络联播）合在一起。
 * 同一个节目在别的日子、时间的播出（同一段里）收在 otherAirings：界面上只占一行，「还有 N 次播出」点开。
 */
export interface SearchGroup {
  hit: SearchHit;
  /** 同时在播的其他台。 */
  alsoOn: string[];
  /** 同一个节目的其他几次播出（按这一段的顺序：将播出由近到远，回听由新到旧）。 */
  otherAirings?: SearchGroup[];
}

export interface SearchOutcome {
  /** 换过写法时，界面上写「按 understood 搜索」。 */
  understood: string | null;
  /** 简称 / 通称命中的那档节目（最佳匹配）。 */
  best: SearchGroup | null;
  now: SearchGroup[];
  upcoming: SearchGroup[];
  past: SearchGroup[];
  /** 只在节目介绍里提到的：界面上折成一行。 */
  mentions: SearchGroup[];
}

export const isEmptyOutcome = (o: SearchOutcome) =>
  !o.best && !o.now.length && !o.upcoming.length && !o.past.length && !o.mentions.length;

/** 原文自己在节目名、主持人里命中这么多档时，就不再用换写的结果。 */
const ENOUGH_DIRECT_HITS = 3;
/** 按读音搜到时认名字用的：太常见的词不能当「名字」。 */
const GENERIC = new Set(["ラジオ", "ニュース", "スペシャル", "ミュージック", "music", "radio", "news"]);

/** 节目名 + 主持人里按字面对得上这个词：几个词（radiko 把空格当「而且」）都要在，不看「・」和大小写。 */
const matches = (hit: SearchHit, key: string) => {
  const words = queryWords(key);
  if (words.length === 0) return false;
  const text = foldText(`${hit.title} ${hit.performer}`);
  return words.every((word) => text.includes(word));
};

export function combineResults(
  plan: SearchPlan,
  resultsByKey: Map<string, SearchHit[]>,
  preferredStations: Set<string> = new Set(),
): SearchOutcome {
  const hitsFor = (key: string) => resultsByKey.get(key) ?? [];
  const literal = (key: string) => hitsFor(key).some((hit) => matches(hit, key));
  const originalDirect = hitsFor(plan.original).filter((hit) => matches(hit, plan.original)).length;
  const useRewrites = originalDirect < ENOUGH_DIRECT_HITS;
  // 按字面搜的词（原文、简称、常用词、简繁换写、外来语）自己有命中时，按读音换写的词（罗马字、韩文、假名互换）就不用了：
  // 它们只是什么都没对上时的后备，不然「ANN」会被「アン」带出一堆不相干的节目。
  const textKeys = (useRewrites ? plan.keys : [plan.original, ...(plan.aliasKey ? [plan.aliasKey] : [])]).filter(
    (key) => !plan.readingKeys.has(key),
  );
  const textDirect = textKeys.some((key) => hitsFor(key).some((hit) => textKeys.some((other) => matches(hit, other))));
  const usedKeys = !useRewrites || textDirect ? textKeys : plan.keys;

  const merged = new Map<string, SearchHit>();
  usedKeys.forEach((key) => hitsFor(key).forEach((hit) => {
    if (!merged.has(hitKey(hit))) merged.set(hitKey(hit), hit);
  }));
  const all = [...merged.values()];

  // 没有一个词按字面对上：radiko 是按读音（或者介绍里的字）搜到的。先认出「实际是谁」：
  // 换写出来的假名本身就在节目名里时就是它（sakanaction → サカナクション）；否则看前几条里反复出现的主持人或名字
  // （かどまつ → 角松敏生、やましたたつろう → 山下達郎）。
  let surface: string | null = null;
  if (useRewrites && !textDirect) {
    surface = [...plan.readingKeys].find(literal) ?? null;
    for (const key of usedKeys) {
      if (surface) break;
      if (hitsFor(key).length > 0 && !literal(key)) surface = recognizeName(hitsFor(key));
    }
  }
  // 认不出是谁时宁可全部列出来，也不把结果都折进「只在介绍里提到」。
  const showAll = useRewrites && !textDirect && surface == null;
  const directKeys = [...textKeys, ...(surface ? [surface] : [])];
  const direct: SearchHit[] = [];
  const mentions: SearchHit[] = [];
  all.forEach((hit) => (showAll || directKeys.some((key) => matches(hit, key)) ? direct : mentions).push(hit));

  // 「按 … 搜索」：认出来的名字，或者第一个自己有命中的换写（简称不算，它有「最佳匹配」卡片说明）。
  let understood: string | null = surface;
  if (understood == null && useRewrites) {
    understood = plan.keys.slice(1).find((key) => key !== plan.aliasKey && !plan.readingKeys.has(key) && literal(key)) ?? null;
  }
  if (understood === plan.original) understood = null;

  const groups = groupHits(direct, preferredStations);
  let best: SearchGroup | null = null;
  if (plan.aliasKey) {
    const aliasWords = queryWords(plan.aliasKey);
    const candidates = groups.filter((group) => {
      const title = foldText(group.hit.title);
      return aliasWords.every((word) => title.includes(word));
    });
    best = candidates.find((group) => group.hit.status !== "past") ?? candidates[0] ?? null;
  }
  const byStartAsc = (a: SearchGroup, b: SearchGroup) => a.hit.startAt.localeCompare(b.hit.startAt);
  // 排序用的词：认出来的名字、换写、原文。节目名打头就是它的排最前，其次节目名里有它的，最后是只有主持人对上的。
  const rankKeys = [...(understood ? [understood] : []), ...(surface ? [surface] : []), ...textKeys];
  const byRank = (list: SearchGroup[]) =>
    list
      .map((group, index) => ({ group, index, rank: titleRank(group.hit.title, rankKeys) }))
      .sort((a, b) => a.rank - b.rank || a.index - b.index)
      .map((item) => item.group);
  return {
    understood,
    best,
    now: byRank(collapseAirings(groups.filter((group) => group.hit.status === "now"))),
    upcoming: byRank(collapseAirings(groups.filter((group) => group.hit.status === "future").sort(byStartAsc))),
    past: byRank(collapseAirings(groups.filter((group) => group.hit.status === "past").sort((a, b) => byStartAsc(b, a)), true)),
    mentions: collapseAirings(groupHits(mentions, preferredStations).sort((a, b) => byStartAsc(b, a))),
  };
}

/**
 * 同一个节目（seriesKey 一样）的几次播出合成一行：第一次出现的那次当代表，其余的收进 otherAirings。
 * preferReplayable：回听那一段优先拿还能回听的那次当代表（最新的一次正好不能回听时，不让整行显示「不能回听」）。
 */
export function collapseAirings(groups: SearchGroup[], preferReplayable = false): SearchGroup[] {
  const bySeries = new Map<string, SearchGroup[]>();
  for (const group of groups) {
    const key = seriesKey(group.hit.title);
    const list = bySeries.get(key);
    if (list) list.push(group);
    else bySeries.set(key, [group]);
  }
  return [...bySeries.values()].map((airings) => {
    const lead = (preferReplayable ? airings.find((group) => group.hit.timefreeAvailable) : undefined) ?? airings[0];
    return { ...lead, otherAirings: airings.filter((group) => group !== lead) };
  });
}

const TRAILING_PART =
  /(\([^()]*\)|【[^【】]*】|\[[^[\]]*\]|<[^<>]*>|〈[^〈〉]*〉|-[^-]*-|hour\.?\d+|part\.?\d+|vol\.?\d+|ep\.?\d+|#\d+|第\d+回|\d+時[〜~-]\d+時|\d+時台)$/u;

/**
 * 认「同一个节目」用的名字：折叠后去掉结尾的分期标记——括号里的（(1)、【再】）、「-KOREAN-」、Hour.2、#5、第3回、
 * 「22時～23時」「13時台」。去完太短（不到两个字）就用原来的名字。
 */
export function seriesKey(title: string): string {
  const full = foldText(title);
  let key = full;
  for (;;) {
    const next = key.replace(TRAILING_PART, "");
    if (next === key) break;
    key = next;
  }
  return key.length >= 2 ? key : full;
}

/** 0：节目名打头就是这个词；1：节目名里有；2：只有主持人对上。 */
export function titleRank(title: string, keys: string[]): number {
  const folded = foldText(title);
  const wordLists = keys.map(queryWords).filter((words) => words.length > 0);
  if (wordLists.some((words) => folded.startsWith(words.join("")) || folded.startsWith(words[0]))) return 0;
  if (wordLists.some((words) => words.every((word) => folded.includes(word)))) return 1;
  return 2;
}

/**
 * 按读音搜到的几条结果「实际是谁」。按不同的节目算（同一档在几个台、几天播出只算一次，
 * 不然 NHK 全国各台都播的那一档会让它的主持人看起来像答案）：
 * 1. 前 5 档里的主持人名字，在至少两档的节目名或主持人里出现过的（出现最多的那个）；
 * 2. 否则最靠前的两档共有的最长一段：要么有汉字，要么至少 3 个字，而且不是太常见的词。
 * 只有一档时不猜（结果照样直接列出来）。
 */
export function recognizeName(allHits: SearchHit[]): string | null {
  const seen = new Set<string>();
  const hits = allHits.filter((hit) => {
    const title = foldText(hit.title);
    if (seen.has(title)) return false;
    seen.add(title);
    return true;
  });
  const top = hits.slice(0, 5);
  const texts = top.map((hit) => foldText(`${hit.title} ${hit.performer}`));
  let bestName: string | null = null;
  let bestCount = 1;
  for (const name of [...new Set(top.flatMap((hit) => performerNames(hit.performer)))]) {
    const folded = foldText(name);
    const count = texts.filter((text) => text.includes(folded)).length;
    if (count > bestCount) {
      bestName = name;
      bestCount = count;
    }
  }
  if (bestName) return bestName;
  if (hits.length < 2) return null;
  const a = `${hits[0].title} ${hits[0].performer}`;
  const b = `${hits[1].title} ${hits[1].performer}`;
  let best = "";
  for (let i = 0; i < a.length; i += 1) {
    for (let j = i + best.length + 1; j <= a.length; j += 1) {
      const piece = a.slice(i, j);
      if (!piece.trim() || !b.includes(piece)) break;
      if (piece.length > best.length) best = piece;
    }
  }
  const name = best.trim().replace(/^[・　/／()（）!！]+|[・　/／()（）!！]+$/gu, "");
  const hasKanji = /[一-鿿]/u.test(name);
  if (!((hasKanji && name.length >= 2) || name.length >= 3)) return null;
  return GENERIC.has(name.toLowerCase()) ? null : name;
}

/** 主持人一栏拆成一个个名字（「山下達郎 / 竹内まりや」「福永博之、内田まさみ」），去掉括号里的说明。 */
function performerNames(performer: string): string[] {
  return performer
    .split(/[/／、,，;；]/u)
    .map((name) => name.replace(/[（(][^）)]*[）)]/gu, "").trim())
    .filter((name) => name.length >= 2 && !GENERIC.has(name.toLowerCase()));
}

/** 同一时间、同一个主持人（或者节目名互相包含）的几条合成一档，优先显示正在浏览的地区里的台。 */
export function groupHits(hits: SearchHit[], preferredStations: Set<string>): SearchGroup[] {
  const groups: SearchHit[][] = [];
  for (const hit of hits) {
    const same = groups.find((list) => {
      const first = list[0];
      if (first.startAt !== hit.startAt || first.endAt !== hit.endAt) return false;
      if (first.performer.trim() && foldText(first.performer) === foldText(hit.performer)) return true;
      const t = foldText(first.title);
      const h = foldText(hit.title);
      return t.includes(h) || h.includes(t);
    });
    if (same) same.push(hit);
    else groups.push([hit]);
  }
  return groups.map((list) => {
    const lead = list.find((hit) => preferredStations.has(hit.stationId)) ?? list[0];
    return { hit: lead, alsoOn: list.filter((hit) => hit !== lead).map((hit) => hit.stationId) };
  });
}
