import { useSyncExternalStore } from "react";
import { isReplayableAt, parseTokyoCompactTimestamp, programStatusAt, tokyoCompactTimestamp } from "./broadcastDay";
import { comparable } from "./covers/matchSong";

/*
 * 「我的」里的东西：收藏的电台、节目、歌和人，稍后听，收听记录、开播提醒、最近搜索。
 * 都只存在这台设备的浏览器里（radiko 官网也是这样）。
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

/** 在广播里听到一首歌的那一次：哪个台、哪一期、几点几分。 */
export interface HeardAt {
  stationId: string;
  programTitle: string;
  startAt: string;
  endAt: string;
  at: string;
}

/** 收藏的歌。用歌名 + 歌手认同一首（写法略有不同也算同一首）。 */
export interface SavedSong {
  title: string;
  artist: string;
  /** radiko 给的封面；没给的时候为 null，显示时再去找（covers/songCovers.ts）。 */
  imageUrl: string | null;
  appleId: string | null;
  /** 新的在前。 */
  heard: HeardAt[];
}

/** 收藏的人。radiko 没有编号的（只在主持人一栏里出现过）id 为 null，按名字认。 */
export interface SavedPerson {
  id: string | null;
  name: string;
  imageUrl: string | null;
  /** 做客别的节目时自动设开播提醒。 */
  guestAlerts: boolean;
  /** 已经设过提醒的那几次（reminderId），取消了也不再设第二遍。 */
  alerted: string[];
}

/** 稍后听的一档，或者一档里的一段。 */
export interface LaterItem {
  stationId: string;
  title: string;
  performer: string;
  imageUrl: string | null;
  startAt: string;
  endAt: string;
  part: { title: string; from: string; to: string } | null;
}

export interface LibraryState {
  favoriteStations: string[];
  favoritePrograms: FavoriteProgram[];
  songs: SavedSong[];
  people: SavedPerson[];
  later: LaterItem[];
  /** 稍后听：听完一档接着播下一档。 */
  laterAutoNext: boolean;
  history: HistoryEntry[];
  reminders: Reminder[];
  recentSearches: string[];
}

const STORAGE_KEY = "radikall.library.v1";
const MAX_HISTORY = 40;
const MAX_HEARD = 6;
const MAX_ALERTED = 40;
const MAX_RECENT_SEARCHES = 8;
const WEEK_MS = 7 * 24 * 60 * 60 * 1000;

const EMPTY: LibraryState = {
  favoriteStations: [], favoritePrograms: [], songs: [], people: [], later: [], laterAutoNext: true, history: [], reminders: [], recentSearches: [],
};

