import { useEffect, useMemo, useRef, useState } from "react";
import { chapterSource, chapterText, needsTranslation, type ChapterText } from "../chapters/useChapters";
import type { Chapter } from "../chapters/radikoContent";
import { programParagraphs } from "../nowPlaying/programText";
import { slideDone } from "../slide";
import type { SubtitleFeedState } from "../subtitles/useSubtitleEngine";
import type { Provider } from "../subtitles/providers";
import { useAskTexts, useWantTexts, type Translate } from "../translate/useTranslate";
import {
  fetchCategoryPage,
  fetchChannel,
  fetchChannelChart,
  fetchEpisode,
  fetchEpisodeChapters,
  fetchEpisodeChart,
  fetchEpisodes,
  fetchSeasonChannels,
  peekCategoryPage,
  peekChannel,
  peekChannelChart,
  peekEpisodeChapters,
  peekEpisodeChart,
  peekEpisodes,
  peekPodcastSearch,
  peekSeasonChannels,
  searchPodcasts,
  type CategoryPage,
  type Channel,
  type Episode,
  type PodcastHits,
} from "./api";
import { isUntitled } from "./format";
import { podcastPlayer } from "./player";
import type { ScriptEngine } from "./scriptEngine";

/** 记着的直接用；没有的取，取到了再渲染。undefined 是还在取，null 是没有、取不到。 */
function useRemembered<T>(id: string | null, peek: (id: string) => T | undefined, load: (id: string) => Promise<T | null>): T | null | undefined {
  const [state, setState] = useState<{ id: string | null; value: T | null }>({ id: null, value: null });
  const known = id == null ? null : peek(id);
  useEffect(() => {
    if (id == null || peek(id) !== undefined) return;
    let cancelled = false;
    load(id).catch(() => null).then(async (value) => {
      await slideDone();
      if (!cancelled) setState({ id, value });
    });
    return () => {
      cancelled = true;
    };
  }, [id, load, peek]);
  if (id == null) return null;
  return known ?? (state.id === id ? state.value : undefined);
}

export const useChannel = (id: string | null): Channel | null | undefined => useRemembered(id, peekChannel, fetchChannel);

/** 手上有的单集（先是最新的 10 集，取过全部的就是全部）：有的直接用，隔久了顺便看看有没有新的。 */
export function useEpisodes(channelId: string | null): readonly Episode[] | null | undefined {
  const [, redraw] = useState(0);
  const [failed, setFailed] = useState<string | null>(null);
  useEffect(() => {
    if (channelId == null) return;
    let cancelled = false;
    const before = peekEpisodes(channelId);
    fetchEpisodes(channelId).catch(() => null).then(async (list) => {
      await slideDone();
      if (cancelled) return;
      if (list == null) setFailed(channelId);
      else if (list !== before) redraw((count) => count + 1);
    });
    return () => {
      cancelled = true;
    };
  }, [channelId]);
  return channelId == null ? null : peekEpisodes(channelId) ?? (failed === channelId ? null : undefined);
}
/** 只在打开了、正在听的那一集上用：一集一个请求。 */
export const useEpisodeChapters = (episode: Episode | null): readonly Chapter[] | null | undefined =>
  useRemembered(episode?.hasChapters ? episode.id : null, peekEpisodeChapters, fetchEpisodeChapters);

/** 一档广播节目的播客，没有的是空的；[seasonId] 还不知道时为 null。 */
export const useSeasonChannels = (seasonId: string | null): readonly Channel[] | null | undefined => useRemembered(seasonId, peekSeasonChannels, fetchSeasonChannels);
export const useChannelChart = (limit: number | null): readonly Channel[] | null | undefined => useRemembered(limit == null ? null : String(limit), peekChannelChart, fetchChannelChart);
export const useEpisodeChart = (wanted: boolean): readonly Episode[] | null | undefined => useRemembered(wanted ? "all" : null, peekEpisodeChart, fetchEpisodeChart);
export const useCategoryPage = (key: string): CategoryPage | null | undefined => useRemembered(key, peekCategoryPage, fetchCategoryPage);

