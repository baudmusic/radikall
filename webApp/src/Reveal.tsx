import { useLayoutEffect, useRef, useState, type ReactNode } from "react";
import { useArrived } from "./sections/sheetMotion";

const REVEAL_MS = 320;
const HIDE_MS = 240;
const EASE = "cubic-bezier(0.32, 0.72, 0, 1)";

/**
 * 比旁边的东西晚到的一块（介绍、简介、正在放的歌）：高度平滑地撑开、里面淡入，下面的东西慢慢让开，不猛地跳一下；
 * 不要了的时候反过来收回去。一开始就有的直接在那儿；弹层滑上来的途中到的，等停稳了再撑开。
 */
export function Reveal({ show: here, children }: { show: boolean; children: ReactNode }) {
  const show = useArrived(here);
  const ref = useRef<HTMLDivElement>(null);
  const kept = useRef<ReactNode>(null);
  if (show) kept.current = children;
  const [before, setBefore] = useState(show);
  const [hiding, setHiding] = useState(false);
  if (before !== show) {
    setBefore(show);
    setHiding(!show);
  }
  const first = useRef(true);
  useLayoutEffect(() => {
    if (first.current) {
      first.current = false;
      return;
    }
    const element = ref.current;
    if (element == null) return;
    if (typeof element.animate !== "function" || window.matchMedia("(prefers-reduced-motion: reduce)").matches) {
      setHiding(false);
      return;
    }
    const full = { height: `${element.offsetHeight}px`, overflow: "hidden" };
    const none = { height: "0px", overflow: "hidden" };
    const motion = element.animate(show ? [none, full] : [full, none], { duration: show ? REVEAL_MS : HIDE_MS, easing: EASE, fill: show ? "none" : "forwards" });
    if (show) return;
    // 收完以后先保持 0 高，等内容拿掉；不然会有一帧弹回原来的高度。
    motion.onfinish = () => setHiding(false);
    return () => motion.cancel();
  }, [show]);
  return <div ref={ref} className="reveal-box">{show || hiding ? <div className={show ? "appear" : "vanish"}>{show ? children : kept.current}</div> : null}</div>;
}
