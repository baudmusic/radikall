/**
 * 回听字幕引擎（v1，spec 第 0、4、6 节）。只在用户打开字幕时才 import 这个模块（单独一个 chunk，PWA 不预缓存）。
 *
 * 一轮循环处理播放位置往后的一个窗口（第一窗 24 s，之后 60 s）：
 *   拉分片 → ADTS 换成 m4a → decodeAudioData（16 kHz）→ 找停顿切 8–15 s 的段 → YAMNet 判断唱歌 / 纯音乐（跳过）
 *   → 说话的段：回听先用 radiko 官方的逐字稿（transcript.ts，时间准、不花钱），稿子里没有的才并发送 Qwen3-ASR → 按顺序：非日语丢弃、硬切处去重、分句、按字数估时间 → 进翻译队列（约 40 s 一批）。
 * 唱歌、放音乐的段顺手算出每个音什么时候响（onsets.ts），播放页上的「五音谱」照它画。
 * 没填 key 时也能开：官方逐字稿显示日文，不翻译。
 * 只提前处理到播放位置往后 5 分钟；暂停、页面隐藏时停下，回来再补。拖动到没处理过的地方，从新位置开一段新的。
 *
 * 直播（v2，spec 第 5 节）用同一条流水线：播放器落后最新的分片 30 秒，这里有新分片就处理（live.ts），攒够一段就切。
 * 直播没有头尾，节目换档时换一份术语表（Scene），字幕不断。
 */
import { songsBetween } from "../../nowPlaying/songsBetween";
import { parseTokyoCompactTimestamp } from "../../broadcastDay";
import { fetchTranscript, type TranscriptChunk } from "../../chapters/radikoContent";
import type { LiveSession, TimefreeSession } from "../../radiko/stream";
import type { ProgramEntry } from "../../types";
import { LIVE_DELAY_SEC } from "../liveDelay";
import { muxAdts, muxM4a, type AacFrame } from "./aac";
import { decodeMono16k, findPauses, planPauseChunks, type DecodeResult } from "./audio";
import { AudioWork } from "./audioWork";
import { Diagnostics } from "./diagnostics";
import { LiveSource } from "./live";
import type { Onset } from "./onsets";
import { isTransient, problemKind, type ProblemKind } from "./problem";
import { ApiError, streamChat, transcribe } from "./siliconflow";
import { HALLUCINATIONS, cleanFillers, cutNormalized, nonJapanese, norm, seamMatchLen, splitSentences, squashRepeats } from "./text";
import { TimefreeSource, mapLimit, type AudioSource } from "./timefree";
import { Glossary, MAX_NEW_TERMS, absorbGlossaryNotes, buildPrompt, parseTranslations } from "./translator";
import { directRouteBlocked } from "../../audioRoute";
import { setSubtitleTurn } from "../../translate/turn";
import type { SubtitleFeed } from "../feed";
import { providerLabel, type Provider } from "../providers";
import { recordAsr, recordChat } from "../usage";
import { GIVE_UP_MS, SPLIT_AFTER_MS, listen, type Heard } from "./listen";
import { cleanScript, fitToVoice, scriptCoverage, segmentScript, type CleanScript, type ScriptLine } from "./transcript";
import { YamnetClient, isQuiet, musicGaps, scoreRange, trimMusicEdges, type ChunkMusicScore, type YamnetWindow } from "./yamnet";

import { LEAD_MAX_MS, LEAD_MIN_MS, leadFor, ListenTracker } from "./lead";

export { checkEndpoint, checkKey } from "./siliconflow";
export { runSelfTest } from "./selfTest";
export { yamnetCached, YAMNET_DOWNLOAD_BYTES } from "./yamnet";

const FIRST_WINDOW_MS = 24_000;
const WINDOW_MS = 60_000;
/** 音乐识别模型还在下载时只提前这么多（这段时间的段不经过音乐识别就送转写）。 */
const LEAD_WHILE_MODEL_LOADING_MS = 45_000;
const BATCH_MS = 40_000;
const ASR_CONCURRENCY = 3;
/** 一段说话里官方逐字稿写到的不到这么多，就当稿子缺了，照旧送转写。 */
const SCRIPT_MIN_COVERAGE = 0.4;
/** 能转写时，官方逐字稿最多等这么久；等不到这一窗先转写，下一窗再看。 */
const SCRIPT_WAIT_MS = 4_000;
/** 官方稿卡住的地方在一段说话里超过这么久，这一段改送转写。 */
const STUCK_WORTH_MS = 1_500;
/** 离播放位置不到这么远的算急的。 */
const URGENT_MS = 30_000;
/** 对时间时往前往后各多看这么远的逐字稿和声音。 */
const SCRIPT_REACH_MS = 60_000;
/** 上一窗没收、这一窗算出来又早了一点的行，差这么多以内补在开头。 */
const LATE_LINE_MS = 6_000;
/** 两段音乐隔得这么近就当是同一首。 */
const MUSIC_JOIN_MS = 2_500;

/**
 * 直播：没处理的音频超过这么多才动手切。停顿在 8–15 秒之间找，要看到 15 秒才知道哪个最好；硬切时后面还要重叠 1.5 秒。
 */
const LIVE_MIN_AUDIO_MS = 16_500;
/** 直播一次只处理十几秒，太短，算不准「比平时安静多少」：往前多看这么多。 */
const LIVE_CONTEXT_MS = 20_000;
/** 播放器离最新的分片比这还近，字幕就赶不上了（没按要求晚开始播，或者卡顿后跳到了前面）：让它退回去。 */
const LIVE_TOO_CLOSE_MS = 18_000;
/** 直播一开就是几个小时，过去的字幕只留这么久。 */
const LIVE_KEEP_MS = 10 * 60_000;
/** 直播时隔这么久重新取一次 ON AIR 曲，更新术语表。 */
const LIVE_SONGS_MS = 3 * 60_000;

/** 直播时引擎要向播放页要的东西。 */
export interface LiveOptions {
  /** 播放器正在用的直播会话（沿用，省一次认证）。 */
  getSession: () => LiveSession | null;
  /** 某一刻在播的节目；还不知道时为 null。 */
  getProgram: (atMs: number) => ProgramEntry | null;
  /** 让播放器往回退这么多毫秒。 */
  holdBack: (ms: number) => void;
}

/** 一档节目和它的术语表。回听只有一个；直播换档就换。 */
interface Scene {
  program: ProgramEntry;
  glossary: Glossary;
  start: number;
  end: number;
  /** 上次取 ON AIR 曲的时间（performance.now()）。 */
  songsAt: number;
}

export interface EngineOptions {
  /** 转写、翻译各用哪家（默认都是硅基流动国内站；见 ../providers.ts）。没填 key 时是 null：只有官方逐字稿的日文。 */
  asr: Provider | null;
  mt: Provider | null;
  /** 回听的那一档；直播时是打开字幕那一刻的节目，换档以后按 live.getProgram。 */
  program: ProgramEntry;
  /** 有这一项就是直播。 */
  live?: LiveOptions;
  stationName: string;
  preferredAreaId: string;
  /** 播放器正在播的那一刻（毫秒，PROGRAM-DATE-TIME）。 */
  getPosition: () => number | null;
  /** 播放器的回听会话（同一档时沿用，省一次认证）。 */
  getPlayerSession?: () => TimefreeSession | null;
}

