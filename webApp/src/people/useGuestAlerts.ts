import { useEffect } from "react";
import { parseTokyoCompactTimestamp } from "../broadcastDay";
import { library, type SavedPerson } from "../library";
import { fetchShows } from "./people";

const CHECK_EVERY_MS = 6 * 60 * 60_000;
const STORAGE_KEY = "radikall.guestAlerts.checkedAt";

/** 「做客时提醒我」：页面开着时每 6 小时看一次这些人下周上了谁的节目，替用户设好提前 5 分钟的提醒。 */
export function useGuestAlerts(people: readonly SavedPerson[], preferredStations: Set<string>): void {
  const names = people.filter((person) => person.guestAlerts).map((person) => person.name).join("\n");
  useEffect(() => {
    if (names === "") return;
    let cancelled = false;
    const check = async () => {
      if (document.hidden) return;
      const last = readChecked();
      // 刚打开提醒的人马上查，其余的隔够时间才查。
      const due = names.split("\n").filter((name) => Date.now() - (last[name] ?? 0) >= CHECK_EVERY_MS);
      for (const name of due) {
        try {
          for (const show of (await fetchShows(name, preferredStations)).filter((item) => item.guest)) {
            for (const hit of show.airings) {
              if (cancelled) return;
              if ((parseTokyoCompactTimestamp(hit.startAt) ?? 0) - 5 * 60_000 <= Date.now()) continue;
              library.alertGuest({ name }, {
                stationId: hit.stationId, title: hit.title, startAt: hit.startAt, endAt: hit.endAt, performer: hit.performer, leadMinutes: 5, weekly: false,
              });
            }
          }
          last[name] = Date.now();
          window.localStorage.setItem(STORAGE_KEY, JSON.stringify(last));
        } catch {
          // 这次没查到，下次再查。
        }
      }
    };
    void check();
    const timer = window.setInterval(() => void check(), 30 * 60_000);
    return () => {
      cancelled = true;
      window.clearInterval(timer);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [names]);
}

function readChecked(): Record<string, number> {
  try {
    return JSON.parse(window.localStorage.getItem(STORAGE_KEY) ?? "{}") as Record<string, number>;
  } catch {
    return {};
  }
}
