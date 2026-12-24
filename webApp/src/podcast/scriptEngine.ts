/**
 * 播客的字幕：只有官方逐字稿这一个来源（网页拿不到音频的内容，没法自己转写）。断句、整理、翻译和回听的字幕用同一套。
 * 时刻都是从这一集开头算的毫秒。译文只提前准备播放位置往后几分钟的，不整集一次翻完；逐字稿和译文都不存盘。
 */
import type { ProgramEntry } from "../types";
import type { Cue, CueLookup, EngineStatus } from "../subtitles/engine/subtitleEngine";
import { isTransient, problemKind, type ProblemKind } from "../subtitles/engine/problem";
import { streamChat } from "../subtitles/engine/siliconflow";
import { cleanFillers, HALLUCINATIONS } from "../subtitles/engine/text";
import { cleanScript, segmentScript } from "../subtitles/engine/transcript";
import { absorbGlossaryNotes, buildPrompt, Glossary, parseTranslations } from "../subtitles/engine/translator";
import type { SubtitleFeed } from "../subtitles/feed";
import { providerLabel, type Provider } from "../subtitles/providers";
import { recordChat } from "../subtitles/usage";
import { setSubtitleTurn } from "../translate/turn";
import { fetchEpisodeChapters, fetchEpisodeTranscript, type Episode } from "./api";

/** 译文提前准备这么多；停着的时候只准备眼前的一点。 */
const LEAD_MS = 3 * 60_000;
const PAUSED_LEAD_MS = 40_000;
/** 一批这么长、最多这么多句（和回听的一样）。 */
const BATCH_MS = 40_000;
const BATCH_LINES = 24;
const URGENT_MS = 30_000;
const BEHIND_MS = 5_000;
const CHECK_MS = 1_000;
const LOAD_RETRIES = 3;

export interface ScriptOptions {
  episode: Episode;
  mt: Provider | null;
  getPosition: () => number;
  /** 这一集没有逐字稿：字幕那一块不显示。 */
  onNone: () => void;
}

export class ScriptEngine implements SubtitleFeed {
  version = 0;
  status: EngineStatus = { phase: "starting" };
  cues: Cue[] = [];
  readonly onsets = [];
  readonly onsetVersion = 0;
  translateProblem: { kind: ProblemKind; detail: string } | null = null;
  readonly diag = { summary: () => this.lines() };
  private readonly abort = new AbortController();
  private readonly listeners = new Set<() => void>();
  private readonly events: string[] = [];
  private glossary = new Glossary();
  private stopped = false;
  private playing = true;
  private wantsChinese = true;
  private visible = true;
  private inflight = 0;
  private failures = 0;
  private retryAt = 0;
  private batches = 0;
  private scheduled = false;
  private timer = 0;
  private releaseTurn: (() => void) | null = null;

  private readonly onVisibility = () => this.pump();

  constructor(private readonly options: ScriptOptions) {}

  start(): void {
    this.releaseTurn = setSubtitleTurn((withinMs) => this.needsTurn(withinMs));
    // 锁屏、切到后台时看不到字幕，也不翻；回来马上接着。
    document.addEventListener("visibilitychange", this.onVisibility);
    this.timer = window.setInterval(() => this.pump(), CHECK_MS);
    void this.load();
  }

  stop(): void {
    this.stopped = true;
    this.releaseTurn?.();
    window.clearInterval(this.timer);
    document.removeEventListener("visibilitychange", this.onVisibility);
    this.abort.abort();
  }

  get translating(): boolean {
    return this.options.mt != null;
  }

  setPlaying(playing: boolean): void {
    this.playing = playing;
    this.pump();
  }

  setWantsChinese(on: boolean): void {
    this.wantsChinese = on;
    this.pump();
  }

  /** 播放页收起来了：看不到字幕，先不翻，回来再接着。 */
  setVisible(visible: boolean): void {
    this.visible = visible;
    this.pump();
  }