export interface Cue {
  id: number;
  start: number;
  end: number;
  /** Qwen3-ASR 的原始结果（去重后），翻译用它。 */
  jaRaw: string;
  /** 显示用：清理口头语、按术语表更正过。 */
  ja: string;
  zh: string | null;
  /** off：没有翻译服务，只显示日文。 */
  zhState: "pending" | "streaming" | "done" | "error" | "off";
  /** 翻译请求失败过几次（服务拒绝 2 次就不再试，只显示日文；断网、限流不算在内，一直试到播过去）。 */
  zhTries: number;
  chunkId: number;
}

export interface ChunkView {
  id: number;
  start: number;
  end: number;
  ownStart: number;
  ownEnd: number;
  /** 两头修剪后真正送 ASR、字幕时间也按它分的范围（没剪时等于 start–end / ownStart–ownEnd）。 */
  sendStart: number;
  sendEnd: number;
  speechStart: number;
  speechEnd: number;
  forcedStart: boolean;
  state: "queued" | "asr" | "speech" | "music" | "empty" | "error";
  reason?: "yamnet" | "non-japanese";
  /** 用的是官方逐字稿，没有送转写。 */
  scripted?: boolean;
  /** 没人说话，也不是音乐：什么都不出。 */
  quiet?: boolean;
  music: ChunkMusicScore | null;
  rawText?: string;
  dupText?: string;
  asrMs?: number;
}

export type EnginePhase = "starting" | "model" | "working" | "ahead" | "live" | "paused" | "done" | "error";

export interface EngineStatus {
  phase: EnginePhase;
  /** 下载模型的进度（0–1），phase = model 时有。 */
  progress?: number;
  /** 已经处理到播放位置往后多少毫秒。 */
  aheadMs?: number;
  /** phase = error 时有。 */
  error?: ProblemKind;
  detail?: string;
}

/** 没填 key 又没有官方逐字稿 / key 无效 / 余额不足 / 限流 / 服务拒绝（模型名填错之类，重试也没用）/ 网络 / 其他。 */
export type { ProblemKind } from "./problem";

/** 连着这么多段被转写服务拒绝（4xx），就当是设置不对，停下来提示。 */
const MAX_REJECTED = 3;

interface Run {
  start: number;
  end: number;
  forcedEnd: boolean;
  fresh: boolean;
  /** 这一段最后几段说话的转写（保留部分），硬切处去重用。 */
  lastText: string;
}

/** 音乐从处理范围的最开头就在响（差这么点以内），说明是从歌的中间开始听的。 */
const CUT_START_MS = 4_000;

/** 一段连着的音乐。 */
export interface MusicSpan {
  start: number;
  end: number;
  /** 从歌的中间开始听的：start 只是开始处理的那一刻，歌其实更早就响了。 */
  cutStart?: boolean;
}

export interface CueLookup {
  cue: Cue | null;
  previous: Cue | null;
  /** 播放位置落在被跳过的音乐段里。 */
  music: ChunkView | null;
  /** 播放位置已经处理过（不管有没有字幕）。 */
  covered: boolean;
  /** 播放位置这一段转写服务不收，没有字幕。 */
  failed: boolean;
}

const sleep = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

export class SubtitleEngine implements SubtitleFeed {
  readonly diag = new Diagnostics();
  status: EngineStatus = { phase: "starting" };
  cues: Cue[] = [];
  chunks: ChunkView[] = [];
  version = 0;
  /** 音乐段里的音，按时间排好；onsetVersion 变了说明有新的。 */
  onsets: Onset[] = [];
  onsetVersion = 0;
  private spans: MusicSpan[] = [];
  /** 官方逐字稿：undefined 还没取到，null 没有。 */
  private script: TranscriptChunk[] | null | undefined = undefined;
  /** 逐字稿重新断好的一行行。 */
  private scriptText: ScriptLine[] = [];
  /** 官方逐字稿卡住、没写下来的几段时间：有转写的 key 时，说话的部分送转写补上。 */
  private scriptStuck: CleanScript["stuck"] = [];
  private scriptLoading: Promise<void> = Promise.resolve();
  /** 已经放进字幕的那几行（scriptText 里第几行）。 */
  private readonly scriptUsed = new Set<number>();
  /** 分过类的窗口，按时间排好，t 是绝对时刻（秒）：看前面是不是一直在放歌、哪里没人说话。 */
  private heard: YamnetWindow[] = [];

  private readonly source: AudioSource;
  /** 直播时和 source 是同一个。 */
  private readonly live: LiveSource | null;
  private scenes: Scene[];
  private heldBackAt = 0;
  /** 播放器接上以后，落后多少记过一次了（报告里看晚播有没有生效）。 */
  private liveNoted = false;
  private modelRequested = false;
  private readonly yamnet: YamnetClient;
  private readonly audioWork = new AudioWork();
  private readonly mix = (channels: Float32Array[], rate: number) => this.audioWork.mono(channels, rate);
  private readonly abort = new AbortController();
  private readonly listeners = new Set<() => void>();
  private runs: Run[] = [];
  private stopped = false;
  /** 出了重试也没用的错，不再处理（改了设置会重新建引擎）。 */
  private halted = false;
  private playing = true;
  /** 正在进行的翻译请求数（最多 2，见 pumpTranslation）。 */
  private inflight = 0;
  private windowBusy = false;
  private errorStreak = 0;
  /** 连着被转写服务拒绝了几段。 */
  private rejected = 0;
  /** 翻译连着失败了几批，和下次什么时候再试（performance.now()）。 */
  private mtFailures = 0;
  private mtRetryAt = 0;
  /** 「只看日文」时不翻译，不花钱；切回来再从现在这一句翻起。 */
  private wantsChinese = true;
  private releaseTurn: (() => void) | null = null;
  /** 翻译出了问题、字幕只剩日文时有，播放页上提示。 */
  translateProblem: { kind: ProblemKind; detail: string } | null = null;
  /** 连续听了多久，决定提前处理多远（lead.ts）。 */
  private listening = new ListenTracker();
  private nextCueId = 1;
  private nextChunkId = 1;
  private wakeUp: (() => void) | null = null;
  private notifyScheduled = false;
  private memoryTimer: number | null = null;
  private hiddenAt: number | null = null;
  /** 页面到后台 / 回到前台都记一笔：报告里才分得清提前量被重置是因为拖动，还是锁屏（含 iPhone 自动锁屏）或切 App。 */
  private readonly onVisibility = () => {
    if (document.visibilityState === "hidden") {
      this.hiddenAt ??= performance.now();
      this.diag.event("page", `到后台（锁屏或切到别的 App）${this.playing ? "，播放中" : ""}`);
    } else if (this.hiddenAt != null) {
      this.diag.event("page", `回到前台，离开 ${Math.round((performance.now() - this.hiddenAt) / 1000)} s`);
      this.hiddenAt = null;
    }
    this.wake();
  };

