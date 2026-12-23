/**
 * 转写一段，碰到服务卡住时绕过去。和 App 端 SubtitleEngine.listen 是同一套规则，改一边要一起改。
 *
 * Qwen3-ASR 碰到某些声音会一直重复到输出上限才回应，要 20–30 秒，结果还缺一大截（12-23 安卓真机碰到，电脑上用同一段音频重现）。
 * 同一段切成两半再发，多半 1 秒多就回来，字也全。
 */

/** 转写一般不到 1 秒。超过这么久还没回应，就当是卡住了，切成两半重发。断网时第三次重试在第 3 秒，要比它晚，免得白切。 */
export const SPLIT_AFTER_MS = 3_500;
/** 急的一段从发出去算起最多等这么久。 */
export const GIVE_UP_MS = 8_000;

export interface Heard {
  text: string;
  /** 切成两半以后没等到的那一截：前半、后半，或者整段。 */
  lost?: "head" | "tail" | "all";
  /** 切开的那一刻（和 from、to 同一个单位）。 */
  middle: number;
  /** 切开过的话，结果是怎么来的（诊断用）。 */
  split?: "whole" | "halves" | "partial";
}

export interface ListenOptions {
  /** 卡住时切成两半重发。自定义的服务快慢说不准，不这样做。 */
  split: boolean;
  /** 马上就要听到了（直播，或者回听时离播放位置近）：最多等到 GIVE_UP_MS，没回来的就不要了。 */
  urgent: () => boolean;
  signal: AbortSignal;
}

type Settled = { ok: true; text: string } | { ok: false; error: unknown };

const settle = (request: Promise<string>): Promise<Settled> =>
  request.then((text): Settled => ({ ok: true, text }), (error: unknown): Settled => ({ ok: false, error }));

const after = (ms: number) => new Promise<undefined>((resolve) => setTimeout(resolve, ms));

/** ask 转写 [from, to) 这一截，要能被 signal 打断。出错（断网、服务拒绝）照常抛出，由调用方处理。 */
export async function listen(
  ask: (from: number, to: number, signal: AbortSignal) => Promise<string>,
  from: number,
  to: number,
  { split, urgent, signal }: ListenOptions,
): Promise<Heard> {
  // 有结果以后，还没回来的那几个就不等了。
  const abort = new AbortController();
  const onAbort = () => abort.abort();
  if (signal.aborted) onAbort();
  signal.addEventListener("abort", onAbort);
  const middle = (from + to) / 2;
  const textOf = (answer: Settled): string => {
    if (!answer.ok) throw answer.error;
    return answer.text;
  };
  try {
    const whole = settle(ask(from, to, abort.signal));
    const prompt = split ? await Promise.race([whole, after(SPLIT_AFTER_MS)]) : await whole;
    if (prompt != null) return { text: textOf(prompt), middle };

    const parts: (string | null)[] = [null, null];
    const halves = [settle(ask(from, middle, abort.signal)), settle(ask(middle, to, abort.signal))];
    halves.forEach((half, i) => void half.then((answer) => {
      if (answer.ok) parts[i] = answer.text;
    }));
    // 两半都成了才算数；没成就等整段。整段报错（断网之类）不用再等两半，照常退回去重试。
    const joined = Promise.all(halves).then((answers): Settled | null => (answers.every((a) => a.ok) ? { ok: true, text: parts.join("") } : null));
    const answer = Promise.race([
      whole.then((it) => ({ it, by: "whole" as const })),
      joined.then(async (it) => (it != null ? { it, by: "halves" as const } : { it: await whole, by: "whole" as const })),
    ]);
    const got = urgent() ? await Promise.race([answer, after(GIVE_UP_MS - SPLIT_AFTER_MS)]) : await answer;
    if (got != null) return { text: textOf(got.it), middle, split: got.by };
    const [head, tail] = parts;
    return {
      text: (head ?? "") + (tail ?? ""),
      middle,
      split: "partial",
      lost: head == null && tail == null ? "all" : head == null ? "head" : tail == null ? "tail" : undefined,
    };
  } finally {
    signal.removeEventListener("abort", onAbort);
    abort.abort();
  }
}