export const favoriteKey = (program: { stationId: string; title: string }) => `${program.stationId}|${program.title}`;
export const songKey = (song: { title: string; artist: string }) => `${comparable(song.title)}|${comparable(song.artist)}`;
export const personKey = (person: { name: string }) => person.name.normalize("NFKC").replace(/\s+/gu, "").toLowerCase();
export const laterKey = (item: Pick<LaterItem, "stationId" | "startAt" | "part">) =>
  `${item.stationId}@${item.startAt}${item.part == null ? "" : `#${item.part.from}`}`;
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
      songs: Array.isArray(parsed.songs) ? parsed.songs : [],
      people: Array.isArray(parsed.people) ? parsed.people : [],
      later: Array.isArray(parsed.later) ? parsed.later : [],
      laterAutoNext: parsed.laterAutoNext !== false,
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

  /** 从「继续收听」里拿掉一条，返回它原来的位置；没有时返回 -1。 */
  removeHistory(entry: HistoryEntry): number {
    const key = historyKey(entry);
    const index = state.history.findIndex((it) => historyKey(it) === key);
    if (index >= 0) update((s) => ({ ...s, history: s.history.filter((it) => historyKey(it) !== key) }));
    return index;
  },

  restoreHistory(entry: HistoryEntry, index: number): void {
    const key = historyKey(entry);
    update((s) => (s.history.some((it) => historyKey(it) === key) ? s : { ...s, history: insertAt(s.history, entry, index) }));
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

  // ───── 歌 ─────

  /** 收藏 / 取消收藏一首歌；[heard] 是在哪一期听到的。 */
  toggleSong(song: Omit<SavedSong, "heard">, heard: HeardAt | null): void {
    const key = songKey(song);
    update((s) => ({
      ...s,
      songs: s.songs.some((it) => songKey(it) === key)
        ? s.songs.filter((it) => songKey(it) !== key)
        : [{ ...song, heard: heard == null ? [] : [heard] }, ...s.songs],
    }));
  },

  /** 又听到了收藏的歌：记下这一次（没收藏的不记）。 */
  noteHeard(song: { title: string; artist: string }, heard: HeardAt): void {
    const key = songKey(song);
    const saved = state.songs.find((it) => songKey(it) === key);
    if (saved == null || saved.heard.some((it) => it.stationId === heard.stationId && it.at === heard.at)) return;
    update((s) => ({
      ...s,
      songs: s.songs.map((it) => (songKey(it) === key
        ? { ...it, heard: [heard, ...it.heard].sort((a, b) => b.at.localeCompare(a.at)).slice(0, MAX_HEARD) }
        : it)),
    }));
  },

  /** 移出收藏的歌，返回原来的位置；没收藏时返回 -1。 */
  removeSong(song: { title: string; artist: string }): number {
    const key = songKey(song);
    const index = state.songs.findIndex((it) => songKey(it) === key);
    if (index >= 0) update((s) => ({ ...s, songs: s.songs.filter((it) => songKey(it) !== key) }));
    return index;
  },

  restoreSong(song: SavedSong, index: number): void {
    update((s) => (s.songs.some((it) => songKey(it) === songKey(song)) ? s : { ...s, songs: insertAt(s.songs, song, index) }));
  },

  // ───── 人 ─────

  togglePerson(person: Pick<SavedPerson, "id" | "name" | "imageUrl">): void {
    const key = personKey(person);
    update((s) => ({
      ...s,
      people: s.people.some((it) => personKey(it) === key)
        ? s.people.filter((it) => personKey(it) !== key)
        : [{ ...person, guestAlerts: false, alerted: [] }, ...s.people],
    }));
  },

  /** 「做客时提醒我」。打开时顺便收藏这个人（不收藏就没有地方记）。 */
  setGuestAlerts(person: Pick<SavedPerson, "id" | "name" | "imageUrl">, on: boolean): void {
    const key = personKey(person);
    update((s) => {
      if (s.people.some((it) => personKey(it) === key)) {
        return { ...s, people: s.people.map((it) => (personKey(it) === key ? { ...it, guestAlerts: on } : it)) };
      }
      return on ? { ...s, people: [{ ...person, guestAlerts: true, alerted: [] }, ...s.people] } : s;
    });
  },

  /** 替这个人的一次做客设好提醒（设过一次的不再设）。 */
  alertGuest(person: { name: string }, reminder: Reminder): void {
    const key = personKey(person);
    const id = reminderId(reminder);
    update((s) => {
      const saved = s.people.find((it) => personKey(it) === key);
      if (saved == null || !saved.guestAlerts || saved.alerted.includes(id)) return s;
      return {
        ...s,
        people: s.people.map((it) => (it === saved ? { ...it, alerted: [id, ...it.alerted].slice(0, MAX_ALERTED) } : it)),
        reminders: s.reminders.some((it) => reminderId(it) === id)
          ? s.reminders
          : [...s.reminders, reminder].sort((a, b) => a.startAt.localeCompare(b.startAt)),
      };
    });
  },

  removePerson(person: { name: string }): number {
    const key = personKey(person);
    const index = state.people.findIndex((it) => personKey(it) === key);
    if (index >= 0) update((s) => ({ ...s, people: s.people.filter((it) => personKey(it) !== key) }));
    return index;
  },

  restorePerson(person: SavedPerson, index: number): void {
    update((s) => (s.people.some((it) => personKey(it) === personKey(person)) ? s : { ...s, people: insertAt(s.people, person, index) }));
  },

  // ───── 稍后听 ─────

  toggleLater(item: LaterItem): void {
    const key = laterKey(item);
    update((s) => ({
      ...s,
      later: s.later.some((it) => laterKey(it) === key) ? s.later.filter((it) => laterKey(it) !== key) : [...s.later, item],
    }));
  },

  /** 移出稍后听，返回原来的位置；本来就不在时返回 -1。 */
  removeLater(key: string): number {
    const index = state.later.findIndex((it) => laterKey(it) === key);
    if (index >= 0) update((s) => ({ ...s, later: s.later.filter((it) => laterKey(it) !== key) }));
    return index;
  },

  restoreLater(item: LaterItem, index: number): void {
    update((s) => (s.later.some((it) => laterKey(it) === laterKey(item)) ? s : { ...s, later: insertAt(s.later, item, index) }));
  },

  /** 过了回听期的自动消失。 */
  pruneLater(now = Date.now()): void {
    if (state.later.some((it) => programStatusAt(it, now) === "not-replayable")) {
      update((s) => ({ ...s, later: s.later.filter((it) => programStatusAt(it, now) !== "not-replayable") }));
    }
  },

  setLaterAutoNext(on: boolean): void {
    update((s) => ({ ...s, laterAutoNext: on }));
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

function insertAt<T>(list: readonly T[], item: T, index: number): T[] {
  const next = [...list];
  next.splice(Math.min(Math.max(index, 0), next.length), 0, item);
  return next;
}

/** 回听听到一半的那几档（开头、结尾各留一分钟的余地）。 */
export function isHalfHeard(entry: HistoryEntry, now: number): boolean {
  if (!entry.replay || entry.programStartAt == null || entry.programEndAt == null || entry.positionAt == null) return false;
  if (!isReplayableAt({ startAt: entry.programStartAt, endAt: entry.programEndAt }, now)) return false;
  const start = parseTokyoCompactTimestamp(entry.programStartAt);
  const end = parseTokyoCompactTimestamp(entry.programEndAt);
  const at = parseTokyoCompactTimestamp(entry.positionAt);
  return start != null && end != null && at != null && at - start > 60_000 && end - at > 60_000;
}

/**
 * 稍后听的顺序：现在能听的在前，快到期的排最前；还没播的在后。
 * 加了就一定列出来，听到一半的也列（以前只留在「继续收听」里，看着就像没加上）。
 */
export function laterQueue(library: Pick<LibraryState, "later">, now: number): LaterItem[] {
  const rank = (item: LaterItem) => (programStatusAt(item, now) === "replayable" ? 0 : 1);
  return library.later
    .filter((item) => programStatusAt(item, now) !== "not-replayable")
    .sort((a, b) => rank(a) - rank(b) || a.startAt.localeCompare(b.startAt));
}

/** 稍后听的这一档以前听到了哪里（yyyyMMddHHmmss）；没听过、快听完了、只加了其中一段的为 null。 */
export function laterResumeAt(library: Pick<LibraryState, "history">, item: LaterItem, now: number): string | null {
  if (item.part != null) return null;
  const entry = library.history.find((it) => it.replay && it.stationId === item.stationId && it.programStartAt === item.startAt);
  return entry != null && isHalfHeard(entry, now) ? entry.positionAt : null;
}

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