  constructor(private readonly options: EngineOptions) {
    this.diag.customAsr = options.asr?.custom ?? false;
    this.diag.customMt = options.mt?.custom ?? false;
    this.live = options.live == null ? null : new LiveSource(options.program.stationId, options.preferredAreaId, this.diag, options.live.getSession);
    this.source = this.live ?? new TimefreeSource(options.program, options.preferredAreaId, this.diag, options.getPlayerSession);
    // 回听的一档从头管到尾；直播的按节目表的起止，没有节目表时也先用着。
    this.scenes = [this.createScene(options.program, options.live != null)];
    this.yamnet = new YamnetClient((progress) => {
      if (this.status.phase === "model" || this.status.phase === "starting") {
        this.setStatus({ phase: "model", progress: progress.received / progress.total });
      }
    });
  }

  start(): void {
    this.releaseTurn = setSubtitleTurn((withinMs) => this.needsTurn(withinMs));
    document.addEventListener("visibilitychange", this.onVisibility);
    this.memoryTimer = window.setInterval(() => this.diag.sampleMemory(), 10_000);
    this.diag.event("start", `${this.options.program.stationId} ${this.live != null ? "直播 " : ""}${this.options.program.startAt}「${this.options.program.title}」`);
    // 直播要等新的流出声再下载模型（见 loop）：第一次有 4 MB，网慢时会和播放器抢，声音就断得更久。
    if (this.live == null) this.loadModel();
    this.scriptLoading = this.loadScript();
    void this.seedGlossaryWithSongs(this.scenes[0]);
    void this.loop();
  }

  private async loadScript(): Promise<void> {
    if (this.live != null) {
      this.script = null;
      return;
    }
    const t0 = performance.now();
    try {
      const { stationId, startAt } = this.options.program;
      const chunks = await fetchTranscript(stationId, startAt, this.abort.signal);
      const clean = chunks == null ? null : cleanScript(chunks);
      this.script = clean?.chunks ?? null;
      this.scriptStuck = clean?.stuck ?? [];
      this.scriptText = segmentScript(this.script ?? []);
      this.diag.event("script", this.script == null ? "没有官方逐字稿，全部送转写" : `官方逐字稿 ${this.script.length} 小段${this.scriptStuck.length > 0 ? `，卡住 ${this.scriptStuck.length} 处` : ""}，${Math.round(performance.now() - t0)} ms`);
    } catch (error) {
      this.script = null;
      if (!this.stopped) this.diag.event("script", `取官方逐字稿失败：${(error as Error).message}`);
    }
    this.wake();
  }

  private loadModel(): void {
    if (this.modelRequested) return;
    this.modelRequested = true;
    const t0 = performance.now();
    this.yamnet.load().then(
      (info) => {
        this.diag.yamnetInfo = info;
        this.diag.yamnetLoadMs = performance.now() - t0;
        this.diag.wasmHeapBytes = info.heapBytes;
        this.diag.event("yamnet", `加载完成 ${Math.round(this.diag.yamnetLoadMs)} ms`);
        if (this.status.phase === "model") this.setStatus({ phase: "working" });
        this.wake();
      },
      (error: Error) => {
        this.diag.yamnetError = error.message;
        this.diag.event("yamnet", `加载失败：${error.message}`);
        if (this.status.phase === "model") this.setStatus({ phase: "working" });
        this.wake();
      },
    );
  }

  stop(): void {
    this.stopped = true;
    this.releaseTurn?.();
    this.abort.abort();
    this.yamnet.dispose();
    this.audioWork.dispose();
    document.removeEventListener("visibilitychange", this.onVisibility);
    if (this.memoryTimer != null) window.clearInterval(this.memoryTimer);
    this.wake();
  }

  /** 翻译出了问题时，用户点了「重试」：不等间隔，马上再试；被拒绝过的也重来。 */
  retryTranslation(): void {
    const position = this.position() ?? 0;
    for (const cue of this.cues) {
      if (cue.zhState === "error" && cue.zh == null && cue.end >= position - 5_000) {
        cue.zhState = "pending";
        cue.zhTries = 0;
      }
    }
    this.mtRetryAt = 0;
    this.pumpTranslation();
  }

  setWantsChinese(on: boolean): void {
    if (this.wantsChinese === on) return;
    this.wantsChinese = on;
    this.diag.event("mt", on ? "显示中文，开始翻译" : "只看日文，不翻译");
    this.pumpTranslation();
  }

  /** 播放位置往后这么久以内还有没翻好的：页面上别的翻译先等一等。 */
  private needsTurn(withinMs: number): boolean {
    if (this.stopped || !this.playing || !this.wantsChinese || this.options.mt == null) return false;
    if (this.translateProblem?.kind === "limit") return true;
    const position = this.position();
    if (position == null) return false;
    return this.cues.some((cue) => (cue.zhState === "pending" || cue.zhState === "streaming") && cue.end >= position && cue.start <= position + withinMs);
  }

  setPlaying(playing: boolean): void {
    if (playing !== this.playing) this.diag.event("player", playing ? "继续播放" : "暂停");
    this.playing = playing;
    this.wake();
  }

  /** 引擎外面的事（比如屏幕常亮）也记进诊断报告的事件里。 */
  note(kind: string, text: string): void {
    this.diag.event(kind, text);
  }

  subscribe(listener: () => void): () => void {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  }

  /** 播放位置上该显示什么。 */
  lookup(position: number): CueLookup {
    let current: Cue | null = null;
    let previous: Cue | null = null;
    for (let i = 0; i < this.cues.length; i++) {
      const cue = this.cues[i];
      if (cue.start > position) break;
      if (position < cue.end) {
        current = cue;
        previous = this.cues[i - 1] ?? null;
      } else {
        previous = cue;
      }
    }
    // 「上一句」只留最近的：拖动以后不要把半小时前那句显示出来。
    if (previous != null && position - previous.end > 15_000) previous = null;
    const chunk = this.chunks.find((c) => position >= c.ownStart && position < c.ownEnd) ?? null;
    const covered = this.runs.some((run) => position >= run.start && position < run.end);
    // 被两头剪掉的那一截也是歌：没字幕时显示「♪」。
    const inTrimmedMusic = chunk?.state === "speech" && (position < chunk.speechStart || position >= chunk.speechEnd);
    return { cue: current, previous, music: chunk?.state === "music" || inTrimmedMusic ? chunk : null, covered, failed: chunk?.state === "error" };
  }

  /** 播放位置所在（或者 aheadMs 以内就要开始）的那段音乐。 */
  musicAt(position: number, aheadMs = 0): MusicSpan | null {
    const span = this.spans.find((item) => position + aheadMs >= item.start && position < item.end);
    if (span == null) return null;
    const cutStart = this.runs.some((run) => span.start >= run.start - 1_000 && span.start <= run.start + CUT_START_MS);
    return { ...span, cutStart };
  }

  /** 有没有在翻译（没填 key 时只有日文）。 */
  get translating(): boolean {
    return this.options.mt != null;
  }

