/**
 * 翻译：按约 40 s 字幕一批请求 DeepSeek-V4.1-Flash，带节目信息、术语表、前 6 句原文和译文，流式输出、边收边上屏。
 *
 * 术语表：用番組表的出演者（和节目名）初始化，再加上这一档 ON AIR 曲的歌手和歌名（DJ 常提到）；
 * 每批译完，模型在最后列出这批里新出现的名字和它把哪些听写统一成了术语表写法。
 * 新名字要再出现一次才收进术语表，更正只有对出演者、而且像同一个名字的另一种写法时才改日文字幕（见 absorbGlossaryNotes）。
 * 术语表只在这一期节目里累积，换节目就重来。
 */
import type { OnAirSong, ProgramEntry } from "../../types";
import { levenshtein, norm, toHiragana } from "./text";

export interface GlossaryEntry {
  ja: string;
  reading?: string;
  note: "出演者" | "节目" | "歌手" | "曲名" | "本期新增";
  /** 定下来的中文译法（模型列新名字时给的；日本人名就是日文原文）。后面的批照用，前后一致（「マリオ」不会一会儿 Mario 一会儿马里奥）。 */
  zh?: string;
}

/**
 * 本期新增最多收这么多个。术语表每批都带进 prompt，听错的词越积越多只会添乱
 * （12-19 iPhone 测试：一档 11 分钟收了 31 个，多数是听错的「テタ」「ビスキー」「マキシマムゼコウチョ」）。
 */
export const MAX_NEW_TERMS = 24;

export class Glossary {
  entries: GlossaryEntry[] = [];
  /**
   * 「听写 → 术语表写法」，日文字幕显示前替换。只收对出演者（番組表上的写法）的更正，而且原写法要像同一个名字：
   * 本期新增的写法本身就是听写来的，拿它改日文常常越改越错（「役所さん→奥山」「マキサーがゼコツ→マキシマムゼコウチョ」）；
   * 歌手名、曲名的"更正"常常是 DJ 真的这么说（「ヒゲダン」是昵称）或者模型硬凑（「ハーツ→HANA HOPE×Rol3ert」）。
   * 这些都只靠 prompt 里的术语表统一中文译法。
   */
  corrections = new Map<string, string>();
  /** 模型只提过一次的新名字：后面的批里再出现（再被提出，或者日文里又有）才收进术语表。键是 termKey（读音）。 */
  candidates = new Map<string, { entry: GlossaryEntry; batch: number }>();
  /** absorbGlossaryNotes 处理过几批。 */
  batches = 0;

  get newTermCount(): number {
    return this.entries.filter((e) => e.note === "本期新增").length;
  }

  add(entry: GlossaryEntry): boolean {
    const ja = entry.ja.trim();
    if (ja.length < 2 || ja.length > 30) return false;
    if (this.entries.some((e) => norm(e.ja) === norm(ja))) return false;
    this.entries.push({ ...entry, ja });
    return true;
  }

  static fromProgram(program: ProgramEntry, stationName: string, songs: readonly OnAirSong[]): Glossary {
    const glossary = new Glossary();
    glossary.add({ ja: program.title, note: "节目" });
    for (const { name, reading } of splitPerformers(program.performer ?? "")) {
      glossary.add({ ja: name, reading, note: "出演者" });
    }
    for (const song of songs.slice(0, 30)) {
      if (song.artist) glossary.add({ ja: song.artist, note: "歌手" });
      if (song.title) glossary.add({ ja: song.title, note: "曲名" });
    }
    void stationName;
    return glossary;
  }

  applyCorrections(text: string): string {
    let out = text;
    for (const [from, to] of this.corrections) {
      if (from.length >= 2 && from !== to) out = out.split(from).join(to);
    }
    return out;
  }

  render(): string {
    return this.entries
      .slice(0, 80)
      .map((e) => `${e.ja}${e.reading ? `｜${e.reading}` : ""}（${e.note}）${e.zh && e.zh !== e.ja ? ` → ${e.zh}` : ""}`)
      .join("\n");
  }
}

/**
 * 番組表的出演者：「絢香、藤田琢己」「【パーソナリティ】伊集院光」之类，按分隔符拆开（不拆「・」，人名里常有）。
 * 括号：全是假名的是前一个名字的读音（「山下達郎（やましたたつろう）」）；否则是团体的成员，团体名和成员各算一个
 * （「モーニング娘。'26（山﨑愛生、櫻井梨央、弓桁朱琴）」12-19 以前被拆成「…（山﨑愛生」「弓桁朱琴）」）。
 */
