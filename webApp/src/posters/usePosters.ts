import { useCallback, useEffect, useState } from "react";
import { fetchPosters, type Poster } from "./api";

const STORAGE_KEY = "radikall.posters.v1";
/** 一张海报一般挂一两周：几小时问一次就够。 */
const FRESH_MS = 3 * 60 * 60_000;
/** 架子放不下太多。 */
const MOST = 9;

interface Kept {
  at: number;
  list: Poster[];
  /** 抽出来看过的，不再点红点。只记还在架子上的。 */
  seen: string[];
}

function stored(): Kept {
  try {
    const kept = JSON.parse(window.localStorage.getItem(STORAGE_KEY) ?? "null") as Kept | null;
    if (kept != null && Array.isArray(kept.list) && Array.isArray(kept.seen)) return kept;
  } catch {
    // 存坏了就当没有。
  }
  return { at: 0, list: [], seen: [] };
}

export interface Posters {
  list: readonly Poster[];
  seen: ReadonlySet<string>;
  onSeen: (id: string) => void;
}

/** 首页的海报。上次的名单先摆出来，过了几小时再问 radiko 一次；[active]：回到首页时看一次要不要更新。 */
export function usePosters(active: boolean): Posters {
  const [kept, setKept] = useState(stored);

  useEffect(() => {
    if (!active) return;
    let cancelled = false;
    const refresh = () => {
      const current = stored();
      if (document.visibilityState !== "visible" || Date.now() - current.at < FRESH_MS) return;
      fetchPosters(current.list).then(
        (list) => {
          if (cancelled) return;
          setKept((previous) => {
            const next: Kept = { at: Date.now(), list: list.slice(0, MOST), seen: previous.seen.filter((id) => list.some((poster) => poster.id === id)) };
            save(next);
            // 名单没变就不重画。
            return JSON.stringify(next.list) === JSON.stringify(previous.list) ? { ...previous, at: next.at } : next;
          });
        },
        // 连不上时架子保持原样；一直没有就不出现。
        () => undefined,
      );
    };
    refresh();
    document.addEventListener("visibilitychange", refresh);
    return () => {
      cancelled = true;
      document.removeEventListener("visibilitychange", refresh);
    };
  }, [active]);

  const onSeen = useCallback((id: string) => setKept((previous) => {
    if (previous.seen.includes(id)) return previous;
    const next = { ...previous, seen: [...previous.seen, id] };
    save(next);
    return next;
  }), []);

  return { list: kept.list, seen: new Set(kept.seen), onSeen };
}

function save(kept: Kept): void {
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(kept));
  } catch {
    // 存不进去也没关系，下次再问。
  }
}
