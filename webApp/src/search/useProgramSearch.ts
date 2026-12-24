import { useEffect, useRef, useState } from "react";
import { api } from "../api/client";
import { searchPrograms } from "../radiko/programSearch";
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
  const hits = searchPrograms(key, areaId, pages).then(parseSearchHits);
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

/**
 * 「大家在回听」：radiko 的回听人气排行，只能经 Worker 取。排的是过去一周，变得很慢：
 * 进了发现页（enabled）才取，取到的存在本机，几小时内不再取；再取时先显示存着的，新的到了再换（一样就不动）。
 */
const POPULAR_STORAGE_PREFIX = "radikall.popular.v2.";
const POPULAR_FRESH_MS = 6 * 60 * 60_000;

interface StoredPopular {
  at: number;
  list: PopularProgram[];
}

const popularCache = new Map<string, StoredPopular>();

function storedPopular(areaId: string): StoredPopular {
  const known = popularCache.get(areaId);
  if (known != null) return known;
  try {
    const parsed = JSON.parse(window.localStorage.getItem(POPULAR_STORAGE_PREFIX + areaId) ?? "null") as StoredPopular | null;
    if (parsed != null && Array.isArray(parsed.list) && typeof parsed.at === "number") return parsed;
  } catch {
    // 读不出来就当没有。
  }
  return { at: 0, list: [] };
}

export function usePopular(areaId: string, enabled: boolean): PopularProgram[] {
  const [list, setList] = useState<PopularProgram[]>(() => storedPopular(areaId).list);
  useEffect(() => {
    const stored = storedPopular(areaId);
    setList(stored.list);
    const age = Date.now() - stored.at;
    if (!enabled || (stored.list.length > 0 && age >= 0 && age < POPULAR_FRESH_MS)) return;
    let cancelled = false;
    api
      .getPopular(areaId)
      .then((json) => {
        // 界面上最多列 10 档：只留前 12 档。
        const fresh = parsePopular(json).slice(0, 12);
        if (fresh.length === 0) return;
        const next: StoredPopular = { at: Date.now(), list: fresh };
        popularCache.set(areaId, next);
        try {
          window.localStorage.setItem(POPULAR_STORAGE_PREFIX + areaId, JSON.stringify(next));
        } catch {
          // 存不进去也没关系。
        }
        if (!cancelled && JSON.stringify(fresh) !== JSON.stringify(stored.list)) setList(fresh);
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
    };
  }, [areaId, enabled]);
  return list;
}