  subscribe(listener: () => void): () => void {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  }

  lookup(position: number): CueLookup {
    let index = -1;
    for (let low = 0, high = this.cues.length - 1; low <= high;) {
      const middle = (low + high) >> 1;
      if (this.cues[middle].start <= position) {
        index = middle;
        low = middle + 1;
      } else high = middle - 1;
    }
    const cue = index < 0 ? null : this.cues[index];
    const current = cue != null && position < cue.end ? cue : null;
    return { cue: current, previous: current != null ? this.cues[index - 1] ?? null : cue, music: null, covered: this.cues.length > 0, failed: false };
  }

  musicAt(): null {
    return null;
  }

  retryTranslation(): void {
    const position = this.options.getPosition();
    for (const cue of this.cues) {
      if (cue.zhState === "error" && cue.zh == null && cue.end >= position - BEHIND_MS) {
        cue.zhState = "pending";
        cue.zhTries = 0;
      }
    }
    this.retryAt = 0;
    this.pump();
  }

  note(kind: string, text: string): void {
    this.events.push(`${new Date().toLocaleTimeString("ja-JP")} ${kind} ${text}`);
    if (this.events.length > 120) this.events.shift();
  }

  report(): string {
    return ["播客字幕", ...this.lines(), "", ...this.events].join("\n");
  }

  // ───────────── 内部 ─────────────

  private lines(): string[] {
    const { episode, mt } = this.options;
    return [
      `${episode.channelTitle}「${episode.rawTitle}」`,
      this.cues.length > 0 ? `官方逐字稿 ${this.cues.length} 句` : "还没有逐字稿",
      `翻译：${mt == null ? "没有（只显示日文）" : providerLabel(mt)}，发了 ${this.batches} 批`,
    ];
  }

  private async load(): Promise<void> {
    const { episode } = this.options;
    // 嘉宾的名字给翻译用；章节多半已经取过了，取不到也不要紧。
    const chapters = await fetchEpisodeChapters(episode.id).catch(() => null);
    const guests = [...new Set([episode.title.guest, ...(chapters ?? []).map((chapter) => chapter.guest)].filter((name): name is string => name != null))];
    this.glossary = Glossary.fromProgram({ ...this.program(), performer: guests.join("、") }, episode.stationName, []);
    for (let tries = 1; !this.stopped; tries += 1) {
      try {
        const chunks = await fetchEpisodeTranscript(episode.id, this.abort.signal);
        if (this.stopped) return;
        if (chunks == null) {
          this.options.onNone();
          return;
        }
        this.cues = segmentScript(cleanScript(chunks).chunks)
          .filter((line) => !HALLUCINATIONS.test(line.text))
          .map((line, index) => ({
            id: index + 1, start: line.start, end: line.end, jaRaw: line.text, ja: cleanFillers(line.text), zh: null,
            zhState: this.options.mt == null ? "off" as const : "pending" as const, zhTries: 0, chunkId: 0,
          }))
          .filter((cue) => cue.ja !== "");
        this.status = { phase: "done" };
        this.note("script", `${this.cues.length} 句`);
        this.notify();
        this.pump();
        return;
      } catch (error) {
        if (this.stopped) return;
        this.note("script", (error as Error).message);
        if (tries >= LOAD_RETRIES) {
          this.status = { phase: "error", error: "network", detail: (error as Error).message };
          this.notify();
          return;
        }
        await new Promise((resolve) => window.setTimeout(resolve, 1_500 * tries));
      }
    }
  }

  /** 提示词要一份「节目」：频道名当节目名。 */
  private program(): ProgramEntry {
    const { episode } = this.options;
    return { stationId: "", title: episode.channelTitle, description: "", performer: null, startAt: "", endAt: "", info: null, imageUrl: null, url: null };
  }

  private notify(): void {
    this.version += 1;
    if (this.scheduled) return;
    this.scheduled = true;
    requestAnimationFrame(() => {
      this.scheduled = false;
      for (const listener of this.listeners) listener();
    });
  }

