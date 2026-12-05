import { useCallback, useEffect, useRef, useState } from "react";

/*
 * 新版导览（canvas「第七轮 · 新版导览」）：
 * - 欢迎页：更新后第一次打开出现一次（新装的也一样）。
 * - 小纸条：第一次走到那个地方、目标在屏幕上停稳了才出现；一次只出一张，同一次打开最多两张
 *   （「回听」那张是用户自己切进回听时出现的，不算在内）。点「知道了」、点别处、做了那个动作都会收起，以后不再出现。
 * - 「设置 › 关于 › 再看一遍新版导览」全部重来。
 * 看过的记录存在本机（localStorage）；Compose 的 TourRepository 是同一套规则。
 */

export type TipId = "scrub" | "replay" | "log" | "mineHold";

/** 先后顺序：同时满足条件时先出前面的。 */
const ORDER: TipId[] = ["replay", "scrub", "log", "mineHold"];
const STORAGE_KEY = "radikall.tour.v1";
const POLL_MS = 300;
/** 目标在屏幕上停稳这么久才出（播放页推上来、页面换完以后）。 */
const SETTLE_MS = 1200;
const MAX_PER_LAUNCH = 2;

interface TourStore {
  welcome: boolean;
  tips: TipId[];
  /** 播放页第一次打开时整页轻轻下沉一下（提示可以下拉收起）。 */
  dip: boolean;
  searchHint: boolean;
}

const EMPTY: TourStore = { welcome: false, tips: [], dip: false, searchHint: false };

function load(): TourStore {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (raw == null) return EMPTY;
    const parsed = JSON.parse(raw) as Partial<TourStore>;
    return {
      welcome: parsed.welcome === true,
      tips: Array.isArray(parsed.tips) ? parsed.tips.filter((id): id is TipId => ORDER.includes(id as TipId)) : [],
      dip: parsed.dip === true,
      searchHint: parsed.searchHint === true,
    };
  } catch {
    return EMPTY;
  }
}

function save(store: TourStore): void {
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(store));
  } catch {
    // 隐私模式等存不了：这次打开里照样只出一次，下次打开还会再出。
  }
}

/** 哪些小纸条现在可以出（由 App 按页面状态给）。 */
export type TourContext = Record<TipId, boolean>;

export interface ActiveTip {
  id: TipId;
  target: HTMLElement;
}

/**
 * 目标在屏幕上、四周留得下一张小纸条（上面让开顶栏，下面让开播放条和分区导航）。
 * 带 data-tour-variant 的是备用目标（日志里节目旁的 ▶），屏幕上没有正式目标（歌旁的 ▶）时才用。
 */
function visibleTarget(id: TipId): HTMLElement | null {
  let fallback: HTMLElement | null = null;
  const viewportHeight = window.innerHeight;
  // 「回到直播」就在播放页顶栏里，小纸条挂在它下面；其余的要让开会盖住内容的顶栏。
  const top = id === "replay" ? 4 : 56;
  for (const element of document.querySelectorAll<HTMLElement>(`[data-tour="${id}"]`)) {
    const rect = element.getBoundingClientRect();
    if (rect.width === 0 || rect.height === 0) continue;
    if (rect.top < top || rect.bottom > viewportHeight - 120) continue;
    if (rect.left < 0 || rect.right > window.innerWidth) continue;
    if (element.closest("[inert], [aria-hidden='true']") != null) continue;
    if (element.dataset.tourVariant == null) return element;
    fallback ??= element;
  }
  return fallback;
}

export function useTour(context: TourContext, ready: boolean) {
  const [store, setStore] = useState<TourStore>(load);
  const [active, setActive] = useState<ActiveTip | null>(null);
  const shown = useRef(0);
  const contextRef = useRef(context);
  contextRef.current = context;
  const storeRef = useRef(store);
  storeRef.current = store;
  const activeRef = useRef(active);
  activeRef.current = active;
  // 每张小纸条的目标从什么时候起一直在屏幕上（停稳了才出）。
  const since = useRef(new Map<TipId, number>());

  const update = useCallback((change: (previous: TourStore) => TourStore) => {
    setStore((previous) => {
      const next = change(previous);
      save(next);
      return next;
    });
  }, []);

  const markTip = useCallback((id: TipId) => {
    update((previous) => (previous.tips.includes(id) ? previous : { ...previous, tips: [...previous.tips, id] }));
  }, [update]);

  /** 收起正在显示的小纸条（以后不再出）。 */
  const dismiss = useCallback(() => {
    const current = activeRef.current;
    if (current == null) return;
    markTip(current.id);
    setActive(null);
  }, [markTip]);

  /** 用户自己做了那个动作（拖了进度条、长按了格子……）：这张以后不用再教。 */
  const done = useCallback((id: TipId) => {
    markTip(id);
    if (activeRef.current?.id === id) setActive(null);
  }, [markTip]);

  const welcomeVisible = ready && !store.welcome;

  useEffect(() => {
    if (!ready || !store.welcome) return;
    const timer = window.setInterval(() => {
      const current = activeRef.current;
      if (current != null) {
        // 页面变了（关了播放页、换了分区）或者目标滚出了屏幕：收起，算看过。
        if (!contextRef.current[current.id] || !current.target.isConnected || visibleTarget(current.id) == null) {
          markTip(current.id);
          setActive(null);
        }
        return;
      }
      if (document.hidden) return;
      const now = performance.now();
      for (const id of ORDER) {
        const allowed = contextRef.current[id] && !storeRef.current.tips.includes(id)
          && (id === "replay" || shown.current < MAX_PER_LAUNCH);
        const target = allowed ? visibleTarget(id) : null;
        if (target == null) {
          since.current.delete(id);
          continue;
        }
        const first = since.current.get(id) ?? now;
        since.current.set(id, first);
        if (now - first >= SETTLE_MS) {
          since.current.clear();
          if (id !== "replay") shown.current += 1;
          setActive({ id, target });
          return;
        }
      }
    }, POLL_MS);
    return () => window.clearInterval(timer);
  }, [markTip, ready, store.welcome]);

  return {
    welcomeVisible,
    closeWelcome: () => update((previous) => ({ ...previous, welcome: true })),
    active,
    dismiss,
    done,
    /** 播放页第一次打开时要不要轻轻下沉一下。 */
    dipPending: store.welcome && !store.dip,
    markDip: () => update((previous) => (previous.dip ? previous : { ...previous, dip: true })),
    searchHintVisible: store.welcome && !store.searchHint,
    dismissSearchHint: () => update((previous) => (previous.searchHint ? previous : { ...previous, searchHint: true })),
    /** 设置里的「再看一遍新版导览」。 */
    restart: () => {
      shown.current = 0;
      since.current.clear();
      setActive(null);
      update(() => EMPTY);
    },
  };
}

export type Tour = ReturnType<typeof useTour>;
