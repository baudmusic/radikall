/**
 * 用 radiko 官方的逐字稿代替转写（12-23 起）：时间本来就准到句，不花钱，也快。
 * 官方稿把歌词也听写进去了，所以哪里是歌仍然靠音频判断（YAMNet），这里只管说话的段。
 * 官方稿在一段说话里缺了一大块时，这一段照旧送转写。
 */
import type { TranscriptChunk } from "../../chapters/radikoContent";
import { REPEATS, squashRepeats } from "./text";

export interface ScriptLine {
  start: number;
  end: number;
  text: string;
}

/** 说话再慢，一秒也有这么多字；比这还稀的一段，多半前面是音乐或没听出来，话在末尾。 */
const MIN_CHARS_PER_SEC = 1.5;
const USUAL_CHARS_PER_SEC = 5;

/** 一行字幕的长短：最好 20 字左右，最多这么多字、这么长时间；停顿超过 gapMs 一定断开。 */
const LINE = { ideal: 20, min: 8, max: 34, maxMs: 8_000, gapMs: 1_200 };

/** 听写模型在音乐、静音上常编出来的一句，粘在真话前面，去掉。 */
const MADE_UP = /ご(?:視聴|清聴)ありがとうございました[。、\s]*/gu;

/**
 * 去掉编出来的那句；字数和时长对不上的一段（「0–28 秒：一句话」），把开头收到说完这些字大概要的时间。
 */
export function tightenChunk(chunk: TranscriptChunk): TranscriptChunk {
  const text = chunk.text.replace(MADE_UP, "").trim();
  const sec = (chunk.end - chunk.start) / 1000;
  if (sec <= 6 || text.length / sec >= MIN_CHARS_PER_SEC) return { ...chunk, text };
  return { ...chunk, text, start: chunk.end - Math.max(2_500, (text.length / USUAL_CHARS_PER_SEC) * 1000) };
}

/** 重复到这么长，就是听写模型卡住了：那段时间里说的话它没写下来，不是真喊了这么多遍。 */
const STUCK_CHARS = 40;
/** 连着这么多小段一模一样，也是卡住了。 */
const STUCK_CHUNKS = 4;

export interface CleanScript {
  chunks: TranscriptChunk[];
  /** 官方稿卡住、没写下来的几段时间。 */
  stuck: { start: number; end: number }[];
}

/**
 * 官方稿在播放前的整理：去掉编出来的话，把卡住的地方拆开。
 * 卡住的一小段往往有几十秒、上千个字，前后各有几句真话：前面的从这段开头算，后面的贴着这段结尾，中间空出来。
 */
export function cleanScript(chunks: readonly TranscriptChunk[]): CleanScript {
  const out: TranscriptChunk[] = [];
  const stuck: CleanScript["stuck"] = [];
  const keep = (chunk: TranscriptChunk) => {
    const tight = tightenChunk(chunk);
    if (tight.text !== "") out.push(tight);
  };
  for (let i = 0; i < chunks.length; i++) {
    const chunk = chunks[i];
    let last = i;
    while (last + 1 < chunks.length && chunks[last + 1].text === chunk.text) last++;
    if (last - i + 1 >= STUCK_CHUNKS) {
      keep({ ...chunk, text: squashRepeats(chunk.text) });
      stuck.push({ start: chunk.end, end: chunks[last].end });
      i = last;
      continue;
    }
    const loops = [...chunk.text.matchAll(REPEATS)].filter((match) => match[0].length >= STUCK_CHARS);
    if (loops.length === 0) {
      keep({ ...chunk, text: squashRepeats(chunk.text) });
      continue;
    }
    const first = loops[0];
    const final = loops[loops.length - 1];
    const head = squashRepeats(chunk.text.slice(0, first.index) + first[0]).trim();
    const tail = squashRepeats(chunk.text.slice((final.index ?? 0) + final[0].length)).trim();
    const length = chunk.end - chunk.start;
    const need = ((head.length + tail.length) / USUAL_CHARS_PER_SEC) * 1000;
    const pace = need > length ? length / need : 1;
    const headEnd = chunk.start + (head.length / USUAL_CHARS_PER_SEC) * 1000 * pace;
    const tailStart = chunk.end - (tail.length / USUAL_CHARS_PER_SEC) * 1000 * pace;
    keep({ ...chunk, end: headEnd, text: head });
    keep({ ...chunk, start: tailStart, text: tail });
    if (tailStart > headEnd) stuck.push({ start: headEnd, end: tailStart });
  }
  return { chunks: out, stuck };
}

