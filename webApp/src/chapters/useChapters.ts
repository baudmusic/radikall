import { useEffect, useRef, useState } from "react";
import type { Provider } from "../subtitles/providers";
import type { LanguageCode, ProgramEntry } from "../types";
import { fetchChapters, type Chapter } from "./radikoContent";
import { translateChapters, translationTarget, type ChapterText } from "./translateChapters";

export interface ProgramChapters {
  /** null：没有（还没生成、这个台没有、取不到），或者还在取。 */
  chapters: readonly Chapter[] | null;
  loading: boolean;
  /** 译好的标题和摘要，键是章节 id；没有的那几段先显示日文。 */
  texts: ReadonlyMap<string, ChapterText>;
}

const NO_TEXTS: ReadonlyMap<string, ChapterText> = new Map();
const NONE: ProgramChapters = { chapters: null, loading: false, texts: NO_TEXTS };

/** 都只放在内存里：章节按节目，译文按节目加语言。 */
const chapterCache = new Map<string, readonly Chapter[]>();
const textCache = new Map<string, ReadonlyMap<string, ChapterText>>();

/**
 * 正在回听的那一档的章节，和译成界面语言的标题、摘要。program 为 null（直播）时不取。
 * translator 为 null（没打开字幕、没填 key）时不翻，显示日文。
 */
export function useChapters(program: ProgramEntry | null, language: LanguageCode, translator: Provider | null): ProgramChapters {
  const key = program == null ? null : `${program.stationId}@${program.startAt}`;
  const [loaded, setLoaded] = useState<{ key: string | null; chapters: readonly Chapter[] | null; loading: boolean }>({ key: null, chapters: null, loading: false });
  const [texts, setTexts] = useState<{ key: string | null; texts: ReadonlyMap<string, ChapterText> }>({ key: null, texts: NO_TEXTS });
  const programRef = useRef(program);
  programRef.current = program;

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
      .then((chapters) => {
        if (controller.signal.aborted) return;
        if (chapters != null) chapterCache.set(key, chapters);
        setLoaded({ key, chapters, loading: false });
      });
    return () => controller.abort();
  }, [key]);

  const chapters = loaded.key === key ? loaded.chapters : null;
  const textKey = key != null && translator != null && translationTarget(language) != null ? `${key}@${language}` : null;
  const translatorRef = useRef(translator);
  translatorRef.current = translator;
  useEffect(() => {
    const provider = translatorRef.current;
    const current = programRef.current;
    if (textKey == null || chapters == null || provider == null || current == null) return;
    const cached = textCache.get(textKey);
    if (cached != null) {
      setTexts({ key: textKey, texts: cached });
      return;
    }
    const controller = new AbortController();
    let latest: ReadonlyMap<string, ChapterText> = NO_TEXTS;
    translateChapters(provider, current.title, language, chapters, (next) => {
      if (controller.signal.aborted) return;
      latest = next;
      setTexts({ key: textKey, texts: next });
    }, controller.signal).then(
      () => {
        if (!controller.signal.aborted && latest.size > 0) textCache.set(textKey, latest);
      },
      // 翻不了就留着日文；字幕面板会说是什么问题，这里不重复提示。
      () => undefined,
    );
    return () => controller.abort();
  }, [chapters, language, textKey]);

  if (key == null) return NONE;
  return {
    chapters,
    loading: loaded.key !== key || loaded.loading,
    texts: textKey != null && texts.key === textKey ? texts.texts : NO_TEXTS,
  };
}
