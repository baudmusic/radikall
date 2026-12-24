import { createContext, useContext } from "react";
import type { HeardAt, LaterItem } from "./library";
import type { SavedCopy } from "./savedCopy";
import type { RowMenuItem } from "./sections/StationMenu";
import type { TranslateKind } from "./subtitles/settings";
import type { OnAirSong, ProgramEntry } from "./types";

/** 一首歌本身（不带是哪次播的）。 */
export type SongRef = Pick<OnAirSong, "title" | "artist" | "imageUrl" | "appleId">;

/** 要分享的那一刻：哪一档、哪个时刻，那时在放什么 / 聊什么。 */
export interface Moment {
  program: ProgramEntry;
  /** 毫秒时间戳。 */
  at: number;
  /** 那首歌或那一段；从节目开头分享时为 null。 */
  about: { kind: "song"; song: SongRef; start: number } | { kind: "part"; title: string; who: string; imageUrl: string | null; start: number } | null;
}

/** 歌、人、分享、长按菜单：时间轴、字幕、播放条里到处要用，由 App 统一处理，不一层层往下传。 */
export interface Moments {
  copy: SavedCopy;
  openSong: (song: SongRef, heard: HeardAt | null) => void;
  toggleSong: (song: SongRef, heard: HeardAt | null) => void;
  openPerson: (person: { id: string | null; name: string; imageUrl?: string | null }) => void;
  openMenu: (element: HTMLElement, label: string, items: RowMenuItem[]) => void;
  share: (moment: Moment) => void;
  /** 加到稍后听（已经在里面的移出去），底部出一条可以撤销的提示。 */
  toggleLater: (item: LaterItem) => void;
  /** 节目主页。 */
  openProgram: (program: { stationId: string; title: string; performer: string | null; startAt: string; endAt: string; imageUrl: string | null }) => void;
  /** 读全文。 */
  openReader: (text: ReaderText) => void;
  /** 去设置里填翻译用的 key。 */
  openTranslateSettings: () => void;
  stationName: (stationId: string) => string;
  /** 这个台在哪个地区（取第一个）；不是 radiko 的台为 undefined。 */
  areaOf: (stationId: string) => string | undefined;
  /** 底部出一条提示，几秒后自己消失。 */
  say: (text: string) => void;
}

/** 读全文的一页：节目详情、某一期的介绍、人物简介。 */
export interface ReaderText {
  /** 属于哪一类：这一类开着自动翻译时，打开就看译文。 */
  kind: TranslateKind;
  title: string;
  meta: string;
  /** 日文原文，一行一段。 */
  lines: readonly string[];
  links: readonly { label: string; url: string }[];
}

export const MomentsContext = createContext<Moments | null>(null);

export const useMoments = (): Moments | null => useContext(MomentsContext);

/** 歌在这一档的这个时刻播过。 */
export function heardIn(program: { stationId: string; title: string; startAt: string; endAt: string }, at: string | null): HeardAt | null {
  return at == null ? null : { stationId: program.stationId, programTitle: program.title, startAt: program.startAt, endAt: program.endAt, at };
}
