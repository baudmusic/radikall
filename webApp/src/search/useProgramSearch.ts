import { useEffect, useRef, useState } from "react";
import { api } from "../api/client";
import {
  combineResults,
  parsePopular,
  parseSearchHits,
  planSearch,
  type PopularProgram,
  type SearchHit,
  type SearchOutcome,
  type SearchPlan,
} from "./understand";

export type SearchFilter = "all" | "past" | "upcoming";

export interface ProgramSearchState {
  loading: boolean;
  plan: SearchPlan | null;
  outcome: SearchOutcome | null;
  /** 用户点了「仍搜原文」：只用原文的结果。 */
  originalOnly: boolean;
  /** 几个词全都请求失败。 */
  failed: boolean;
}

const DEBOUNCE_MS = 250;
const CACHE_MS = 120_000;
const cache = new Map<string, { at: number; hits: Promise<SearchHit[]> }>();

/**
 * 同一个词、同一个地区两分钟内再搜直接用上次的结果（删一个字再打回来、回车时马上出结果）；
 * 还在请求中的也共用同一个请求，不重复发。失败的不留。
 */
function searchPages(key: string, areaId: string, pages: number): Promise<SearchHit[]> {
  const cacheKey = `${areaId}|${pages}|${key}`;
  const cached = cache.get(cacheKey);
  if (cached && Date.now() - cached.at < CACHE_MS) return cached.hits;
  const hits = api.searchPrograms(key, areaId, pages).then(parseSearchHits);
  cache.set(cacheKey, { at: Date.now(), hits });
  hits.catch(() => cache.delete(cacheKey));
  return hits;
}

/**
 * 一个词的结果：正在浏览的地区取一页，再在全国取前两页（全国搜索时联播的台把一页占满，跨区的节目要往后翻才有）。
 * 两边重复的在 combineResults 里合并。全国都失败时才算失败。
 */
async function searchKey(key: string, browsingAreaId: string): Promise<SearchHit[]> {
  const [local, nationwide] = await Promise.all([
    browsingAreaId ? searchPages(key, browsingAreaId, 1).catch(() => [] as SearchHit[]) : Promise.resolve([] as SearchHit[]),
    searchPages(key, "", 2),
  ]);
  return [...local, ...nationwide];
}

const IDLE: ProgramSearchState = { loading: false, plan: null, outcome: null, originalOnly: false, failed: false };

/**
 * 节目搜索：输入停下 250ms 才去搜；把 understand.ts 换出来的几种写法一起交给 radiko，结果用 combineResults 整理。
 * areaId 是正在浏览的地区（「全国」时为空字符串）：它的结果多取一页、它的台排在前面；节目总是在全国范围里搜。
 * 和 Kotlin 的 SearchViewModel 是同一套流程。
 */
export function useProgramSearch(query: string, areaId: string, preferredStations: Set<string>) {
  const [state, setState] = useState<ProgramSearchState>(IDLE);
  const requestRef = useRef(0);
  // 回车、点最近搜索时已经马上搜了：query 随后变成同一个词时，不再按输入去抖再搜一次。
  const immediateRef = useRef<string | null>(null);
  const preferredRef = useRef(preferredStations);
  preferredRef.current = preferredStations;

  async function run(text: string, area: string, originalOnly: boolean): Promise<void> {
    const plan = planSearch(text);
    if (plan == null) return;
    const id = ++requestRef.current;
    setState((previous) => ({ ...previous, loading: true, plan, failed: false }));
    const keys = originalOnly ? [plan.original] : plan.keys;
    const results = await Promise.all(keys.map((key) => searchKey(key, area).catch(() => null)));
    if (id !== requestRef.current) return;
    if (results.every((it) => it == null)) {
      setState({ loading: false, plan, outcome: null, originalOnly, failed: true });
      return;
    }
    const byKey = new Map(keys.map((key, index) => [key, results[index] ?? []]));
    const usedPlan: SearchPlan = originalOnly ? { ...plan, keys: [plan.original], aliasKey: null, readingKeys: new Set() } : plan;
    setState({ loading: false, plan, outcome: combineResults(usedPlan, byKey, preferredRef.current), originalOnly, failed: false });
  }

  useEffect(() => {
    if (!query.trim()) {
      requestRef.current += 1;
      setState(IDLE);
      return;
    }
    if (immediateRef.current === query) {
      immediateRef.current = null;
      return;
    }
    immediateRef.current = null;
    // 先显示加载细线，输入停下 250ms 再发请求。
    setState((previous) => ({ ...previous, loading: true }));
    const timer = window.setTimeout(() => void run(query, areaId, false), DEBOUNCE_MS);
    return () => window.clearTimeout(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [query, areaId]);

  return {
    ...state,
    /** 回车、点最近搜索：马上搜。 */
    submitNow: (text: string) => {
      if (text !== query) immediateRef.current = text;
      void run(text, areaId, false);
    },
    /** 「仍搜原文」。 */
    searchOriginalOnly: () => void run(query, areaId, true),
  };
}

const popularCache = new Map<string, PopularProgram[]>();

/** 「大家在回听」：radiko 的回听人气排行。enabled 为 false 时不请求（不在搜索页时）。 */
const POPULAR_STORAGE_PREFIX = "radikall.popular.v1.";

/** 上次取到的「大家在回听」存在本机：下次打开时先显示它，网络上的到了再换（一样就不动）。 */
function storedPopular(areaId: string): PopularProgram[] {
  try {
    const raw = window.localStorage.getItem(POPULAR_STORAGE_PREFIX + areaId);
    const parsed = raw ? (JSON.parse(raw) as PopularProgram[]) : [];
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

export function usePopular(areaId: string, enabled: boolean): PopularProgram[] {
  const [list, setList] = useState<PopularProgram[]>(() => popularCache.get(areaId) ?? storedPopular(areaId));
  useEffect(() => {
    if (!enabled) return;
    const cached = popularCache.get(areaId);
    if (cached) {
      setList(cached);
      return;
    }
    const stored = storedPopular(areaId);
    setList(stored);
    let cancelled = false;
    api
      .getPopular(areaId)
      .then((json) => {
        // 界面上最多列 10 档：只留前 12 档。
        const fresh = parsePopular(json).slice(0, 12);
        if (fresh.length === 0) return;
        popularCache.set(areaId, fresh);
        try {
          window.localStorage.setItem(POPULAR_STORAGE_PREFIX + areaId, JSON.stringify(fresh));
        } catch {
          // 存不进去也没关系。
        }
        if (!cancelled && JSON.stringify(fresh) !== JSON.stringify(stored)) setList(fresh);
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
    };
  }, [areaId, enabled]);
  return list;
}
