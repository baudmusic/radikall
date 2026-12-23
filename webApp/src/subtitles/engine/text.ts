/** 转写结果的文字处理：非日语判断、幻觉句、接缝去重、分句、口头语清理。规则来自 subtitle-lab 两轮样张。 */

export const norm = (s: string): string => s.replace(/[\s、。,.!！?？・「」『』:：…~〜ー\-]/g, "");

/** 片假名换成平假名（一个字换一个字，长度不变）。同一个音 Qwen3-ASR 有时写平假名、有时写片假名（「やばい」「ヤバイ」）。 */
export const toHiragana = (s: string): string => s.replace(/[ァ-ヶ]/g, (c) => String.fromCharCode(c.charCodeAt(0) - 0x60));

export function levenshtein(a: string, b: string): number {
  if (a === b) return 0;
  const prev = new Array<number>(b.length + 1);
  for (let j = 0; j <= b.length; j++) prev[j] = j;
  for (let i = 1; i <= a.length; i++) {
    let diag = prev[0];
    prev[0] = i;
    for (let j = 1; j <= b.length; j++) {
      const tmp = prev[j];
      prev[j] = Math.min(prev[j] + 1, prev[j - 1] + 1, diag + (a[i - 1] === b[j - 1] ? 0 : 1));
      diag = tmp;
    }
  }
  return prev[b.length];
}

/**
 * 要求 language=ja 却输出大段非日文 → 判为唱歌（Qwen3-ASR 在歌词上会改用中文或英文）。
 * 日语句子几乎都有假名。样张：英文歌 16/16，日语歌 1/7，0 误杀。
 */
export function nonJapanese(text: string): { flag: boolean; kanaRatio: number | null } {
  const s = text.replace(/[\s\p{P}\p{S}\d０-９]/gu, "");
  if (s.length < 4) return { flag: false, kanaRatio: null };
  const kana = (s.match(/[぀-ヿ]/g) ?? []).length;
  const latin = (s.match(/[A-Za-zＡ-Ｚａ-ｚ]/g) ?? []).length;
  const kanaRatio = kana / s.length;
  return { flag: kanaRatio < 0.1 || latin / s.length > 0.6, kanaRatio };
}

/**
 * 同一小段连着吐很多遍（「わわわわ…」359 个字）：听写模型遇到尖叫、大笑、笑场时会卡住，官方逐字稿平均每档节目就有一处。
 * 数字不算（电话号码、金额）。
 */
export const REPEATS = /(\D{1,20}?)\1{3,}/gu;
/** 重复的部分到这么长才收短；再短的多半真是这么说的（「そうそうそうそう」「あああああ」）。 */
const REPEAT_MIN_CHARS = 20;

/** 把卡住的重复收成三遍。 */
export function squashRepeats(text: string): string {
  return text.replace(REPEATS, (run: string, unit: string) => (run.length < REPEAT_MIN_CHARS ? run : unit.repeat(3)));
}

/** ASR 在音乐、静音上编出来的句子（Whisper 为主，Qwen3-ASR 很少见，顺手一起过滤）。 */
export const HALLUCINATIONS = /ご視聴ありがとうございました|ご清聴ありがとうございました|チャンネル登録|高評価|最後までご覧|作詞|作曲|編曲|初音ミク|^[(（[［]?(テーマ|BGM|背景)?音楽[)）\]］]?。?$/;

/**
 * 接缝去重：上一段结尾和这一段开头重复了多少个字（规范化后，容许少量错字，错一个字扣 3 分）。
 * 平假名、片假名当成一样：12-20 硬切处同一句两段各转一遍，一段「すげえまね…やばい」一段「スゲーメイネ…ヤバイ」，没认出来，字幕重复了一句。
 */
export function seamMatchLen(prevText: string, nextText: string): number {
  const P = toHiragana(norm(prevText));
  const N = toHiragana(norm(nextText));
  let matched = 0;
  let best = 0;
  for (let k = Math.min(P.length, N.length, 60); k >= 3; k--) {
    const d = levenshtein(P.slice(-k), N.slice(0, k));
    const ok = (k <= 5 && d === 0) || (k > 5 && d / k <= 0.25);
    if (ok && k - 3 * d > best) {
      best = k - 3 * d;
      matched = k;
    }
  }
  return matched;
}

