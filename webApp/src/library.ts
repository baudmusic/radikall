import { useSyncExternalStore } from "react";
import { parseTokyoCompactTimestamp, tokyoCompactTimestamp } from "./broadcastDay";

/*
 * 「我的」里的东西：收藏的电台和节目、收听记录、开播提醒、最近搜索。都只存在这台设备的浏览器里（radiko 官网也是这样）。
 * 和 Kotlin 的 shared/.../library/Library.kt 是同一套规则。时间都是东京时间 yyyyMMddHHmmss。
 */

/** 收藏的节目。用台号 + 节目名认同一档；startAt 推「每周几、几点」和下一次。 */
export interface FavoriteProgram {
  stationId: string;
  title: string;
  performer: string;
  startAt: string;
  endAt: string;
  imageUrl: string | null;
}

/** 收听记录的一条。直播按台记（「最近听过的台」），回听按台 + 节目开始时刻记，还记着听到哪里（positionAt）。 */
export interface HistoryEntry {
  stationId: string;
  title: string;
  performer: string;
  imageUrl: string | null;
  replay: boolean;
  programStartAt: string | null;
  programEndAt: string | null;
  positionAt: string | null;
  listenedAtMillis: number;
  /** 直播听了多久。 */
  listenedMillis: number;
}

/** 开播提醒。weekly 时提醒过以后自动挪到下一周同一时间。到点时间 = startAt − leadMinutes。 */
export interface Reminder {
  stationId: string;
  title: string;
  startAt: string;
  endAt: string;
  leadMinutes: number;
  weekly: boolean;
  performer: string;
}

export interface LibraryState {
  favoriteStations: string[];
  favoritePrograms: FavoriteProgram[];
  history: HistoryEntry[];
  reminders: Reminder[];
  recentSearches: string[];
}

const STORAGE_KEY = "radikall.library.v1";
const MAX_HISTORY = 40;
const MAX_RECENT_SEARCHES = 8;
const WEEK_MS = 7 * 24 * 60 * 60 * 1000;

const EMPTY: LibraryState = { favoriteStations: [], favoritePrograms: [], history: [], reminders: [], recentSearches: [] };

export const favoriteKey = (program: { stationId: string; title: string }) => `${program.stationId}|${program.title}`;
export const historyKey = (entry: HistoryEntry) =>
  entry.replay ? `R|${entry.stationId}|${entry.programStartAt}` : `L|${entry.stationId}`;
export const reminderId = (reminder: { stationId: string; startAt: string }) => `${reminder.stationId}@${reminder.startAt}`;

export function reminderFireAt(reminder: Reminder): number | null {
  const start = parseTokyoCompactTimestamp(reminder.startAt);
  return start == null ? null : start - reminder.leadMinutes * 60_000;
}

function load(): LibraryState {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (!raw) return EMPTY;
    const parsed = JSON.parse(raw) as Partial<LibraryState>;
    return {
      favoriteStations: Array.isArray(parsed.favoriteStations) ? parsed.favoriteStations : [],
      favoritePrograms: Array.isArray(parsed.favoritePrograms) ? parsed.favoritePrograms : [],
      history: Array.isArray(parsed.history) ? parsed.history : [],
      reminders: Array.isArray(parsed.reminders) ? parsed.reminders : [],
      recentSearches: Array.isArray(parsed.recentSearches) ? parsed.recentSearches : [],
    };
  } catch {
    return EMPTY;
  }
}

let state: LibraryState = typeof window === "undefined" ? EMPTY : load();
const listeners = new Set<() => void>();

function update(transform: (previous: LibraryState) => LibraryState): void {
  const next = transform(state);
  if (next === state) return;
  state = next;
  try {
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(next));
  } catch {
    // 存不进去（隐私模式、空间满）：这次打开期间照样能用。
  }
  listeners.forEach((listener) => listener());
}

function subscribe(listener: () => void): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

// 另一个标签页改了：跟着更新。
if (typeof window !== "undefined") {
  window.addEventListener("storage", (event) => {
    if (event.key === STORAGE_KEY) {
      state = load();
      listeners.forEach((listener) => listener());
    }
  });
}

export function useLibrary(): LibraryState {
  return useSyncExternalStore(subscribe, () => state, () => EMPTY);
}