/** 搜播客：先用 radiko 认得的那种写法，没有再用原文。一个词两个请求（频道、单集），记着的不再问。 */
export function usePodcastSearch(keys: readonly string[]): { hits: PodcastHits | null; loading: boolean } {
  const wanted = [...new Set(keys)].filter((key) => key.trim() !== "").slice(0, 2).join("\n");
  const [state, setState] = useState<{ wanted: string; hits: PodcastHits | null }>({ wanted: "", hits: null });
  useEffect(() => {
    if (wanted === "") return;
    let cancelled = false;
    void (async () => {
      let hits: PodcastHits | null = null;
      for (const key of wanted.split("\n")) {
        const found = peekPodcastSearch(key) ?? (await searchPodcasts(key).catch(() => null));
        if (cancelled) return;
        if (found != null && found.channels.length + found.episodes.length > 0) {
          hits = found;
          break;
        }
      }
      setState({ wanted, hits });
    })();
    return () => {
      cancelled = true;
    };
  }, [wanted]);
  return state.wanted === wanted ? { hits: state.hits, loading: false } : { hits: null, loading: wanted !== "" };
}

/** 这一集的介绍，按段落。列表里没有带的（太长）重新问一次；[wanted] 为 false 时不问。 */
export function useEpisodeLines(episode: Episode, wanted = true): readonly string[] {
  const [fetched, setFetched] = useState<{ id: string; description: string } | null>(null);
  const missing = wanted && episode.description == null;
  const { id } = episode;
  useEffect(() => {
    if (!missing) return;
    let cancelled = false;
    fetchEpisode(id, true).catch(() => null).then((full) => {
      if (!cancelled) setFetched({ id, description: full?.description ?? "" });
    });
    return () => {
      cancelled = true;
    };
  }, [id, missing]);
  const description = episode.description ?? (fetched?.id === id ? fetched.description : "");
  return useMemo(() => programParagraphs({ description, info: null }), [description]);
}

/** 滑动停下这么久，才算停在眼前。 */
const SETTLE_MS = 350;

/** 没有标题的那几集，停在眼前时取一次章节，用看点当标题；飞快滑过去的不取。返回给每一行用的 ref；取到了重新渲染。 */
export function useHeadlines(episodes: readonly Episode[]): (episode: Episode) => ((element: HTMLElement | null) => void) | undefined {
  const [, arrived] = useState(0);
  const wanted = useRef(new Set<string>());
  const observer = useRef<IntersectionObserver | null>(null);
  const visible = useRef(new Map<string, Element>());
  const timer = useRef<number | undefined>(undefined);
  useEffect(() => () => {
    window.clearTimeout(timer.current);
    observer.current?.disconnect();
  }, []);
  return useMemo(() => {
    const watch = () => {
      observer.current ??= new IntersectionObserver((entries) => {
        for (const entry of entries) {
          const id = (entry.target as HTMLElement).dataset.episode ?? "";
          if (entry.isIntersecting && !wanted.current.has(id)) visible.current.set(id, entry.target);
          else visible.current.delete(id);
        }
        window.clearTimeout(timer.current);
        // 刚打开时看得到的马上取；之后等滑动停下来。
        timer.current = window.setTimeout(() => {
          const ids = [...visible.current.keys()];
          for (const [id, element] of visible.current) {
            wanted.current.add(id);
            observer.current?.unobserve(element);
          }
          visible.current.clear();
          // 同时看到的几集一起取、一起换上，标题也合成一次去翻。
          if (ids.length > 0) void Promise.all(ids.map((id) => fetchEpisodeChapters(id).catch(() => null))).then(() => arrived((count) => count + 1));
        }, wanted.current.size === 0 ? 0 : SETTLE_MS);
      });
      return observer.current;
    };
    const refs = new Map(episodes.filter((episode) => isUntitled(episode) && episode.hasChapters && peekEpisodeChapters(episode.id) == null).map((episode) => [episode.id, (element: HTMLElement | null) => {
      if (element != null && !wanted.current.has(episode.id)) watch().observe(element);
    }]));
    return (episode: Episode) => refs.get(episode.id);
  }, [episodes]);
}

export interface ChapterTexts {
  texts: ReadonlyMap<string, ChapterText>;
  waiting: (chapter: Chapter) => boolean;
  ask: (chapter: Chapter) => void;
}