  report(): string {
    return this.diag.report({
      // 播放器起播时直连不通会记下来（audioRoute.ts）；字幕自己拉分片时换路另有 route 事件。
      audioRoute: directRouteBlocked() ? "经 Worker（起播时直连不通）" : "直连 radiko",
      script: this.script == null ? "没有官方逐字稿" : `官方逐字稿 ${this.script.length} 小段`,
      asr: this.options.asr == null ? "没有" : providerLabel(this.options.asr),
      mt: this.options.mt == null ? "没有（只显示日文）" : providerLabel(this.options.mt),
      program: this.scenes.map(({ program }) => `${program.stationId} ${this.live != null ? "直播 " : ""}${program.startAt}–${program.endAt}「${program.title}」`).join(" → "),
      glossary: this.glossary.entries.map((e) => `${e.ja}${e.reading ? `(${e.reading})` : ""}[${e.note}]`).join("、"),
      // 只被提过一次、还没收进术语表的新名字（再出现一次才收）。
      glossaryCandidates: [...this.glossary.candidates.values()].map((c) => c.entry.ja).join("、") || "无",
    });
  }

  // ───────────── 内部 ─────────────

  private notify(): void {
    this.version++;
    if (this.notifyScheduled) return;
    this.notifyScheduled = true;
    requestAnimationFrame(() => {
      this.notifyScheduled = false;
      for (const listener of this.listeners) listener();
    });
  }

  private setStatus(status: EngineStatus): void {
    const same = this.status.phase === status.phase && this.status.error === status.error
      && Math.round((this.status.progress ?? 0) * 100) === Math.round((status.progress ?? 0) * 100)
      && Math.round((this.status.aheadMs ?? 0) / 10_000) === Math.round((status.aheadMs ?? 0) / 10_000);
    this.status = status;
    if (!same) this.notify();
  }

  private wake(): void {
    const wake = this.wakeUp;
    this.wakeUp = null;
    wake?.();
  }

  private idle(ms: number): Promise<void> {
    return new Promise((resolve) => {
      const timer = window.setTimeout(() => {
        this.wakeUp = null;
        resolve();
      }, ms);
      this.wakeUp = () => {
        window.clearTimeout(timer);
        resolve();
      };
    });
  }

  /** 现在（最近一档）的术语表。 */
  get glossary(): Glossary {
    return this.scenes[this.scenes.length - 1].glossary;
  }

  private createScene(program: ProgramEntry, live: boolean): Scene {
    const start = live ? parseTokyoCompactTimestamp(program.startAt) : null;
    const end = live ? parseTokyoCompactTimestamp(program.endAt) : null;
    return {
      program,
      glossary: Glossary.fromProgram(program, this.options.stationName, []),
      start: start ?? -Infinity,
      end: end ?? (live ? -Infinity : Infinity),
      songsAt: performance.now(),
    };
  }

  /** 这一刻属于哪一档。直播走到没见过的时间就问一次节目表；还问不到时先用最近的一档，下次再问。 */
  private sceneAt(ms: number): Scene {
    const known = this.scenes.find((scene) => ms >= scene.start && ms < scene.end);
    if (known != null) return known;
    const program = this.options.live?.getProgram(ms);
    if (program == null) return this.scenes[this.scenes.length - 1];
    const scene = this.createScene(program, true);
    // 刚打开时节目表还没到、用台名顶着的那一份，换成真的。
    this.scenes = [...this.scenes.filter((item) => item.end > ms - LIVE_KEEP_MS), scene].sort((a, b) => a.start - b.start);
    this.diag.event("program", `${program.startAt}「${program.title}」`);
    void this.seedGlossaryWithSongs(scene);
    return scene;
  }

  private async seedGlossaryWithSongs(scene: Scene): Promise<void> {
    const { program, glossary } = scene;
    scene.songsAt = performance.now();
    if (program.startAt === "" || program.endAt === "") return;
    try {
      const songs = await songsBetween(program.stationId, program.startAt, program.endAt);
      let added = 0;
      for (const song of songs.slice(0, 30)) {
        if (song.artist && glossary.add({ ja: song.artist, note: "歌手" })) added++;
        if (song.title && glossary.add({ ja: song.title, note: "曲名" })) added++;
      }
      if (this.live == null || added > 0) {
        this.diag.event("glossary", `出演者 ${glossary.entries.filter((e) => e.note === "出演者").length} 个，ON AIR 曲 +${added}`);
      }
    } catch (error) {
      this.diag.event("glossary", `取 ON AIR 曲失败：${(error as Error).message}`);
    }
  }

  private runFor(position: number): Run {
    let run = this.runs.find((r) => position >= r.start - 1500 && position <= r.end + 3000);
    if (run == null) {
      // 拖到了没处理过的地方：从这里开一段新的（第一窗短一些，字幕出得快）。
      run = { start: position, end: position, forcedEnd: false, fresh: true, lastText: "" };
      this.runs.push(run);
      this.runs.sort((a, b) => a.start - b.start);
      this.diag.startJump(position);
      this.diag.event("run", `从 ${new Date(position).toLocaleTimeString("ja-JP", { timeZone: "Asia/Tokyo" })} 开始处理`);
    }
    return run;
  }

  private async loop(): Promise<void> {
    // 没填 key 时字幕全靠官方逐字稿，等它有了结果再开始。
    if (this.options.asr == null) {
      await this.scriptLoading;
      if (this.stopped) return;
      if (this.script == null) {
        this.halted = true;
        this.setStatus({ phase: "error", error: "nokey" });
        return;
      }
    }
    while (!this.stopped && !this.halted) {
      if (!this.playing || document.visibilityState === "hidden") {
        this.listening.pause();
        if (this.status.phase !== "error") this.setStatus({ phase: "paused" });
        await this.idle(5_000);
        continue;
      }
      const position = this.position();
      if (position == null) {
        this.liveNoted = false;
        await this.idle(500);
        continue;
      }
      if (this.live != null) {
        this.loadModel();
        await this.stepLive(this.live, position);
        continue;
      }
      const listened = this.listening.observe(position);
      const reset = this.listening.reset;
      if (reset != null) {
        const jump = `${reset.deltaMs >= 0 ? "往后" : "往前"} ${Math.round(Math.abs(reset.deltaMs) / 1000)} s`;
        const stopped = reset.stoppedMs > 0 ? `，之前暂停或在后台约 ${Math.round(reset.stoppedMs / 1000)} s` : "";
        this.diag.event("lead", `换位置（比预期${jump}${stopped}），提前量回到 ${(LEAD_MIN_MS / 60_000).toFixed(1)} 分钟`);
      }
      const run = this.runFor(position);
      const done = run.end >= this.source.programEnd - 300;
      const modelPending = !this.yamnet.isReady && this.diag.yamnetError == null;
      const grown = leadFor(listened);
      const lead = modelPending ? Math.min(LEAD_WHILE_MODEL_LOADING_MS, grown) : grown;
      this.diag.lead = { now: lead, min: LEAD_MIN_MS, max: LEAD_MAX_MS, done };
      if (done) {
        this.setStatus({ phase: "done" });
        this.pumpTranslation();
        await this.idle(2_000);
        continue;
      }
      if (run.end - position > lead) {
        if (this.status.phase !== "model") this.setStatus({ phase: "ahead", aheadMs: run.end - position });
        this.pumpTranslation();
        await this.idle(1_000);
        continue;
      }
      if (this.status.phase !== "model" && this.status.phase !== "error") {
        this.setStatus({ phase: "working", aheadMs: Math.max(0, run.end - position) });
      }
      await this.attempt(() => this.processWindow(run));
    }
  }