export const library = {
  get state(): LibraryState {
    return state;
  },

  toggleFavoriteStation(stationId: string): void {
    update((s) => ({
      ...s,
      favoriteStations: s.favoriteStations.includes(stationId)
        ? s.favoriteStations.filter((id) => id !== stationId)
        : [...s.favoriteStations, stationId],
    }));
  },

  toggleFavoriteProgram(program: FavoriteProgram): void {
    const key = favoriteKey(program);
    update((s) => ({
      ...s,
      favoritePrograms: s.favoritePrograms.some((it) => favoriteKey(it) === key)
        ? s.favoritePrograms.filter((it) => favoriteKey(it) !== key)
        : [program, ...s.favoritePrograms],
    }));
  },

  /** 移出收藏的电台，返回它原来的位置（撤销时放回去）；本来就没收藏时返回 -1。 */
  removeFavoriteStation(stationId: string): number {
    const index = state.favoriteStations.indexOf(stationId);
    if (index >= 0) update((s) => ({ ...s, favoriteStations: s.favoriteStations.filter((id) => id !== stationId) }));
    return index;
  },

  /** 撤销：把电台放回原来的位置。 */
  restoreFavoriteStation(stationId: string, index: number): void {
    update((s) => {
      if (s.favoriteStations.includes(stationId)) return s;
      const list = [...s.favoriteStations];
      list.splice(Math.min(Math.max(index, 0), list.length), 0, stationId);
      return { ...s, favoriteStations: list };
    });
  },

  /** 移出收藏的节目，返回它原来的位置；没收藏时返回 -1。 */
  removeFavoriteProgram(program: { stationId: string; title: string }): number {
    const key = favoriteKey(program);
    const index = state.favoritePrograms.findIndex((it) => favoriteKey(it) === key);
    if (index >= 0) update((s) => ({ ...s, favoritePrograms: s.favoritePrograms.filter((it) => favoriteKey(it) !== key) }));
    return index;
  },

  /** 撤销：把节目放回原来的位置。 */
  restoreFavoriteProgram(program: FavoriteProgram, index: number): void {
    const key = favoriteKey(program);
    update((s) => {
      if (s.favoritePrograms.some((it) => favoriteKey(it) === key)) return s;
      const list = [...s.favoritePrograms];
      list.splice(Math.min(Math.max(index, 0), list.length), 0, program);
      return { ...s, favoritePrograms: list };
    });
  },

  /** 收藏一档节目（已经收藏过就什么都不做）。 */
  addFavoriteProgram(program: FavoriteProgram): void {
    const key = favoriteKey(program);
    update((s) => (s.favoritePrograms.some((it) => favoriteKey(it) === key) ? s : { ...s, favoritePrograms: [program, ...s.favoritePrograms] }));
  },

  /** 记一次收听：同一条移到最前面，最多留 40 条。 */
  recordListen(entry: HistoryEntry): void {
    const key = historyKey(entry);
    update((s) => {
      const previous = s.history.find((it) => historyKey(it) === key);
      const merged: HistoryEntry = {
        ...entry,
        positionAt: entry.positionAt ?? previous?.positionAt ?? null,
        listenedMillis: Math.max(entry.listenedMillis, previous?.listenedMillis ?? 0),
      };
      return { ...s, history: [merged, ...s.history.filter((it) => historyKey(it) !== key)].slice(0, MAX_HISTORY) };
    });
  },

  clearHistory(): void {
    update((s) => (s.history.length === 0 ? s : { ...s, history: [] }));
  },

  /** 设一个提醒（同一档已有就替换）。 */
  setReminder(reminder: Reminder): void {
    const id = reminderId(reminder);
    update((s) => ({
      ...s,
      reminders: [...s.reminders.filter((it) => reminderId(it) !== id), reminder].sort((a, b) => a.startAt.localeCompare(b.startAt)),
    }));
  },

  removeReminder(id: string): void {
    update((s) => (s.reminders.some((it) => reminderId(it) === id) ? { ...s, reminders: s.reminders.filter((it) => reminderId(it) !== id) } : s));
  },

  reminderFor(stationId: string, startAt: string): Reminder | null {
    return state.reminders.find((it) => it.stationId === stationId && it.startAt === startAt) ?? null;
  },

  /** 提醒到点、通知已经发出：每周的挪到下一周，一次性的删掉；也顺便清掉已经过了开播时间的。 */
  onReminderFired(id: string, now = Date.now()): void {
    update((s) => ({
      ...s,
      reminders: s.reminders
        .flatMap((reminder) => {
          const start = parseTokyoCompactTimestamp(reminder.startAt);
          if (start == null) return [];
          if (reminderId(reminder) !== id && start > now) return [reminder];
          return reminder.weekly ? [nextWeek(reminder, now)] : [];
        })
        .sort((a, b) => a.startAt.localeCompare(b.startAt)),
    }));
  },

  addRecentSearch(query: string): void {
    const q = query.trim();
    if (!q) return;
    update((s) => (s.recentSearches[0] === q ? s : { ...s, recentSearches: [q, ...s.recentSearches.filter((it) => it !== q)].slice(0, MAX_RECENT_SEARCHES) }));
  },

  removeRecentSearch(query: string): void {
    update((s) => ({ ...s, recentSearches: s.recentSearches.filter((it) => it !== query) }));
  },

  clearRecentSearches(): void {
    update((s) => (s.recentSearches.length === 0 ? s : { ...s, recentSearches: [] }));
  },
};

/** 每周的提醒：挪到 now 之后最近的那一周。 */
export function nextWeek(reminder: Reminder, now: number): Reminder {
  let start = parseTokyoCompactTimestamp(reminder.startAt);
  if (start == null) return reminder;
  let end = parseTokyoCompactTimestamp(reminder.endAt) ?? start;
  while (start - reminder.leadMinutes * 60_000 <= now) {
    start += WEEK_MS;
    end += WEEK_MS;
  }
  return { ...reminder, startAt: tokyoCompactTimestamp(new Date(start)), endAt: tokyoCompactTimestamp(new Date(end)) };
}

/** 收藏的节目下一次（或这一次正在）播出的开始时刻：按同一星期、同一时间每周推。 */
export function nextStart(program: FavoriteProgram, now: number): number | null {
  let start = parseTokyoCompactTimestamp(program.startAt);
  if (start == null) return null;
  const end = parseTokyoCompactTimestamp(program.endAt) ?? start;
  const length = end - start;
  while (start + length <= now) start += WEEK_MS;
  return start;
}
