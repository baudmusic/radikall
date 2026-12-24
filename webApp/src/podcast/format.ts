import { dayLabel, monthDay } from "../nowPlaying/time";
import { tokyoCompactTimestamp } from "../broadcastDay";
import type { TranslateKind } from "../subtitles/settings";
import type { Translate } from "../translate/useTranslate";
import type { LanguageCode } from "../types";
import { peekEpisodeParts, type Channel, type Episode } from "./api";
import type { PodcastCopy } from "./copy";

/** 27:36；超过一小时也按分钟写（61:07），和 radiko 的章节一样。 */
export function elapsed(seconds: number): string {
  const whole = Math.max(0, Math.floor(seconds));
  return `${Math.floor(whole / 60)}:${String(whole % 60).padStart(2, "0")}`;
}

export const wholeMinutes = (seconds: number): number => Math.max(1, Math.round(seconds / 60));

export interface EpisodeName {
  text: string;
  /** 是日文原文（没翻、不用翻）。 */
  japanese: boolean;
}

/** 标题里只有日期、节目名的一集。 */
export const isUntitled = (episode: Episode): boolean => episode.title.guest == null && episode.title.text === "";

/** 没有标题的用 radiko 挑的第一段看点；章节还没取、没有时为 null。 */
function headline(episode: Episode): string | null {
  const chapters = peekEpisodeParts(episode.id) ?? [];
  const spoken = chapters.filter((chapter) => chapter.kind !== "news" && chapter.kind !== "traffic");
  return (spoken.find((chapter) => chapter.highlight) ?? spoken[0])?.title ?? null;
}

/** 一集叫什么：有译文用译文；只写了嘉宾的是「嘉宾 花澤香菜」，[plain] 时只写名字；什么都没写的用看点，看点也没有的写「12/8 周二那一集」。 */
export function episodeName(copy: PodcastCopy, language: LanguageCode, episode: Episode, translate: Translate | null, plain = false, kind: TranslateKind = "episode"): EpisodeName {
  const { guest } = episode.title;
  if (guest != null) return { text: plain ? guest : copy.guest(guest), japanese: false };
  const text = titleSource(episode);
  if (text == null) return { text: copy.untitled(dayLabel(episode.day, language)), japanese: false };
  const translated = translate?.auto(kind) === true ? translate.text("text", text) : undefined;
  return { text: translated ?? text, japanese: translated == null };
}

/** 要翻译的标题；只写了嘉宾、什么都没写的为 null。 */
export function titleSource(episode: Episode): string | null {
  if (episode.title.guest != null) return null;
  return episode.title.text !== "" ? episode.title.text : headline(episode);
}

const DAY_MS = 86_400_000;
export const tokyoDay = (millis: number): string => tokyoCompactTimestamp(new Date(millis)).slice(0, 8);

/** 12/21；隔了大半年的要写上哪一年（2025/12/21）。 */
export function shortDay(day: string, now: number): string {
  return day < tokyoDay(now - 300 * DAY_MS) ? `${day.slice(0, 4)}/${monthDay(day)}` : monthDay(day);
}

/** 今天、昨天、12/21。 */
export function relativeDay(copy: PodcastCopy, day: string, now: number): string {
  return day === tokyoDay(now) ? copy.today : day === tokyoDay(now - DAY_MS) ? copy.yesterday : shortDay(day, now);
}

/** 「11 集 · 昨天更新」。 */
export function channelFacts(copy: PodcastCopy, channel: Channel, now: number): string {
  return [
    channel.episodeCount > 0 ? copy.episodes(channel.episodeCount) : "",
    channel.updatedAt == null ? "" : copy.updated(relativeDay(copy, tokyoDay(channel.updatedAt), now)),
  ].filter(Boolean).join(" · ");
}