  /** 做一步，出错时按种类处理：能重试的隔一会儿再来，重试也没用的（key、余额、模型名填错）停下来。 */
  private async attempt(step: () => Promise<void>): Promise<void> {
    try {
      await step();
      this.errorStreak = 0;
    } catch (error) {
      if (this.stopped) return;
      this.errorStreak++;
      const message = error instanceof Error ? `${error.name}: ${error.message}` : String(error);
      this.diag.event("error", message);
      const kind = problemKind(error);
      if (!isTransient(kind)) {
        // 停在出错的状态。改了设置会重新建引擎。
        this.setStatus({ phase: "error", error: kind, detail: message });
        this.halted = true;
        return;
      }
      // 第一次多半是抖了一下，提前量还够，不吓人；连着两次再提示。
      if (this.errorStreak >= 2) this.setStatus({ phase: "error", error: kind, detail: message });
      // 直播没有多少提前量，重试要快一些，最多隔 8 秒。
      await this.idle(Math.min(this.live != null ? 8_000 : 30_000, (this.live != null ? 1_000 : 2_000) * this.errorStreak));
      if (this.status.phase === "error") this.setStatus({ phase: "working" });
    }
  }

  /** 直播的一步：有够切一段的新音频就处理，没有就等下一个分片。 */
  private async stepLive(live: LiveSource, position: number): Promise<void> {
    await this.attempt(async () => {
      const newest = await live.newest(this.abort.signal);
      if (newest == null) {
        await this.idle(live.pollInMs);
        return;
      }
      const behind = newest - position;
      if (!this.liveNoted) {
        this.liveNoted = true;
        this.diag.event("live", `播放器接上：落后最新音频 ${(behind / 1000).toFixed(1)} s（这个台最新的音频比真实时间晚 ${((Date.now() - newest) / 1000).toFixed(0)} s）`);
      }
      if (behind < LIVE_TOO_CLOSE_MS && performance.now() - this.heldBackAt > 15_000) {
        this.heldBackAt = performance.now();
        this.diag.event("live", `播放位置只落后 ${(behind / 1000).toFixed(1)} s，退回 ${LIVE_DELAY_SEC} s`);
        this.options.live?.holdBack(LIVE_DELAY_SEC * 1000 - behind);
        await this.idle(1_000);
        return;
      }
      this.dropOld(position);
      const scene = this.sceneAt(position);
      if (performance.now() - scene.songsAt > LIVE_SONGS_MS) void this.seedGlossaryWithSongs(scene);
      const run = this.runFor(position);
      this.diag.live = { behindMs: behind, aheadMs: run.end - position };
      if (newest - run.end > LIVE_MIN_AUDIO_MS) {
        if (this.status.phase !== "model" && run.end <= position) this.setStatus({ phase: "working" });
        await this.processWindow(run);
        return;
      }
      if (this.status.phase !== "model") this.setStatus({ phase: "live" });
      this.pumpTranslation();
      await this.idle(live.pollInMs);
    });
  }

  private dropOld(position: number): void {
    const oldest = position - LIVE_KEEP_MS;
    if ((this.chunks[0]?.end ?? Infinity) >= oldest) return;
    this.cues = this.cues.filter((cue) => cue.end >= oldest);
    this.chunks = this.chunks.filter((chunk) => chunk.end >= oldest);
    this.runs = this.runs.filter((run) => run.end >= oldest);
    this.spans = this.spans.filter((span) => span.end >= oldest);
    this.onsets = this.onsets.filter((onset) => onset.at >= oldest);
    this.heard = this.heard.filter((w) => w.t * 1000 >= oldest);
  }

  /** 记下一段音乐，并算出里面的音。pcm 从 origin 开始。 */
  private async addMusic(ranges: readonly MusicSpan[], pcm: Float32Array, origin: number): Promise<void> {
    // 先并成一整段一整段再算：一首歌里各段的强弱才是同一把尺子。
    const joined: MusicSpan[] = [];
    for (const range of [...ranges].filter((item) => item.end > item.start).sort((a, b) => a.start - b.start)) {
      const last = joined[joined.length - 1];
      if (last != null && range.start - last.end < MUSIC_JOIN_MS) last.end = Math.max(last.end, range.end);
      else joined.push({ ...range });
    }
    for (const range of joined) {
      const spans: MusicSpan[] = [];
      for (const span of [...this.spans, { ...range }].sort((a, b) => a.start - b.start)) {
        const last = spans[spans.length - 1];
        if (last != null && span.start - last.end < MUSIC_JOIN_MS) last.end = Math.max(last.end, span.end);
        else spans.push({ ...span });
      }
      this.spans = spans;
      this.notify();
      const found = await this.audioWork.onsets(pcm, (range.start - origin) / 1000, (range.end - origin) / 1000, origin);
      if (this.stopped) return;
      this.onsets = [...this.onsets.filter((onset) => onset.at < range.start || onset.at >= range.end), ...found].sort((a, b) => a.at - b.at);
      this.onsetVersion++;
    }
  }

  private async decode(frames: readonly AacFrame[], config: Parameters<typeof muxM4a>[0]): Promise<DecodeResult> {
    try {
      return await decodeMono16k(muxM4a(config, frames), this.mix);
    } catch (error) {
      this.diag.decodeErrors.push(`m4a：${(error as Error)?.message ?? error}`);
      // m4a 解不开时试试裸 ADTS（诊断里能看出是哪种失败）。
      const result = await decodeMono16k(muxAdts(config, frames), this.mix);
      return { ...result, path: `${result.path}（ADTS 兜底）` };
    }
  }