const ROLE = /^(?:ゲスト|パーソナリティ|アシスタント|ナビゲーター|DJ|MC|司会|進行|ナレーション|ナレーター|声)$/i;

export function splitPerformers(value: string): { name: string; reading?: string }[] {
  const out: { name: string; reading?: string }[] = [];
  const parts = value
    .replace(/【[^】]*】|\[[^\]]*\]|［[^］]*］/g, "、")
    .replace(/(?:パーソナリティ|ゲスト|アシスタント|出演|ナビゲーター|DJ)\s*[:：]/gi, "、")
    // 括号里的分隔符先换成占位，整段括号留在前一个名字后面，下面再拆。
    .replace(/[（(]([^（）()]*)[）)]/g, (_, inner: string) => `（${inner.replace(/　/g, " ").replace(/[、，,／/＆&]/g, "\u0000")}）`)
    .split(/[、，,／/＆&\n]|\s{2,}|　/);
  const keep = (name: string) => name.length >= 2 && name.length <= 30;
  for (const part of parts) {
    const match = part.trim().match(/^(.*?)\s*（([^）]*)）\s*(.*)$/);
    if (match == null) {
      if (keep(part.trim())) out.push({ name: part.trim() });
      continue;
    }
    const [, head, inner, tail] = match;
    // 「佐藤（ゲスト）」：括号里是身份，不是名字也不是读音。
    const members = inner.split("\u0000").map((s) => s.trim()).filter((s) => s !== "" && !ROLE.test(s));
    const isReading = members.length === 1 && /^[ぁ-ゟ゠-ヿ・ー\s]+$/.test(members[0]);
    const name = `${head}${tail}`.trim();
    if (keep(name)) out.push(isReading ? { name, reading: members[0].replace(/\s+/g, "") } : { name });
    if (!isReading) for (const member of members) if (keep(member)) out.push({ name: member });
  }
  return out;
}

export interface TranslationLine {
  ja: string;
}

export interface ContextLine {
  ja: string;
  zh: string;
}

export function buildPrompt(stationName: string, program: ProgramEntry, glossary: Glossary, context: readonly ContextLine[], lines: readonly TranslationLine[]): string {
  const ctx = context.length > 0
    ? `前文（只供理解，不要翻译）：\n${context.map((c) => `日：${c.ja}\n中：${c.zh}`).join("\n")}\n\n`
    : "";
  return (
    `你在给日本电台节目做中文字幕。电台：${stationName}，节目：「${program.title}」\n` +
    `术语表（写法｜读音（说明） → 中文译法）：\n${glossary.render()}\n\n` +
    `规则：\n` +
    `1. 日文是机器听写的，人名、艺名、团体名、曲名常被写成读音相同或相近的别的汉字或假名。说明是「出演者」「节目」「歌手」「曲名」的是番組表上的正确写法，读音和它相同或相近的听写一律按它写。\n` +
    `2. 说明是「本期新增」的是前面听写里出现过的名字，写法未必对，只用来让前后译法一致；这批里读音不同的写法不要硬改成它。\n` +
    `3. 日本人的名字、艺名、团体名、曲名保留日文原文，不要意译（「野田クリスタル」不要译成「野田水晶」）；术语表写了中文译法的照用，同一个名字前后一致。\n` +
    `4. 称呼里的「さん」按语境译成「先生」「小姐」或省略，不要原样留在中文里；名字后面的「ちゃん」「くん」可以保留。\n` +
    `5. 一句话常被拆成几行：每行只译这一行的内容，可以调语序让中文通顺，但不要把下一行的意思提前译出来，也不要两行译出同一个意思。\n` +
    `6. 听写可能有错字，结合上下文按最合理的意思翻，不要编造；口头语（あの、えっと、えー、まあ）不用译。\n\n` +
    ctx +
    `把下面每一行日语翻成自然、口语化的简体中文。逐行对应，保留行首编号，只输出译文：\n` +
    lines.map((line, i) => `[${i + 1}] ${line.ja}`).join("\n") +
    `\n\n全部译完后另起两行：\n` +
    `更正：这批日文里被你按术语表统一了写法的听写，格式「原写法→术语表写法」，用「；」分隔；没有就写「更正：无」\n` +
    `新名字：这批里出现、术语表里还没有的人名、艺名、团体名、曲名、作品名、节目名（听写得像乱码、拿不准是不是名字的不要列），格式「写法｜读音｜中文译法」（日本人名的中文译法就写日文原文，外国人名、作品名写通行的中文译名），用「；」分隔；没有就写「新名字：无」`
  );
}

