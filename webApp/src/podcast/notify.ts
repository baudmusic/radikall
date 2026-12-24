/** 「新的一集提醒」的系统通知。点了回到页面，打开那个播客（页面关着时由 sw-notify.js 用 ?pod= 打开）。 */
import { useEffect, useRef } from "react";

const OPEN_EVENT = "radikall:open-podcast";

export function showEpisodeNotification(title: string, body: string, channelId: string, episodeId: string): void {
  if (typeof Notification === "undefined" || Notification.permission !== "granted") return;
  const options: NotificationOptions = { body, tag: `podcast@${episodeId}`, icon: "/icon-192.png", data: { channelId } };
  try {
    const notification = new Notification(title, options);
    notification.onclick = () => {
      window.focus();
      window.dispatchEvent(new CustomEvent(OPEN_EVENT, { detail: channelId }));
      notification.close();
    };
  } catch {
    // Android Chrome 不许直接 new Notification，要经过 Service Worker。
    void navigator.serviceWorker?.ready.then((registration) => registration.showNotification(title, options)).catch(() => undefined);
  }
}

export function usePodcastNotificationClicks(onOpen: (channelId: string) => void): void {
  const open = useRef(onOpen);
  open.current = onOpen;
  useEffect(() => {
    const fromWindow = (event: Event) => {
      const channelId = (event as CustomEvent<string>).detail;
      if (channelId) open.current(channelId);
    };
    const fromWorker = (event: MessageEvent) => {
      const data = event.data as { type?: string; channelId?: string } | null;
      if (data?.type === "open-podcast" && data.channelId) open.current(data.channelId);
    };
    window.addEventListener(OPEN_EVENT, fromWindow);
    navigator.serviceWorker?.addEventListener("message", fromWorker);
    return () => {
      window.removeEventListener(OPEN_EVENT, fromWindow);
      navigator.serviceWorker?.removeEventListener("message", fromWorker);
    };
  }, []);
}