/** 规范化后的前 k 个字对应原文的位置（连带后面的标点）。 */
export function cutNormalized(text: string, k: number): number {
  let count = 0;
  let cut = 0;
  while (cut < text.length && count < k) {
    if (norm(text[cut])) count++;
    cut++;
  }
  while (cut < text.length && !norm(text[cut])) cut++;
  return cut;
}

/**
 * 分句：按 。！？ 切，太短的并进前一句，太长的在 、 处再切一刀（一屏放得下）。
 */
export function splitSentences(text: string, maxLen = 42): string[] {
  const raw = text.replace(/\s+/g, " ").trim().match(/[^。！？!?]+[。！？!?」』]*|[。！？!?]+/g) ?? [];
  const out: string[] = [];
  for (const piece of raw.map((s) => s.trim()).filter(Boolean)) {
    if (out.length > 0 && norm(piece).length < 4) {
      out[out.length - 1] += piece;
      continue;
    }
    if (piece.length <= maxLen) {
      out.push(piece);
      continue;
    }
    // 长句在靠近中间的 、 处切开。
    let rest = piece;
    while (rest.length > maxLen) {
      const commas = [...rest.matchAll(/、/g)].map((m) => m.index ?? 0).filter((i) => i >= 8 && i <= rest.length - 8);
      if (commas.length === 0) break;
      const target = Math.min(maxLen, rest.length / 2);
      const cut = commas.reduce((a, b) => (Math.abs(b - target) < Math.abs(a - target) ? b : a)) + 1;
      out.push(rest.slice(0, cut));
      rest = rest.slice(cut);
    }
    out.push(rest);
  }
  return out;
}

/**
 * 显示前清理口头语（原文另外保留，翻译用原文）。Qwen3-ASR 的口头语后面常常不带逗号（「あのよく」「まマッチョ」「えっとそれこそ」），
 * 所以按写法分几种，只删能确定是口头语的，「あの人」「その話」「まあまあ」「えー！」「まだ」「また」都不动：
 * 1. 「えっと」「ええと」「えーと」：没有别的意思，在哪里都删（「ちゃんがえっと今」）；
 * 2. 带长音的「あのー」「そのー」「えー」「んー」「うーん」「あー」（后面是 ！？ 时是感叹，不删）；
 * 3. 「あの」「その」「まあ」「ま」后面紧跟 、 或 …；
 * 4. 「まあ」「ま」后面紧跟汉字或片假名（「ま何とか」「まマッチョ」）；
 * 5. 「あの」「その」后面紧跟另一个口头语或副词（「あのよく」「そのもう」「あのえっと」）。
 * 除了第 1 种，都只在句首、标点或空格后面才算（「それこそあの彼」里的あの不动）。
 */
const B = "(^|[。！？!?、，,\\s」』])";
const HAN_KATA = "[\\p{Script=Han}\\p{Script=Katakana}]";
const FILLER_RULES = [
  `()(?:えーっと|えーと|ええっと|ええと|えっと)[、，,…\\s]*`,
  `${B}えと[、，,…\\s]*`,
  `${B}(?:あのー+|そのー+|えー+|んー+|うーん+|あー+)(?![ー！？!?])[、，,…\\s]*`,
  `${B}(?:あの|その|まあ|まぁ|ま)[、，,…]+\\s*`,
  `${B}(?:まあ|まぁ|ま)(?=${HAN_KATA})`,
  `${B}(?:あの|その)(?=えっと|えー|まあ|ま[、${HAN_KATA.slice(1, -1)}]|もう|やっぱ|なんか|よく|ちょっと|すご|本当|ほんと|ね[、。]|さ[、。])`,
].map((source) => new RegExp(source, "gu"));

export function cleanFillers(text: string): string {
  let out = text;
  for (let i = 0; i < 4; i++) {
    let next = out;
    for (const rule of FILLER_RULES) next = next.replace(rule, "$1");
    if (next === out) break;
    out = next;
  }
  return out
    .replace(/^[、，,…\s]+/u, "")
    .replace(/、{2,}/gu, "、")
    .replace(/([。！？!?])[、，,。]+/gu, "$1")
    .replace(/^[。]+$/u, "")
    .trim();
}
