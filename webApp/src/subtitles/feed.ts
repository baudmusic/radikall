/**
 * 字幕界面（SubtitleBoard、整页字幕、⋯ 菜单）要从引擎那里拿的东西。
 * 回听和直播的引擎（engine/subtitleEngine.ts）要拉音频、转写、判断音乐；播客的（podcast/scriptEngine.ts）只有官方逐字稿。
 */
import type { Cue, CueLookup, EngineStatus, MusicSpan } from "./engine/subtitleEngine";
import type { Onset } from "./engine/onsets";
import type { ProblemKind } from "./engine/problem";

export interface SubtitleFeed {
  readonly version: number;
  readonly status: EngineStatus;
  readonly cues: readonly Cue[];
  /** 放歌时的五音谱用。 */
  readonly onsets: Onset[];
  readonly onsetVersion: number;
  /** 有没有在翻译（没填 key 时只有日文）。 */
  readonly translating: boolean;
  readonly translateProblem: { kind: ProblemKind; detail: string } | null;
  readonly diag: { summary: () => string[] };
  subscribe(listener: () => void): () => void;
  /** 播放位置上该显示什么。 */
  lookup(position: number): CueLookup;
  /** 播放位置所在（或者 aheadMs 以内就要开始）的那段音乐。 */
  musicAt(position: number, aheadMs?: number): MusicSpan | null;
  retryTranslation(): void;
  note(kind: string, text: string): void;
  report(): string;
}
