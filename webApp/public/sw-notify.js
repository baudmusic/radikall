/*
 * 开播提醒的系统通知被点了：回到已经开着的页面，让它开始播放那个台；没有开着的页面就打开一个。
 * 页面那边见 src/sections/useReminderAlarms.ts（监听 play-station 消息、读 ?play= 参数）。
 * 由 vite.config.ts 的 workbox.importScripts 引入 Service Worker。
 */
self.addEventListener("notificationclick", (event) => {
  event.notification.close();
  const stationId = event.notification.data && event.notification.data.stationId;
  event.waitUntil(
    self.clients.matchAll({ type: "window", includeUncontrolled: true }).then((windows) => {
      const target = windows[0];
      if (target) {
        if (stationId) target.postMessage({ type: "play-station", stationId });
        return target.focus();
      }
      return self.clients.openWindow(stationId ? `/?play=${encodeURIComponent(stationId)}` : "/");
    }),
  );
});
