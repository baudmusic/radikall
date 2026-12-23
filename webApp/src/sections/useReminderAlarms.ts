import { useEffect, useRef, useState } from "react";
import { parseTokyoCompactTimestamp } from "../broadcastDay";
import { library, reminderFireAt, reminderId, type Reminder } from "../library";

/** 打开页面时已经过了提醒时刻、但节目开始还不到这么久：照样提醒一次。 */
const LATE_GRACE_MS = 10 * 60_000;
/** 只给 24 小时内的提醒排定时器；更远的每小时重新看一次。 */
const HORIZON_MS = 24 * 60 * 60_000;

/** 用户设提醒时（有点击手势）顺便请求通知权限。 */
export function requestNotificationPermission(): void {
  if (typeof Notification === "undefined" || Notification.permission !== "default") return;
  void Notification.requestPermission().catch(() => undefined);
}

/**
 * 网页的开播提醒：页面开着时到点发系统通知（允许了的话）并在页面里弹一条；每周的提醒自动挪到下一周。
 * 网页关着就提醒不了——提醒卡片和「我的」里都写明了。Android / 桌面 App 用系统闹钟，关着也会提醒。
 */
export function useReminderAlarms(
  reminders: Reminder[],
  notify: (reminder: Reminder) => { title: string; body: string },
  onFired: (reminder: Reminder) => void,
): void {
  const [tick, setTick] = useState(0);
  const notifyRef = useRef(notify);
  const firedRef = useRef(onFired);
  notifyRef.current = notify;
  firedRef.current = onFired;

  useEffect(() => {
    const timer = window.setInterval(() => setTick((value) => value + 1), 60 * 60_000);
    return () => window.clearInterval(timer);
  }, []);

  useEffect(() => {
    const now = Date.now();
    const timers: number[] = [];
    const fire = (reminder: Reminder) => {
      library.onReminderFired(reminderId(reminder));
      const { title, body } = notifyRef.current(reminder);
      showSystemNotification(title, body, reminder);
      firedRef.current(reminder);
    };
    for (const reminder of reminders) {
      const at = reminderFireAt(reminder);
      const start = parseTokyoCompactTimestamp(reminder.startAt);
      if (at == null || start == null) continue;
      if (at <= now) {
        if (now < start + LATE_GRACE_MS) {
          timers.push(window.setTimeout(() => fire(reminder), 0));
        } else {
          // 早就过了：不再提醒，每周的挪到下一周、一次性的删掉。
          library.onReminderFired(reminderId(reminder), now);
        }
        continue;
      }
      if (at - now < HORIZON_MS) timers.push(window.setTimeout(() => fire(reminder), at - now));
    }
    return () => timers.forEach((timer) => window.clearTimeout(timer));
  }, [reminders, tick]);
}

function showSystemNotification(title: string, body: string, reminder: Reminder): void {
  if (typeof Notification === "undefined" || Notification.permission !== "granted") return;
  const options: NotificationOptions = { body, tag: reminderId(reminder), icon: "/icon-192.png", data: { stationId: reminder.stationId } };
  try {
    // 桌面浏览器：直接建通知，点了回到这个页面。
    const notification = new Notification(title, options);
    notification.onclick = () => {
      window.focus();
      window.dispatchEvent(new CustomEvent("radikall:play-station", { detail: reminder.stationId }));
      notification.close();
    };
  } catch {
    // Android Chrome 不许直接 new Notification，要经过 Service Worker（点了以后由 sw-notify.js 处理）。
    void navigator.serviceWorker?.ready.then((registration) => registration.showNotification(title, options)).catch(() => undefined);
  }
}

/** 点了通知要播放的台：Service Worker 发来的消息、桌面通知的点击、或者从通知打开页面时带的 ?play=。 */
export function usePlayStationRequests(onPlay: (stationId: string) => void, ready: boolean): void {
  const playRef = useRef(onPlay);
  playRef.current = onPlay;
  useEffect(() => {
    if (!ready) return;
    const params = new URLSearchParams(window.location.search);
    const fromUrl = params.get("play");
    if (fromUrl) {
      params.delete("play");
      const rest = params.toString();
      window.history.replaceState(window.history.state, "", `${window.location.pathname}${rest ? `?${rest}` : ""}${window.location.hash}`);
      playRef.current(fromUrl);
    }
    const handleWindow = (event: Event) => {
      const stationId = (event as CustomEvent<string>).detail;
      if (stationId) playRef.current(stationId);
    };
    const handleWorker = (event: MessageEvent) => {
      const data = event.data as { type?: string; stationId?: string } | null;
      if (data?.type === "play-station" && data.stationId) playRef.current(data.stationId);
    };
    window.addEventListener("radikall:play-station", handleWindow);
    navigator.serviceWorker?.addEventListener("message", handleWorker);
    return () => {
      window.removeEventListener("radikall:play-station", handleWindow);
      navigator.serviceWorker?.removeEventListener("message", handleWorker);
    };
  }, [ready]);
}