/** [from, to) 里有多大一部分是官方稿写到的（0–1）。 */
export function scriptCoverage(chunks: readonly TranscriptChunk[], from: number, to: number): number {
  if (to <= from) return 0;
  let covered = 0;
  for (const chunk of chunks) {
    if (chunk.end <= from) continue;
    if (chunk.start >= to) break;
    covered += Math.max(0, Math.min(to, chunk.end) - Math.max(from, chunk.start));
  }
  return Math.min(1, covered / (to - from));
}

/** 句子说完了的样子；后面紧跟着 CONTINUES 里的字时其实还没完（「です」后面还有「ね」「けど」）。 */
const SENTENCE_END = /(?:です|ます|でした|ました|ません|でしょう|ください|だよ|よね|だね|ですね|ますね|ですよ|ますよ|ですか|ますか|かな|もんね|[ねよわぞ]|！|？|。)$/u;
const CLAUSE_END = /(?:けど|けれど|から|ので|のに|ながら|たら|って|とか|し|て|で|が|、)$/u;
const PARTICLE_END = /(?:は|を|に|と|も|へ|や)$/u;
const CONTINUES = /^(?:ね|よ|か|けど|けれど|が|から|ので|し|って|と|な|わ|さ|の|もん|もの|た|て|、|。)/u;

/**
 * 官方稿断在词中间是常事（「いただきまし｜た」），直接拿来当一行，译出来就是半句话。
 * 这里把一口气说下来的几小段先接起来，再在词的边界上重新断：先挑句尾、停顿，再看长短。每个字的时刻按它原来那小段推算。
 */
export function segmentScript(chunks: readonly TranscriptChunk[]): ScriptLine[] {
  const lines: ScriptLine[] = [];
  let text = "";
  /** 每个字开始的时刻；最后多一个，是整段结束的时刻。 */
  let times: number[] = [];
  /** 原来两小段之间的位置 → 中间停了多久。 */
  let joints = new Map<number, number>();
  let end = 0;
  const flush = () => {
    if (text !== "") lines.push(...breakLines(text, [...times, end], joints));
    text = "";
    times = [];
    joints = new Map();
  };
  for (const chunk of chunks) {
    // 两个日文字之间偶尔夹着空格（「食 生活」），英文单词之间的留着。
    const part = chunk.text.replace(/\s+/gu, " ").replace(/(?<=[^\x00-\x7F]) (?=[^\x00-\x7F])/gu, "").trim();
    if (part === "") continue;
    if (text !== "" && chunk.start - end > LINE.gapMs) flush();
    if (text !== "") {
      if (/[A-Za-z0-9]$/u.test(text) && /^[A-Za-z0-9]/u.test(part)) {
        text += " ";
        times.push(end);
      }
      joints.set(text.length, Math.max(0, chunk.start - end));
    }
    for (let i = 0; i < part.length; i++) times.push(chunk.start + ((chunk.end - chunk.start) * i) / part.length);
    text += part;
    end = chunk.end;
  }
  flush();
  return lines;
}

/**
 * 手机上的浏览器（Android Chrome、Brave）常常没带日文词典，一串平假名不管多长都算一个词，
 * 「わわわ…」后面的话全被当成一个词，几十秒的话挤在一行里（12-24 用户手机上的花澤香菜）。
 */
