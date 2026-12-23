import type { ProgramEntry } from "../types";

/** 一次播出的文字：简介（两段 HTML）和网站。 */
export type ProgramText = Pick<ProgramEntry, "description" | "info" | "url">;

/**
 * 节目简介（radiko 的 desc / info 是 HTML）整理成纯文本段落。
 * 去掉脚本和样式、把换行类标签换成换行；只剩「番組Webサイト：URL」这种导航行的整行丢掉，网站另有按钮。
 */
export function programDescriptionBlocks(program: Pick<ProgramText, "description" | "info"> | null | undefined): string[] {
  if (program == null) {
    return [];
  }
  return [program.description, program.info]
    .filter((value): value is string => value != null && value.trim().length > 0)
    .map(stripHtml)
    .filter((value) => value.length > 0);
}

/** 只写着账号、话题、投稿表单、网站的短行：另有按钮（programLinks.ts），不当正文。 */
const LINK_LINE = /(?:ハッシュタグ|アカウント|フォーム|メールアドレス|Webサイト|ホームページ|番組HP|番組サイト)/iu;
/** 另起一段的记号。 */
const NEW_PARAGRAPH = /^[■□◆◇●○◎★☆▼▽▲△♪※・►▶＜<【[〈《(（*＊\-―—⇒→◯〇\d]/u;

/** 简介按段落：radiko 的文字常在句子中间手动换行，接回一段；只剩账号、投稿的行去掉。 */
export function programParagraphs(program: Pick<ProgramText, "description" | "info"> | null | undefined): string[] {
  const paragraphs: string[] = [];
  let joinable = false;
  for (const line of programDescriptionBlocks(program).flatMap((block) => block.split("\n"))) {
    if (LINK_LINE.test(line) && line.length <= 50) {
      joinable = false;
      continue;
    }
    if (joinable && !NEW_PARAGRAPH.test(line)) paragraphs[paragraphs.length - 1] += line;
    else paragraphs.push(line);
    // 停在逗号、或者没有句末标点的长行：下一行是接着说的。
    joinable = /[、，,]$/u.test(line) || (line.length >= 16 && !/[。．.！!？?♪♬☆★」』】)）〉》…:：]$/u.test(line));
  }
  return paragraphs;
}

function stripHtml(html: string): string {
  const normalizedHtml = decodeHtmlEntities(html)
    .replace(/<\s*(script|style)\b[^>]*>[\s\S]*?<\/\s*\1\s*>/gi, "")
    .replace(/<\s*br\s*\/?>/gi, "\n")
    .replace(/<\/\s*(p|div|tr|table|tbody|section|article|ul|ol|h[1-6])\s*>/gi, "\n")
    .replace(/<\s*li[^>]*>/gi, "\n- ")
    .replace(/<\s*(td|th)[^>]*>/gi, " ");

  const strippedHtml = typeof DOMParser === "undefined"
    ? normalizedHtml.replace(/<[^>]+>/g, "")
    : new DOMParser().parseFromString(normalizedHtml, "text/html").body.textContent ?? normalizedHtml.replace(/<[^>]+>/g, "");

  return decodeHtmlEntities(strippedHtml)
    .split("\n")
    .map(normalizeDescriptionLine)
    .filter((line) => line.length > 0)
    .join("\n");
}

function normalizeDescriptionLine(line: string): string {
  const urlPattern = /https?:\/\/\S+/giu;
  const hadUrl = urlPattern.test(line);
  let cleaned = line
    .replace(urlPattern, "")
    .replace(/[「」<>]/gu, "")
    .replace(/\s+/gu, " ")
    .trim();

  cleaned = cleaned.replace(/\s*[:：]\s*$/u, "").trim();

  if (cleaned.length === 0) {
    return "";
  }

  if (hadUrl && /(?:Webサイト|website|message form|メッセージフォーム|番組Webサイト|ハッシュタグ|account|アカウント|SNS)/iu.test(cleaned)) {
    return "";
  }

  return cleaned;
}

function decodeHtmlEntities(value: string): string {
  return value
    .replace(/&amp;/g, "&")
    .replace(/&lt;/g, "<")
    .replace(/&gt;/g, ">")
    .replace(/&quot;/g, "\"")
    .replace(/&#39;/g, "'")
    .replace(/&nbsp;/g, " ");
}
