import { useEffect, useMemo, useRef, useState } from "react";
import type { LanguageCode, ProgramEntry } from "../types";
import { useAskTexts, useTranslate, useWantTexts, type Translate } from "../translate/useTranslate";
import { slideDone } from "../slide";
import { fetchChapters, type Chapter } from "./radikoContent";

/** 译成界面语言的标题和摘要。 */
export interface ChapterText {
  title: string;
  summary: string;
}

export interface ProgramChapters {
  /** null：没有（还没生成、这个台没有、取不到），或者还在取。 */
  chapters: readonly Chapter[] | null;
  loading: boolean;
  /** 要显示的译文，键是章节 id；没有的那几段显示日文。 */
  texts: ReadonlyMap<string, ChapterText>;
  /** 译文在路上。 */
  waiting: (chapter: Chapter) => boolean;
  /** 只翻这一段。 */
  ask: (chapter: Chapter) => void;
  translate: Translate;
}

/** 路况、新闻这几类的标题每次都一样，直接用界面文案，不花钱翻。 */
export const needsTranslation = (chapter: Chapter): boolean => chapter.kind !== "music" && chapter.kind !== "news" && chapter.kind !== "traffic";

export const chapterSource = (chapter: Chapter): string => `${chapter.title}｜${chapter.summary || "-"}`;

export function chapterText(text: string | undefined): ChapterText | null {
  if (text == null || text === "") return null;
  const at = text.search(/[｜|]/u);
  if (at < 0) return { title: text, summary: "" };
  const summary = text.slice(at + 1).trim();
  return { title: text.slice(0, at).trim(), summary: /^[-－—–]?$/u.test(summary) ? "" : summary };
}

/** 章节按节目放在内存里。 */
const chapterCache = new Map<string, readonly Chapter[]>();
const NO_SOURCES: readonly string[] = [];

/**
 * 正在回听的那一档的章节，和标题、摘要的译文。program 为 null（直播）时不取。
 * 「时间轴摘要」开着自动翻译时整档都翻，从正在听的那段开始；关着时只翻用户点过的那几段。
 */
export function useChapters(program: ProgramEntry | null, language: LanguageCode, positionMillis: number | null): ProgramChapters {
  const translate = useTranslate(language);
  const key = program == null ? null : `${program.stationId}@${program.startAt}`;
  const [loaded, setLoaded] = useState<{ key: string | null; chapters: readonly Chapter[] | null; loading: boolean }>({ key: null, chapters: null, loading: false });
  const programRef = useRef(program);
  programRef.current = program;
  const positionRef = useRef(positionMillis);
  positionRef.current = positionMillis;

  useEffect(() => {
    const current = programRef.current;
    if (key == null || current == null) {
      setLoaded({ key: null, chapters: null, loading: false });
      return;
    }
    const cached = chapterCache.get(key);
    if (cached != null) {
      setLoaded({ key, chapters: cached, loading: false });
      return;
    }
    const controller = new AbortController();
    setLoaded({ key, chapters: null, loading: true });
    fetchChapters(current.stationId, current.startAt, controller.signal)
      .catch(() => null)
      .then(async (chapters) => {
        await slideDone();
        if (controller.signal.aborted) return;
        if (chapters != null) chapterCache.set(key, chapters);
        setLoaded({ key, chapters, loading: false });
      });
    return () => controller.abort();
  }, [key]);

  const chapters = loaded.key === key ? loaded.chapters : null;
  const auto = translate.auto("timeline");
  const context = program?.title ?? "";
  const sources = useMemo(() => {
    if (chapters == null) return NO_SOURCES;
    const todo = chapters.filter(needsTranslation);
    const now = positionRef.current;
    const from = now == null ? 0 : Math.max(0, todo.findIndex((chapter) => chapter.end > now));
    return [...todo.slice(from), ...todo.slice(0, from)].map(chapterSource);
  }, [chapters]);
  useWantTexts(translate, auto, "part", context, sources);

  const [asked, setAsked] = useState<{ key: string | null; ids: ReadonlySet<string> }>({ key: null, ids: new Set() });
  const askTexts = useAskTexts(translate);
  return useMemo(() => {
    const shows = (chapter: Chapter) => needsTranslation(chapter) && (auto || (asked.key === key && asked.ids.has(chapter.id)));
    const texts = new Map<string, ChapterText>();
    for (const chapter of chapters ?? []) {
      const text = shows(chapter) ? chapterText(translate.text("part", chapterSource(chapter))) : null;
      if (text != null) texts.set(chapter.id, text);
    }
    return {
      chapters,
      loading: key != null && (loaded.key !== key || loaded.loading),
      texts,
      waiting: (chapter) => shows(chapter) && !texts.has(chapter.id) && translate.provider != null && !translate.failed("part", chapterSource(chapter))
        && translate.text("part", chapterSource(chapter)) == null,
      ask: (chapter) => {
        setAsked((previous) => ({ key, ids: new Set([...(previous.key === key ? previous.ids : []), chapter.id]) }));
        askTexts("part", context, [chapterSource(chapter)]);
      },
      translate,
    };
  }, [askTexts, asked, auto, chapters, context, key, loaded, translate]);
}
