/**
 * 字幕开着又在播放时让屏幕常亮（Screen Wake Lock，Safari 16.4+、Chrome 84+），跟视频播放器一样。
 * iPhone 只看字幕、不碰屏幕，过一会就自动锁屏：12-19 测试时锁屏的那 4 分钟字幕引擎停着，什么都没处理。
 * 页面到后台时浏览器自己收回，回到前台再要；要不到（不支持、省电模式、要先点一下屏幕）就等下一次点屏幕再试。
 * 经过都记进诊断报告（log）。
 */
import { useEffect, useRef } from "react";

/** 要不到时最多记这么多次，免得每点一下屏幕都记一条、把别的事件挤掉。 */
const MAX_FAILURE_LOGS = 3;

export function useScreenWake(want: boolean, log: (text: string) => void): void {
  const logRef = useRef(log);
  logRef.current = log;

  useEffect(() => {
    if (!want) return;
    const wakeLock = (navigator as Navigator & { wakeLock?: WakeLock }).wakeLock;
    if (wakeLock == null) {
      logRef.current("这个浏览器不支持屏幕常亮（Screen Wake Lock），只看字幕不碰屏幕会自动锁屏");
      return;
    }
    let sentinel: WakeLockSentinel | null = null;
    let disposed = false;
    let requesting = false;
    let tapArmed = false;
    let failures = 0;

    const onReleased = () => {
      sentinel = null;
      // 到后台时收回是正常的（报告里另有「到后台」，回到前台再要）；在前台被收回才记，等点屏幕时再要。
      if (!disposed && document.visibilityState === "visible") {
        logRef.current("屏幕常亮被系统收回了（页面还在前台），点一下屏幕时再要");
        armTap();
      }
    };
    const onTap = () => {
      tapArmed = false;
      void acquire();
    };
    const armTap = () => {
      if (tapArmed) return;
      tapArmed = true;
      document.addEventListener("pointerup", onTap, { once: true, capture: true });
    };
    async function acquire(): Promise<void> {
      if (disposed || sentinel != null || requesting || document.visibilityState !== "visible") return;
      requesting = true;
      try {
        const next = await wakeLock!.request("screen");
        if (disposed) {
          void next.release();
          return;
        }
        sentinel = next;
        next.addEventListener("release", onReleased);
        logRef.current(failures > 0 ? `屏幕常亮已开（之前没开成 ${failures} 次）` : "屏幕常亮已开");
        failures = 0;
      } catch (error) {
        failures++;
        if (failures <= MAX_FAILURE_LOGS) {
          const reason = error instanceof Error ? `${error.name}: ${error.message}` : String(error);
          logRef.current(`屏幕常亮没开成（${reason}），点一下屏幕时再试`);
        }
        armTap();
      } finally {
        requesting = false;
      }
    }
    const onVisibility = () => {
      if (document.visibilityState === "visible") void acquire();
    };

    document.addEventListener("visibilitychange", onVisibility);
    void acquire();
    return () => {
      disposed = true;
      document.removeEventListener("visibilitychange", onVisibility);
      document.removeEventListener("pointerup", onTap, { capture: true });
      if (sentinel != null) {
        sentinel.removeEventListener("release", onReleased);
        void sentinel.release();
        sentinel = null;
        logRef.current("屏幕常亮已关");
      }
    };
  }, [want]);
}