  private async processWindow(run: Run): Promise<void> {
    this.windowBusy = true;
    try {
      const signal = this.abort.signal;
      const live = this.live;
      const overlapMs = run.forcedEnd ? 1500 : 0;
      const fetchStart = run.end - (live != null ? LIVE_CONTEXT_MS : overlapMs);
      const wait = () => this.idle(live?.pollInMs ?? 5_000);
      const next = this.runs.find((r) => r !== run && r.start > run.end);
      const limit = Math.min(next?.start ?? Infinity, this.source.programEnd);
      const windowEnd = Math.min(run.end + (run.fresh ? FIRST_WINDOW_MS : WINDOW_MS), limit);
      const atLimit = windowEnd >= limit - 50;

      const range = await this.source.fetchRange(fetchStart, windowEnd, signal);
      if (range == null) {
        // 正在播的节目追到直播点附近了，等一会儿再拉。
        await wait();
        return;
      }
      const origin = range.frames[0].t;
      const reachedLimit = atLimit && range.endMs >= windowEnd - 200;
      const decoded = await this.decode(range.frames, range.config);
      const durationSec = Math.min(decoded.pcm.length / 16000, (range.endMs - origin) / 1000);
      this.diag.decodes.push({ path: decoded.path, ms: decoded.ms, audioSec: durationSec });

      const pauses = findPauses(decoded.loudness);
      let planned = planPauseChunks(durationSec, pauses, { firstStart: Math.max(0, (run.end - origin) / 1000), firstForced: run.forcedEnd });
      if (!reachedLimit) {
        if (planned.length <= 1) {
          // 窗口太短切不出段（追到直播点）：等更多音频。
          await wait();
          return;
        }
        planned = planned.slice(0, -1); // 最后一段的结尾是窗口边界，不是停顿，留给下一窗。
      }

      let windows: YamnetWindow[] | null = null;
      if (this.yamnet.isReady) {
        try {
          // 直播往前多看的那 20 秒已经分过类了，只分新的。
          const from = live != null ? Math.max(0, planned[0].start) : 0;
          const result = await this.yamnet.classify(from > 0 ? decoded.pcm.slice(Math.floor(from * 16000)) : decoded.pcm);
          windows = from > 0 ? result.windows.map((w) => ({ ...w, t: w.t + from })) : result.windows;
          this.diag.yamnetClassify.push({ audioSec: durationSec - from, ms: result.ms });
          if (result.heapBytes != null) this.diag.wasmHeapBytes = result.heapBytes;
        } catch (error) {
          this.diag.event("yamnet", `分类失败：${(error as Error).message}`);
        }
      }

      const abs = (sec: number) => origin + sec * 1000;
      const zero = origin / 1000;
      if (windows != null && windows.length > 0) {
        // 重叠的那截以新的为准。
        const fresh = windows.map((w) => ({ ...w, t: w.t + zero }));
        const from = fresh[0].t - 0.01;
        const to = fresh[fresh.length - 1].t + 0.01;
        this.heard = [...this.heard.filter((w) => w.t < from || w.t > to), ...fresh].sort((a, b) => a.t - b.t);
      }
      const views: ChunkView[] = planned.map((p) => {
        const near = windows == null ? null : this.heard.filter((w) => w.t > zero + p.ownStart - 60 && w.t < zero + p.ownEnd);
        const music = near != null ? scoreRange(near, zero + p.ownStart, zero + p.ownEnd) : null;
        const view: ChunkView = {
          id: this.nextChunkId++,
          start: abs(p.start),
          end: abs(p.end),
          ownStart: abs(p.ownStart),
          ownEnd: abs(p.ownEnd),
          sendStart: abs(p.start),
          sendEnd: abs(p.end),
          speechStart: abs(p.ownStart),
          speechEnd: abs(p.ownEnd),
          forcedStart: p.forcedStart,
          state: "queued",
          music,
        };
        if (music?.isMusic) {
          view.state = "music";
          view.reason = "yamnet";
          this.diag.music.yamnet++;
        } else if (near != null) {
          // 两头修剪：DJ 压着前奏说完、歌就开始了的段，只送说话那一截（歌词不会被转出来）。
          const kept = trimMusicEdges(near, zero + p.ownStart, zero + p.ownEnd)?.map((sec) => sec - zero) ?? null;
          if (kept == null) {
            view.state = "music";
            view.reason = "yamnet";
            this.diag.music.yamnet++;
          } else if (kept[0] > p.ownStart || kept[1] < p.ownEnd) {
            view.speechStart = abs(kept[0]);
            view.speechEnd = abs(kept[1]);
            if (kept[0] > p.ownStart) view.sendStart = view.speechStart;
            if (kept[1] < p.ownEnd) view.sendEnd = view.speechEnd;
            this.diag.music.trimmedSec += (p.ownEnd - p.ownStart) - (kept[1] - kept[0]);
          }
          if (view.state !== "music" && isQuiet(near, view.speechStart / 1000, view.speechEnd / 1000)) {
            view.state = "empty";
            view.quiet = true;
            this.diag.music.quiet++;
          }
        }
        return view;
      });
      this.chunks.push(...views);
      this.chunks.sort((a, b) => a.start - b.start);
      this.notify();
      // 歌的段，加上被两头剪掉的那几截。不等它算完，字幕照常往下走。
      const music = views.flatMap((view) => view.state === "music"
        ? [{ start: view.ownStart, end: view.ownEnd }]
        : [{ start: view.ownStart, end: view.speechStart }, { start: view.speechEnd, end: view.ownEnd }].filter((range) => range.end - range.start > 1_500));
      if (music.length > 0) void this.addMusic(music, decoded.pcm, origin);

      // 官方逐字稿写到的段不送转写。
      if (this.script === undefined && this.options.asr != null) await Promise.race([this.scriptLoading, sleep(SCRIPT_WAIT_MS)]);
      const script = this.script ?? null;
      if (script != null) {
        for (const view of views) {
          if (view.state !== "queued") continue;
          const missed = this.scriptStuck.some((range) => Math.min(range.end, view.speechEnd) - Math.max(range.start, view.speechStart) > STUCK_WORTH_MS);
          view.scripted = this.options.asr == null || (!missed && scriptCoverage(script, view.speechStart, view.speechEnd) >= SCRIPT_MIN_COVERAGE);
        }
      }

      // 说话段并发送转写。
      const asr = this.options.asr;
      const failures = new Map<ChunkView, unknown>();
      /** 切成两半重发以后，有一半没等到的段。 */
      const cuts = new Map<ChunkView, Heard>();
      await mapLimit(asr == null ? [] : views.filter((v) => v.state === "queued" && !v.scripted), ASR_CONCURRENCY, async (view) => {
        if (asr == null) return;
        view.state = "asr";
        const ask = async (from: number, to: number, stop: AbortSignal): Promise<string> => {
          const m4a = muxM4a(range.config, range.frames.filter((f) => f.t >= from - 1 && f.t < to));
          const audioSec = (to - from) / 1000;
          try {
            const result = await transcribe(asr, m4a, stop);
            this.diag.asr.push({ ms: result.ms, bytes: m4a.length, audioSec });
            recordAsr(asr.custom, audioSec);
            return result.text;
          } catch (error) {
            // 不等了，但服务那边多半照样算钱。
            if (stop.aborted) recordAsr(asr.custom, audioSec);
            throw error;
          }
        };
        const t0 = performance.now();
        try {
          const heard = await listen(ask, view.sendStart, view.sendEnd, {
            split: !asr.custom,
            urgent: () => live != null || view.sendStart - (this.position() ?? 0) < URGENT_MS,
            signal,
          });
          view.rawText = squashRepeats(heard.text);
          view.asrMs = performance.now() - t0;
          this.rejected = 0;
          if (heard.split != null) this.noteSplit(view, heard);
          if (heard.lost === "all") view.state = "error";
          else if (heard.lost != null) cuts.set(view, heard);
        } catch (error) {
          if (signal.aborted) throw error;
          view.state = "error";
          this.diag.asrErrors.push((error as Error).message);
          const kind = problemKind(error);
          if (kind === "rejected") {
            // 服务不收这一段：单独一段就跳过；模型不存在（404）或者连着几段都不收，是设置不对。
            this.rejected++;
            if ((error as ApiError).status !== 404 && this.rejected < MAX_REJECTED) return;
          }
          failures.set(view, error);
        }
      });

      // 有一段没转成（断网、限流、服务出错）：从那一段起整个退回去，过一会从那里重来，不留空档。
      // 它后面已经转好的也不要了（最多多转几十秒，约 1 分钱），免得和重来的重复。
      const firstFailed = views.findIndex((view) => failures.has(view));
      if (firstFailed >= 0) {
        const dropped = new Set(views.splice(firstFailed));
        this.chunks = this.chunks.filter((chunk) => !dropped.has(chunk));
        planned = planned.slice(0, firstFailed);
      }

      // 按顺序收尾：非日语丢弃、硬切处去重、分句、估时间。
      const scripted = this.scriptLinesFor(views);
      for (const view of views) {
        if (view.state === "music" || view.state === "error" || view.quiet) {
          run.lastText = "";
          continue;
        }
        const cut = cuts.get(view);
        if (cut != null) this.cutLost(view, cut);
        const lines = view.scripted && script != null ? scripted.get(view) ?? [] : null;
        let text = lines != null ? lines.map((line) => line.text).join("") : view.rawText ?? "";
        if (nonJapanese(text).flag) {
          view.state = "music";
          view.reason = "non-japanese";
          this.diag.music.nonJapanese++;
          run.lastText = "";
          void this.addMusic([{ start: view.ownStart, end: view.ownEnd }], decoded.pcm, origin);
          continue;
        }
        if (lines != null) {
          run.lastText = "";
          const kept = lines.filter((line) => !HALLUCINATIONS.test(line.text));
          view.state = kept.length > 0 ? "speech" : "empty";
          this.diag.script.views++;
          this.diag.script.sec += (view.speechEnd - view.speechStart) / 1000;
          if (kept.length > 0) {
            this.diag.music.speech++;
            if (view.music == null) this.diag.music.unscreened++;
            this.pushCues(view, kept);
          }
          continue;
        }
        // 开头被剪过就没有和上一段重叠的那截了，不用去重。
        if (view.forcedStart && view.sendStart === view.start && run.lastText !== "") {
          const k = seamMatchLen(run.lastText.slice(-80), text);
          if (k > 0) {
            const cut = cutNormalized(text, k);
            view.dupText = text.slice(0, cut);
            text = text.slice(cut);
          }
        }
        const sentences = splitSentences(text).filter((s) => !HALLUCINATIONS.test(s));
        if (sentences.length === 0) {
          view.state = "empty";
          continue;
        }
        view.state = "speech";
        this.diag.music.speech++;
        if (view.music == null) this.diag.music.unscreened++;
        run.lastText = (run.lastText + text).slice(-160);
        this.addCues(view, sentences);
      }

      const last = planned[planned.length - 1] as (typeof planned)[number] | undefined;
      if (last != null) {
        run.end = abs(last.ownEnd);
        run.forcedEnd = last.forcedEnd;
      } else if (firstFailed < 0) {
        // 离下一段或节目结尾只剩不到 0.3 s，切不出段（只有到了边界才会这样）：当作处理到了边界。
        // 以前这里直接取最后一个，空数组时报 "undefined is not an object (evaluating '_.ownEnd')"，
        // 这一段卡住不往后走，也不和后面那段合并（12-19 iPhone 诊断）。
        run.end = Math.max(run.end, windowEnd);
        run.forcedEnd = false;
      }
      if (last != null || firstFailed < 0) run.fresh = false;
      if (reachedLimit && next != null && run.end >= next.start - 50) {
        // 追上了后面一段已经处理过的范围：合并成一段。
        run.end = Math.max(run.end, next.end);
        run.forcedEnd = next.forcedEnd;
        run.lastText = next.lastText;
        this.runs = this.runs.filter((r) => r !== next);
      }
      this.notify();
      this.pumpTranslation();
      if (firstFailed >= 0) throw [...failures.values()][0];
    } finally {
      this.windowBusy = false;
    }
  }

