/**
 * 把章节的标题和摘要译成界面语言，用字幕那把 key（硅基流动的 DeepSeek，或「高级」里的自定义翻译）。
 * 一档节目一两次请求，约一分钱；译文只留在内存里。
 */
import type { LanguageCode } from "../types";
import type { Provider } from "../subtitles/providers";
import { recordChat } from "../subtitles/usage";
import type { Chapter } from "./radikoContent";

export interface ChapterText {
  title: string;
  summary: string;
}

const TARGET: Record<LanguageCode, string | null> = {
  "zh-CN": "简体中文",
  "zh-TW": "繁體中文（台灣用語）",
  en: "English",
  ko: "한국어",
  ja: null,
};

/** 一次最多译这么多段：三小时的 FM 节目有四五十段，分几次发，先出来的先显示。 */
const BATCH = 14;

/** 路况、新闻这几类的标题每次都一样，直接用界面文案，不花钱翻。 */
export const needsTranslation = (chapter: Chapter): boolean => chapter.kind !== "music" && chapter.kind !== "news" && chapter.kind !== "traffic";

export function translationTarget(language: LanguageCode): string | null {
  return TARGET[language];
}

function buildPrompt(programTitle: string, target: string, chapters: readonly Chapter[]): string {
  return (
    `下面是日本电台节目「${programTitle}」各段内容的标题和摘要。译成自然、简洁的${target}，给听众当目录看。\n` +
    `规则：\n` +
    `1. 日本人的名字、艺名、团体名、曲名保留日文原文；作品名用《》，没有通行译名的保留原文。\n` +
    `2. 标题像目录，短而具体，不超过 20 个字，不要句号；摘要一到两句，不超过 60 个字，直接说聊了什么，不要写「本段」「介绍了」这类套话。\n` +
    `3. 不要加原文没有的内容。没有摘要的，摘要写「-」。\n` +
    `每段输出一行，格式：[编号] 标题｜摘要\n\n` +
    chapters.map((chapter, index) => `[${index + 1}] ${chapter.title}｜${chapter.summary.replace(/\s+/gu, " ") || "-"}`).join("\n")
  );
}

/** 从（可能还没收完的）输出里取已经完整的行。 */
export function parseChapterLines(content: string, count: number, complete: boolean): Map<number, ChapterText> {
  const result = new Map<number, ChapterText>();
  const lines = content.split(/\r?\n/u);
  if (!complete) lines.pop();
  for (const line of lines) {
    const match = line.match(/^\s*[[【]?(\d{1,2})[\]】.、:：]\s*(.+?)\s*[｜|]\s*(.*)$/u);
    if (match == null) continue;
    const n = Number(match[1]);
    if (n < 1 || n > count || result.has(n)) continue;
    const summary = match[3].trim();
    result.set(n, { title: match[2].trim(), summary: /^[-－—–]?$/u.test(summary) ? "" : summary });
  }
  return result;
}

/** 译出来一段就回调一段。出错时抛出（调用方保留日文）。 */
export async function translateChapters(
  provider: Provider,
  programTitle: string,
  language: LanguageCode,
  chapters: readonly Chapter[],
  onText: (texts: ReadonlyMap<string, ChapterText>) => void,
  signal: AbortSignal,
): Promise<void> {
  const target = translationTarget(language);
  if (target == null) return;
  // 请求代码和字幕引擎共用，单独一个 chunk。
  const { streamChat } = await import("../subtitles/engine/siliconflow");
  const texts = new Map<string, ChapterText>();
  const todo = chapters.filter(needsTranslation);
  for (let from = 0; from < todo.length; from += BATCH) {
    const batch = todo.slice(from, from + BATCH);
    const apply = (content: string, complete: boolean) => {
      let changed = false;
      for (const [n, text] of parseChapterLines(content, batch.length, complete)) {
        const id = batch[n - 1].id;
        if (!texts.has(id)) {
          texts.set(id, text);
          changed = true;
        }
      }
      if (changed) onText(new Map(texts));
    };
    const result = await streamChat(provider, buildPrompt(programTitle, target, batch), 200 + batch.length * 160, (content) => apply(content, false), signal);
    recordChat(provider.custom, result.usage);
    apply(result.content, true);
  }
}