/** 章节标题和摘要的译文；和回听的时间轴用同一个「译」开关、同一份存着的译文。从 [fromMs] 那段开始翻。 */
export function useChapterTexts(translate: Translate, context: string, chapters: readonly Chapter[] | null | undefined, fromMs = 0): ChapterTexts {
  const auto = translate.auto("timeline");
  const from = useRef(fromMs);
  from.current = fromMs;
  const sources = useMemo(() => {
    const todo = (chapters ?? []).filter(needsTranslation);
    const start = Math.max(0, todo.findIndex((chapter) => chapter.end > from.current));
    return [...todo.slice(start), ...todo.slice(0, start)].map(chapterSource);
  }, [chapters]);
  useWantTexts(translate, auto, "part", context, sources);
  const [asked, setAsked] = useState<ReadonlySet<string>>(new Set());
  const askTexts = useAskTexts(translate);
  return useMemo(() => {
    const shows = (chapter: Chapter) => needsTranslation(chapter) && (auto || asked.has(chapter.id));
    const texts = new Map<string, ChapterText>();
    for (const chapter of chapters ?? []) {
      const text = shows(chapter) ? chapterText(translate.text("part", chapterSource(chapter))) : null;
      if (text != null) texts.set(chapter.id, text);
    }
    return {
      texts,
      waiting: (chapter) => shows(chapter) && !texts.has(chapter.id) && translate.provider != null && !translate.failed("part", chapterSource(chapter)),
      ask: (chapter) => {
        setAsked((previous) => new Set([...previous, chapter.id]));
        askTexts("part", context, [chapterSource(chapter)]);
      },
    };
  }, [askTexts, asked, auto, chapters, context, translate]);
}

export interface PodcastSubtitles {
  state: SubtitleFeedState;
  /** 这一集没有逐字稿。 */
  none: boolean;
}

const NOT_YET: SubtitleFeedState = { engine: null, loading: false, loadError: null };

/**
 * 播放页打开过、开了字幕时才取逐字稿：一集一个请求。收起播放页时留着，不再往前翻；再打开接着用，不重新取、不重新翻。
 */
export function usePodcastSubtitles({ episode, enabled, visible, mt, isPlaying, wantsChinese }: { episode: Episode | null; enabled: boolean; /** 播放页开着。 */ visible: boolean; mt: Provider | null; isPlaying: boolean; wantsChinese: boolean }): PodcastSubtitles {
  const [seen, setSeen] = useState<string | null>(null);
  if (visible && episode != null && seen !== episode.id) setSeen(episode.id);
  const id = enabled && episode?.hasTranscript && seen === episode.id ? episode.id : null;
  const mtKey = JSON.stringify(mt);
  const latest = useRef({ episode, mt });
  latest.current = { episode, mt };
  const [state, setState] = useState<{ id: string | null; feed: SubtitleFeedState; none: boolean; engine: ScriptEngine | null }>({ id: null, feed: NOT_YET, none: false, engine: null });
  useEffect(() => {
    const current = latest.current;
    if (id == null || current.episode == null) return;
    const wanted = current.episode;
    let engine: ScriptEngine | null = null;
    let cancelled = false;
    setState({ id, feed: { engine: null, loading: true, loadError: null }, none: false, engine: null });
    import("./scriptEngine").then(
      (module) => {
        if (cancelled) return;
        engine = new module.ScriptEngine({
          episode: wanted,
          mt: current.mt,
          getPosition: () => podcastPlayer.position() * 1000,
          onNone: () => setState({ id, feed: NOT_YET, none: true, engine: null }),
        });
        engine.start();
        setState({ id, feed: { engine, loading: false, loadError: null }, none: false, engine });
      },
      (error: Error) => {
        if (!cancelled) setState({ id, feed: { engine: null, loading: false, loadError: error.message }, none: false, engine: null });
      },
    );
    return () => {
      cancelled = true;
      engine?.stop();
    };
  }, [id, mtKey]);
  const { engine } = state;
  useEffect(() => engine?.setPlaying(isPlaying), [engine, isPlaying]);
  useEffect(() => engine?.setWantsChinese(wantsChinese), [engine, wantsChinese]);
  useEffect(() => engine?.setVisible(visible), [engine, visible]);
  return { state: state.id === id ? state.feed : NOT_YET, none: episode != null && (!episode.hasTranscript || (state.id === id && state.none)) };
}