  /**
   * 逐字稿的哪几行归哪一段。先按声音对一遍时间（transcript.ts 的 fitToVoice），再看每行的中点落在哪段的说话里；每行只用一次。
   * 对时间时用到后面的声音，上一窗还没听到，所以同一行在两窗里算出来的位置会差一点：上一窗没收的，这一窗开头补上。
   */
  private scriptLinesFor(views: readonly ChunkView[]): Map<ChunkView, ScriptLine[]> {
    const result = new Map<ChunkView, ScriptLine[]>();
    const takes = (view: ChunkView) => view.scripted === true && view.state === "queued";
    if (!views.some(takes)) return result;
    const from = views[0].ownStart;
    const to = views[views.length - 1].ownEnd;
    const near: number[] = [];
    this.scriptText.forEach((line, i) => {
      if (line.end > from - SCRIPT_REACH_MS && line.start < to + SCRIPT_REACH_MS && !this.scriptUsed.has(i)) near.push(i);
    });
    const gaps = musicGaps(this.heard.filter((w) => w.t * 1000 > from - 2 * SCRIPT_REACH_MS && w.t * 1000 < to + SCRIPT_REACH_MS))
      .map((gap) => ({ start: gap.start * 1000, end: gap.end * 1000 }));
    const fitted = fitToVoice(near.map((i) => this.scriptText[i]), this.script ?? [], gaps);
    near.forEach((index, i) => {
      const line = fitted[i];
      const middle = (line.start + line.end) / 2;
      const first = views[0];
      const view = views.find((item) => takes(item) && middle >= item.speechStart && middle < item.speechEnd)
        ?? (takes(first) && middle < first.speechStart && middle > first.speechStart - LATE_LINE_MS && this.scriptText[index].end > from ? first : null);
      if (view == null) return;
      this.scriptUsed.add(index);
      const late = middle < view.speechStart;
      result.set(view, [...(result.get(view) ?? []), late ? { start: view.speechStart, end: Math.max(view.speechStart + 500, line.end), text: line.text } : line]);
    });
    return result;
  }

  private noteSplit(view: ChunkView, heard: Heard): void {
    const at = new Date(view.sendStart).toLocaleTimeString("ja-JP", { timeZone: "Asia/Tokyo" });
    const outcome = heard.split === "halves" ? "两半先回来" : heard.split === "whole" ? "整段先回来" : `等满 ${GIVE_UP_MS / 1000} 秒，有一截没等到，不要了`;
    this.diag.event("asr", `${at} 那段 ${SPLIT_AFTER_MS / 1000} 秒没有回应，切成两半重发：共用了 ${Math.round(view.asrMs ?? 0)} ms，${outcome}`);
  }

  /** 切成两半以后只回来一半：没等到的那一截单独记成没转成，这一段缩到回来的那一半，句子才不会分到没有字的地方。 */
  private cutLost(view: ChunkView, { lost, middle }: Heard): void {
    const gone: ChunkView = { ...view, id: this.nextChunkId++, state: "error", rawText: undefined, forcedStart: false };
    if (lost === "head") {
      gone.end = gone.ownEnd = gone.sendEnd = gone.speechEnd = middle;
      view.start = view.ownStart = view.sendStart = view.speechStart = middle;
      view.forcedStart = false;
    } else {
      gone.start = gone.ownStart = gone.sendStart = gone.speechStart = middle;
      view.end = view.ownEnd = view.sendEnd = view.speechEnd = middle;
    }
    this.chunks.push(gone);
    this.chunks.sort((a, b) => a.start - b.start);
  }

  /** 一段的句子按字数比例分到这段说话的时间范围里（Qwen3-ASR 没有时间戳；两头剪过的段只分到剩下的那一截）。 */
  private addCues(view: ChunkView, sentences: string[]): void {
    const weights = sentences.map((s) => Math.max(1, norm(s).length));
    const total = weights.reduce((a, b) => a + b, 0);
    const span = view.speechEnd - view.speechStart;
    let t = view.speechStart;
    this.pushCues(view, sentences.map((text, i) => {
      const start = t;
      t = i === sentences.length - 1 ? view.speechEnd : t + (span * weights[i]) / total;
      return { start, end: t, text };
    }));
  }

