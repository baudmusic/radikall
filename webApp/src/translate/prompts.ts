import type { LanguageCode } from "../types";

/**
 * 翻译页面文字的两种格式，都是忠实、完整地译，不概括、不缩短；版面放不放得下由页面自己折叠。
 * part：时间轴的一段，「标题｜摘要」；text：节目介绍、人物简介这些，一行一段。
 */
export type TextFormat = "part" | "text";

/** 译成什么；null 是不用翻（界面就是日文）。 */
const TARGET: Record<LanguageCode, string | null> = {
  "zh-CN": "简体中文",
  "zh-TW": "繁體中文（台灣用語）",
  en: "English",
  ko: "한국어",
  ja: null,
};

export const translationTarget = (language: LanguageCode): string | null => TARGET[language] ?? null;

/** 一次请求最多几条、原文最多多少字：长的分几次发，前面的先出来。 */
export const BATCH: Record<TextFormat, { items: number; chars: number }> = {
  part: { items: 10, chars: 1_500 },
  text: { items: 40, chars: 1_200 },
};

const RULES = [
  "忠实、完整地译出原文的意思：不概括，不省略，也不要加原文没有的内容。你知道但原文没写的（作品、经历、奖项）一律不写。",
  "译文要自然流畅，像本来就用这种语言写的，不要逐字硬译。",
  "日本人的名字、艺名、团体名、曲名保留日文原文，汉字也不改写；作品名用《》，没有通行译名的保留原文。",
];

export function buildPrompt(format: TextFormat, language: LanguageCode, context: string, sources: readonly string[]): string {
  const target = TARGET[language];
  if (target == null) return "";
  const about = context === "" ? "" : `「${context}」`;
  const [intro, shape] = format === "part"
    ? [`下面是日本电台节目${about}各段内容的标题和摘要，译成${target}。`, "没有摘要的，摘要写「-」。每段输出一行，编号和原文一致，格式：[编号] 标题｜摘要"]
    : [`下面是日本电台网站上${about}的介绍，每行一段，译成${target}。`, "逐行翻译，不合并。每行输出一行，编号和原文一致，格式：[编号] 译文"];
  return (
    `${intro}\n规则：\n${[...RULES, shape].map((rule, index) => `${index + 1}. ${rule}`).join("\n")}\n\n` +
    sources.map((source, index) => `[${index + 1}] ${source.replace(/\s+/gu, " ")}`).join("\n")
  );
}

export function maxTokens(sources: readonly string[]): number {
  return 300 + Math.ceil(sources.reduce((sum, source) => sum + source.length, 0) * 2);
}

/** 从（可能还没收完的）输出里取已经完整的行。 */
export function parseLines(content: string, count: number, complete: boolean): Map<number, string> {
  const result = new Map<number, string>();
  const lines = content.split(/\r?\n/u);
  if (!complete) lines.pop();
  for (const line of lines) {
    const match = line.match(/^\s*[[【]?(\d{1,3})[\]】.、:：]\s*(.+?)\s*$/u);
    if (match == null) continue;
    const n = Number(match[1]);
    if (n >= 1 && n <= count && !result.has(n)) result.set(n, match[2]);
  }
  return result;
}

const plain = (text: string): string => text.normalize("NFKC").toLowerCase().replace(/[\s・·'’"“”!！?？.,、。&＆\-‐–—~〜～:：/／()（）]+/gu, "");

/**
 * 译文里有没有原文没有的东西，或者根本没翻；这样的译文不用。
 * 假名、三位以上的数字、作品名里的英文按规则都是照抄原文的，在原文里找不到就是编的（「角松敏生」的简介只有出身地，却译出了一首别人的歌）。
 */
export function invented(source: string, text: string): boolean {
  const known = plain(source);
  const given = text.normalize("NFKC");
  if ((given.match(/[ぁ-ゖァ-ヺー]{2,}/gu) ?? []).some((word) => !known.includes(plain(word)))) return true;
  // 原文写「75年」，译成「1975 年」不算。
  if ((given.match(/\d{3,}/gu) ?? []).some((number) => !known.includes(number) && !(number.length === 4 && known.includes(`${number.slice(2)}年`)))) return true;
  // 作品名：英文的一定要在原文里；原文是片假名、译成英文的没法比，放过。
  const titles = [...given.matchAll(/《([^》]+)》/gu)].map((match) => match[1]).filter((title) => /[A-Za-z]{2}/u.test(title));
  if (titles.some((title) => !known.includes(plain(title))) && !/[ァ-ヺー]{4}/u.test(source.normalize("NFKC"))) return true;
  // 书名号外面还有日文的助词、动词：没翻。
  return /を|です|ます|した|する|ました/u.test(given.replace(/[「『《【“][^」』》】”]*[」』》】”]/gu, ""));
}