/**
 * 译文收尾：名字后面原样留下的「さん」去掉（「歌丸さん」→「歌丸」）。prompt 里让模型按语境译成「先生」「小姐」或省略，
 * 但它常常照抄（12-20 两档节目各有几处），中文里出现「さん」总是不对的。「ちゃん」「くん」保留。
 */
export function tidyZh(text: string): string {
  // 后面还连着假名的是名字本身（「明石家さんま」），不动。
  return text.replace(/(?<=[\p{Script=Han}\p{Script=Katakana}\p{Script=Hiragana}A-Za-z0-9ー])さん(?![\p{Script=Hiragana}\p{Script=Katakana}ー])/gu, "");
}

/** 从（可能还没收完的）输出里取已经完整的译文行。complete 为 true 时最后一行也算完整。 */
export function parseTranslations(content: string, count: number, complete: boolean): Map<number, string> {
  const map = new Map<number, string>();
  const lines = content.split(/\r?\n/);
  if (!complete) lines.pop();
  for (const line of lines) {
    const match = line.match(/^\s*[[【(（]?(\d{1,3})[\]】)）.、:：]\s*(.+)$/);
    if (match != null) {
      const n = Number(match[1]);
      if (n >= 1 && n <= count && !map.has(n)) map.set(n, tidyZh(match[2].trim()));
    }
  }
  return map;
}

const hiragana = toHiragana;

/** 同一个名字的键：读音（没有就用写法）规范化成平假名。「小田さん｜おださん」「オダさん｜おださん」是同一个。 */
export const termKey = (entry: { ja: string; reading?: string }): string => hiragana(norm(entry.reading || entry.ja));

const KATA_RUN = /[\u30a0-\u30ffー]/;

/**
 * term 在 text 里作为一个词出现了几次：片假名的名字前后不能紧挨着片假名，不然是长词里的一截
 * （「オーダーメイド」里的「メイ」，「ライディゲッタコマ」里的「コマ」）。汉字不看：日语里汉字词本来就常连着写
 * （「最近二時三時に」「今日山﨑さんが」）。
 */
export function countTerm(text: string, term: string): number {
  if (term === "") return 0;
  const sameClass = (a: string | undefined, b: string) => a != null && KATA_RUN.test(a) && KATA_RUN.test(b);
  let count = 0;
  for (let i = text.indexOf(term); i >= 0; i = text.indexOf(term, i + 1)) {
    if (sameClass(text[i - 1], term[0]) || sameClass(text[i + term.length], term[term.length - 1])) continue;
    count++;
  }
  return count;
}

const KANA = /^[ぁ-ゟ゠-ヿ・ー]+$/;
const HAN_KATA_CHAR = /[\p{Script=Han}\p{Script=Katakana}]/u;

/**
 * 听写的 from 像不像出演者 target 的另一种写法：长度差不多；不是带助词的一截话；
 * 和写法有共同的汉字 / 片假名（「山崎→山﨑」「櫻井りお→櫻井梨央」），或者是读音的假名写法（只差一两个音）。
 */
export function plausibleVariant(from: string, target: GlossaryEntry): boolean {
  const f = norm(from);
  const t = norm(target.ja);
  if (f.length === 0 || t.length === 0 || f.length < t.length * 0.5 || f.length > t.length * 2) return false;
  // 写法里没有平假名，听写却在两段别的字中间夹着平假名（「マキサーがゼコツ」）：多半是带助词的一截话，不是名字。
  // 名字的一半写成假名（「櫻井りお」）不算。
  if (!/[ぁ-ゟ]/.test(t) && /[^ぁ-ゟ][ぁ-ゟ]+[^ぁ-ゟ]/.test(f)) return false;
  if ([...new Set(f)].some((ch) => HAN_KATA_CHAR.test(ch) && t.includes(ch))) return true;
  if (target.reading != null && KANA.test(f)) {
    const a = hiragana(f);
    const b = hiragana(norm(target.reading));
    return levenshtein(a, b) <= Math.max(1, Math.floor(b.length / 4));
  }
  return false;
}