  /** 时间已经定好的几句，加进字幕。 */
  private pushCues(view: ChunkView, lines: readonly { start: number; end: number; text: string }[]): void {
    const added: Cue[] = [];
    for (const { start, end, text } of lines) {
      const ja = this.sceneAt(start).glossary.applyCorrections(cleanFillers(text));
      if (ja === "") continue;
      added.push({ id: this.nextCueId++, start, end, jaRaw: text, ja, zh: null, zhState: this.options.mt == null ? "off" : "pending", zhTries: 0, chunkId: view.id });
    }
    if (added.length === 0) return;
    this.cues.push(...added);
    this.cues.sort((a, b) => a.start - b.start);
    this.diag.markFirst("ja");
    for (const cue of added) this.diag.noteCue("ja", cue.start);
  }

  /** 播放位置；离这档节目太远（播放器刚换源时可能给出 1970 年之类的值）就当还不知道。 */
  private position(): number | null {
    const position = this.options.getPosition();
    if (position == null || !Number.isFinite(position)) return null;
    const margin = 10 * 60_000;
    if (this.live != null) return Math.abs(Date.now() - position) < margin ? position : null;
    return position >= this.source.programStart - margin && position <= this.source.programEnd + margin ? position : null;
  }

  private contextBefore(start: number): { ja: string; zh: string }[] {
    // 上一档节目的话对这一档没有帮助。
    const from = this.sceneAt(start).start;
    const done = this.cues.filter((c) => c.start >= from && c.end <= start + 1 && c.zhState === "done" && c.zh != null);
    return done.slice(-6).map((c) => ({ ja: c.jaRaw, zh: c.zh ?? "" }));
  }

  /**
   * 翻译队列，两条通道：平时一次一批（约 40 s，不急时攒够再发）；正在翻一批不急的时候，
   * 播放位置附近又出现没翻的句子（刚拖动过、或者刚开字幕），另开一个请求先翻它们，不排队。
   */
  private pumpTranslation(): void {
    if (this.options.mt == null || !this.wantsChinese || performance.now() < this.mtRetryAt) return;
    while (!this.stopped && this.inflight < 2) {
      const position = this.position() ?? 0;
      const pending = this.cues.filter((c) => c.zhState === "pending" && c.end >= position - 5_000);
      if (pending.length === 0) return;
      const first = pending[0];
      const span = pending[pending.length - 1].end - first.start;
      const urgent = first.start - position < 30_000;
      if (this.inflight > 0 && !urgent) return;
      const moreComing = this.windowBusy || this.status.phase === "working";
      if (!urgent && span < BATCH_MS && moreComing) return;
      const batch: Cue[] = [];
      const scene = this.sceneAt(first.start);
      for (const cue of pending) {
        if (batch.length >= 24 || cue.start - first.start >= BATCH_MS || this.sceneAt(cue.start) !== scene) break;
        batch.push(cue);
      }
      this.inflight++;
      // translateBatch 一开始就同步把这批标成 streaming，下一轮不会重复取到。
      void this.translateBatch(batch).finally(() => {
        this.inflight--;
        this.pumpTranslation();
      });
    }
  }

  private async translateBatch(batch: Cue[]): Promise<void> {
    const { stationName, mt } = this.options;
    if (mt == null) return;
    for (const cue of batch) cue.zhState = "streaming";
    const { program, glossary } = this.sceneAt(batch[0].start);
    const prompt = buildPrompt(stationName, program, glossary, this.contextBefore(batch[0].start), batch.map((c) => ({ ja: c.jaRaw })));
    const sourceChars = batch.reduce((n, c) => n + c.jaRaw.length, 0);
    const position = this.position() ?? batch[0].start;
    const t0 = performance.now();
    let firstLineMs: number | null = null;
    this.diag.event("translate", `发出 ${batch.length} 行（${sourceChars} 字），第一句在播放位置${batch[0].start >= position ? "后" : "前"} ${Math.abs(Math.round((batch[0].start - position) / 1000))} s`);
    const apply = (content: string, complete: boolean) => {
      let changed = false;
      for (const [n, zh] of parseTranslations(content, batch.length, complete)) {
        const cue = batch[n - 1];
        if (cue.zh !== zh) {
          if (cue.zh == null) this.diag.noteCue("zh", cue.start);
          cue.zh = zh;
          changed = true;
        }
      }
      if (changed) {
        firstLineMs ??= performance.now() - t0;
        this.diag.markFirst("zh");
        this.notify();
      }
    };
    try {
      const result = await streamChat(mt, prompt, Math.min(2000, 400 + 2 * sourceChars), (content) => apply(content, false), this.abort.signal);
      recordChat(mt.custom, result.usage);
      this.mtFailures = 0;
      this.translateProblem = null;
      apply(result.content, true);
      for (const cue of batch) cue.zhState = cue.zh != null ? "done" : "error";
      this.diag.event("translate", `完成：首字 ${Math.round(result.ttftMs ?? -1)} ms，第一行 ${Math.round(firstLineMs ?? -1)} ms，全部 ${Math.round(result.totalMs)} ms`);
      const notes = absorbGlossaryNotes(result.content, glossary, batch.map((c) => c.jaRaw).join("\n"));
      if (notes.added.length > 0) this.diag.glossaryNotes.push(`新增 ${notes.added.join("、")}`);
      if (notes.corrected.length > 0) {
        this.diag.glossaryNotes.push(`更正 ${notes.corrected.join("、")}`);
        for (const cue of this.cues) {
          if (this.sceneAt(cue.start).glossary === glossary) cue.ja = glossary.applyCorrections(cleanFillers(cue.jaRaw));
        }
      }
      if (notes.ignoredCorrections.length > 0) this.diag.glossaryNotes.push(`更正没改日文（只统一译法）${notes.ignoredCorrections.join("、")}`);
      if (notes.full.length > 0) this.diag.glossaryNotes.push(`满 ${MAX_NEW_TERMS} 个，没收 ${notes.full.join("、")}`);
      this.diag.translations.push({
        ttftMs: result.ttftMs,
        totalMs: result.totalMs,
        lines: batch.length,
        promptTokens: result.usage?.prompt_tokens,
        completionTokens: result.usage?.completion_tokens,
        cacheHitTokens: result.usage?.prompt_cache_hit_tokens,
      });
    } catch (error) {
      if (this.stopped) return;
      this.diag.translateErrors.push((error as Error).message);
      const kind = problemKind(error);
      const retry = isTransient(kind);
      for (const cue of batch) {
        if (cue.zh != null) {
          cue.zhState = "done";
        } else {
          cue.zhTries++;
          cue.zhState = retry || cue.zhTries < 2 ? "pending" : "error";
        }
      }
      // 越失败隔得越久再试（1.5 s → 最多 30 s）；转写照常往前走，先显示日文。
      this.mtFailures++;
      this.mtRetryAt = performance.now() + Math.min(30_000, 1_500 * 2 ** (this.mtFailures - 1));
      if (!retry || this.mtFailures >= 2) this.translateProblem = { kind, detail: (error as Error).message };
    }
    this.notify();
  }
}

export function createSubtitleEngine(options: EngineOptions): SubtitleEngine {
  const engine = new SubtitleEngine(options);
  engine.start();
  return engine;
}
