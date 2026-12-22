// 生成节目搜索用的词典，两端共用：
//   shared/src/commonMain/kotlin/com/radiko/search/SearchLexiconData.kt
//   webApp/src/search/lexiconData.ts
//
// 1. 汉字对照：简体 / 繁体 → 日文字形（达→達、乐→楽、广→広）。来自 OpenCC（Apache-2.0，https://github.com/BYVoid/OpenCC）
//    的 STCharacters.txt（简→繁）和 JPShinjitaiCharacters.txt（日本新字体→繁，倒过来用）：先简→繁，再繁→新字体，只留和原字不同的。
// 2. tools/search-lexicon.json：手工维护的简称 / 通称（サンソン → サンデー・ソングブック）、中英韩常用词（爵士 → ジャズ）
//    和英文常用词 ⇄ 片假名（sunday → サンデー、マイ → my），后者用来在英文名和片假名写法之间互换。
//
// 用法（在仓库根目录）：
//   node tools/generate_search_lexicon.mjs <OpenCC 的 data/dictionary 目录>
// OpenCC 的两个文本文件不进仓库。只用 Node 自带模块。

import { readFileSync, writeFileSync, mkdirSync } from "node:fs";
import { dirname, resolve, join } from "node:path";
import { fileURLToPath } from "node:url";

const repoRoot = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const kotlinOut = resolve(repoRoot, "shared/src/commonMain/kotlin/com/radiko/search/SearchLexiconData.kt");
const tsOut = resolve(repoRoot, "webApp/src/search/lexiconData.ts");
const curated = JSON.parse(readFileSync(resolve(repoRoot, "tools/search-lexicon.json"), "utf8"));

const dictDir = process.argv[2];
if (!dictDir) {
  console.error("用法：node tools/generate_search_lexicon.mjs <OpenCC data/dictionary 目录>");
  process.exit(1);
}

function readTable(name) {
  const map = new Map();
  for (const line of readFileSync(join(dictDir, name), "utf8").split(/\r?\n/u)) {
    if (line === "" || line.startsWith("#")) continue;
    const [key, values] = line.split("\t");
    // 只要基本平面里的字（UTF-16 一个单位），两端都按位置一一对应地查。
    if (key && values && key.length === 1) map.set(key, values.split(" "));
  }
  return map;
}

const simplifiedToTraditional = readTable("STCharacters.txt");
// JPShinjitaiCharacters.txt 是「日本新字体 → 繁体」（楽 → 樂）：倒过来用。
const traditionalToShinjitai = new Map();
for (const [shinjitai, traditionals] of readTable("JPShinjitaiCharacters.txt")) {
  for (const traditional of traditionals) {
    if (traditional.length === 1 && !traditionalToShinjitai.has(traditional)) traditionalToShinjitai.set(traditional, [shinjitai]);
  }
}
const toJapanese = new Map();
for (const [simplified, traditionals] of simplifiedToTraditional) {
  const traditional = traditionals[0];
  // 这个字本身也是繁体的写法之一（干……）、繁体在日文里也没有另外的新字体：日文多半也这么写，不换。
  // 广 也算繁体，但「廣」在日文里写作「広」，照换。
  if (traditionals.includes(simplified) && !traditionalToShinjitai.has(traditional)) continue;
  const japanese = traditionalToShinjitai.get(traditional)?.[0] ?? traditional;
  if (japanese !== simplified && japanese.length === 1) toJapanese.set(simplified, japanese);
}
for (const [traditional, [japanese]] of traditionalToShinjitai) {
  if (japanese !== traditional && japanese.length === 1 && !toJapanese.has(traditional)) toJapanese.set(traditional, japanese);
}
// OpenCC 只到繁体的「鐮」，日文写作「鎌」：镰仓 → 鎌倉。
for (const variant of "镰鐮") toJapanese.set(variant, "鎌");
const from = [...toJapanese.keys()].join("");
const to = [...toJapanese.values()].join("");

// 键统一成「折叠」形式：小写、平假名 → 片假名、去掉空白和「・」，查的时候也这样折叠。
function fold(text) {
  return text
    .normalize("NFKC")
    .toLowerCase()
    .replace(/[ぁ-ゖ]/gu, (c) => String.fromCharCode(c.charCodeAt(0) + 0x60))
    .replace(/[\s・･·]+/gu, "");
}
const aliases = Object.entries(curated.aliases).map(([key, value]) => [fold(key), value]);
const glossary = [];
for (const [japanese, words] of Object.entries(curated.glossary)) {
  for (const word of words) glossary.push([fold(word), japanese]);
}
const loanwords = Object.entries(curated.loanwords).map(([english, katakana]) => [english.toLowerCase(), katakana]);

const kotlinString = (s) => JSON.stringify(s).replace(/\$/gu, "\\$");
const kotlinPairs = (pairs) => pairs.map(([k, v]) => `        ${kotlinString(k)} to ${kotlinString(v)},`).join("\n");
const kotlin = `// 由 tools/generate_search_lexicon.mjs 生成，不要手改。汉字对照来自 OpenCC（Apache-2.0）。
package com.radiko.search

internal object SearchLexiconData {
    /** 简体 / 繁体汉字（同一位置）→ 日文字形。共 ${toJapanese.size} 个字。 */
    const val HAN_FROM: String = ${kotlinString(from)}
    const val HAN_TO: String = ${kotlinString(to)}

    /** 简称 / 通称（折叠后的键）→ 日文搜索词。 */
    val ALIASES: Map<String, String> = mapOf(
${kotlinPairs(aliases)}
    )

    /** 中英韩常用词（折叠后的键）→ 日文。 */
    val GLOSSARY: Map<String, String> = mapOf(
${kotlinPairs(glossary)}
    )

    /** 英文常用词（小写）→ 片假名。反过来查（片假名 → 英文）时取第一个。 */
    val LOANWORDS: Map<String, String> = mapOf(
${kotlinPairs(loanwords)}
    )
}
`;
const ts = `// 由 tools/generate_search_lexicon.mjs 生成，不要手改。汉字对照来自 OpenCC（Apache-2.0）。

/** 简体 / 繁体汉字（同一位置）→ 日文字形。共 ${toJapanese.size} 个字。 */
export const HAN_FROM = ${JSON.stringify(from)};
export const HAN_TO = ${JSON.stringify(to)};

/** 简称 / 通称（折叠后的键）→ 日文搜索词。 */
export const ALIASES: Record<string, string> = ${JSON.stringify(Object.fromEntries(aliases), null, 2)};

/** 中英韩常用词（折叠后的键）→ 日文。 */
export const GLOSSARY: Record<string, string> = ${JSON.stringify(Object.fromEntries(glossary), null, 2)};

/** 英文常用词（小写）→ 片假名。反过来查（片假名 → 英文）时取第一个。 */
export const LOANWORDS: Record<string, string> = ${JSON.stringify(Object.fromEntries(loanwords), null, 2)};
`;
mkdirSync(dirname(kotlinOut), { recursive: true });
mkdirSync(dirname(tsOut), { recursive: true });
writeFileSync(kotlinOut, kotlin);
writeFileSync(tsOut, ts);
console.log(`汉字 ${toJapanese.size}，简称 ${aliases.length}，常用词 ${glossary.length}，外来语 ${loanwords.length}`);