function wordBoundaries(text: string): Set<number> | null {
  // 工程用的 TypeScript 类型库里还没有 Intl.Segmenter；老浏览器没有时就不看词的边界。
  const Segmenter = (Intl as unknown as { Segmenter?: new (locale: string, options: { granularity: "word" }) => { segment(input: string): Iterable<{ index: number }> } }).Segmenter;
  if (Segmenter == null) return null;
  const segmenter = new Segmenter("ja", { granularity: "word" });
  withDictionary ??= [...segmenter.segment("そうなんですけど")].length > 1;
  return withDictionary ? new Set([...segmenter.segment(text)].map((item) => item.index)) : guessBoundaries(text);
}

let withDictionary: boolean | null = null;

/**
 * 没有词典时自己找能断的地方：假名后面换成汉字、片假名、英文的位置（「お願い」「ご飯」的お、ご后面不算），标点后面，
 * 还有句尾、分句的说法后面。不在汉字和后面的假名之间断：那里多半是送假名（「お願｜いします」）。
 */
function guessBoundaries(text: string): Set<number> {
  const found = new Set<number>();
  for (let at = 1; at < text.length; at++) {
    const before = text.slice(Math.max(0, at - 8), at);
    const after = text.slice(at, at + 4);
    const newWord = /^[\p{Script=Han}\p{Script=Katakana}A-Za-z0-9]/u.test(after) && /\p{Script=Hiragana}$/u.test(before) && !/(?:^|[^\p{Script=Hiragana}]|[はがをにでとも])[おご]$/u.test(before);
    const said = (SENTENCE_END.test(before) || CLAUSE_END.test(before)) && /(?:です|ます|ました|ません|でした|けど|から|ので|よね|ですね|ますね|だよ|[。、！？!?])$/u.test(before) && !CONTINUES.test(after);
    if (newWord || said || /[。、！？!?\s]$/u.test(before)) found.add(at);
  }
  return found;
}

function breakLines(text: string, times: readonly number[], joints: ReadonlyMap<number, number>): ScriptLine[] {
  const words = wordBoundaries(text);
  const lines: ScriptLine[] = [];
  const push = (from: number, to: number) => {
    const line = text.slice(from, to).trim();
    if (line !== "") lines.push({ start: times[from], end: times[to], text: line });
  };
  const score = (from: number, at: number): number => {
    const before = text.slice(Math.max(from, at - 8), at);
    const after = text.slice(at, at + 4);
    const open = CONTINUES.test(after);
    const finished = SENTENCE_END.test(before) && !open ? 2.2 : CLAUSE_END.test(before) && !open ? 1.1 : PARTICLE_END.test(before) ? 0.4 : 0;
    const gap = joints.get(at);
    const pause = gap == null ? 0 : gap >= 250 ? 1.3 : 0.4;
    return finished + pause - Math.abs(at - from - LINE.ideal) * 0.06;
  };
  let from = 0;
  while (from < text.length) {
    const rest = text.length - from;
    const long = times[text.length] - times[from] > LINE.maxMs;
    if (rest <= LINE.ideal && !long) break;
    let best = -1;
    let bestScore = -Infinity;
    // 先只在词的边界上找；一处都没有时哪里都能断，不能让后面的话全挤进这一行。
    for (const anywhere of [false, true]) {
      for (let at = from + LINE.min; at <= Math.min(from + LINE.max, text.length - LINE.min); at++) {
        if (!anywhere && words != null && !words.has(at)) continue;
        const ms = times[at] - times[from];
        if (ms > LINE.maxMs && (best >= 0 || (!anywhere && ms > LINE.maxMs * 1.4))) break;
        const value = score(from, at);
        if (value > bestScore) {
          bestScore = value;
          best = at;
        }
      }
      if (best >= 0) break;
    }
    // 剩下的本来就够短，又没有像样的断点：整段留着。
    if (best < 0 || (rest <= LINE.max && !long && bestScore < 0.6)) break;
    push(from, best);
    from = best;
  }
  push(from, text.length);
  return lines;
}

/** 中点落在 [from, to) 里的几行。 */
export function scriptLines(lines: readonly ScriptLine[], from: number, to: number): ScriptLine[] {
  return lines.filter((line) => {
    const middle = (line.start + line.end) / 2;
    return middle >= from && middle < to;
  });
}