export interface GlossaryUpdate {
  /** 这批收进术语表的新名字（包括之前提过、这批又出现的候选）。 */
  added: string[];
  /** 这批采纳的更正（会改日文字幕）。 */
  corrected: string[];
  /** 没采纳的更正：只靠 prompt 里的术语表统一中文译法，日文不改。 */
  ignoredCorrections: string[];
  /** 术语表满了没收的新名字。 */
  full: string[];
}

/**
 * 解析最后的「新名字：」「更正：」两行，更新术语表。返回这批的变化，记诊断用。
 * 新名字要在这批日文里出现过（写法或读音），更正的原写法也要真的出现过：防止模型编名字、把普通词也"更正"掉。
 * 新名字先当候选：同一批里出现两次以上，或者后面的批里又出现（再被提出，或者日文里又有），才收进术语表，最多 MAX_NEW_TERMS 个。
 */
export function absorbGlossaryNotes(content: string, glossary: Glossary, batchJa: string): GlossaryUpdate {
  const update: GlossaryUpdate = { added: [], corrected: [], ignoredCorrections: [], full: [] };
  const batch = ++glossary.batches;
  const batchKana = hiragana(batchJa);
  const clean = (s: string | undefined) => s?.trim().replace(/^[「『]|[」』]$/g, "") ?? "";
  // 读音只在 3 个音以上时拿来找（「こま」这种太短，到处都是）。
  const seenIn = (entry: GlossaryEntry) =>
    countTerm(batchJa, entry.ja) > 0 || (entry.reading != null && norm(entry.reading).length >= 3 && batchKana.includes(hiragana(norm(entry.reading))));
  const known = (entry: GlossaryEntry) => glossary.entries.some((e) => norm(e.ja) === norm(entry.ja) || termKey(e) === termKey(entry));
  const promote = (key: string, entry: GlossaryEntry) => {
    glossary.candidates.delete(key);
    if (known(entry)) return;
    if (glossary.newTermCount >= MAX_NEW_TERMS) {
      update.full.push(entry.ja);
    } else if (glossary.add(entry)) {
      update.added.push(entry.ja);
    }
  };

  // 之前提过一次的候选，这批日文里又出现了。
  for (const [key, candidate] of [...glossary.candidates]) {
    if (candidate.batch < batch && seenIn(candidate.entry)) promote(key, candidate.entry);
  }

  const names = content.match(/新名字[:：]\s*(.+)/);
  if (names != null && !/^无/.test(names[1].trim())) {
    for (const item of names[1].split(/[；;]/)) {
      const [ja, reading, zh] = item.split(/[｜|]/).map(clean);
      if (ja === "" || ja.length < 2 || ja.length > 30) continue;
      const entry: GlossaryEntry = { ja, reading: reading || undefined, note: "本期新增", zh: zh || undefined };
      if (!seenIn(entry)) continue;
      const key = termKey(entry);
      if (known(entry)) continue;
      const earlier = glossary.candidates.get(key);
      const repeated = countTerm(batchJa, ja) >= 2;
      if ((earlier != null && earlier.batch < batch) || repeated) {
        promote(key, earlier != null ? { ...earlier.entry, zh: earlier.entry.zh ?? entry.zh } : entry);
      } else if (earlier == null) {
        glossary.candidates.set(key, { entry, batch });
      }
    }
  }

  const correction = content.match(/更正[:：]\s*(.+)/);
  if (correction != null && !/^无/.test(correction[1].trim())) {
    for (const pair of correction[1].split(/[；;]/)) {
      const [from, to] = pair.split(/→|->|=>/).map(clean);
      if (!from || !to || from === to || from.length < 2 || !batchJa.includes(from)) continue;
      const target = glossary.entries.find((e) => norm(e.ja) === norm(to));
      // 片假名念出来的外国名字（「ミターズ」）是 DJ 的原话，不改成英文拼写（「The Meters」）。
      const latinizes = /[A-Za-z]/.test(to) && !/[A-Za-z]/.test(from);
      if (target?.note === "出演者" && !latinizes && plausibleVariant(from, target)) {
        glossary.corrections.set(from, target.ja);
        update.corrected.push(`${from}→${target.ja}`);
      } else {
        update.ignoredCorrections.push(`${from}→${to}`);
      }
    }
  }
  return update;
}
