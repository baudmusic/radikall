/**
 * radiko 的台名、节目名、歌名和艺人名里常有全角英数（「ＨＢＣラジオ」「Ｍｒｓ．ＧＲＥＥＮ　ＡＰＰＬＥ」），显示出来字距很松。这里转成半角：
 *
 * - 全角字母、数字一律转；
 * - 全角符号和全角空格看所处的是不是英文：往两边越过空格和符号，各找最近的一个字，
 *   两边都是英文字母或数字才转（一边到了开头或结尾也算，但不能两边都是）。
 *   「Ｖｏｌ．２」→「Vol.2」「ＥＡＳＹ，　ＮＯ　ＷＡＹ」→「EASY, NO WAY」「Ｈｅｙ！　Ｓａｙ！」→「Hey! Say!」「＝ＬＯＶＥ」→「=LOVE」；
 *   日文语境里的「らじお！」「ニチレイプレゼンツ　オードリー」「Rhythm Station　エフエム山形」保持原样；
 * - 括号成对处理：括号里全是英文、括号前紧挨着的也是英文（或在开头）才一起转，
 *   「ｕｍｂｒｅｌｌａ　（Ａｌｂｕｍ　Ｖｅｒｓｉｏｎ）」→「umbrella (Album Version)」，
 *   「ニッポン（６）」→「ニッポン（6）」，不会出现「（6)」这种不成对的样子；
 * - 「～」一律不动。
 *
 * 原生端 shared/.../text/TextWidth.kt 是同一套规则。
 */
export function narrowAlphanumerics(text: string): string {
  if (!/[！-～　]/u.test(text)) return text;
  const chars = [...text].map((char) => (isFullwidthAlphanumeric(char) ? shiftToAscii(char) : char));
  narrowBracketPairs(chars);
  // 先全部判断完再替换，判断结果不受替换顺序影响。
  return chars
    .map((char, index) => {
      const narrow = char === IDEOGRAPHIC_SPACE ? " " : isFullwidthSymbol(char) ? shiftToAscii(char) : null;
      if (narrow == null) return char;
      const before = anchor(chars, index, -1);
      const after = anchor(chars, index, 1);
      const latin = (before === undefined || isLatinAlphanumeric(before)) &&
        (after === undefined || isLatinAlphanumeric(after)) &&
        (before !== undefined || after !== undefined);
      return latin ? narrow : char;
    })
    .join("");
}

/** 括号里全是英文、前面紧挨着的也是英文（或在开头）的全角括号对，两边一起转成半角。 */
function narrowBracketPairs(chars: string[]): void {
  for (let open = 0; open < chars.length; open += 1) {
    const close = BRACKETS.get(chars[open]);
    if (close === undefined) continue;
    const end = findClosing(chars, open, close);
    if (end < 0) continue;
    const before = previousNonSpace(chars, open);
    const inner = chars.slice(open + 1, end).every(isLatinText);
    if (inner && (before === undefined || before.charCodeAt(0) <= 0x7e || isLatinAlphanumeric(before))) {
      chars[open] = shiftToAscii(chars[open]);
      chars[end] = shiftToAscii(close);
    }
  }
}

function findClosing(chars: readonly string[], open: number, close: string): number {
  let depth = 0;
  for (let index = open + 1; index < chars.length; index += 1) {
    if (chars[index] === chars[open]) {
      depth += 1;
    } else if (chars[index] === close) {
      if (depth === 0) return index;
      depth -= 1;
    }
  }
  return -1;
}

function previousNonSpace(chars: readonly string[], index: number): string | undefined {
  for (let cursor = index - 1; cursor >= 0; cursor -= 1) {
    if (chars[cursor] !== " " && chars[cursor] !== IDEOGRAPHIC_SPACE) return chars[cursor];
  }
  return undefined;
}

/** 从 index 往 step 方向越过空格和符号，找到的第一个字；到头了返回 undefined。 */
function anchor(chars: readonly string[], index: number, step: 1 | -1): string | undefined {
  for (let cursor = index + step; cursor >= 0 && cursor < chars.length; cursor += step) {
    if (!isFiller(chars[cursor])) return chars[cursor];
  }
  return undefined;
}

/**
 * 节目表里每档节目只带一小段简介：radiko 的 desc 是转义过的 HTML，转成纯文本、换行变空格，
 * 最多 maxLength 个字，超出部分用「…」结尾。原生端 shared/.../text/HtmlText.kt 的 plainTextSummary 是同一套规则。
 */
export function plainTextSummary(html: string, maxLength = 240): string {
  const text = decodeHtmlEntities(decodeHtmlEntities(html).replace(/<[^>]+>/gu, " "))
    .replace(/\s+/gu, " ")
    .trim();
  return text.length <= maxLength ? text : `${text.slice(0, maxLength).trimEnd()}…`;
}

function decodeHtmlEntities(value: string): string {
  return value
    .replace(/&lt;/gu, "<")
    .replace(/&gt;/gu, ">")
    .replace(/&quot;/gu, "\"")
    .replace(/&#39;/gu, "'")
    .replace(/&nbsp;/gu, " ")
    .replace(/&amp;/gu, "&");
}

const IDEOGRAPHIC_SPACE = "　";
const FULLWIDTH_OFFSET = 0xfee0;
const WAVE_DASH = "～";
const BRACKETS = new Map([["（", "）"], ["［", "］"], ["｛", "｝"], ["＜", "＞"]]);
const CLOSING_BRACKETS = new Set(BRACKETS.values());

function shiftToAscii(char: string): string {
  return String.fromCharCode(char.charCodeAt(0) - FULLWIDTH_OFFSET);
}

function isFullwidthAscii(char: string): boolean {
  const code = char.charCodeAt(0);
  return code >= 0xff01 && code <= 0xff5e;
}

function isFullwidthAlphanumeric(char: string): boolean {
  return /^[０-９Ａ-Ｚａ-ｚ]$/u.test(char);
}

/** 按语境决定转不转的全角符号：括号成对另算，「～」不动。 */
function isFullwidthSymbol(char: string): boolean {
  return isFullwidthAscii(char) && char !== WAVE_DASH && !BRACKETS.has(char) && !CLOSING_BRACKETS.has(char);
}

/** 找语境时可以越过的字：空格和符号。 */
function isFiller(char: string): boolean {
  const code = char.charCodeAt(0);
  return char === " " || char === IDEOGRAPHIC_SPACE || isFullwidthSymbol(char) ||
    (code >= 0x21 && code <= 0x7e && !isLatinAlphanumeric(char));
}

/** 英文字母或数字，含 é、ñ 这类带符号的拉丁字母。 */
function isLatinAlphanumeric(char: string): boolean {
  const code = char.charCodeAt(0);
  return /^[0-9A-Za-z]$/u.test(char) || (code >= 0xc0 && code <= 0x24f && char !== "×" && char !== "÷");
}

/** 括号里允许出现的字：拉丁文字、空格、全角英数和符号。 */
function isLatinText(char: string): boolean {
  return char.charCodeAt(0) < 0x300 || char === IDEOGRAPHIC_SPACE || isFullwidthAscii(char);
}
