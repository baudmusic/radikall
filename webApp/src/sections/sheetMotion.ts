import { createContext, useContext, useRef } from "react";

/** 弹层正在滑上来（SheetLayer.tsx）。 */
export const SheetMoving = createContext(false);

/**
 * 内容到了没有，能不能放出来。弹层滑动的途中，浏览器优先保证滑得顺，这时更新的内容会压到停下的那一刻才一次冒出来，
 * 看着就是闪一下。所以途中到的等停稳了再放；一打开就有的跟着一起滑上来。
 */
export function useArrived(here: boolean): boolean {
  const moving = useContext(SheetMoving);
  const shown = useRef(here);
  if (!here) shown.current = false;
  else if (!moving) shown.current = true;
  return shown.current;
}