  private needsTurn(withinMs: number): boolean {
    if (this.stopped || !this.playing || !this.visible || !this.wantsChinese || this.options.mt == null) return false;
    if (this.translateProblem?.kind === "limit") return true;
    const position = this.options.getPosition();
    return this.cues.some((cue) => (cue.zhState === "pending" || cue.zhState === "streaming") && cue.end >= position && cue.start <= position + withinMs);
  }

  /** 播放位置往后还没翻的，一批一批发；眼前的急，可以多开一个请求。 */
  private pump(): void {
    if (this.stopped || this.options.mt == null || !this.wantsChinese || performance.now() < this.retryAt) return;
    if (!this.visible || document.hidden) return;
    while (this.inflight < 2) {
      const position = this.options.getPosition();
      const until = position + (this.playing ? LEAD_MS : PAUSED_LEAD_MS);
      const pending = this.cues.filter((cue) => cue.zhState === "pending" && cue.end >= position - BEHIND_MS && cue.start <= until);
      if (pending.length === 0) return;
      const first = pending[0];
      const urgent = first.start - position < URGENT_MS;
      if (this.inflight > 0 && !urgent) return;
      // 离得还远、又攒不够一批的，等一等再发，省得一两句就发一次。
      if (!urgent && until - first.start < BATCH_MS) return;
      const batch = pending.filter((cue) => cue.start - first.start < BATCH_MS).slice(0, BATCH_LINES);
      this.inflight += 1;
      void this.translate(batch).finally(() => {
        this.inflight -= 1;
        this.pump();
      });
    }
  }

  private async translate(batch: Cue[]): Promise<void> {
    const { episode, mt } = this.options;
    if (mt == null) return;
    for (const cue of batch) cue.zhState = "streaming";
    this.batches += 1;
    const from = batch[0].start;
    const before = this.cues.filter((cue) => cue.zh != null && cue.zhState === "done" && cue.end <= from + 1).slice(-6).map((cue) => ({ ja: cue.jaRaw, zh: cue.zh ?? "" }));
    const prompt = buildPrompt(episode.stationName, this.program(), this.glossary, before, batch.map((cue) => ({ ja: cue.jaRaw })));
    const chars = batch.reduce((sum, cue) => sum + cue.jaRaw.length, 0);
    const apply = (content: string, complete: boolean) => {
      let changed = false;
      for (const [n, zh] of parseTranslations(content, batch.length, complete)) {
        if (batch[n - 1].zh !== zh) {
          batch[n - 1].zh = zh;
          changed = true;
        }
      }
      if (changed) this.notify();
    };
    try {
      const result = await streamChat(mt, prompt, Math.min(2000, 400 + 2 * chars), (content) => apply(content, false), this.abort.signal);
      recordChat(mt.custom, result.usage);
      this.failures = 0;
      this.translateProblem = null;
      apply(result.content, true);
      for (const cue of batch) cue.zhState = cue.zh != null ? "done" : "error";
      const notes = absorbGlossaryNotes(result.content, this.glossary, batch.map((cue) => cue.jaRaw).join("\n"));
      if (notes.corrected.length > 0) for (const cue of this.cues) cue.ja = this.glossary.applyCorrections(cleanFillers(cue.jaRaw));
    } catch (error) {
      if (this.stopped) return;
      const kind = problemKind(error);
      const retry = isTransient(kind);
      this.note("translate", (error as Error).message);
      for (const cue of batch) {
        if (cue.zh != null) cue.zhState = "done";
        else {
          cue.zhTries += 1;
          cue.zhState = retry || cue.zhTries < 2 ? "pending" : "error";
        }
      }
      this.failures += 1;
      this.retryAt = performance.now() + Math.min(30_000, 1_500 * 2 ** (this.failures - 1));
      if (!retry || this.failures >= 2) this.translateProblem = { kind, detail: (error as Error).message };
    }
    this.notify();
  }
}
