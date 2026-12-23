import type { LanguageCode } from "../types";

/**
 * 翻译页面文字的几种格式。除了 full（读全文），都只写要点：译文放在原文的位置，只能更短，不能把页面撑长。
 * part：时间轴的一段，「标题｜摘要」；about：节目详情；bio：人物简介；line：每一期一句话；full：逐行全译。
 */
export type TextFormat = "part" | "about" | "bio" | "line" | "full";

/** 译成什么；null 是不用翻（界面就是日文）。 */
const TARGET: Record<LanguageCode, string | null> = {
  "zh-CN": "简体中文",
  "zh-TW": "繁體中文（台灣用語）",
  en: "English",
  ko: "한국어",
  ja: null,
};

export const translationTarget = (language: LanguageCode): string | null => TARGET[language] ?? null;

/** 各种要点最多多少个字：按手机上的行数定（标题 1 行、摘要 2 行、详情 3 行）。 */
const LIMITS: Record<Exclude<LanguageCode, "ja">, { title: string; summary: string; about: string; bio: string; line: string }> = {
  "zh-CN": { title: "14 个字", summary: "38 个字", about: "60 个字", bio: "50 个字", line: "18 个字" },
  "zh-TW": { title: "14 個字", summary: "38 個字", about: "60 個字", bio: "50 個字", line: "18 個字" },
  en: { title: "38 characters", summary: "85 characters", about: "140 characters", bio: "120 characters", line: "40 characters" },
  ko: { title: "18자", summary: "50자", about: "80자", bio: "70자", line: "24자" },
};

/** 一次请求最多几条、原文最多多少字。 */
export const BATCH: Record<TextFormat, { items: number; chars: number }> = {
  part: { items: 14, chars: 4_000 },
  about: { items: 1, chars: 4_000 },
  bio: { items: 1, chars: 4_000 },
  line: { items: 10, chars: 6_000 },
  full: { items: 40, chars: 1_200 },
};

/** 只写要点的，原文读到这么多字就够了。 */
const READ_CHARS: Record<TextFormat, number> = { part: 600, about: 1_500, bio: 1_500, line: 500, full: Infinity };

const NAMES = "日本人的名字、艺名、团体名、曲名保留日文原文；作品名用《》，没有通行译名的保留原文。";
const FACTS = "不要加原文没有的内容，拿不准的不写。";

export function buildPrompt(format: TextFormat, language: LanguageCode, context: string, sources: readonly string[]): string {
  const target = TARGET[language];
  if (target == null || language === "ja") return "";
  const limit = LIMITS[language];
  const about = context === "" ? "" : `「${context}」`;
  const [intro, rules, shape] = ((): [string, string[], string] => {
    switch (format) {
      case "part":
        return [
          `下面是日本电台节目${about}各段内容的标题和摘要。用${target}写成目录，让听众一眼看懂每一段聊什么。`,
          [
            NAMES,
            `标题最多 ${limit.title}，短而具体，不要句号。`,
            `摘要最多 ${limit.summary}，只写要点，不要逐句翻译；标题里说过的不重复，不要写「本段」「介绍了」这类套话。`,
            "每段是谁在说，旁边已经写了：标题和摘要都省略主语，不写「某某出演」「某某谈」，直接写聊的内容。",
            `${FACTS}没有摘要的，摘要写「-」。`,
          ],
          "每段输出一行，格式：[编号] 标题｜摘要",
        ];
      case "about":
        return [
          `下面是日本电台节目${about}的介绍。用${target}写出要点，给正在收听的人看。`,
          [NAMES, `最多 ${limit.about}，一到三句，说清讲什么、谁来。`, "网址、投稿方式、社交账号、赠品、赞助商都不写。", FACTS],
          "输出一行，格式：[1] 要点",
        ];
      case "bio":
        return [
          `下面是日本电台出演者${about}的简介。用${target}写出要点。`,
          [NAMES, `最多 ${limit.bio}，一到两句：是做什么的、代表作或最出名的事。`, "不要重复名字，不写出生日期、事务所、网址。", FACTS],
          "输出一行，格式：[1] 要点",
        ];
      case "line":
        return [
          `下面是日本电台节目${about}每一期的介绍。用${target}给每一期写一句话，让人决定要不要听。`,
          [NAMES, `每句最多 ${limit.line}，说这一期聊什么、有什么看点，不要句号。嘉宾的名字已经写在旁边，不要重复。`, "不写日期、节目名、网址、投稿方式、赠品。看不出这一期讲什么的，写「-」。", FACTS],
          "每期输出一行，格式：[编号] 一句话",
        ];
      default:
        return [
          `下面是日本电台${about}的介绍，每行一段。把每一行完整译成自然的${target}。`,
          [NAMES, "逐行翻译，不合并、不省略。", FACTS],
          "每行输出一行，编号和原文一致，格式：[编号] 译文",
        ];
    }
  })();
  return (
    `${intro}\n规则：\n${rules.map((rule, index) => `${index + 1}. ${rule}`).join("\n")}\n${shape}\n\n` +
    sources.map((source, index) => `[${index + 1}] ${source.replace(/\s+/gu, " ").slice(0, READ_CHARS[format])}`).join("\n")
  );
}

export function maxTokens(format: TextFormat, sources: readonly string[]): number {
  if (format === "full") return 300 + Math.ceil(sources.reduce((sum, source) => sum + source.length, 0) * 2);
  return 200 + sources.length * (format === "part" ? 140 : 160);
}

/** 从（可能还没收完的）输出里取已经完整的行；写「-」的是没有内容可说，记成空的。 */
export function parseLines(content: string, count: number, complete: boolean): Map<number, string> {
  const result = new Map<number, string>();
  const lines = content.split(/\r?\n/u);
  if (!complete) lines.pop();
  for (const line of lines) {
    const match = line.match(/^\s*[[【]?(\d{1,3})[\]】.、:：]\s*(.+?)\s*$/u);
    if (match == null) continue;
    const n = Number(match[1]);
    if (n < 1 || n > count || result.has(n)) continue;
    result.set(n, /^[-－—–]$/u.test(match[2]) ? "" : match[2]);
  }
  return result;
}
